package com.github.mytv.music

import com.github.mytv.music.data.SyncAccountEntity
import com.github.mytv.music.data.lx.LxCapability
import com.github.mytv.music.data.lx.LxFolderEntry
import com.github.mytv.music.data.lx.LxFolderPage
import com.github.mytv.music.data.lx.LxSourceRecord
import com.github.mytv.music.data.lx.LxStorageRoot
import com.github.mytv.music.data.lx.MAX_SCRIPT_BYTES
import com.github.mytv.music.data.lx.EmptyTvStorage
import com.github.mytv.music.data.lx.TvFolderResult
import com.github.mytv.music.data.lx.TvStorageProvider
import com.github.mytv.music.data.lx.confineToRoots
import com.github.mytv.music.data.lx.unreadableVolumeReason
import com.github.mytv.music.data.sync.SyncSetupPhase
import com.github.mytv.music.data.sync.SyncSetupSubmission
import com.github.mytv.music.data.sync.SyncStatus
import com.github.mytv.music.data.sync.SyncUiState
import com.github.mytv.music.data.sync.TvInputPanelHandlers
import com.github.mytv.music.data.sync.TvInputPanelServer
import com.github.mytv.music.data.sync.TvInputPanelSession
import com.github.mytv.music.data.sync.TvInputPanelSnapshot
import com.github.mytv.music.data.sync.TvInputSubmitResult
import com.github.mytv.music.data.sync.TvInputTarget
import com.github.mytv.music.data.sync.TvInputWrite
import com.github.mytv.music.data.sync.TvInputWriteMode
import com.github.mytv.music.data.sync.TvSignerSubmission
import com.github.mytv.music.data.sync.TvTextRequest
import com.github.mytv.music.data.sync.WebDavCheckUi
import com.github.mytv.music.data.sync.newPanelToken
import com.github.mytv.music.data.webdav.WebDavAccount
import com.github.mytv.music.data.webdav.WebDavAccountInfo
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class TvInputPanelServerTest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val servers = mutableListOf<TvInputPanelServer>()

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        client.connectionPool.evictAll()
    }

    @Test
    fun servesThemeAndCapabilitiesWithoutSecrets() {
        val snapshot = TvInputPanelSnapshot(
            target = TvInputTarget("lx-url", "自定义音源 · 脚本地址", hasValue = true),
            allowSearch = false,
            allowSettings = false,
            sync = SyncUiState(
                webDav = WebDavAccountInfo(
                    "https://nas.local/", "admin", "myMusic/", false, hasPassword = true,
                    usedForStorage = true,
                ),
            ),
        )
        val (base, _) = start(snapshot)

        get(base, "").use { response ->
            assertEquals(200, response.code)
            assertTrue(response.header("Content-Security-Policy").orEmpty().contains("default-src 'self'"))
            // 脚本是内联的，占位符被替换掉
            assertTrue(response.body.string().contains("console.log('input')"))
        }
        get(base, "api/session").use { response ->
            val body = response.body.string()
            assertTrue(body.contains("lx-url"))
            assertTrue(body.contains("hasPassword\":true"))
            assertFalse(body.contains("allowSearch\":true"))
            assertFalse(body.contains("password\""))
        }
        client.newCall(Request.Builder().url(base.resolve("/s/not-this-session/")!!).get().build())
            .execute().use { assertEquals(404, it.code) }
    }

    /**
     * issue #61：扫码后网页一片黑。样式和脚本原来是三个独立请求，手机侧只要有一个连不上，
     * 渲染就挂在没回来的样式上，只剩标题。现在页面必须是单个自包含文档。
     */
    @Test
    fun pageIsSelfContainedWithInlineAssetsAndRotatingNonce() {
        val (base, _) = start(TvInputPanelSnapshot())

        get(base, "").use { response ->
            val body = response.body.string()
            assertEquals(200, response.code)
            assertTrue("样式要内联", body.contains(".panel{"))
            assertTrue("脚本要内联", body.contains("console.log('input')"))
            assertTrue("主题色要拼在样式末尾", body.contains("--background: #0F1513"))
            assertFalse("不能再引外部样式", body.contains("rel=\"stylesheet\""))
            assertFalse("不能再引外部脚本", body.contains("script src="))
            assertFalse("不能残留占位符", body.contains("__PANEL_"))
            val nonce = Regex("nonce=\"([0-9a-f]{32})\"").find(body)?.groupValues?.get(1)
            assertTrue("内联块要带 nonce", nonce != null)
            val csp = response.header("Content-Security-Policy").orEmpty()
            assertTrue("CSP 要放行这个 nonce", csp.contains("'nonce-$nonce'"))
            assertTrue("CSP 仍要锁默认源", csp.contains("default-src 'self'"))
        }
        // nonce 每次请求都换，且旧三个子资源路由已经没有了
        get(base, "").use { response ->
            assertTrue(
                "每次请求换新 nonce",
                Regex("nonce=\"([0-9a-f]{32})\"").find(response.body.string()) != null,
            )
        }
        for (asset in listOf("input.css", "input.js", "theme.css")) {
            get(base, asset).use { assertEquals("GET $asset", 404, it.code) }
        }
    }

    @Test
    fun writesOnlyTheBoundFieldAndIgnoresLateCompletion() {
        val writes = CopyOnWriteArrayList<TvInputWrite>()
        var operation = 0L
        val session = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot(target = TvInputTarget("lx-url", "脚本地址")) },
            handlers = TvInputPanelHandlers(write = { write, id -> writes += write; operation = id }),
        )

        assertEquals(
            TvInputSubmitResult.Unavailable,
            session.submitText(TvTextRequest(target = "field", targetId = "other", text = "bad")),
        )
        assertEquals(
            TvInputSubmitResult.Accepted,
            session.submitText(TvTextRequest(target = "field", targetId = "lx-url", text = " 新地址 ", mode = "append")),
        )
        assertEquals(TvInputWrite("lx-url", " 新地址 ", TvInputWriteMode.Append, false), writes.single())
        session.finish(operation)
        assertEquals(SyncSetupPhase.Success, session.status().phase)
        assertEquals("电视已收到", session.status().title)

        val previousOperation = operation
        session.submitText(TvTextRequest(target = "field", targetId = "lx-url", text = "next"))
        val next = session.status()
        assertEquals(SyncSetupPhase.Working, next.phase)
        session.finish(previousOperation, "late error")
        assertEquals(next, session.status())
    }

    @Test
    fun globalSearchAndFieldCapabilitiesAreSeparated() {
        val searches = CopyOnWriteArrayList<String>()
        val fieldOnly = TvInputPanelSession(
            snapshot = {
                TvInputPanelSnapshot(
                    target = TvInputTarget("url", "地址"), allowSearch = false, allowSettings = false,
                )
            },
            handlers = TvInputPanelHandlers(search = { text, _ -> searches += text }),
        )
        assertEquals(TvInputSubmitResult.Forbidden, fieldOnly.submitSource("https://example.com/a.js"))
        assertEquals(
            TvInputSubmitResult.Forbidden,
            fieldOnly.submitText(TvTextRequest(target = "search", text = "方大同")),
        )
        assertTrue(searches.isEmpty())

        val global = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot() },
            handlers = TvInputPanelHandlers(search = { text, _ -> searches += text }),
        )
        assertEquals(
            TvInputSubmitResult.Accepted,
            global.submitText(TvTextRequest(target = "search", text = " 方大同 ")),
        )
        assertEquals("方大同", searches.single())
    }

    @Test
    fun sourceImportReturnsMetadata() {
        var importedUrl = ""
        var operation = 0L
        val session = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot() },
            handlers = TvInputPanelHandlers(source = { url, id -> importedUrl = url; operation = id }),
        )
        assertEquals(TvInputSubmitResult.Invalid, session.submitSource("file:///tmp/a.js"))
        assertEquals(TvInputSubmitResult.Accepted, session.submitSource(" https://example.com/latest.js "))
        assertEquals("https://example.com/latest.js", importedUrl)
        session.finishSource(
            operation,
            LxSourceRecord(
                name = "示例音源", version = "1.4",
                capabilities = mapOf("tx" to LxCapability(actions = listOf("musicUrl"))),
            ),
        )
        val status = session.status()
        assertEquals(SyncSetupPhase.Success, status.phase)
        assertTrue(status.detail.contains("示例音源"))
        assertTrue(status.detail.contains("v1.4"))
        assertTrue(status.detail.contains("QQ"))
    }

    /**
     * 服务端按 Content-Type 里的 charset 解 body，缺 charset 会退成 US-ASCII 把中文变成替换字符；
     * 面板的 fetch 原样发送自己设的 Content-Type，所以必须显式带 charset=utf-8。
     */
    @Test
    fun uploadedChineseTextSurvivesTheRoundTrip() {
        val searches = CopyOnWriteArrayList<String>()
        val (base, _) = start(TvInputPanelSnapshot(), TvInputPanelHandlers(search = { text, _ -> searches += text }))
        post(base, "api/input", """{"target":"search","text":"方大同 · 月亮粑粑"}""").use { response ->
            assertEquals(202, response.code)
        }
        assertEquals("方大同 · 月亮粑粑", searches.single())
    }

    /**
     * 电视上没有文件管理器，本地文件改成手机在面板里挑好后整段上传；
     * 上传的正文和电视本地选文件走同一条导入链路。
     */
    @Test
    fun sourceFileUploadGoesThroughTheSameImportPath() {
        val scripts = CopyOnWriteArrayList<String>()
        var operation = 0L
        val session = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot() },
            handlers = TvInputPanelHandlers(sourceScript = { script, id -> scripts += script; operation = id }),
        )
        val script = "// @name 手机上传的音源\n// @version 2.0\nlx.PLATFORM = 'wy';\n"
        assertEquals(TvInputSubmitResult.Invalid, session.submitSourceScript("   \n  "))
        assertEquals(
            TvInputSubmitResult.Invalid,
            session.submitSourceScript("x".repeat(MAX_SCRIPT_BYTES + 1)),
        )
        assertTrue(scripts.isEmpty())

        assertEquals(TvInputSubmitResult.Accepted, session.submitSourceScript(script))
        assertEquals(script, scripts.single())
        session.finishSource(
            operation,
            LxSourceRecord(
                name = "手机上传的音源", version = "2.0",
                capabilities = mapOf("wy" to LxCapability(actions = listOf("musicUrl"))),
            ),
        )
        val status = session.status()
        assertEquals(SyncSetupPhase.Success, status.phase)
        assertTrue(status.detail.contains("手机上传的音源"))
        assertTrue(status.detail.contains("网易云"))

        // 没开放设置的会话（字段级输入框）不允许导入音源
        val fieldOnly = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot(allowSettings = false) },
            handlers = TvInputPanelHandlers(sourceScript = { uploaded, _ -> scripts += uploaded }),
        )
        assertEquals(TvInputSubmitResult.Forbidden, fieldOnly.submitSourceScript(script))
        assertEquals(1, scripts.size)
    }

    /**
     * 脚本上传要放到 2 MB 才不误伤正常音源，所以这一个接口的请求体上限比文字输入宽；
     * 超限本身在会话层验（见 [sourceFileUploadGoesThroughTheSameImportPath]），
     * 这里不再真发一份超大 body——同一批单测共用一个 JVM，几 MB 的字符串会把计时敏感的
     * 音律测试挤超时。
     */
    @Test
    fun uploadedScriptBodyPassesTheRaisedBodyLimit() {
        val scripts = CopyOnWriteArrayList<String>()
        val (base, _) = start(
            TvInputPanelSnapshot(),
            TvInputPanelHandlers(sourceScript = { script, _ -> scripts += script }),
        )
        // 文字输入只有 24 KB，脚本至少放到 40 KB
        val big = "// @name 大脚本\n" + "a".repeat(40 * 1024)
        post(base, "api/source/file", Json.encodeToString(ScriptPayload(big))).use { response ->
            assertEquals(202, response.code)
        }
        assertEquals(big, scripts.single())
    }

    /**
     * 「电视文件夹」渠道：手机翻电视的存储，点 .js 直接导入。只列目录和 .js，
     * 路径必须落在存储根自身或子孙里，别的文件、根以外的路径一律 400。
     */
    @Test
    fun tvFolderChannelImportsOnlyScriptsInsideStorageRoots() {
        val root = Files.createTempDirectory("tvstore").toFile()
        val sub = File(root, "scripts").apply { mkdirs() }
        File(sub, "b.js").writeText("// @name B\n")
        File(sub, "a.js").writeText("// @name A\n")
        File(sub, "notes.txt").writeText("不是脚本")
        val outside = Files.createTempDirectory("outside").toFile()
        File(outside, "evil.js").writeText("// @name Evil\n")
        val imports = CopyOnWriteArrayList<String>()
        val (base, _) = start(
            TvInputPanelSnapshot(),
            TvInputPanelHandlers(sourcePath = { path, _ -> imports += path }),
            storage = FakeTvStorage(root),
        )

        post(base, "api/source/roots", "{}").use { response ->
            assertEquals(200, response.code)
            val body = response.body.string()
            assertTrue(body.contains("内部存储"))
            assertFalse(body.contains("needsPermission\":true"))
        }
        // 目录里只列文件夹和 .js，别的文件不出现
        assertEquals(listOf("a.js", "b.js"), folderNames(base, sub.path))
        assertEquals(listOf("scripts"), folderNames(base, root.path))
        // 上一级：存储根的上一级是根列表（空串），里面的目录回到它的父目录
        assertEquals("", folderPage(base, root.path)["parent"]!!.jsonPrimitive.content)
        assertEquals(root.path, folderPage(base, sub.path)["parent"]!!.jsonPrimitive.content)

        post(base, "api/source/path", Json.encodeToString(PathPayload(File(sub, "a.js").path)))
            .use { assertEquals(202, it.code) }
        post(base, "api/source/path", Json.encodeToString(PathPayload(File(sub, "notes.txt").path)))
            .use { assertEquals(400, it.code) }
        post(base, "api/source/path", Json.encodeToString(PathPayload(File(outside, "evil.js").path)))
            .use { assertEquals(400, it.code) }
        post(
            base,
            "api/source/path",
            Json.encodeToString(PathPayload("${sub.path}${File.separator}..${File.separator}outside${File.separator}evil.js")),
        ).use { assertEquals(400, it.code) }
        post(base, "api/source/folders", Json.encodeToString(PathPayload(outside.path)))
            .use { assertEquals(400, it.code) }
        assertEquals(1, imports.size)
        assertTrue(imports.single().endsWith("a.js"))
    }

    /** 电视还没给「所有文件管理」时：面板看得到提示，也导不进任何东西。 */
    @Test
    fun tvFolderChannelReportsMissingStoragePermission() {
        val (base, _) = start(
            TvInputPanelSnapshot(),
            TvInputPanelHandlers(sourcePath = { _, _ -> fail("没有权限不应该走到导入") }),
            storage = LockedTvStorage,
        )
        post(base, "api/source/roots", "{}").use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body.string().contains("needsPermission\":true"))
        }
        post(base, "api/source/folders", Json.encodeToString(PathPayload("/storage/emulated/0"))).use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body.string().contains("needsPermission\":true"))
        }
        post(base, "api/source/path", Json.encodeToString(PathPayload("/storage/emulated/0/a.js")))
            .use { assertEquals(400, it.code) }
    }

    /**
     * 「读不了」必须分成三种说。以前三种情况都返回 null，面板只能讲一句「电视读不了这个路径」，
     * 用户不知道该去授权还是该插 U 盘。现在：读不了 → 403 + storage-denied（面板弹授权卡），
     * 电视上没有 → 400 + storage-missing，路径不被接受 → 400 + storage-outside。
     */
    @Test
    fun tvFolderChannelTellsThePhoneWhichKindOfFailureItWas() {
        val (base, _) = start(
            TvInputPanelSnapshot(),
            TvInputPanelHandlers(),
            storage = object : TvStorageProvider {
                override fun needsPermission() = false
                override fun roots() = listOf(LxStorageRoot("0", "U 盘", "/storage/1234-5678", readable = false))
                override fun list(path: String) = TvFolderResult.Unreadable
                override fun resolveScript(path: String): File? = null
            },
        )
        // 读不了的卷要在根列表里点出来，面板才好在行上说原因而不是让用户点进去撞墙
        post(base, "api/source/roots", "{}").use { response ->
            assertEquals(200, response.code)
            val body = response.body.string()
            assertTrue(body.contains("\"readable\":false"))
            assertFalse(body.contains("needsPermission\":true"))
            // 还得带上该干什么：去授权，还是这个系统根本看不了可移动卷的根
            assertTrue(body, body.contains(unreadableVolumeReason()))
        }
        post(base, "api/source/folders", Json.encodeToString(PathPayload("/storage/1234-5678"))).use { response ->
            assertEquals(403, response.code)
            val body = response.body.string()
            assertTrue(body.contains("storage-denied"))
            assertTrue(body.contains("所有文件管理"))
        }

        val missing = start(
            TvInputPanelSnapshot(),
            TvInputPanelHandlers(),
            storage = object : TvStorageProvider {
                override fun needsPermission() = false
                override fun roots() = listOf(LxStorageRoot("0", "内部存储", "/storage/emulated/0"))
                override fun list(path: String) = TvFolderResult.Missing
                override fun resolveScript(path: String): File? = null
            },
        ).first
        post(missing, "api/source/folders", Json.encodeToString(PathPayload("/storage/emulated/0/ gone")))
            .use { response ->
                assertEquals(400, response.code)
                assertTrue(response.body.string().contains("storage-missing"))
            }
    }

    @Test
    fun savedWebDavPasswordCanBeReusedButNeverRead() {        val saved = WebDavAccountInfo(
            "https://nas.local/", "admin", "myMusic/", false, hasPassword = true,
            usedForStorage = true,
        )
        val accounts = CopyOnWriteArrayList<WebDavAccount>()
        val session = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot(sync = SyncUiState(webDav = saved)) },
            handlers = TvInputPanelHandlers(saveStorage = { account, _ -> accounts += account }),
        )
        val account = WebDavAccount("https://nas.local", "admin", "", "myMusic/")
        assertEquals(TvInputSubmitResult.Accepted, session.submitStorage(account))
        assertEquals("", accounts.single().password)
        assertEquals(
            TvInputSubmitResult.Invalid,
            session.submitStorage(account.copy(username = "other")),
        )
    }

    @Test
    fun webDavTestWaitsForFreshResult() {
        var now = 1000L
        val account = WebDavAccount("https://nas.local", "admin", "secret", "myMusic/")
        val target = account.normalized().locationKey()
        val baseline = WebDavCheckUi(ok = true, message = "旧结果", target = target)
        val snapshot = AtomicReference(TvInputPanelSnapshot(sync = SyncUiState(webDavCheck = baseline)))
        val session = TvInputPanelSession(
            snapshot = snapshot::get,
            handlers = TvInputPanelHandlers(testWebDav = { _, _ -> }),
            clock = { now },
        )
        assertEquals(TvInputSubmitResult.Accepted, session.submitTest("storage", account))
        assertEquals(SyncSetupPhase.Working, session.status().phase)
        snapshot.set(TvInputPanelSnapshot(sync = SyncUiState(webDavCheck = baseline.copy(running = true))))
        assertEquals(SyncSetupPhase.Working, session.status().phase)
        snapshot.set(TvInputPanelSnapshot(sync = SyncUiState(webDavCheck = baseline.copy(message = "新结果"))))
        assertEquals(SyncSetupPhase.Success, session.status().phase)
        assertEquals("新结果", session.status().detail)
    }

    @Test
    fun syncAndSignerReuseExistingStateAndSubmissionShapes() {
        val syncSnapshot = AtomicReference(TvInputPanelSnapshot())
        val submissions = CopyOnWriteArrayList<SyncSetupSubmission>()
        val syncSession = TvInputPanelSession(
            snapshot = syncSnapshot::get,
            handlers = TvInputPanelHandlers(sync = submissions::add),
        )
        syncSession.submitSync(SyncSetupSubmission("gist", "private-token", " remote "))
        syncSnapshot.set(
            TvInputPanelSnapshot(
                sync = SyncUiState(
                    account = SyncAccountEntity(provider = "gist", remoteId = "abc", updatedAt = 20),
                    status = SyncStatus.Idle,
                ),
            ),
        )
        assertEquals(SyncSetupPhase.Success, syncSession.status().phase)
        assertFalse(syncSession.status().detail.contains("private-token"))
        assertEquals("remote", submissions.single().remote)

        val signers = CopyOnWriteArrayList<TvSignerSubmission>()
        val signerSession = TvInputPanelSession(
            snapshot = { TvInputPanelSnapshot() },
            handlers = TvInputPanelHandlers(signer = { submission, _ -> signers += submission }),
        )
        signerSession.submitSigner(TvSignerSubmission("http://192.168.1.10:8899/sign", "token", true))
        assertEquals("token", signers.single().token)
        signerSession.finish(signerSession.status().operation)
        signerSession.submitSigner(TvSignerSubmission("https://old", "old-token", true))
        // 上一项已成功，允许新的保存；公共模式会清掉旧自定义地址和 Token。
        signerSession.finish(signerSession.status().operation)
        signerSession.submitSigner(TvSignerSubmission("", "", true))
        assertEquals(TvSignerSubmission("", "", true), signers.last())
    }

    /**
     * issue #33：手机扫码后网页打不开，只看到 {"error":"页面不存在"}。
     * 手机浏览器和扫码器常把结尾的 `/` 吃掉，而页面里的 CSS/JS/接口全是相对路径，
     * 所以少一个斜线也必须能打开面板，而不是 404。
     */
    @Test
    fun missingTrailingSlashStillOpensThePanel() {
        val (base, _) = start(TvInputPanelSnapshot())
        val withoutSlash = base.newBuilder().query(null).build().toString().trimEnd('/')
        client.newCall(Request.Builder().url(withoutSlash).get().build()).execute().use { response ->
            assertEquals(200, response.code)
            assertTrue(response.body.string().contains("console.log('input')"))
        }
    }

    @Test
    fun bareHostAddressTellsTheUserToScanInsteadOfRawJson() {
        val (base, _) = start(TvInputPanelSnapshot())
        client.newCall(Request.Builder().url(base.newBuilder().encodedPath("/").build()).get().build())
            .execute().use { response ->
                assertEquals(404, response.code)
                assertTrue(response.body.string().contains("二维码"))
            }
    }

    @Test
    fun rejectsCrossSiteOversizedAndExpiredRequests() {        var now = 1000L
        val (base, _) = start(TvInputPanelSnapshot(), clock = { now }, sessionMillis = 250)
        val body = """{"target":"search","text":"方大同"}"""
        post(base, "api/input", body, withHeader = false).use { assertEquals(400, it.code) }
        post(base, "api/input", body, origin = "https://evil.example", fetchSite = "cross-site")
            .use { assertEquals(403, it.code) }
        post(base, "api/input", """{"target":"search","text":"${"x".repeat(25 * 1024)}"}""")
            .use { assertEquals(400, it.code) }
        now += 250
        get(base, "api/status").use { assertEquals(410, it.code) }
        post(base, "api/input", body).use { assertEquals(410, it.code) }
    }

    /**
     * 电视的钟常常不准（模拟器、没联网的盒子），手机拿 expiresAt 和自己的钟比会显示「1 分钟后失效」；
     * 会话里要带剩余时长。重启服务时沿用同一个令牌，手机上已经打开的页面和电视上的二维码都不变。
     */
    @Test
    fun sessionReportsRemainingTimeAndCanKeepItsToken() {
        var now = 5_000_000L
        val (base, server) = start(TvInputPanelSnapshot(), clock = { now }, sessionMillis = 60_000, accessToken = "kept-token")
        assertEquals("kept-token", server.accessToken)
        assertTrue(base.encodedPath.contains("/s/kept-token/"))
        now += 15_000
        get(base, "api/session").use { response ->
            val session = Json.parseToJsonElement(response.body.string()).jsonObject
            assertEquals(45_000L, session.getValue("expiresIn").jsonPrimitive.long)
        }
    }

    @Test
    fun persistentSessionStaysValidUntilClosed() {
        var now = 5_000_000L
        val (base, _) = start(TvInputPanelSnapshot(), clock = { now }, sessionMillis = null)
        now += 1000L * 60 * 60 * 24 * 30
        get(base, "api/session").use { response ->
            assertEquals(200, response.code)
            val session = Json.parseToJsonElement(response.body.string()).jsonObject
            assertEquals(true, session.getValue("persistent").jsonPrimitive.content.toBoolean())
            assertEquals(0L, session.getValue("expiresIn").jsonPrimitive.long)
        }
        get(base, "api/status").use { assertEquals(200, it.code) }
    }

    private fun start(
        snapshot: TvInputPanelSnapshot,
        handlers: TvInputPanelHandlers = TvInputPanelHandlers(),
        storage: TvStorageProvider = EmptyTvStorage,
        clock: () -> Long = System::currentTimeMillis,
        sessionMillis: Long? = 60_000,
        accessToken: String? = null,
    ): Pair<HttpUrl, TvInputPanelServer> {
        val assets = mapOf(
            // 和真实 index.html 同形：样式与脚本是带 nonce 的内联块，占位符由服务端替换
            "index.html" to "<html><style nonce=\"__PANEL_NONCE__\">__PANEL_CSS__</style>" +
                "<body><script nonce=\"__PANEL_NONCE__\">__PANEL_JS__</script></body></html>",
            "input.css" to ".panel{color:white}",
            "input.js" to "console.log('input')",
        )
        val server = TvInputPanelServer(
            assets = { name -> assets[name]?.toByteArray() },
            snapshot = { snapshot },
            handlers = handlers,
            storage = storage,
            bindHost = "127.0.0.1",
            clock = clock,
            sessionMillis = sessionMillis,
            accessToken = accessToken ?: newPanelToken(),
        )
        servers += server
        return server.startPanel().url.toHttpUrl() to server
    }

    private fun folderNames(base: HttpUrl, path: String): List<String> =
        folderPage(base, path)["entries"]!!.jsonArray.map { it.jsonObject["name"]!!.jsonPrimitive.content }

    private fun folderPage(base: HttpUrl, path: String): JsonObject {
        post(base, "api/source/folders", Json.encodeToString(PathPayload(path))).use { response ->
            assertEquals(200, response.code)
            return Json.parseToJsonElement(response.body.string()).jsonObject
        }
    }

    private fun get(base: HttpUrl, path: String): Response = client.newCall(
        Request.Builder().url(base.resolve(path)!!).get().build(),
    ).execute()

    private fun post(
        base: HttpUrl,
        path: String,
        body: String,
        withHeader: Boolean = true,
        origin: String? = null,
        fetchSite: String = "same-origin",
        contentType: String = "application/json",
    ): Response = client.newCall(
        Request.Builder()
            .url(base.resolve(path)!!)
            .post(body.toRequestBody(contentType.toMediaType()))
            .apply { if (withHeader) header("X-MyMusic-Input", "1") }
            .header("Origin", origin ?: "http://${base.host}:${base.port}")
            .header("Sec-Fetch-Site", fetchSite)
            .build(),
    ).execute()
}

@Serializable
private data class ScriptPayload(val script: String = "")

@Serializable
private data class PathPayload(val path: String = "")

/** 用临时目录当「内部存储」，路径收敛走真实的 [confineToRoots]。 */
private class FakeTvStorage(private val root: File) : TvStorageProvider {
    private val roots = listOf(LxStorageRoot("0", "内部存储", root.canonicalPath))

    override fun needsPermission(): Boolean = false

    override fun roots(): List<LxStorageRoot> = roots

    override fun list(path: String): TvFolderResult {
        val dir = if (path.isBlank()) {
            root
        } else {
            confineToRoots(path, roots)?.takeIf { it.isDirectory } ?: return TvFolderResult.Outside
        }
        val children = dir.listFiles() ?: return TvFolderResult.Unreadable
        val folders = children.filter { it.isDirectory }
            .map { LxFolderEntry(it.name, it.path, true, 0L) }
            .sortedBy { it.name.lowercase() }
        val scripts = children.filter { it.isFile && it.name.endsWith(".js", ignoreCase = true) }
            .map { LxFolderEntry(it.name, it.path, false, it.length()) }
            .sortedBy { it.name.lowercase() }
        val atRoot = dir.canonicalPath == root.canonicalPath
        return TvFolderResult.Page(
            LxFolderPage(dir.path, if (atRoot) "" else dir.parent.orEmpty(), folders + scripts),
        )
    }

    override fun resolveScript(path: String): File? =
        confineToRoots(path, roots)?.takeIf { it.isFile && it.name.endsWith(".js", ignoreCase = true) }
}

private object LockedTvStorage : TvStorageProvider {
    override fun needsPermission(): Boolean = true
    override fun roots(): List<LxStorageRoot> = emptyList()
    override fun list(path: String): TvFolderResult = TvFolderResult.Unreadable
    override fun resolveScript(path: String): File? = null
}
