package com.github.mytv.music.data.sync

import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.VersionKind
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** 点歌台看到的一首歌；[by] 是点歌人的称呼，没记到就是空。 */
internal data class KaraokePanelSong(val key: String, val name: String, val artist: String, val by: String = "")

/** 电视 K 歌页此刻的样子，点歌台每 2 秒拉一次。 */
internal data class KaraokePanelSnapshot(
    val device: String,
    val theme: SyncSetupTheme = SyncSetupTheme(),
    val current: KaraokePanelSong? = null,
    val playing: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    /** 人声比例：100 原唱、30 导唱、0 伴奏。 */
    val vocal: Int = 100,
    val key: Int = 0,
    /** 当前这首之后的队列。 */
    val queue: List<KaraokePanelSong> = emptyList(),
    /** 这次 K 歌唱过的，新的在前。 */
    val sung: List<KaraokePanelSong> = emptyList(),
)

/** 手机上点的操作，交给电视在主线程执行。 */
internal sealed interface KaraokePanelCommand {
    /** 点歌：搜索结果用 [track]，唱过的歌用 [key]；[top] 是顶到下一首。 */
    data class Order(val track: CanonicalTrack?, val key: String?, val top: Boolean, val by: String) : KaraokePanelCommand
    data class Top(val key: String) : KaraokePanelCommand
    data class Remove(val key: String) : KaraokePanelCommand
    data class Vocal(val percent: Int) : KaraokePanelCommand
    data class Key(val shift: Int) : KaraokePanelCommand
    /** replay（重唱）、toggle（播放 / 暂停）、next（切歌）。 */
    data class Control(val action: String) : KaraokePanelCommand
}

/** 执行结果：成功时 [message] 弹在手机上；失败时它是原因。 */
internal data class KaraokePanelReply(val ok: Boolean, val message: String? = null)

internal class KaraokePanelHandlers(
    val search: suspend (String) -> List<CanonicalTrack> = { emptyList() },
    val command: suspend (KaraokePanelCommand) -> KaraokePanelReply = { KaraokePanelReply(false, "电视没有接收这次操作") },
)

/** 电视开着 K 歌页就一直有效；过了这么久重开一个，二维码跟着换。 */
internal const val KARAOKE_PANEL_SESSION_MILLIS = 6 * 60 * 60 * 1000L

/**
 * 电视 K 歌的手机点歌台：扫电视左下角的二维码，在手机浏览器里搜歌、点歌、顶歌、看已点，
 * 切原唱 / 伴奏、升降调、重唱、切歌。点歌就是播放队列，不另存一套数据。
 *
 * 搜索结果只把编号发给手机，曲目留在服务端（[hits]），点歌时按编号取回；手机传不进任意的歌。
 * 写接口要 `X-MyMusic-Karaoke: 1` 和 `application/json; charset=utf-8`，其余安全约束见 [LanPanelServer]。
 */
internal class KaraokePanelServer(
    assets: (String) -> ByteArray?,
    private val snapshot: () -> KaraokePanelSnapshot,
    private val handlers: KaraokePanelHandlers,
    bindHost: String? = null,
    private val clock: () -> Long = System::currentTimeMillis,
    sessionMillis: Long = KARAOKE_PANEL_SESSION_MILLIS,
) : LanPanelServer(bindHost, assets) {
    private val json = Json { ignoreUnknownKeys = true }
    override val expiresAt: Long = clock() + sessionMillis
    override fun isExpired(): Boolean = clock() >= expiresAt

    private val hits = object : LinkedHashMap<String, CanonicalTrack>(64, 0.75f, false) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CanonicalTrack>?): Boolean = size > MAX_HITS
    }
    private var nextHit = 0

    override fun route(http: IHTTPSession, route: String): Response = when (http.method) {
        Method.GET -> when (route) {
            "", "index.html" -> page("index.html", "panel.css", "panel.js", themeCss(snapshot().theme))
            "api/state" -> jsonResponse(Response.Status.OK, stateJson(snapshot()))
            else -> errorResponse(Response.Status.NOT_FOUND, "资源不存在")
        }
        Method.POST -> post(http, route)
        else -> errorResponse(Response.Status.METHOD_NOT_ALLOWED, "不支持此请求方式")
    }

    private fun post(http: IHTTPSession, route: String): Response {
        if (route !in WRITE_ROUTES) return errorResponse(Response.Status.NOT_FOUND, "接口不存在")
        http.checkWrite(
            customHeader = HEADER,
            contentType = "application/json",
            maxBytes = MAX_BODY_BYTES,
            crossSiteMessage = "请从电视上的二维码打开点歌台",
            badRequestMessage = "请在点歌台页面里操作",
        )?.let { return it }
        val raw = readBody(http) ?: return errorResponse(Response.Status.BAD_REQUEST, "请求内容为空或过大")
        if (route == "api/search") return search(raw)
        val command = try {
            when (route) {
                // 410 留给二维码过期（手机会整页换成过期提示），搜索结果过期用 409
                "api/order" -> order(json.decodeFromString<OrderRequest>(raw)) ?: return errorResponse(
                    Response.Status.CONFLICT,
                    "搜索结果过期了，请重新搜索",
                )
                "api/top" -> KaraokePanelCommand.Top(json.decodeFromString<KeyRequest>(raw).key.requireKey())
                "api/remove" -> KaraokePanelCommand.Remove(json.decodeFromString<KeyRequest>(raw).key.requireKey())
                "api/vocal" -> KaraokePanelCommand.Vocal(json.decodeFromString<VocalRequest>(raw).percent.coerceIn(0, 100))
                "api/key" -> KaraokePanelCommand.Key(json.decodeFromString<ShiftRequest>(raw).shift.coerceIn(-MAX_KEY, MAX_KEY))
                "api/control" -> {
                    val action = json.decodeFromString<ControlRequest>(raw).action
                    if (action !in CONTROL_ACTIONS) throw IllegalArgumentException(action)
                    KaraokePanelCommand.Control(action)
                }
                else -> throw IllegalArgumentException(route)
            }
        } catch (_: Exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "内容格式不正确")
        }
        val reply = runBlocking { withTimeoutOrNull(COMMAND_TIMEOUT_MS) { handlers.command(command) } }
            ?: return errorResponse(Response.Status.INTERNAL_ERROR, "电视没有响应，请重试")
        if (!reply.ok) return errorResponse(Response.Status.CONFLICT, reply.message ?: "电视没有接收这次操作")
        return jsonResponse(
            Response.Status.OK,
            buildJsonObject {
                put("ok", true)
                reply.message?.let { put("message", it) }
            },
        )
    }

    private fun order(request: OrderRequest): KaraokePanelCommand.Order? {
        val by = cleanName(request.by)
        val id = request.id.trim()
        if (id.isNotEmpty()) {
            val track = synchronized(hits) { hits[id] } ?: return null
            return KaraokePanelCommand.Order(track, null, request.top, by)
        }
        return KaraokePanelCommand.Order(null, request.key.requireKey(), request.top, by)
    }

    private fun search(raw: String): Response {
        val query = try {
            json.decodeFromString<SearchRequest>(raw).q
        } catch (_: Exception) {
            return errorResponse(Response.Status.BAD_REQUEST, "内容格式不正确")
        }.trim().take(MAX_QUERY_CHARS)
        if (query.isEmpty()) return errorResponse(Response.Status.BAD_REQUEST, "请输入歌名或歌手")
        val found = runBlocking { withTimeoutOrNull(SEARCH_TIMEOUT_MS) { runCatching { handlers.search(query) }.getOrNull() } }
            ?: return errorResponse(Response.Status.INTERNAL_ERROR, "搜索没有结果，请换个关键词重试")
        val state = snapshot()
        val taken = buildSet {
            state.current?.let { add(it.key) }
            state.queue.forEach { add(it.key) }
        }
        val results = found.take(MAX_RESULTS).map { track ->
            val id = synchronized(hits) { "r${nextHit++}".also { hits[it] = track } }
            buildJsonObject {
                put("id", id)
                put("name", track.title)
                put("artist", track.artistLabel)
                put("source", track.primarySource?.providerName.orEmpty())
                put("instrumental", track.version == VersionKind.Instrumental)
                put("queued", track.sources.any { it.song.key in taken })
            }
        }
        return jsonResponse(Response.Status.OK, buildJsonObject { put("results", buildJsonArray { results.forEach { add(it) } }) })
    }

    private fun readBody(http: IHTTPSession): String? {
        val body = mutableMapOf<String, String>()
        try {
            http.parseBody(body)
        } catch (_: Exception) {
            return null
        }
        val raw = body["postData"].orEmpty()
        return raw.takeIf { it.isNotBlank() && it.toByteArray(Charsets.UTF_8).size <= MAX_BODY_BYTES }
    }

    private fun String.requireKey(): String = trim().also {
        require(it.isNotEmpty() && it.length <= MAX_KEY_CHARS)
    }

    @Serializable
    private data class SearchRequest(val q: String = "")

    @Serializable
    private data class OrderRequest(val id: String = "", val key: String = "", val top: Boolean = false, val by: String = "")

    @Serializable
    private data class KeyRequest(val key: String = "")

    @Serializable
    private data class VocalRequest(val percent: Int = 100)

    @Serializable
    private data class ShiftRequest(val shift: Int = 0)

    @Serializable
    private data class ControlRequest(val action: String = "")

    companion object {
        const val HEADER = "x-mymusic-karaoke"
        private const val MAX_BODY_BYTES = 2048L
        private const val MAX_QUERY_CHARS = 64
        private const val MAX_KEY_CHARS = 512
        private const val MAX_RESULTS = 30
        private const val MAX_HITS = 300
        private const val MAX_KEY = 6
        private const val MAX_NAME_CHARS = 8
        private const val SEARCH_TIMEOUT_MS = 20_000L
        private const val COMMAND_TIMEOUT_MS = 5_000L
        private val CONTROL_ACTIONS = setOf("replay", "toggle", "next")
        private val WRITE_ROUTES = setOf("api/search", "api/order", "api/top", "api/remove", "api/vocal", "api/key", "api/control")

        /** 点歌人的称呼：去掉控制字符和首尾空白，最多 8 个字。 */
        fun cleanName(raw: String): String =
            raw.filterNot { it.isISOControl() || it == ' ' || it == ' ' }.trim().take(MAX_NAME_CHARS)

        fun stateJson(state: KaraokePanelSnapshot): JsonObject = buildJsonObject {
            put("device", state.device)
            // put 返回的是旧值（新键总是 null），不能接 ?: 写空，否则正在唱的歌永远被覆盖掉
            val current = state.current
            if (current != null) put("current", songJson(current)) else put("current", null as String?)
            put("playing", state.playing)
            put("positionMs", state.positionMs)
            put("durationMs", state.durationMs)
            put("vocal", state.vocal)
            put("key", state.key)
            put("queue", buildJsonArray { state.queue.forEach { add(songJson(it)) } })
            put("sung", buildJsonArray { state.sung.forEach { add(songJson(it)) } })
        }

        private fun songJson(song: KaraokePanelSong) = buildJsonObject {
            put("key", song.key)
            put("name", song.name)
            put("artist", song.artist)
            put("by", song.by)
        }
    }
}
