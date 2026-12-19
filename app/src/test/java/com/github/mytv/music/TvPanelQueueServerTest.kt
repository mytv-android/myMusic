package com.github.mytv.music

import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.sync.PanelOption
import com.github.mytv.music.data.sync.PanelSetting
import com.github.mytv.music.data.sync.PanelSettingKind
import com.github.mytv.music.data.sync.PanelSettingsCatalog
import com.github.mytv.music.data.sync.PanelSettingsEndpoint
import com.github.mytv.music.data.sync.TvInputPanelHandlers
import com.github.mytv.music.data.sync.TvInputPanelServer
import com.github.mytv.music.data.sync.TvInputPanelSnapshot
import com.github.mytv.music.data.sync.TvPanelReply
import com.github.mytv.music.data.sync.TvQueueCommand
import com.github.mytv.music.data.sync.TvQueueSong
import com.github.mytv.music.data.sync.TvQueueState
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.settings.tvQueueState
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.int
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
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit

/** 电视搜索页的「手机点歌」和「全部设置」：新路由的权限、校验和往返。 */
class TvPanelQueueServerTest {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
    private val servers = mutableListOf<TvInputPanelServer>()

    @After
    fun tearDown() {
        servers.forEach { it.stop() }
        client.connectionPool.evictAll()
    }

    private fun track(id: String, title: String, key: String): CanonicalTrack {
        val (source, songId) = key.split(':')
        return CanonicalTrack(
            id = id,
            title = title,
            artists = listOf("不才"),
            album = "",
            durationSec = 240,
            version = VersionKind.Studio,
            cover = "",
            sources = listOf(TrackSource(source, "QQ 音乐", Song(id = songId, name = title, artist = "不才", source = source))),
        )
    }

    private val queue = TvQueueState(
        current = TvQueueSong("qq:1", "参商", "不才"),
        playing = true,
        positionMs = 61_000,
        durationMs = 240_000,
        upcoming = listOf(TvQueueSong("qq:2", "化身孤岛的鲸", "不才"), TvQueueSong("qq:3", "千年", "不才")),
    )

    @Test
    fun queueRoutesAreClosedUnlessTheSessionAllowsThem() {
        val (base, _) = start(TvInputPanelSnapshot(allowQueue = false))
        get(base, "api/queue").use { assertEquals(403, it.code) }
        post(base, "api/queue/control", """{"action":"next"}""").use { assertEquals(403, it.code) }
        post(base, "api/queue/search", """{"q":"不才"}""").use { assertEquals(403, it.code) }
        get(base, "api/session").use { response ->
            val session = parse(response)
            assertFalse(session["allowQueue"]!!.jsonPrimitive.boolean)
            assertFalse("没接设置目录时不能说开了全部设置", session["allSettings"]!!.jsonPrimitive.boolean)
            assertEquals("home", session["initialScene"]!!.jsonPrimitive.content)
        }
    }

    @Test
    fun queueStateCarriesNowPlayingAndUpcoming() {
        val (base, _) = start(
            TvInputPanelSnapshot(allowQueue = true, initialScene = "queue"),
            TvInputPanelHandlers(queueState = { queue }),
        )
        get(base, "api/queue").use { response ->
            assertEquals(200, response.code)
            val body = parse(response)
            assertEquals("参商", body["current"]!!.jsonObject["name"]!!.jsonPrimitive.content)
            assertTrue(body["playing"]!!.jsonPrimitive.boolean)
            assertEquals(240_000L, body["durationMs"]!!.jsonPrimitive.long)
            assertEquals(listOf("qq:2", "qq:3"), body["upcoming"]!!.jsonArray.map { it.jsonObject["key"]!!.jsonPrimitive.content })
        }
        get(base, "api/session").use { response ->
            assertEquals("queue", parse(response)["initialScene"]!!.jsonPrimitive.content)
        }
        // 没有播放时 current 写 null，不是缺字段
        val (idle, _) = start(TvInputPanelSnapshot(allowQueue = true), TvInputPanelHandlers(queueState = { TvQueueState() }))
        get(idle, "api/queue").use { assertEquals(JsonNull, parse(it)["current"]) }
    }

    @Test
    fun searchHandsOutIdsAndOrderPlaysTheTrackKeptOnTheTv() {
        val commands = CopyOnWriteArrayList<TvQueueCommand>()
        val queries = CopyOnWriteArrayList<String>()
        val found = listOf(track("c1", "化身孤岛的鲸", "qq:2"), track("c2", "一程山路", "qq:9"))
        val (base, _) = start(
            TvInputPanelSnapshot(allowQueue = true),
            TvInputPanelHandlers(
                queueState = { queue },
                queueSearch = { query -> queries += query; found },
                queueCommand = { command -> commands += command; TvPanelReply(true, "已点「一程山路」") },
            ),
        )
        val results = post(base, "api/queue/search", """{"q":"  不才  "}""").use { response ->
            assertEquals(200, response.code)
            parse(response)["results"]!!.jsonArray.map { it.jsonObject }
        }
        assertEquals("中文关键词原样到电视、去掉首尾空白", listOf("不才"), queries)
        assertEquals(listOf("化身孤岛的鲸", "一程山路"), results.map { it["name"]!!.jsonPrimitive.content })
        assertTrue("已在队列里的标成已点", results[0]["queued"]!!.jsonPrimitive.boolean)
        assertFalse(results[1]["queued"]!!.jsonPrimitive.boolean)
        assertFalse("曲目本身不发给手机", results[0].containsKey("key"))

        val id = results[1]["id"]!!.jsonPrimitive.content
        post(base, "api/queue/order", """{"id":"$id","next":true}""").use { response ->
            assertEquals(200, response.code)
            assertEquals("已点「一程山路」", parse(response)["message"]!!.jsonPrimitive.content)
        }
        val order = commands.single() as TvQueueCommand.Order
        assertEquals("c2", order.track.id)
        assertTrue(order.next)

        post(base, "api/queue/order", """{"id":"r999","next":false}""").use { response ->
            assertEquals("手机传不进任意的歌", 409, response.code)
        }
        post(base, "api/queue/search", """{"q":"   "}""").use { assertEquals(400, it.code) }
    }

    @Test
    fun queueCommandsAreValidatedAndRepliesComeBack() {
        val commands = CopyOnWriteArrayList<TvQueueCommand>()
        val (base, _) = start(
            TvInputPanelSnapshot(allowQueue = true),
            TvInputPanelHandlers(
                queueState = { queue },
                queueCommand = { command ->
                    commands += command
                    if (command is TvQueueCommand.Move && command.to == "up") TvPanelReply(false, "已经是下一首")
                    else TvPanelReply(true, null)
                },
            ),
        )
        post(base, "api/queue/move", """{"key":"qq:3","to":"next"}""").use { response ->
            assertEquals(200, response.code)
            assertTrue(parse(response)["ok"]!!.jsonPrimitive.boolean)
        }
        post(base, "api/queue/move", """{"key":"qq:2","to":"up"}""").use { response ->
            assertEquals(409, response.code)
            assertTrue(response.body.string().contains("已经是下一首"))
        }
        post(base, "api/queue/move", """{"key":"qq:2","to":"sideways"}""").use { assertEquals(400, it.code) }
        post(base, "api/queue/move", """{"key":"   ","to":"down"}""").use { assertEquals(400, it.code) }
        post(base, "api/queue/remove", """{"key":"qq:3"}""").use { assertEquals(200, it.code) }
        post(base, "api/queue/play", """{"key":"qq:2"}""").use { assertEquals(200, it.code) }
        post(base, "api/queue/control", """{"action":"toggle"}""").use { assertEquals(200, it.code) }
        post(base, "api/queue/control", """{"action":"shutdown"}""").use { assertEquals(400, it.code) }
        // 和其它写接口一样：缺自定义头、跨站一律拒
        post(base, "api/queue/control", """{"action":"next"}""", withHeader = false).use { assertEquals(400, it.code) }
        post(base, "api/queue/remove", """{"key":"qq:3"}""", origin = "https://evil.example", fetchSite = "cross-site")
            .use { assertEquals(403, it.code) }

        assertEquals(
            listOf(
                TvQueueCommand.Move("qq:3", "next"),
                TvQueueCommand.Move("qq:2", "up"),
                TvQueueCommand.Remove("qq:3"),
                TvQueueCommand.Play("qq:2"),
                TvQueueCommand.Control("toggle"),
            ),
            commands.toList(),
        )
    }

    @Test
    fun settingsReadWriteGoesThroughTheCatalog() {
        val values = ConcurrentHashMap<String, JsonPrimitive>(
            mapOf("fade" to JsonPrimitive(true), "mode" to JsonPrimitive("smart"), "volume" to JsonPrimitive(80)),
        )
        val endpoint = PanelSettingsEndpoint(
            catalog = { _: Map<String, JsonPrimitive> -> testCatalog() },
            state = { values.toMap() },
            target = { values },
        )
        val (base, _) = start(TvInputPanelSnapshot(), TvInputPanelHandlers(settings = endpoint))
        get(base, "api/session").use { assertTrue(parse(it)["allSettings"]!!.jsonPrimitive.boolean) }
        get(base, "api/settings").use { response ->
            assertEquals(200, response.code)
            val section = parse(response)["sections"]!!.jsonArray.single().jsonObject
            assertEquals("播放与换源", section["title"]!!.jsonPrimitive.content)
            val groups = section["groups"]!!.jsonArray.map { it.jsonObject }
            assertEquals(listOf("切歌过渡", "方式", "播放音量"), groups.map { it["title"]!!.jsonPrimitive.content })
            val mode = groups[1]["items"]!!.jsonArray.single().jsonObject
            assertEquals("choice", mode["kind"]!!.jsonPrimitive.content)
            assertEquals("智能过渡", mode["display"]!!.jsonPrimitive.content)
            assertEquals(2, mode["options"]!!.jsonArray.size)
            val volume = groups[2]["items"]!!.jsonArray.single().jsonObject
            assertEquals("80%", volume["display"]!!.jsonPrimitive.content)
        }

        post(base, "api/settings", """{"id":"volume","value":0}""").use { response ->
            assertEquals(200, response.code)
            val body = parse(response)
            assertEquals(0, body["value"]!!.jsonPrimitive.int)
            assertEquals("静音", body["display"]!!.jsonPrimitive.content)
        }
        post(base, "api/settings", """{"id":"mode","value":"fade"}""").use { response ->
            assertEquals(200, response.code)
            assertEquals("交叉淡化", parse(response)["display"]!!.jsonPrimitive.content)
        }
        assertEquals("fade", values["mode"]!!.content)

        post(base, "api/settings", """{"id":"nope","value":true}""").use { assertEquals(404, it.code) }
        post(base, "api/settings", """{"id":"mode","value":"warp"}""").use { assertEquals(400, it.code) }
        post(base, "api/settings", """{"id":"volume","value":150}""").use { assertEquals(400, it.code) }
        post(base, "api/settings", """{"id":"volume","value":"50"}""").use { assertEquals(400, it.code) }
        post(base, "api/settings", """{"id":"fade","value":"true"}""").use { assertEquals(400, it.code) }
        assertEquals("不合法的值不碰电视", 0L, values["volume"]!!.content.toLong())

        // 关掉切歌过渡后「方式」就不显示，也不接受写入
        post(base, "api/settings", """{"id":"fade","value":false}""").use { assertEquals(200, it.code) }
        post(base, "api/settings", """{"id":"mode","value":"smart"}""").use { assertEquals(409, it.code) }
        get(base, "api/settings").use { response ->
            val titles = parse(response)["sections"]!!.jsonArray.single().jsonObject["groups"]!!.jsonArray
                .map { it.jsonObject["title"]!!.jsonPrimitive.content }
            assertFalse("方式" in titles)
        }
        post(base, "api/settings", """{"id":"fade","value":true}""", withHeader = false).use { assertEquals(400, it.code) }
    }

    @Test
    fun fieldDialogsDoNotExposeSettings() {
        val endpoint = PanelSettingsEndpoint(
            catalog = { _: Map<String, JsonPrimitive> -> testCatalog() },
            state = { emptyMap() },
            target = { ConcurrentHashMap<String, JsonPrimitive>() },
        )
        val (base, _) = start(TvInputPanelSnapshot(allowSettings = false), TvInputPanelHandlers(settings = endpoint))
        get(base, "api/settings").use { assertEquals(403, it.code) }
        post(base, "api/settings", """{"id":"fade","value":true}""").use { assertEquals(403, it.code) }
        get(base, "api/session").use { assertFalse(parse(it)["allSettings"]!!.jsonPrimitive.boolean) }
        // 没接目录的会话同样关着
        val (bare, _) = start(TvInputPanelSnapshot())
        get(bare, "api/settings").use { assertEquals(403, it.code) }
    }

    @Test
    fun unknownInitialSceneFallsBackToHome() {
        val (base, _) = start(TvInputPanelSnapshot(initialScene = "../admin"))
        get(base, "api/session").use { assertEquals("home", parse(it)["initialScene"]!!.jsonPrimitive.content) }
    }

    @Test
    fun queueStateListsWhatComesAfterTheCurrentSong() {
        val songs = (1..5).map { Song(id = "$it", name = "歌$it", artist = "歌手", source = "qq") }
        val state = MusicUiState(queue = songs, current = songs[1], playing = true, duration = 200_000)
        val snapshot = tvQueueState(state, positionMs = 5_000, limit = 2)
        assertEquals("qq:2", snapshot.current?.key)
        assertEquals(listOf("qq:3", "qq:4"), snapshot.upcoming.map { it.key })
        assertEquals("超出上限的只报个数", 1, snapshot.more)
        assertEquals(200_000L, snapshot.durationMs)
        // 没在放歌时整条队列都算接下来
        val idle = tvQueueState(MusicUiState(queue = songs), positionMs = -1)
        assertEquals(null, idle.current)
        assertEquals(5, idle.upcoming.size)
        assertEquals(0L, idle.positionMs)
    }

    private fun testCatalog(): PanelSettingsCatalog<Map<String, JsonPrimitive>, MutableMap<String, JsonPrimitive>> {
        fun item(
            id: String,
            group: String,
            title: String,
            kind: PanelSettingKind,
            visible: (Map<String, JsonPrimitive>) -> Boolean = { true },
        ) = PanelSetting<Map<String, JsonPrimitive>, MutableMap<String, JsonPrimitive>>(
            id = id,
            section = "播放与换源",
            group = group,
            title = title,
            kind = kind,
            read = { it[id] },
            write = { target, value -> target[id] = value },
            visible = visible,
        )
        return PanelSettingsCatalog(
            listOf(
                item("fade", "切歌过渡", "切歌过渡", PanelSettingKind.Switch),
                item(
                    "mode", "方式", "方式",
                    PanelSettingKind.Choice(listOf(PanelOption("smart", "智能过渡"), PanelOption("fade", "交叉淡化"))),
                    visible = { it["fade"]?.booleanOrNull == true },
                ),
                item("volume", "播放音量", "播放器音量", PanelSettingKind.Slider(0.0, 100.0, 1.0, unit = "%", minLabel = "静音")),
            ),
        )
    }

    private fun start(
        snapshot: TvInputPanelSnapshot,
        handlers: TvInputPanelHandlers = TvInputPanelHandlers(),
    ): Pair<HttpUrl, TvInputPanelServer> {
        val assets = mapOf(
            "index.html" to "<html><style nonce=\"__PANEL_NONCE__\">__PANEL_CSS__</style>" +
                "<body><script nonce=\"__PANEL_NONCE__\">__PANEL_JS__</script></body></html>",
            "input.css" to ".panel{color:white}",
            "input.js" to "console.log('input')",
        )
        val server = TvInputPanelServer(
            assets = { name -> assets[name]?.toByteArray() },
            snapshot = { snapshot },
            handlers = handlers,
            bindHost = "127.0.0.1",
        )
        servers += server
        return server.startPanel().url.toHttpUrl() to server
    }

    private fun parse(response: Response): JsonObject = Json.parseToJsonElement(response.body.string()).jsonObject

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
    ): Response = client.newCall(
        Request.Builder()
            .url(base.resolve(path)!!)
            // 和网页一样显式带 charset（面板服务端按它解 body）
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .apply { if (withHeader) header("X-MyMusic-Input", "1") }
            .header("Origin", origin ?: "http://${base.host}:${base.port}")
            .header("Sec-Fetch-Site", fetchSite)
            .build(),
    ).execute()
}
