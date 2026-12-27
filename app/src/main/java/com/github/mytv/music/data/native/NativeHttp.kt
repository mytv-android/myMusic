package com.github.mytv.music.data.native

import com.github.mytv.music.data.NetworkIo
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * 把一个响应里的 Set-Cookie 收成「名 → 值」。删除（空值、Max-Age ≤ 0、Expires 已过）记成空串，
 * 但**不会盖掉同一个响应里已经种下的真值**：同名 cookie 常常是一个域种、另一个域删，
 * 比如 QQ 扫码登录的 check_sig 先种 `p_skey=…; Domain=graph.qq.com`、再发
 * `p_skey=; Domain=qq.com; Expires=1970`，按顺序覆盖的话 p_skey 就没了（#143）。
 */
internal fun parseSetCookies(headers: List<String>, nowMs: Long = System.currentTimeMillis()): Map<String, String> {
    val cookies = LinkedHashMap<String, String>()
    for (header in headers) {
        val parts = header.split(';')
        val pair = parts.first().trim()
        val index = pair.indexOf('=')
        if (index <= 0) continue
        val name = pair.substring(0, index).trim()
        val value = pair.substring(index + 1).trim()
        if (value.isEmpty() || isCookieRemoval(parts.drop(1), nowMs)) {
            if (cookies[name].isNullOrEmpty()) cookies[name] = ""
        } else {
            cookies[name] = value
        }
    }
    return cookies
}

private val YEAR_PATTERN = Regex("\\b(\\d{4})\\b")

private fun isCookieRemoval(attributes: List<String>, nowMs: Long): Boolean {
    for (attribute in attributes) {
        val name = attribute.substringBefore('=').trim()
        val value = attribute.substringAfter('=', "").trim()
        when {
            name.equals("Max-Age", ignoreCase = true) -> {
                val seconds = value.toLongOrNull() ?: continue
                if (seconds <= 0) return true
            }
            name.equals("Expires", ignoreCase = true) -> {
                val expiresMs = parseCookieDate(value)
                if (expiresMs != null && expiresMs <= nowMs) return true
            }
        }
    }
    return false
}

/** `Thu, 01 Jan 1970 00:00:00 GMT` 和 Netscape 的 `Thu, 01-Jan-1970 00:00:00 GMT` 都认；解不开时只看年份。 */
private fun parseCookieDate(value: String): Long? {
    val normalized = value.replace('-', ' ').replace(Regex("\\s+"), " ").trim()
    return runCatching {
        java.time.ZonedDateTime.parse(normalized, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME)
            .toInstant()
            .toEpochMilli()
    }.getOrNull() ?: YEAR_PATTERN.find(value)?.groupValues?.get(1)?.toIntOrNull()?.let { year ->
        java.time.LocalDate.of(year, 1, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
    }
}

data class NativeResponse(
    val body: String,
    val cookies: Map<String, String>,
    val code: Int,
    /** 只有 binary 请求才填，例如登录二维码图片。 */
    val bytes: ByteArray = ByteArray(0),
    /** 跟随跳转后的最终地址，用于短链还原；没有发生跳转时与请求地址相同。 */
    val finalUrl: String = "",
    /** 302 的 Location 原值；只有传了 followRedirects = false 的请求才可能有值。 */
    val location: String = "",
    /** 上游要求二次安全验证时返回的 ssa-code 响应头（酷狗 20028 风控会带）。 */
    val ssaCode: String = "",
)

object NativeHttp {
    const val DEFAULT_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/91.0.4472.124 Safari/537.36"

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        isLenient = true
    }

    /** 默认客户端；[MHubTls] 从这里派生出自带附加信任锚的那份。 */
    internal val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    /**
     * 不跟随跳转的客户端：OkHttp 自动跟随只把最终响应交出来，中间某一跳种下的 Set-Cookie 会丢掉
     * （QQ 扫码登录的 p_skey 就是这样丢的），需要自己顺着 Location 走时用这个。
     */
    private val noRedirectClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    /**
     * 非 2xx 时抛 [IOException] 还是把状态码交回调用方。
     *
     * 默认抛异常，历史行为不变。少数调用方（Spotify）要按状态码决定重试与降级，
     * 对它们传 false，自己看 [NativeResponse.code]。
     */
    suspend fun get(
        url: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String = "",
        randomIp: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        throwOnError: Boolean = true,
    ): String = getResponse(url, headers, cookie, randomIp, userAgent, throwOnError = throwOnError).body

    suspend fun getResponse(
        url: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String = "",
        randomIp: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        binary: Boolean = false,
        followRedirects: Boolean = true,
        throwOnError: Boolean = true,
    ): NativeResponse {
        val request = Request.Builder()
            .url(url)
            .get()
            .applyCommonHeaders(headers, cookie, randomIp, userAgent)
            .build()
        return execute(request, binary, followRedirects, throwOnError)
    }

    suspend fun postForm(
        url: String,
        form: Map<String, String>,
        headers: Map<String, String> = emptyMap(),
        cookie: String = "",
        randomIp: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        followRedirects: Boolean = true,
        throwOnError: Boolean = true,
    ): NativeResponse {
        val body = FormBody.Builder().apply {
            form.forEach { (key, value) -> add(key, value) }
        }.build()
        val request = Request.Builder()
            .url(url)
            .post(body)
            .applyCommonHeaders(headers, cookie, randomIp, userAgent)
            .build()
        return execute(request, followRedirects = followRedirects, throwOnError = throwOnError)
    }

    suspend fun postJson(
        url: String,
        body: String,
        headers: Map<String, String> = emptyMap(),
        cookie: String = "",
        randomIp: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        throwOnError: Boolean = true,
    ): NativeResponse {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .applyCommonHeaders(headers, cookie, randomIp, userAgent)
            .build()
        return execute(request, throwOnError = throwOnError)
    }

    suspend fun postBytes(
        url: String,
        bytes: ByteArray,
        headers: Map<String, String> = emptyMap(),
        cookie: String = "",
        randomIp: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        contentType: String = "application/octet-stream",
    ): NativeResponse {
        val request = Request.Builder()
            .url(url)
            .post(bytes.toRequestBody(contentType.toMediaType()))
            .applyCommonHeaders(headers, cookie, randomIp, userAgent)
            .build()
        return execute(request)
    }

    private fun Request.Builder.applyCommonHeaders(
        headers: Map<String, String>,
        cookie: String,
        randomIp: Boolean,
        userAgent: String,
    ): Request.Builder {
        header("User-Agent", userAgent)
        if (cookie.isNotBlank()) header("Cookie", cookie)
        headers.forEach { (key, value) ->
            if (!key.equals("Content-Type", ignoreCase = true) && !key.equals("User-Agent", ignoreCase = true)) {
                // 公开接口传空 Cookie 时不要真的发出一个空头：部分上游会把“头存在”当成
                // 带登录态的私有请求，进而回 403/1000006。
                if (key.equals("Cookie", ignoreCase = true) && value.isBlank()) return@forEach
                header(key, value)
            }
        }
        if (randomIp) {
            val ip = NativeCrypto.randomChinaIp()
            header("X-Forwarded-For", ip)
            header("X-Real-IP", ip)
        }
        return this
    }

    /** POST 二进制请求体，响应也按原始字节返回（汽水/酷狗这类加密响应）。 */
    suspend fun postBinary(
        url: String,
        bytes: ByteArray,
        headers: Map<String, String> = emptyMap(),
        cookie: String = "",
        randomIp: Boolean = false,
        userAgent: String = DEFAULT_USER_AGENT,
        contentType: String = "application/json;charset=utf-8",
    ): NativeResponse {
        val request = Request.Builder()
            .url(url)
            .post(bytes.toRequestBody(contentType.toMediaType()))
            .applyCommonHeaders(headers, cookie, randomIp, userAgent)
            .build()
        return execute(request, binary = true)
    }

    /**
     * 按请求地址挑客户端：MHub 的两个域名要用带附加信任锚的那份（它们的证书链挂在
     * Let's Encrypt 的 YE 上，Android 6/7 的系统 CA 库里没有 ISRG 根），其余照旧。
     * 见 [MHubTls]。
     */
    private fun clientFor(request: Request, followRedirects: Boolean): OkHttpClient = when {
        request.url.host in MHubTls.hosts -> MHubTls.client
        followRedirects -> client
        else -> noRedirectClient
    }

    private suspend fun execute(
        request: Request,
        binary: Boolean = false,
        followRedirects: Boolean = true,
        throwOnError: Boolean = true,
    ): NativeResponse =
        suspendCancellableCoroutine { continuation ->
            val call = clientFor(request, followRedirects).newCall(request)
            continuation.invokeOnCancellation { NetworkIo.cancel(call) }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, error: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(error)
                }

                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        val bytes = if (binary) runCatching { it.body?.bytes() }.getOrNull() ?: ByteArray(0) else ByteArray(0)
                        val body = if (binary) "" else runCatching { it.body?.string().orEmpty() }.getOrDefault("")
                        // 手动跟随跳转时 3xx 是正常回包：Location 才是要读的东西
                        val isRedirect = !followRedirects && it.code in 300..399
                        if (!it.isSuccessful && !isRedirect && throwOnError) {
                            if (continuation.isActive) {
                                continuation.resumeWithException(
                                    IOException("HTTP ${it.code} ${it.message}: ${body.take(300)}")
                                )
                            }
                            return
                        }
                        val cookies = parseSetCookies(it.headers.values("Set-Cookie"))
                        if (continuation.isActive) {
                            continuation.resume(
                                NativeResponse(
                                    body = body,
                                    cookies = cookies,
                                    code = it.code,
                                    bytes = bytes,
                                    finalUrl = it.request.url.toString(),
                                    location = it.header("Location").orEmpty(),
                                    ssaCode = it.header("ssa-code").orEmpty(),
                                )
                            )
                        }
                    }
                }
            })
        }
}
