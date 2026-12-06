package com.github.mytv.music

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.mytv.music.data.lx.LxTvStorage
import com.github.mytv.music.data.lx.TvFolderResult
import com.github.mytv.music.data.sync.TvInputPanelHandlers
import com.github.mytv.music.data.sync.TvInputPanelServer
import com.github.mytv.music.data.sync.TvInputPanelSnapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * 真机上「电视文件夹」渠道的端到端契约：真实 [LxTvStorage] + 真实 NanoHTTPD。
 *
 * issue #62：用户点电视上的文件夹，面板只说「电视读不了这个路径」，既没说为什么，
 * 也没说该干什么。原因是 `list()` 把「没权限」「文件夹不存在」「路径不被接受」
 * 三种情况压成一个 null。这里把三种原因的 HTTP 形状钉住，并验证有权限时
 * 主卷真的列得出来（`readable` 为 true）。
 */
@RunWith(AndroidJUnit4::class)
class LxTvStorageDeviceTest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val servers = mutableListOf<TvInputPanelServer>()

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        client.connectionPool.evictAll()
    }

    @Test
    fun realStorageReportsWhyAFolderCannotBeRead() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        // 授一下再测：Android 10 及以前给了读存储就能列共享目录，这样「有权限」那半段
        // 每次都能跑到；授不上（Android 11 以上要的是「所有文件管理」）就自动走授权卡分支。
        // 授权是异步落到 PackageManager 的，授完要等一下才生效，否则第一次跑常常还是没权限
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        var tries = 0
        while (LxTvStorage(context).needsPermission() && tries < 20) {
            runCatching {
                automation.grantRuntimePermission(context.packageName, android.Manifest.permission.READ_EXTERNAL_STORAGE)
            }
            Thread.sleep(250)
            tries++
        }
        val storage = LxTvStorage(context)
        val roots = storage.roots()
        assertTrue("真机上至少该枚举到一个存储卷", roots.isNotEmpty())

        // 「读不了」必须分成三种：路径不被接受、电视上没有、有目录但读不了。
        // 前两种不需要任何权限，所以在没给存储权限的设备上也测得出来。
        assertEquals(TvFolderResult.Outside, storage.list("/etc"))
        val missing = "${roots.first().path}/这个文件夹真不存在-xyz"
        assertEquals(TvFolderResult.Missing, storage.list(missing))

        val base = start(storage)
        // 根列表带 readable：读不了的卷要点出来，面板才好在行上说原因
        roots(base).let { json ->
            val listed = json["roots"]!!.jsonArray.map { it.jsonObject }
            assertEquals(roots.size, listed.size)
            listed.forEach { root ->
                val path = root["path"]!!.jsonPrimitive.content
                val expected = roots.first { it.path == path }
                assertEquals(path, expected.readable, root["readable"]!!.jsonPrimitive.content.toBoolean())
            }
        }

        // 有权限时主卷必须列得出来；没权限时面板走授权卡（readable=false）
        if (!storage.needsPermission()) {
            val primary = roots.first { it.readable }
            val page = storage.list(primary.path)
            assertTrue("有权限却列不出主卷：$primary", page is TvFolderResult.Page)
            folders(base, primary.path).let { json ->
                assertFalse(json["needsPermission"]!!.jsonPrimitive.content.toBoolean())
                assertEquals(primary.path, json["path"]!!.jsonPrimitive.content)
                val entries = json["entries"]!!.jsonArray
                assertEquals((page as TvFolderResult.Page).value.entries.size, entries.size)
            }
        } else {
            post(base, "api/source/folders", """{"path":"${roots.first().path}"}""").use { response ->
                assertEquals(200, response.code)
                val body = response.body.string()
                assertTrue(body, body.contains("needsPermission\":true"))
            }
        }
    }

    private fun start(storage: LxTvStorage): String {
        val server = TvInputPanelServer(
            assets = { name ->
                InstrumentationRegistry.getInstrumentation().targetContext.assets.open(name).use { it.readBytes() }
            },
            snapshot = { TvInputPanelSnapshot(allowSettings = true) },
            handlers = TvInputPanelHandlers(),
            storage = storage,
            bindHost = "127.0.0.1",
        )
        servers += server
        return server.startPanel().url
    }

    private fun roots(base: String) = get(base, "api/source/roots", "{}").let(::json)

    private fun folders(base: String, path: String) =
        get(base, "api/source/folders", """{"path":"$path"}""").let(::json)

    private fun get(base: String, route: String, body: String): String {
        val request = Request.Builder()
            .url(base.removeSuffix("/") + "/" + route)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("X-MyMusic-Input", "1")
            .build()
        client.newCall(request).execute().use { return it.body!!.string() }
    }

    private fun post(base: String, route: String, body: String) = client.newCall(
        Request.Builder()
            .url(base.removeSuffix("/") + "/" + route)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("X-MyMusic-Input", "1")
            .build(),
    ).execute()

    private fun json(body: String) = Json.parseToJsonElement(body).jsonObject
}
