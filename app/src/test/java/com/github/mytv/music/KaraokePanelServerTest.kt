package com.github.mytv.music

import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.KaraokePanelCommand
import com.github.mytv.music.data.sync.KaraokePanelHandlers
import com.github.mytv.music.data.sync.KaraokePanelReply
import com.github.mytv.music.data.sync.KaraokePanelServer
import com.github.mytv.music.data.sync.KaraokePanelSnapshot
import com.github.mytv.music.data.sync.KaraokePanelSong
import com.github.mytv.music.data.sync.SyncSetupTheme
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.KaraokeState
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.karaoke.KaraokeRequests
import com.github.mytv.music.ui.karaoke.panelSnapshot
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

class KaraokePanelServerTest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()
    private val servers = mutableListOf<KaraokePanelServer>()
    private val commands = CopyOnWriteArrayList<KaraokePanelCommand>()

    private val current = KaraokePanelSong("qq:1", "晚风信笺", "林间", "")
    private val queued = KaraokePanelSong("qq:2", "夜航星", "不才", "小李")

    private fun track(id: String, title: String, key: String, version: VersionKind = VersionKind.Studio): CanonicalTrack {
        val (source, songId) = key.split(':')
        return CanonicalTrack(
            id = id,
            title = title,
            artists = listOf("不才"),
            album = "",
            durationSec = 240,
            version = version,
            cover = "",
            sources = listOf(TrackSource(source, "QQ 音乐", Song(id = songId, name = title, artist = "不才", source = source))),
        )
    }

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        client.connectionPool.evictAll()
    }

    private fun start(
        reply: KaraokePanelReply = KaraokePanelReply(true, "好"),
        search: suspend (String) -> List<CanonicalTrack> = { listOf(track("a", "夜航星", "qq:2"), track("b", "夜航星（伴奏）", "qq:3", VersionKind.Instrumental)) },
        clock: () -> Long = { 1_000L },
    ): HttpUrl {
        val assets = mapOf(
            "index.html" to "<html><style nonce=\"__PANEL_NONCE__\">__PANEL_CSS__</style>" +
                "<body><script nonce=\"__PANEL_NONCE__\">__PANEL_JS__</script></body></html>",
            "panel.css" to ".panel{color:white}",
            "panel.js" to "console.log('panel')",
        )
        val server = KaraokePanelServer(
            assets = { assets[it]?.toByteArray() },
            snapshot = {
                KaraokePanelSnapshot(
                    device = "客厅电视",
                    theme = SyncSetupTheme(primary = "#123456"),
                    current = current,
                    playing = true,
                    positionMs = 84_000,
                    durationMs = 228_000,
                    vocal = 0,
                    key = 2,
                    queue = listOf(queued),
                )
            },
            handlers = KaraokePanelHandlers(
                search = search,
                command = { command ->
                    commands += command
                    reply
                },
            ),
            bindHost = "127.0.0.1",
            clock = clock,
        )
        servers += server
        return server.startPanel().url.toHttpUrl()
    }

    @Test
    fun servesOneSelfContainedPageWithTheTvColors() {
        val base = start()
        get(base, "").use { response ->
            assertEquals(200, response.code)
            val body = response.body.string()
            assertTrue(body.contains(".panel{color:white}"))
            assertTrue(body.contains("console.log('panel')"))
            assertTrue(body.contains("--primary: #123456;"))
            assertFalse(body.contains("__PANEL_"))
            val csp = response.header("Content-Security-Policy").orEmpty()
            assertTrue(csp.contains("'nonce-"))
            assertTrue(csp.contains("img-src 'self' data:"))
        }
    }

    @Test
    fun stateCarriesTheCurrentSongQueueAndControls() {
        val base = start()
        val state = getJson(base, "api/state")
        assertEquals("客厅电视", state["device"]!!.jsonPrimitive.content)
        assertEquals("晚风信笺", state["current"]!!.jsonObject["name"]!!.jsonPrimitive.content)
        assertEquals(0, state["vocal"]!!.jsonPrimitive.int)
        assertEquals(2, state["key"]!!.jsonPrimitive.int)
        val queue = state["queue"]!!.jsonArray
        assertEquals(1, queue.size)
        assertEquals("小李", queue[0].jsonObject["by"]!!.jsonPrimitive.content)
    }

    @Test
    fun writesNeedTheCustomHeaderAndJson() {
        val base = start()
        post(base, "api/control", """{"action":"next"}""", withHeader = false).use { assertEquals(400, it.code) }
        post(base, "api/control", """{"action":"next"}""", contentType = "text/plain").use { assertEquals(400, it.code) }
        post(base, "api/control", """{"action":"next"}""", fetchSite = "cross-site").use { assertEquals(403, it.code) }
        post(base, "api/control", """{"action":"next"}""", origin = "http://evil.example").use { assertEquals(403, it.code) }
        assertTrue(commands.isEmpty())
        post(base, "api/control", """{"action":"next"}""").use { assertEquals(200, it.code) }
        assertEquals(KaraokePanelCommand.Control("next"), commands.single())
    }

    @Test
    fun searchHandsOutIdsAndOrderingByIdReachesTheTrack() {
        val base = start()
        val results = postJson(base, "api/search", """{"q":"夜航星"}""")["results"]!!.jsonArray
        assertEquals(2, results.size)
        val first = results[0].jsonObject
        assertEquals("夜航星", first["name"]!!.jsonPrimitive.content)
        assertEquals("QQ 音乐", first["source"]!!.jsonPrimitive.content)
        // 已在队列里的标出来，伴奏版也标出来
        assertTrue(first["queued"]!!.jsonPrimitive.boolean)
        assertTrue(results[1].jsonObject["instrumental"]!!.jsonPrimitive.boolean)
        assertFalse(results[1].jsonObject["queued"]!!.jsonPrimitive.boolean)

        val id = results[1].jsonObject["id"]!!.jsonPrimitive.content
        val reply = postJson(base, "api/order", """{"id":"$id","top":true,"by":"  小王\n  "}""")
        assertEquals("好", reply["message"]!!.jsonPrimitive.content)
        val order = commands.single() as KaraokePanelCommand.Order
        assertEquals("b", order.track!!.id)
        assertTrue(order.top)
        assertEquals("小王", order.by)
    }

    @Test
    fun chineseInTheBodyIsDecodedAsUtf8() {
        val base = start(search = { query -> listOf(track("x", query, "qq:9")) })
        val results = postJson(base, "api/search", """{"q":"夜航星"}""")["results"]!!.jsonArray
        assertEquals("夜航星", results[0].jsonObject["name"]!!.jsonPrimitive.content)
    }

    @Test
    fun anUnknownResultIdIsAConflictNotAnExpiredSession() {
        val base = start()
        post(base, "api/order", """{"id":"r999","top":false,"by":"小李"}""").use { assertEquals(409, it.code) }
        assertTrue(commands.isEmpty())
    }

    @Test
    fun valuesAreClampedAndBadActionsRejected() {
        val base = start()
        post(base, "api/vocal", """{"percent":250}""").use { assertEquals(200, it.code) }
        post(base, "api/key", """{"shift":-20}""").use { assertEquals(200, it.code) }
        post(base, "api/control", """{"action":"format"}""").use { assertEquals(400, it.code) }
        post(base, "api/top", """{"key":""}""").use { assertEquals(400, it.code) }
        assertEquals(listOf(KaraokePanelCommand.Vocal(100), KaraokePanelCommand.Key(-6)), commands.toList())
    }

    @Test
    fun aRefusedCommandComesBackWithItsReason() {
        val base = start(reply = KaraokePanelReply(false, "正在唱的歌不能删，切歌就行"))
        post(base, "api/remove", """{"key":"qq:1"}""").use { response ->
            assertEquals(409, response.code)
            assertEquals("正在唱的歌不能删，切歌就行", Json.parseToJsonElement(response.body.string()).jsonObject["error"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun expiredSessionsAnswerGone() {
        var now = 0L
        val base = start(clock = { now })
        now = Long.MAX_VALUE / 2
        get(base, "api/state").use { assertEquals(410, it.code) }
    }

    @Test
    fun snapshotListsWhatComesAfterTheCurrentSongWithRequesters() {
        val a = Song(id = "1", name = "第一首", artist = "甲", source = "qq")
        val b = Song(id = "2", name = "第二首", artist = "乙", source = "qq")
        val c = Song(id = "3", name = "第三首", artist = "丙", source = "qq")
        KaraokeRequests.noteOrder(listOf(c.key), "小周")
        KaraokeRequests.markSung(a)
        KaraokeRequests.markSung(a)
        val state = MusicUiState(current = b, queue = listOf(a, b, c), playing = true, duration = 200_000)
        val snapshot = panelSnapshot("电视", SyncSetupTheme(), state, 5_000, KaraokeState(enabled = false, keyShift = 1))
        assertEquals(b.key, snapshot.current!!.key)
        assertEquals(listOf(c.key), snapshot.queue.map { it.key })
        assertEquals("小周", snapshot.queue.single().by)
        // 伴唱没开就是原唱
        assertEquals(Karaoke.PRESET_ORIGINAL, snapshot.vocal)
        assertEquals(1, snapshot.key)
        assertEquals(1, snapshot.sung.count { it.key == a.key })
        assertNotNull(snapshot.sung.firstOrNull())
        assertNull(panelSnapshot("电视", SyncSetupTheme(), MusicUiState(), 0, KaraokeState()).current)
    }

    @Test
    fun requesterNamesAreTrimmedAndCapped() {
        assertEquals("一二三四五六七八", KaraokePanelServer.cleanName("  一二三四五六七八九十  "))
        assertEquals("小李", KaraokePanelServer.cleanName("小\u0000李\n"))
    }

    private fun get(base: HttpUrl, path: String): Response = client.newCall(
        Request.Builder().url(base.resolve(path)!!).get().build(),
    ).execute()

    private fun getJson(base: HttpUrl, path: String): JsonObject = get(base, path).use { response ->
        assertEquals(200, response.code)
        Json.parseToJsonElement(response.body.string()).jsonObject
    }

    private fun postJson(base: HttpUrl, path: String, body: String): JsonObject = post(base, path, body).use { response ->
        assertEquals(200, response.code)
        Json.parseToJsonElement(response.body.string()).jsonObject
    }

    private fun post(
        base: HttpUrl,
        path: String,
        body: String,
        withHeader: Boolean = true,
        origin: String? = null,
        fetchSite: String = "same-origin",
        contentType: String = "application/json; charset=utf-8",
    ): Response = client.newCall(
        Request.Builder()
            .url(base.resolve(path)!!)
            .post(body.toRequestBody(contentType.toMediaType()))
            .apply { if (withHeader) header("X-MyMusic-Karaoke", "1") }
            .header("Origin", origin ?: "http://${base.host}:${base.port}")
            .header("Sec-Fetch-Site", fetchSite)
            .build(),
    ).execute()
}
