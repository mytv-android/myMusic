package com.github.mytv.music.data.native

import android.annotation.SuppressLint
import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import com.github.mytv.music.ForegroundActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.lang.ref.WeakReference

/**
 * WebView 里 canvas 读出来的二维码 data URL 是否可用。
 * 有些 WebView 编码失败时 `toDataURL()` 会返回 `"data:,"` 这类非空但解不出图的串，
 * 不能当成「二维码已经有了」。
 */
internal fun isUsableQrDataUrl(value: String): Boolean =
    value.startsWith("data:image/") && value.length > 200

/** `a=1; b=2` 形式的 Cookie 头里按**完整名字**取值；空值当没有（`p_skey=` 不算登录态）。 */
internal fun cookieHeaderValue(header: String, name: String): String =
    header.split(';').firstNotNullOfOrNull { part ->
        val index = part.indexOf('=')
        if (index > 0 && part.substring(0, index).trim() == name) {
            part.substring(index + 1).trim().takeIf { it.isNotEmpty() }
        } else {
            null
        }
    }.orEmpty()

/**
 * 几个地址下读到的 Cookie 头合成一份：同名取**先出现的非空值**，所以最该用的地址排前面。
 * 不同域下的同名 cookie 不是一回事（graph.qq.com 的 p_skey 才能给 authorize 算 g_tk），
 * 后面地址的空值或别的域的值都不能把它盖掉。
 */
internal fun mergeCookieHeaders(headers: List<String>): LinkedHashMap<String, String> {
    val cookies = LinkedHashMap<String, String>()
    for (header in headers) {
        for (part in header.split(';')) {
            val index = part.indexOf('=')
            if (index <= 0) continue
            val name = part.substring(0, index).trim()
            val value = part.substring(index + 1).trim()
            if (name.isNotEmpty() && value.isNotEmpty() && cookies[name].isNullOrEmpty()) cookies[name] = value
        }
    }
    return cookies
}

/** host 自己和它往上的各级父域（到二级域为止）：清 cookie 时每一级的 Domain 都要清一遍。 */
internal fun cookieDomainsOf(host: String): List<String> {
    val labels = host.trim('.').split('.').filter { it.isNotEmpty() }
    return (0..labels.size - 2).map { labels.drop(it).joinToString(".") }
}

/**
 * QQ 扫码登录的隐藏 WebView：把官方登录页跑起来，让浏览器自己去轮询 ptqrlogin。
 *
 * 为什么要绕这一圈：`ptqrlogin` 现在被 QQ 的网关按请求形状卡——只有浏览器发的请求过得去
 * （TLS 指纹 + `Sec-Fetch-Mode: no-cors` 的 `<script>` 标签），OkHttp / curl / requests
 * 一律 403 空 body（实测：同一会话里 script 标签 200、`fetch()` 403、requests 403）。
 * 官方页面自己就是用 script 标签轮询的，所以在 WebView 里它能过，本机 HTTP 客户端不能。
 *
 * 本层只做三件事：把二维码图片地址从页面里读出来、登录成功后把 CookieManager 里的
 * 登录态收走、页面刷新二维码时把新地址读出来。后面的授权换 key 仍走原生 HTTP。
 */
internal object QQLoginPage {

    private const val PAGE_LOAD_TIMEOUT_MS = 30_000L
    private const val QR_READY_TIMEOUT_MS = 25_000L
    private const val EVAL_TIMEOUT_MS = 10_000L

    private val LOGIN_COOKIE_URLS = listOf(
        "https://xui.ptlogin2.qq.com/",
        "https://ptlogin2.qq.com/",
        "https://graph.qq.com/",
        "https://y.qq.com/",
        "https://u.y.qq.com/",
    )
    private val LOGIN_COOKIE_NAMES = listOf(
        "p_skey",
        "skey",
        "p_uin",
        "uin",
        "euin",
        "ptui_loginuin",
        "pt2gguin",
        "qrsig",
        "pt_login_type",
        "login_type",
        "qm_keyst",
        "qqmusic_key",
        "musickey",
        "music_key",
        "qm_str_musicid",
    )

    /** 桌面 Chrome：官方登录页按 PC 版渲染，二维码才是大的那张。 */
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/126.0.0.0 Safari/537.36"

    /** 官方页把二维码设在 #qrlogin_img 上，src 就是 ptqrshow 的地址。 */
    private const val QR_SRC_JS =
        "(function(){var i=document.getElementById('qrlogin_img');" +
            "if(!i)return '';var s=i.getAttribute('src')||'';return s?i.src:'';})()"

    /**
     * 把页面正在显示的那张二维码读成 data URL。
     *
     * 不能自己去请求 ptqrshow：它每调一次就换一张码、种一个新 qrsig，重新拉到的图和
     * 页面正在轮询的那张对不上，用户扫了也登录不了。图片与页面同源，canvas 不会被污染。
     */
    private const val QR_DATA_JS =
        "(function(){var i=document.getElementById('qrlogin_img');" +
            "if(!i||!i.naturalWidth)return '';" +
            "var c=document.createElement('canvas');c.width=i.naturalWidth;c.height=i.naturalHeight;" +
            "var x=c.getContext('2d');x.drawImage(i,0,0);" +
            "try{return c.toDataURL('image/png');}catch(e){return '';}})()"

    private val mainHandler = Handler(Looper.getMainLooper())
    private var page: LoginPage? = null

    /**
     * 打开登录页并等到二维码出来；拿不到前台 Activity 或二维码迟迟不出现时返回 false，
     * 调用方退回原生取码那条路（ptqrlogin 可能被网关拦，但二维码至少能显示）。
     */
    suspend fun begin(loginPageUrl: String): Boolean {
        val existing = page
        if (existing != null && existing.isAlive) return true
        existing?.destroy()
        return withContext(Dispatchers.Main) {
            val activity = ForegroundActivity.get() ?: return@withContext false
            val created = LoginPage(activity)
            try {
                created.load(loginPageUrl)
            } catch (error: Throwable) {
                created.destroy()
                throw error
            }
            page = created
            val ready = withTimeoutOrNull(QR_READY_TIMEOUT_MS) {
                if (!created.awaitReady()) {
                    false
                } else {
                    // 等到图能读出来为止：src 挂上时图片可能还没解码，那时候 canvas 读不到东西；
                    // 读到 `data:,` 这种坏值也不算数，留给调用方退回原生取码
                    while (!isUsableQrDataUrl(created.evaluateQuietly(QR_DATA_JS))) delay(250)
                    true
                }
            } ?: false
            if (!ready) {
                page = null
                created.destroy()
            }
            ready
        }
    }

    /** 当前二维码图片地址；页面刷新过二维码就会变，调用方据此换图。 */
    suspend fun qrImageUrl(): String = withPage { it.evaluateQuietly(QR_SRC_JS) }.orEmpty()

    /** 页面还在吗：Activity 重建后旧页面就废了，调用方要知道，别干等。 */
    fun isAlive(): Boolean = page?.isAlive == true

    /** 当前二维码图片的 data URL；取不到（图还没画完、canvas 被污染）时返回空。 */
    suspend fun qrImageDataUrl(): String = withPage { it.evaluateQuietly(QR_DATA_JS) }.orEmpty()

    suspend fun cookieHeader(url: String): String = withPage { it.cookieHeader(url) }.orEmpty()

    /** 登录态是否已经落到 cookie 里：扫码成功后 check_sig 在 graph.qq.com 下种的 p_skey 才算。 */
    suspend fun hasLoginCookie(): Boolean = withPage { it.hasLoginCookie() } ?: false

    fun close() {
        val current = page ?: return
        page = null
        current.destroy()
    }

    /** 清掉 ptlogin / graph / QQ 音乐域下的登录 Cookie，避免下次扫码自动回到旧账号。 */
    suspend fun clearLoginCookies() {
        withContext(Dispatchers.Main) {
            // 部分电视/车机没有 System WebView；清理失败不能阻断原生扫码兜底或退出账号。
            runCatching {
                val manager = CookieManager.getInstance()
                for (url in LOGIN_COOKIE_URLS) {
                    // check_sig 种的是 `Domain=graph.qq.com`，只清 host-only 和 .qq.com 清不掉它，
                    // 下次扫码一开页面就会读到上个账号的 p_skey：每一级父域都清一遍
                    val domains = cookieDomainsOf(url.substringAfter("://").substringBefore('/'))
                    for (name in LOGIN_COOKIE_NAMES) {
                        manager.setCookie(url, "$name=; Max-Age=0; Path=/")
                        for (domain in domains) manager.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=$domain")
                    }
                }
                manager.flush()
            }
        }
    }

    private suspend fun <T> withPage(block: suspend (LoginPage) -> T): T? {
        val current = page ?: return null
        if (!current.isAlive) return null
        return try {
            block(current)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (_: Throwable) {
            null
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private class LoginPage(activity: Activity) {
        private val activityRef = WeakReference(activity)
        private val webView = WebView(activity)
        private val loaded = CompletableDeferred<Unit>()
        private var destroyed = false

        /** 页面还活着且仍挂在当前前台 Activity 上；Activity 重建后要整页重来。 */
        val isAlive: Boolean get() = !destroyed && activityRef.get() === ForegroundActivity.get()

        init {
            // 挂到窗口上（0 尺寸、不可见）：未挂载的 WebView 定时器与渲染可能被系统节流
            runCatching {
                (activity.window.decorView as? ViewGroup)?.addView(
                    webView,
                    ViewGroup.LayoutParams(0, 0),
                )
            }
        }

        fun load(url: String) {
            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                userAgentString = DESKTOP_USER_AGENT
            }
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webView, true)
            }
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView, url: String) {
                    if (loaded.isActive) loaded.complete(Unit)
                }
            }
            webView.loadUrl(url)
        }

        suspend fun awaitReady(): Boolean =
            withTimeoutOrNull(PAGE_LOAD_TIMEOUT_MS) {
                loaded.await()
                true
            } ?: false

        /** evaluateJavascript 只能在主线程调；返回值是 JSON 编码过的字符串。 */
        suspend fun evaluate(script: String): String = withContext(Dispatchers.Main) {
            if (destroyed) throw IllegalStateException("qq 登录页已关闭")
            val result = CompletableDeferred<String>()
            webView.evaluateJavascript(script) { value -> result.complete(value ?: "null") }
            withTimeout(EVAL_TIMEOUT_MS) { result.await() }
        }

        /** 读页面状态的兜底版本：页面正在导航之类的异常只当没读到，不往上传。 */
        suspend fun evaluateQuietly(script: String): String =
            try {
                unquoteJsString(evaluate(script))
            } catch (_: TimeoutCancellationException) {
                ""
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Throwable) {
                ""
            }

        fun cookieHeader(url: String): String =
            runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull().orEmpty()

        /**
         * 只认 graph.qq.com 下非空的 p_skey：后面 authorize 打的就是 graph.qq.com，g_tk 也得拿它算。
         * 以前按子串找 `p_skey=`，空值、别的域的值都会被当成登录成功，收上来却没有可用的 p_skey（#143）。
         */
        fun hasLoginCookie(): Boolean =
            cookieHeaderValue(cookieHeader("https://graph.qq.com/"), "p_skey").isNotEmpty()

        fun destroy() {
            if (destroyed) return
            destroyed = true
            if (loaded.isActive) loaded.cancel()
            val detach: () -> Unit = {
                runCatching { (webView.parent as? ViewGroup)?.removeView(webView) }
                runCatching { webView.destroy() }
                Unit
            }
            if (Looper.myLooper() == Looper.getMainLooper()) detach() else mainHandler.post(detach)
        }
    }

    /** evaluateJavascript 回的是 JSON 字符串，剥掉引号和转义才是真值。 */
    private fun unquoteJsString(value: String): String {
        val trimmed = value.trim()
        if (trimmed.length < 2 || !trimmed.startsWith("\"") || !trimmed.endsWith("\"")) return ""
        return trimmed.substring(1, trimmed.length - 1)
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
            .replace("\\/", "/")
    }
}
