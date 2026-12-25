package com.github.mytv.music.data.native

import com.github.mytv.music.AppLog
import com.github.mytv.music.data.AlbumDetail
import com.github.mytv.music.data.AlbumSummary
import com.github.mytv.music.data.ArtistAlbumPage
import com.github.mytv.music.data.ArtistDetail
import com.github.mytv.music.data.ArtistProfile
import com.github.mytv.music.data.CollectionResult
import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.PlaylistCategory
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.QRCheckResult
import com.github.mytv.music.data.QRCreateResult
import com.github.mytv.music.data.QRSession
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.TopList
import com.github.mytv.music.data.normalizePublishTime
import com.github.mytv.music.data.toAlbumSummary
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonArray
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.File
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val NETEASE_INFO = ProviderInfo(
    id = "netease",
    name = "网易云音乐",
    search = true,
    download = true,
    lyrics = true,
    parseSong = true,
    searchPlaylist = true,
    recommendedPlaylists = true,
    playlistSongs = true,
    parsePlaylist = true,
    searchAlbum = true,
    searchArtist = true,
    albumSongs = true,
    parseAlbum = true,
    userPlaylists = true,
    qrLogin = true,
    playlistCategories = true,
    topLists = true,
    topListSongs = true,
    hotSongs = true,
    listeningModes = true,
    playlistWrite = true,
    comments = true,
)

/** 分享文本里的链接；取到后去掉紧跟在链接后的中文/英文标点。 */
private val NETEASE_URL_PATTERN = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
private val NETEASE_URL_TRAILING = charArrayOf(
    ')', '）', ']', '】', '》', '」', '』', '"', '\'', ',', '，', '。', '、', ';', '；', '!', '！', '?', '？',
)

class NetEaseProvider internal constructor(
    private val accountApi: String,
    private val songLikeApi: String,
) : BaseNativeProvider(NETEASE_INFO) {
    constructor() : this(USER_ACCOUNT_API, SONG_LIKE_API)

    private val json = NativeHttp.json
    private val urlCache = ConcurrentHashMap<String, CachedUrl>()
    private val shortLinkCache = ConcurrentHashMap<String, String>()
    /** 音质探测结果按 cookie 缓存：探测要打十几次取流接口，不能每次进设置页都重跑。 */
    private val availableQualityCache = ConcurrentHashMap<String, List<AudioQualityOption>>()

    override val supportsSearchPagination: Boolean = true
    override val supportsSearchSuggestions: Boolean = true

    override suspend fun searchSuggestions(cookie: String, keyword: String): List<String> {
        val query = keyword.trim()
        if (query.isEmpty()) return emptyList()
        val url = "$SEARCH_SUGGEST_API?s=${URLEncoder.encode(query, "UTF-8")}&limit=$SEARCH_SUGGEST_LIMIT"
        val response = NativeHttp.get(
            url,
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
        return parseSearchSuggestions(response)
    }

    internal fun parseSearchSuggestions(raw: String): List<String> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val result = root["result"] as? JsonObject ?: return emptyList()
        val names = LinkedHashSet<String>()
        listOf("songs", "artists", "albums", "playlists").forEach { key ->
            (result[key] as? JsonArray)?.forEach { element ->
                val name = (element as? JsonObject)?.string("name").orEmpty().trim()
                if (name.isNotEmpty()) names += name
            }
        }
        return names.toList()
    }

    override suspend fun searchSongsPage(cookie: String, keyword: String, page: Int, limit: Int): SongSearchPage {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val response = cloudSearch(cookie, keyword, 1, safeLimit, (safePage - 1) * safeLimit)
        val root = json.decodeFromString<NeteaseSearchResponse>(response.body)
        val songs = root.result?.songs.orEmpty().map(::songOf)
        return SongSearchPage(songs, safePage, songs.size >= safeLimit)
    }

    override suspend fun searchSongs(cookie: String, keyword: String): List<Song> {
        val response = cloudSearch(cookie, keyword, 1, 10)
        val root = json.decodeFromString<NeteaseSearchResponse>(response.body)
        return root.result?.songs.orEmpty().map(::songOf)
    }

    /**
     * 听歌识曲。指纹由 ncm-afp 的 WASM 生成，必须是 3 秒 8kHz 单声道 PCM；
     * 接口匿名可用，不需要登录，但属于非官方协议。
     */
    suspend fun matchAudio(fingerprint: String, durationSeconds: Int = 3): List<Song> {
        val response = NativeHttp.postForm(
            AUDIO_MATCH_API,
            form = mapOf(
                "sessionId" to java.util.UUID.randomUUID().toString(),
                "algorithmCode" to "shazam_v2",
                "duration" to durationSeconds.toString(),
                "rawdata" to fingerprint,
                "times" to "2",
                "decrypt" to "1",
            ),
            headers = mapOf("Origin" to MATCH_ORIGIN),
            userAgent = MATCH_USER_AGENT,
        )
        return parseAudioMatchResponse(response.body)
    }

    internal fun parseAudioMatchResponse(body: String): List<Song> {
        val root = json.parseToJsonElement(body).jsonObject
        val results = (root["data"] as? JsonObject)?.get("result") as? JsonArray ?: return emptyList()
        return results.mapNotNull { element ->
            val song = (element as? JsonObject)?.get("song") as? JsonObject ?: return@mapNotNull null
            val id = (song["id"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val name = (song["name"] as? JsonPrimitive)?.contentOrNull.orEmpty()
            val artists = (song["artists"] as? JsonArray)
                ?.mapNotNull { artist -> ((artist as? JsonObject)?.get("name") as? JsonPrimitive)?.contentOrNull }
                ?.joinToString("、")
                .orEmpty()
            val album = song["album"] as? JsonObject
            val cover = (album?.get("picUrl") as? JsonPrimitive)?.contentOrNull.orEmpty()
            val duration = ((song["duration"] as? JsonPrimitive)?.longOrNull ?: 0L) / 1000
            val fee = (song["fee"] as? JsonPrimitive)?.intOrNull ?: 0
            Song(
                id = id,
                name = name,
                artist = artists,
                album = (album?.get("name") as? JsonPrimitive)?.contentOrNull.orEmpty(),
                albumId = (album?.get("id") as? JsonPrimitive)?.contentOrNull.orEmpty(),
                duration = duration.toInt(),
                source = "netease",
                cover = cover,
                link = "https://music.163.com/#/song?id=$id",
                extra = mapOf("song_id" to id),
                isVip = fee != 0,
            )
        }
    }

    override suspend fun parseSong(cookie: String, link: String): Song {
        val parsed = parseNeteaseLink(resolveNeteaseLink(link)) ?: throw IllegalArgumentException("invalid netease link")
        if (parsed.first != NeteaseLinkKind.Song) throw IllegalArgumentException("invalid netease song link")
        val songs = fetchSongsBatch(cookie, listOf(parsed.second))
        val song = songs.firstOrNull() ?: throw IllegalStateException("netease song not found")
        val url = runCatching { downloadUrl(cookie, song) }.getOrNull().orEmpty()
        return if (url.isNotBlank()) song.copy(url = url) else song
    }

    override suspend fun downloadUrl(cookie: String, song: Song, quality: AudioQuality): String =
        resolveStream(cookie, song, quality).url

    override suspend fun playableStream(
        cookie: String,
        song: Song,
        workDir: File,
        quality: AudioQuality,
    ): PlayableStream {
        val stream = resolveStream(cookie, song, quality)
        return neteasePlayableStream(stream)
    }

    /** 取流地址被 CDN 拒了以后重新取一遍：缓存里那条就是被拒的同一条。 */
    override fun invalidateStreamUrls() {
        urlCache.clear()
    }

    /**
     * 探测当前账号实际能选的音质档。先用一首固定的热门曲目从最高档往下探，探不到再换成搜索
     * 结果里的前几首——单曲可能缺某一档（没上架无损、地区限制），换歌才有结论。
     */
    override suspend fun availableQualityOptions(cookie: String): List<AudioQualityOption> {
        availableQualityCache[cookie]?.let { return it }
        val probeSongs = buildList {
            add(Song(id = NETEASE_QUALITY_PROBE_SONG_ID, source = "netease"))
            val searched = runCatching { searchSongs(cookie, NETEASE_QUALITY_PROBE_KEYWORD) }
                .getOrDefault(emptyList())
                .filter { it.id != NETEASE_QUALITY_PROBE_SONG_ID }
                .take(4)
            addAll(searched)
        }
        for (song in probeSongs) {
            for (option in NETEASE_QUALITY_LADDER.options) {
                if (runCatching { resolveStream(cookie, song, option.value) }.isSuccess) {
                    // 会员能力是区间：拿到高档也意味着低档可用，免得单曲低档端点一时拒绝就把低档全删掉
                    val options = NETEASE_QUALITY_LADDER.ladderFrom(option.value)
                    availableQualityCache[cookie] = options
                    return options
                }
            }
        }
        if (cookie.isBlank()) availableQualityCache[cookie] = emptyList()
        return emptyList()
    }

    private suspend fun resolveStream(cookie: String, song: Song, quality: AudioQuality): NeteaseStream {
        if (song.source != "netease") throw IllegalArgumentException("source mismatch")
        val songId = song.extra["song_id"]?.takeIf { it.isNotBlank() } ?: song.id
        // 指定了档位就只准那一档：拿不到报错，不静默降到 128k。
        val pinned = quality != AudioQuality.Auto
        if (pinned && !NETEASE_QUALITY_LADDER.supports(quality)) {
            throw IllegalStateException("unsupported netease audio quality: ${quality.id}")
        }
        val levels = if (pinned) neteaseLevelsForQuality(quality) else preferredLevels(song)
        val cacheKey = "$songId:${levels.joinToString(",")}:$quality:${NativeCrypto.md5Hex(cookie)}"
        urlCache[cacheKey]?.let { cached ->
            if (cached.expiresAt > System.currentTimeMillis()) return cached.stream
            urlCache.remove(cacheKey)
        }

        var best: NeteaseStream? = null
        fun keep(candidate: NeteaseStream): NeteaseStream {
            val current = best
            if (current == null || neteaseStreamBetter(candidate, current)) best = candidate
            return best ?: candidate
        }

        // 从歌曲支持的最高档逐级下探：eapi v1 对无权限档位可能直接返回空地址，
        // 只试两三档会从母带一路掉到 320k，把 VIP 的无损/Hi-Res 全跳过去。
        // 未登录不试 eapi——匿名请求只会回落到 128k，比 weapi 的 320k 差。
        if (cookie.isNotBlank()) {
            for (level in levels) {
                val stream = runCatching { getEapiStream(cookie, songId, level) }.getOrNull() ?: continue
                val actual = neteaseActualQuality(stream.level, stream.ext, stream.bitrate)
                if (pinned) {
                    if (!NETEASE_QUALITY_LADDER.atLeast(actual, quality)) continue
                    val resolved = keep(stream)
                    urlCache[cacheKey] = CachedUrl(resolved, System.currentTimeMillis() + CACHE_TTL_MS)
                    return resolved
                }
                val requested = neteaseQualityForLevel(level)
                keep(stream)
                if (requested != null && NETEASE_QUALITY_LADDER.atLeast(actual, requested)) {
                    val resolved = best ?: stream
                    urlCache[cacheKey] = CachedUrl(resolved, System.currentTimeMillis() + CACHE_TTL_MS)
                    return resolved
                }
            }
        }

        for (br in listOf(320000, 128000)) {
            val body = buildJsonObject {
                put("ids", buildJsonArray { add(JsonPrimitive(songId)) }.toString())
                put("br", br)
            }
            val response = weapiPost(DOWNLOAD_API, body, cookie)
            val item = runCatching { json.decodeFromString<NeteaseDownloadResponse>(response.body) }
                .getOrNull()?.data?.firstOrNull() ?: continue
            val url = item.url
            if (url.isBlank()) continue
            val ext = item.type.lowercase(Locale.ROOT).ifBlank { extensionFromUrl(url) }
            val bitrate = item.br / 1000
            val actual = neteaseActualQuality(item.level, ext, bitrate)
            val stream = NeteaseStream(
                url = url,
                level = actual.id,
                ext = ext,
                bitrate = bitrate,
                preview = item.preview,
                extra = item.volumeExtra(),
            )
            if (pinned && !NETEASE_QUALITY_LADDER.atLeast(actual, quality)) continue
            val expected = if (br >= 320000) AudioQuality.High else AudioQuality.Standard
            keep(stream)
            if (!pinned && NETEASE_QUALITY_LADDER.atLeast(actual, expected)) {
                val resolved = best ?: stream
                urlCache[cacheKey] = CachedUrl(resolved, System.currentTimeMillis() + CACHE_TTL_MS)
                return resolved
            }
        }
        val minimum = if (pinned) quality else AudioQuality.Standard
        val fallback = best?.takeIf { NETEASE_QUALITY_LADDER.atLeast(neteaseActualQuality(it.level, it.ext, it.bitrate), minimum) }
        if (fallback != null) {
            urlCache[cacheKey] = CachedUrl(fallback, System.currentTimeMillis() + CACHE_TTL_MS)
            return fallback
        }
        throw IllegalStateException("download url not found (might be vip or copyright restricted)")
    }

    override suspend fun lyrics(cookie: String, song: Song): String {
        if (song.source != "netease") throw IllegalArgumentException("source mismatch")
        val songId = song.extra["song_id"]?.takeIf { it.isNotBlank() } ?: song.id
        val body = buildJsonObject {
            put("csrf_token", "")
            put("id", songId)
            put("lv", -1)
            put("tv", -1)
            put("rv", -1)
            put("yv", -1)
        }
        val response = weapiPost(LYRIC_API, body, cookie)
        val data = json.decodeFromString<NeteaseLyricResponse>(response.body)
        if (data.code != 0 && data.code != 200) throw IllegalStateException("netease lyric api error: ${data.code}")
        // 优先逐字 YRC，转换不出有效行再退回普通 LRC；翻译和罗马音按 LRC 的行顺序叠在原文后面
        val original = convertYrcToLrc(data.yrc.lyric).ifBlank { data.lrc.lyric.trim() }
        if (original.isNotBlank()) {
            return mergeLyricLayers(
                original,
                translation = data.tlyric.lyric,
                romaji = data.romalrc.lyric,
                reference = data.lrc.lyric,
            )
        }
        val translated = data.tlyric.lyric.trim()
        if (translated.isNotBlank()) return translated
        throw IllegalStateException("lyric is empty or not found")
    }

    override suspend fun comments(cookie: String, song: Song, page: Int, limit: Int) =
        neteaseSongComments(cookie, song, page, limit)

    override suspend fun searchPlaylists(cookie: String, keyword: String): List<Playlist> {
        val response = cloudSearch(cookie, keyword, 1000, 10)
        val root = json.decodeFromString<NeteaseSearchResponse>(response.body)
        return root.result?.playlists.orEmpty().map { item ->
            Playlist(
                id = item.id.toString(),
                name = item.name,
                cover = item.coverImgUrl,
                trackCount = item.trackCount,
                playCount = item.playCount.toLong(),
                creator = item.creator.nickname,
                description = item.description,
                source = "netease",
                link = "https://music.163.com/#/playlist?id=${item.id}",
            )
        }
    }

    override suspend fun playlistSongs(cookie: String, id: String): List<Song> =
        fetchPlaylistDetailLimited(cookie, id, 0).second

    override suspend fun playlistSamples(cookie: String, id: String, limit: Int): List<Song> {
        if (limit <= 0) return emptyList()
        return fetchPlaylistDetailLimited(cookie, id, maxSongs = limit.coerceAtLeast(1)).second
    }

    override suspend fun parsePlaylist(cookie: String, link: String): CollectionResult {
        val parsed = parseNeteaseLink(resolveNeteaseLink(link)) ?: throw IllegalArgumentException("invalid netease link")
        if (parsed.first != NeteaseLinkKind.Playlist) throw IllegalArgumentException("invalid netease playlist link")
        val (playlist, songs) = fetchPlaylistDetailLimited(cookie, parsed.second, 0)
        return CollectionResult(playlist, songs)
    }

    override suspend fun playlistWritable(cookie: String, id: String): Boolean? {
        if (cookie.isBlank()) return null
        val userId = accountUserId(cookie) ?: return null
        val detail = try {
            playlistDetail(cookie, id)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: PlaylistWriteException) {
            if (error.failure == PlaylistWriteFailure.SongNotFound) return false
            return null
        } catch (_: Exception) {
            return null
        }
        // 我喜欢的音乐等特殊歌单不走普通歌单的加删接口
        if (detail.specialType != 0) return false
        if (detail.creator.userId == 0L) return null
        return detail.creator.userId == userId
    }

    override fun playlistWritableFromAccountList(playlist: Playlist): Boolean? {
        val creatorId = playlist.extra["creator_id"]?.takeIf { it != "0" } ?: return null
        return creatorId == playlist.extra["user_id"] && playlist.extra["special_type"] == "0"
    }

    // special_type 非 0 是「我喜欢的音乐」等平台固定歌单，不能作为 AI 分类目标
    override fun isFixedPlaylist(playlist: Playlist): Boolean =
        playlist.extra["special_type"]?.let { it != "0" } == true

    override fun supportsCollect(): Boolean = true

    override suspend fun collectTrack(cookie: String, song: Song): String? = setTrackLiked(cookie, song, true)

    override suspend fun uncollectTrack(cookie: String, song: Song): String? = setTrackLiked(cookie, song, false)

    private suspend fun setTrackLiked(cookie: String, song: Song, liked: Boolean): String? {
        if (cookie.isBlank()) throw PlaylistWriteException("请先登录网易云音乐", PlaylistWriteFailure.NotLoggedIn)
        val trackId = neteaseTrackId(song)
        val account = requireFavoriteResponse(
            weapiPost(accountApi, buildJsonObject { put("csrf_token", "") }, cookie, randomIp = false, throwOnError = false),
            "读取账号",
        )
        // 单曲红心需要当前登录账号的 ID。两次请求使用同一份登录态。
        val userId = account.profileUserId()
            ?: (account["account"] as? JsonObject)?.long("id")?.takeIf { it > 0 }
            ?: throw PlaylistWriteException("请重新登录网易云音乐", PlaylistWriteFailure.NotLoggedIn)
        val body = buildJsonObject {
            put("trackId", trackId)
            put("userid", userId)
            put("like", liked)
            put("e_r", false)
            putJsonObject("header") {
                put("osver", "16.2")
                put("deviceId", "pyncm!")
                put("os", "iphone")
                put("appver", "9.0.90")
                put("versioncode", "140")
                put("mobilename", "")
                put("buildver", (System.currentTimeMillis() / 1000).toString())
                put("resolution", "1920x1080")
                put("__csrf", "")
                put("channel", "distribution")
                put("requestId", System.currentTimeMillis().toString())
                cookie.split(';').forEach { part ->
                    val name = part.substringBefore('=').trim()
                    val value = part.substringAfter('=', "").trim()
                    if (name in SONG_LIKE_ACCOUNT_FIELDS && value.isNotEmpty()) put(name, value)
                }
            }
        }
        val response = NativeHttp.postForm(
            songLikeApi,
            mapOf("params" to NativeCrypto.encryptEApi(songLikeApi, body.toString())),
            headers = mapOf("Referer" to REFERER),
            cookie = cookie,
            userAgent = SONG_LIKE_USER_AGENT,
            throwOnError = false,
        )
        val result = requireFavoriteResponse(response, if (liked) "收藏" else "取消收藏")
        return result.long("playlistId").takeIf { it > 0 }?.toString()
    }

    private fun requireFavoriteResponse(response: NativeResponse, action: String): JsonObject {
        val result = runCatching { json.parseToJsonElement(response.body) as? JsonObject }.getOrNull()
        val code = (result?.get("code") as? JsonPrimitive)?.intOrNull
        if (result != null && response.code in 200..299 && code == 200) return result
        val reason = if (response.code == 401 || code in setOf(301, 401, 403)) {
            PlaylistWriteFailure.NotLoggedIn
        } else {
            PlaylistWriteFailure.Other
        }
        // 只记录状态码，响应正文和登录凭据可能包含隐私信息。
        val message = "网易云${action}失败（HTTP ${response.code}，返回码 ${code ?: "无"}）"
        AppLog.w("FavoriteSync", message)
        throw PlaylistWriteException(message, reason)
    }

    override suspend fun addPlaylistTracks(cookie: String, playlistId: String, songs: List<Song>) =
        manipulateTracks(cookie, playlistId, "add", songs)

    override suspend fun removePlaylistTracks(cookie: String, playlistId: String, songs: List<Song>) =
        manipulateTracks(cookie, playlistId, "del", songs)

    private suspend fun manipulateTracks(cookie: String, playlistId: String, op: String, songs: List<Song>) {
        if (cookie.isBlank()) {
            throw PlaylistWriteException("netease playlist write requires login", PlaylistWriteFailure.NotLoggedIn)
        }
        val ids = songs.map { neteaseTrackId(it) }.distinct()
        if (ids.isEmpty()) return
        ids.chunked(100).forEach { batch ->
            val trackIds = buildJsonArray { batch.forEach { add(JsonPrimitive(it)) } }.toString()
            val response = NativeHttp.postForm(
                PLAYLIST_TRACKS_API,
                mapOf("op" to op, "pid" to playlistId, "trackIds" to trackIds, "imme" to "true"),
                headers = mapOf("Referer" to REFERER),
                cookie = cookie,
                randomIp = true,
                userAgent = PLAYLIST_WRITE_USER_AGENT,
            )
            val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
                ?: throw PlaylistWriteException("netease playlist $op response is not json")
            val code = root.int("code")
            // 512 = 歌曲已经在歌单里；重复添加按成功处理
            if (op == "add" && code == 512) return@forEach
            if (code != 200) {
                throw PlaylistWriteException("netease playlist $op error code: $code (${root.string("message")})")
            }
        }
    }

    private fun neteaseTrackId(song: Song): String {
        val raw = song.extra["song_id"].orEmpty().ifBlank { song.id }
        return raw.takeIf { it.isNotBlank() && it.all { char -> char.isDigit() } }
            ?: throw PlaylistWriteException("netease song id is invalid: $raw", PlaylistWriteFailure.SongNotFound)
    }

    private suspend fun accountUserId(cookie: String): Long? {
        val response = weapiPost(USER_ACCOUNT_API, buildJsonObject { put("csrf_token", "") }, cookie)
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
        if (root.int("code") != 200) return null
        return root.profileUserId()
    }

    private fun JsonObject.profileUserId(): Long? =
        (this["profile"] as? JsonObject)?.long("userId")?.takeIf { it > 0 }

    private suspend fun playlistDetail(cookie: String, id: String): NeteasePlaylistDetail {
        val body = buildJsonObject {
            put("id", id)
            put("n", 0)
            put("csrf_token", "")
        }
        val response = weapiPost(PLAYLIST_API, body, cookie)
        val data = json.decodeFromString<NeteasePlaylistResponse>(response.body)
        if (data.code != 200) {
            val failure = if (data.code == 404) PlaylistWriteFailure.SongNotFound else PlaylistWriteFailure.Other
            throw PlaylistWriteException("netease playlist detail error code: ${data.code}", failure)
        }
        return data.playlist ?: throw PlaylistWriteException("netease playlist not found", PlaylistWriteFailure.SongNotFound)
    }

    override suspend fun recommendedPlaylists(cookie: String): List<Playlist> {
        val body = buildJsonObject {
            put("limit", 30)
            put("total", true)
            put("n", 1000)
        }
        // 推荐歌单是个性化接口，登录后才按口味出；未登录时不带 cookie，行为与之前一致
        val response = weapiPost(RECOMMENDED_API, body, cookie, sendCookie = cookie.isNotBlank())
        val data = json.decodeFromString<NeteaseRecommendedResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        return data.result.map { item ->
            Playlist(
                id = item.id.toString(),
                name = item.name,
                cover = item.picUrl,
                trackCount = item.trackCount,
                playCount = item.playCount.toLong(),
                creator = item.copywriter.ifBlank { "网易云推荐" },
                description = item.copywriter,
                source = "netease",
                link = "https://music.163.com/#/playlist?id=${item.id}",
                extra = if (item.alg.isBlank()) emptyMap() else mapOf("alg" to item.alg),
            )
        }
    }

    override suspend fun searchAlbums(cookie: String, keyword: String): List<Playlist> {
        val response = cloudSearch(cookie, keyword, 10, 10)
        val root = json.decodeFromString<NeteaseSearchResponse>(response.body)
        return root.result?.albums.orEmpty().map { item ->
            val artist = item.artist.name.ifBlank { item.artists.joinToString(", ") { it.name } }
            Playlist(
                id = item.id.toString(),
                name = item.name,
                cover = item.picUrl,
                trackCount = item.size,
                creator = artist,
                description = item.description.ifBlank { item.briefDesc },
                source = "netease",
                link = "https://music.163.com/#/album?id=${item.id}",
                extra = mapOf(
                    "type" to "album",
                    "company" to item.company,
                    "publish_time" to item.publishTime.toString(),
                ),
            )
        }
    }

    override suspend fun searchArtists(cookie: String, keyword: String): List<Playlist> {
        val response = cloudSearch(cookie, keyword, 100, 10)
        val root = json.decodeFromString<NeteaseSearchResponse>(response.body)
        return root.result?.artists.orEmpty().map { item ->
            Playlist(
                id = item.id.toString(),
                name = item.name,
                cover = item.picUrl,
                trackCount = item.musicSize,
                creator = item.alias.firstOrNull().orEmpty(),
                description = "",
                source = "netease",
                link = "https://music.163.com/#/artist?id=${item.id}",
                extra = mapOf(
                    "type" to "artist",
                    "album_count" to item.albumSize.toString(),
                ),
            )
        }
    }

    override suspend fun artistSongs(cookie: String, id: String): List<Song> {
        val artistId = id.trim()
        if (artistId.isBlank()) throw IllegalArgumentException("artist id is empty")
        val ids = mutableListOf<String>()
        var offset = 0
        while (ids.size < ARTIST_SONG_LIMIT) {
            val body = buildJsonObject {
                put("id", artistId)
                put("limit", 100)
                put("offset", offset)
                put("csrf_token", "")
            }
            val response = weapiPost(ARTIST_SONGS_API, body, cookie, sendCookie = false)
            val data = json.decodeFromString<NeteaseArtistSongsResponse>(response.body)
            if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
            val page = data.songs.map { it.id.toString() }.filter { it.isNotBlank() && it != "0" }
            if (page.isEmpty()) break
            ids += page
            if (!data.more) break
            offset += page.size
        }
        val songs = mutableListOf<Song>()
        ids.take(ARTIST_SONG_LIMIT).chunked(500).forEach { batch ->
            songs += fetchSongsBatch(cookie, batch)
        }
        if (songs.isEmpty()) throw IllegalStateException("netease artist songs not found")
        return songs
    }

    override suspend fun albumSongs(cookie: String, id: String): List<Song> =
        fetchAlbumDetail(cookie, id).second

    override suspend fun parseAlbum(cookie: String, link: String): CollectionResult {
        val parsed = parseNeteaseLink(resolveNeteaseLink(link)) ?: throw IllegalArgumentException("invalid netease link")
        if (parsed.first != NeteaseLinkKind.Album) throw IllegalArgumentException("invalid netease album link")
        val (playlist, songs) = fetchAlbumDetail(cookie, parsed.second)
        return CollectionResult(playlist, songs)
    }

    /**
     * 歌手资料：/api/v1/artist 一次给资料、完整简介和 50 首热门歌（歌曲结构和搜索结果相同）；
     * 粉丝数、身份标签各走一个轻量接口并行取，失败就留空，不影响主体。
     */
    override suspend fun artistDetail(cookie: String, id: String): ArtistDetail = coroutineScope {
        val artistId = id.trim()
        if (artistId.isEmpty() || !artistId.all { it.isDigit() }) {
            throw IllegalArgumentException("invalid netease artist id: $id")
        }
        val fans = async { runCatching { fetchArtistFans(cookie, artistId) }.getOrDefault(0L) }
        val identity = async { runCatching { fetchArtistIdentity(cookie, artistId) }.getOrDefault("") }
        val body = NativeHttp.get(
            ARTIST_DETAIL_API.format(artistId),
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
        val detail = parseArtistDetail(body)
        val facts = identity.await().takeIf { it.isNotBlank() }?.let { listOf("身份" to it) }.orEmpty()
        detail.copy(profile = detail.profile.copy(fans = fans.await(), facts = facts))
    }

    internal fun parseArtistDetail(body: String): ArtistDetail {
        val data = json.decodeFromString<NeteaseArtistDetailResponse>(body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        val artist = data.artist ?: throw IllegalStateException("netease artist not found")
        val alias = (listOf(artist.trans) + artist.alias)
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != artist.name }
            .distinct()
            .joinToString(" / ")
        // 没有照片的歌手给的是网易的默认灰图，当没有处理
        val picture = artist.picUrl.ifBlank { artist.img1v1Url }
            .takeUnless { it.isBlank() || it.contains(NETEASE_DEFAULT_ARTIST_PIC) }
            .orEmpty()
        val profile = ArtistProfile(
            id = artist.id.toString(),
            name = artist.name,
            source = "netease",
            avatar = if (picture.isEmpty()) "" else neteaseImageAt(picture, ARTIST_AVATAR_SIZE),
            alias = alias,
            description = artistPlainText(artist.briefDesc),
            songCount = artist.musicSize,
            albumCount = artist.albumSize,
            mvCount = artist.mvSize,
            link = "https://music.163.com/#/artist?id=${artist.id}",
        )
        val hotSongs = data.hotSongs.map { item ->
            val song = songOf(item)
            if (item.al.id <= 0) {
                song
            } else {
                val albumId = item.al.id.toString()
                song.copy(albumId = albumId, extra = song.extra + ("album_id" to albumId))
            }
        }
        return ArtistDetail(profile, hotSongs)
    }

    private suspend fun fetchArtistFans(cookie: String, artistId: String): Long {
        val body = NativeHttp.get(
            "$ARTIST_FANS_API?id=$artistId",
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
        val root = json.parseToJsonElement(body).jsonObject
        if (root.int("code") != 200) return 0L
        return (root["data"] as? JsonObject)?.long("fansCnt") ?: 0L
    }

    /** 歌手主页头部的身份标签：“歌手、作词、作曲、编曲、制作人”。 */
    private suspend fun fetchArtistIdentity(cookie: String, artistId: String): String {
        val body = NativeHttp.get(
            "$ARTIST_HEAD_API?id=$artistId",
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
        val root = json.parseToJsonElement(body).jsonObject
        if (root.int("code") != 200) return ""
        val identify = (root["data"] as? JsonObject)?.get("identify") as? JsonObject ?: return ""
        return identify.string("imageDesc").trim()
    }

    /** 歌手专辑，接口本身按发行时间从新到旧；artist.albumSize 是总数。 */
    override suspend fun artistAlbums(cookie: String, id: String, page: Int, limit: Int): ArtistAlbumPage {
        val artistId = id.trim()
        if (artistId.isEmpty() || !artistId.all { it.isDigit() }) {
            throw IllegalArgumentException("invalid netease artist id: $id")
        }
        val size = limit.coerceIn(1, 100)
        val offset = (page.coerceAtLeast(1) - 1) * size
        val body = NativeHttp.get(
            ARTIST_ALBUMS_API.format(artistId) + "?offset=$offset&limit=$size&total=true",
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
        return parseArtistAlbums(body, artistId)
    }

    internal fun parseArtistAlbums(body: String, artistId: String): ArtistAlbumPage {
        val data = json.decodeFromString<NeteaseArtistAlbumsResponse>(body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        val albums = data.hotAlbums.filter { it.id > 0 }.map { item ->
            AlbumSummary(
                id = item.id.toString(),
                name = item.name,
                source = "netease",
                cover = item.picUrl,
                artist = item.artist.name.ifBlank { item.artists.joinToString(", ") { it.name } },
                artistId = artistId,
                publishTime = normalizePublishTime(item.publishTime.toString()),
                type = neteaseAlbumType(item.type, item.subType),
                trackCount = item.size,
                company = item.company.trim(),
                description = artistPlainText(item.description.ifBlank { item.briefDesc }),
                link = "https://music.163.com/#/album?id=${item.id}",
            )
        }
        return ArtistAlbumPage(albums = albums, total = data.artist?.albumSize ?: 0, hasMore = data.more)
    }

    override suspend fun albumDetail(cookie: String, id: String): AlbumDetail {
        val (playlist, songs) = fetchAlbumDetail(cookie, id)
        return AlbumDetail(playlist.toAlbumSummary(), songs)
    }

    override suspend fun categories(cookie: String): List<PlaylistCategory> {
        val body = buildJsonObject { put("csrf_token", "") }
        val response = weapiPost(CATEGORY_API, body, cookie, sendCookie = cookie.isNotBlank())
        val data = json.decodeFromString<NeteaseCategoryResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        val result = mutableListOf(
            PlaylistCategory(
                id = "",
                name = "全部",
                group = "全部",
                source = "netease",
                count = data.all.resourceCount,
                hot = data.all.hot,
            )
        )
        data.sub.forEach { item ->
            if (item.name.isBlank()) return@forEach
            result += PlaylistCategory(
                id = item.name,
                name = item.name,
                group = data.categories[item.category.toString()].orEmpty(),
                source = "netease",
                count = item.resourceCount,
                hot = item.hot,
            )
        }
        return result
    }

    override suspend fun categoryPlaylists(cookie: String, id: String, page: Int, limit: Int): List<Playlist> {
        val category = id.ifBlank { "全部" }
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val body = buildJsonObject {
            put("cat", category)
            put("order", "hot")
            put("limit", safeLimit)
            put("offset", (safePage - 1) * safeLimit)
            put("total", safePage == 1)
            put("csrf_token", "")
        }
        // 新版 /weapi/playlist/list 未登录只回极少结果，登录后带上 cookie 才拿得到完整分页
        val response = weapiPost(CATEGORY_PLAYLIST_API, body, cookie, sendCookie = cookie.isNotBlank())
        val data = json.decodeFromString<NeteasePlaylistListResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        return data.playlists.map { item ->
            Playlist(
                id = item.id.toString(),
                name = item.name,
                cover = item.coverImgUrl,
                trackCount = item.trackCount,
                playCount = item.playCount.toLong(),
                creator = item.creator.nickname,
                description = item.description,
                source = "netease",
                link = "https://music.163.com/#/playlist?id=${item.id}",
                extra = mapOf("category_id" to category),
            )
        }
    }

    override suspend fun userPlaylists(cookie: String, page: Int, limit: Int): List<Playlist> {
        if (cookie.isBlank()) throw IllegalStateException("netease user playlists require cookie")
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val accountBody = buildJsonObject { put("csrf_token", "") }
        val accountResponse = weapiPost(USER_ACCOUNT_API, accountBody, cookie)
        val account = runCatching { json.parseToJsonElement(accountResponse.body).jsonObject }.getOrNull()
            ?: throw IllegalStateException("网易云没有返回账号资料")
        val accountCode = account.int("code")
        // Cookie 失效时 code 是 301、profile 是 JSON null，按 JsonObject 取会抛序列化库的异常
        val profile = account["profile"]?.let { if (it is JsonObject) it else null }
        val userId = profile?.long("userId") ?: 0L
        if (accountCode != 200 || userId == 0L) throw IllegalStateException("网易云账号资料读取失败（code $accountCode），Cookie 可能已过期")

        val body = buildJsonObject {
            put("uid", userId)
            put("limit", safeLimit)
            put("offset", (safePage - 1) * safeLimit)
            put("includeVideo", true)
            put("csrf_token", "")
        }
        val response = weapiPost(USER_PLAYLIST_API, body, cookie)
        val data = json.decodeFromString<NeteaseUserPlaylistResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease user playlist api error code: ${data.code}")
        return data.playlist.map { item ->
            Playlist(
                id = item.id.toString(),
                name = item.name,
                cover = item.coverImgUrl,
                trackCount = item.trackCount,
                playCount = item.playCount.toLong(),
                creator = item.creator.nickname.ifBlank { profile?.string("nickname").orEmpty() },
                description = item.description,
                source = "netease",
                link = "https://music.163.com/#/playlist?id=${item.id}",
                extra = mapOf(
                    "user_id" to userId.toString(),
                    "creator_id" to item.creator.userId.toString(),
                    "special_type" to item.specialType.toString(),
                    "subscribed" to item.subscribed.toString(),
                ),
            )
        }
    }

    override suspend fun topLists(cookie: String): List<TopList> {
        val response = NativeHttp.postForm(
            TOP_LIST_API,
            emptyMap(),
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
        val data = json.decodeFromString<NeteaseTopListResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        return data.list.mapNotNull { item ->
            if (item.id <= 0 || item.name.isBlank()) return@mapNotNull null
            val id = item.id.toString()
            val extra = buildMap {
                if (item.toplistType.isNotBlank()) put("toplist_type", JsonPrimitive(item.toplistType))
                if (item.trackUpdateTime > 0) put("update_time", JsonPrimitive(item.trackUpdateTime.toString()))
            }
            TopList(
                id = id,
                name = item.name.trim(),
                cover = item.coverImgUrl,
                description = item.description,
                updateFrequency = item.updateFrequency,
                trackCount = item.trackCount,
                playCount = item.playCount,
                source = "netease",
                link = "https://music.163.com/#/discover/toplist?id=$id",
                extra = extra,
            )
        }
    }

    override suspend fun topListSongs(cookie: String, id: String): List<Song> =
        fetchTopListSongs(cookie, id, 0)

    override suspend fun hotSongs(cookie: String, limit: Int): List<Song> {
        val safeLimit = when {
            limit <= 0 -> 100
            limit > 200 -> 200
            else -> limit
        }
        return fetchTopListSongs(cookie, HOT_SONG_TOP_LIST_ID, safeLimit)
    }

    /** 每日推荐（每日 30 首）排最前；私人漫游（原私人 FM）：默认 / 熟悉 / 探索三种口味，外加场景子模式。 */
    override suspend fun listeningModes(cookie: String): List<ListeningMode> {
        val daily = ListeningMode(
            id = DAILY_MODE_ID,
            name = "每日推荐",
            subtitle = "每天按你的口味更新 30 首",
            source = info.id,
            group = "推荐",
            extra = mapOf("need_login" to "true"),
        )
        val heartbeat = ListeningMode(
            id = "heartbeat",
            name = "心动模式",
            subtitle = "按我喜欢的音乐智能推荐",
            source = info.id,
            group = "私人漫游",
            // 心动模式拿「我喜欢的音乐」当种子，账号里没收藏过歌就一首都出不来。
            // 标出来让小组件的「自动」别拿它当默认——没收藏过的账号点一次组件报一次错；
            // 用户仍然可以在组件配置里显式选它，那时候的提示是具体的「先收藏几首」。
            extra = mapOf("need_saved_songs" to "true"),
        )
        val roam = listOf(
            Triple("DEFAULT", "默认模式", "按你的口味推荐"),
            Triple("FAMILIAR", "熟悉模式", "多放你常听的歌"),
            Triple("EXPLORE", "探索模式", "多放没听过的歌"),
        )
        val scenes = listOf(
            "EXERCISE" to "运动",
            "FOCUS" to "专注",
            "NIGHT_EMO" to "夜间 emo",
        )
        return listOf(daily, heartbeat) + roam.map { (mode, name, subtitle) ->
            ListeningMode(
                id = "fm:$mode",
                name = name,
                subtitle = subtitle,
                source = info.id,
                group = "私人漫游",
                extra = mapOf("fm_mode" to mode),
            )
        } + scenes.map { (submode, name) ->
            ListeningMode(
                id = "fm:SCENE_RCMD:$submode",
                name = name,
                subtitle = "场景电台",
                source = info.id,
                group = "场景模式",
                extra = mapOf("fm_mode" to "SCENE_RCMD", "fm_submode" to submode),
            )
        }
    }

    /** 每日推荐按账号登录态出歌；私人漫游每次只回几首，连取几轮凑够起播长度；未登录时服务端不出歌。 */
    override suspend fun listeningModeSongs(cookie: String, mode: ListeningMode): List<Song> {
        if (mode.id == DAILY_MODE_ID) return fetchDailySongs(cookie)
        if (mode.id == "heartbeat") return heartbeatSongs(cookie)
        val fmMode = mode.extra["fm_mode"]?.trim().orEmpty().ifBlank { mode.id.substringAfter(':').substringBefore(':') }
        val submode = mode.extra["fm_submode"]?.trim().orEmpty()
        if (fmMode.isBlank()) throw IllegalArgumentException("invalid netease listening mode: ${mode.id}")
        val songs = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        for (round in 0 until NETEASE_FM_ROUNDS) {
            val body = buildJsonObject {
                put("csrf_token", "")
                put("mode", fmMode)
                if (submode.isNotBlank()) put("submode", submode)
                put("limit", NETEASE_FM_BATCH)
            }
            val response = weapiPost(PERSONAL_FM_API, body, cookie)
            val data = runCatching { json.decodeFromString<NeteaseRadioResponse>(response.body) }.getOrNull() ?: break
            if (data.code != 200) {
                if (songs.isEmpty()) throw IllegalStateException("netease radio api error code: ${data.code}")
                break
            }
            data.data.forEach { item ->
                val id = item.id.toString()
                if (item.id <= 0 || item.name.isBlank() || !seen.add(id)) return@forEach
                val duration = (item.duration / 1000).toInt()
                songs += Song(
                    id = id,
                    name = item.name,
                    artist = item.artists.joinToString("、") { it.name },
                    album = item.album.name,
                    albumId = item.album.id.toString().takeIf { item.album.id > 0 }.orEmpty(),
                    duration = duration,
                    source = info.id,
                    cover = item.album.picUrl.ifBlank { item.album.blurPicUrl },
                    link = "https://music.163.com/#/song?id=$id",
                    extra = buildMap {
                        put("song_id", id)
                        item.privilege.bestLevel().trim().lowercase().takeIf { it.isNotBlank() }?.let { put("netease_level", it) }
                    },
                )
            }
            if (songs.size >= NETEASE_FM_ROUNDS * NETEASE_FM_BATCH) break
        }
        if (songs.isEmpty()) {
            throw IllegalStateException(if (cookie.isBlank()) "「${mode.name}」需要登录后播放" else "「${mode.name}」暂时没有歌曲")
        }
        return songs
    }

    /**
     * 每日推荐（官方客户端的「每日 30 首」）：账号自己的每日歌曲，按登录态读。
     * 同一天多次调用返回同一批，所以在播放器续流时会被去重，30 首播完就结束。
     */
    private suspend fun fetchDailySongs(cookie: String): List<Song> {
        if (cookie.isBlank()) throw IllegalStateException("「每日推荐」需要先登录网易云音乐")
        val body = buildJsonObject {
            put("limit", DAILY_SONG_LIMIT)
            put("offset", 0)
            put("total", true)
            put("csrf_token", "")
        }
        val response = weapiPost(DAILY_SONGS_API, body, cookie)
        return parseDailySongs(response.body)
    }

    /**
     * 每日推荐的条目与心动模式一样有 ar/al/dt 和旧字段两套，统一交给 [heartbeatSong]。
     * v3 接口把歌曲放在 data.dailySongs，旧接口用 recommend；两处都认。
     * 放开到 internal 只为了直接喂样本 JSON 做单测，不在模块外使用。
     */
    internal fun parseDailySongs(body: String): List<Song> {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw IllegalStateException("网易云每日推荐返回了无法识别的内容")
        val code = root.int("code")
        if (code != 200) {
            val message = if (code == 301 || code == 302) "「每日推荐」需要先登录网易云音乐" else "网易云每日推荐失败（$code）"
            throw IllegalStateException(message)
        }
        val data = root["data"] as? JsonObject
        val entries = (data?.get("dailySongs") as? JsonArray)
            ?: (data?.get("recommend") as? JsonArray)
            ?: (root["dailySongs"] as? JsonArray)
            ?: (root["recommend"] as? JsonArray)
            ?: JsonArray(emptyList())
        val songs = entries.mapNotNull { element ->
            (element as? JsonObject)?.let(::dailySong)
        }.distinctBy { it.id }
        if (songs.isEmpty()) throw IllegalStateException("「每日推荐」今天没有歌曲")
        return songs
    }

    private fun dailySong(element: JsonObject): Song? {
        val song = heartbeatSong(element) ?: return null
        val privilege = element["privilege"] as? JsonObject ?: return song
        val level = privilege.string("maxBrLevel").ifBlank {
            privilege.string("maxbrLevel").ifBlank {
                privilege.string("playMaxBrLevel").ifBlank { privilege.string("plLevel") }
            }
        }.trim().lowercase()
        return if (level.isEmpty()) song else song.copy(extra = song.extra + ("netease_level" to level))
    }

    /**
     * 心动模式不是独立电台，需要「歌单 + 起始歌曲」当种子。
     * 这里用当前账号的「我喜欢的音乐」和它的第一首歌起步，效果接近官方的心动推荐。
     * shortcut: 续取仍以第一首为种子，连听超过一批可能重复；后续可按队列末首换种子。
     */
    private suspend fun heartbeatSongs(cookie: String): List<Song> {
        if (cookie.isBlank()) throw IllegalStateException("心动模式需要先登录网易云音乐")
        val playlists = userPlaylists(cookie, 1, 100)
        val liked = playlists.firstOrNull { it.extra["special_type"] == "5" }
            ?: playlists.firstOrNull { it.name == "我喜欢的音乐" }
            ?: throw IllegalStateException("心动模式需要先登录并拥有「我喜欢的音乐」")
        val start = fetchPlaylistDetailLimited(cookie, liked.id, 1).second.firstOrNull()
            ?: throw IllegalStateException("「我喜欢的音乐」还没有歌曲，先收藏几首再试")
        val startId = start.extra["song_id"]?.takeIf { it.isNotBlank() } ?: start.id
        val body = buildJsonObject {
            // 新旧两版接口字段同时带上：songId/playlistId 是新版，id/startMusicId 兼容旧版
            put("songId", startId)
            put("id", startId)
            put("playlistId", liked.id)
            put("startMusicId", startId)
            put("type", "fromPlayOne")
            put("count", HEARTBEAT_COUNT)
            put("csrf_token", "")
        }
        val response = weapiPost(PLAYMODE_API, body, cookie)
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            ?: throw IllegalStateException("网易云心动模式返回了无法识别的内容")
        if (root.int("code") != 200) throw IllegalStateException("网易云心动模式失败（${root.int("code")}）")
        val songs = (root["data"] as? JsonArray).orEmpty().mapNotNull { element ->
            (element as? JsonObject)?.let(::heartbeatSong)
        }
        if (songs.isEmpty()) throw IllegalStateException("心动模式暂时没有可用歌曲")
        return songs
    }

    /**
     * 心动模式返回的歌曲字段在新旧接口间有 ar/al/dt 与 artists/album/duration 两套，这里都认。
     * 放开到 internal 只为了能直接喂样本 JSON 做单测，不在模块外使用。
     */
    internal fun heartbeatSong(element: JsonObject): Song? {
        // 心动推荐的候选条目把歌曲塞在 songInfo 里，旧格式才是扁平字段；
        // 两种都认，songInfo 缺失时回退外层，坏项仍由 id/name 校验挡掉。
        val song = element["songInfo"] as? JsonObject ?: element
        val id = song.long("id").takeIf { it > 0 } ?: return null
        val name = song.string("name").takeIf { it.isNotBlank() } ?: return null
        val artists = (song["ar"] as? JsonArray ?: song["artists"] as? JsonArray)
            ?.mapNotNull { (it as? JsonObject)?.string("name")?.takeIf { value -> value.isNotBlank() } }
            .orEmpty()
        val album = song["al"] as? JsonObject ?: song["album"] as? JsonObject
        val duration = song.long("dt").takeIf { it > 0 } ?: song.long("duration")
        return Song(
            id = id.toString(),
            name = name,
            artist = artists.joinToString("、"),
            album = album?.string("name").orEmpty(),
            albumId = album?.long("id")?.takeIf { it > 0 }?.toString().orEmpty(),
            duration = (duration / 1000).toInt(),
            source = info.id,
            cover = album?.string("picUrl").orEmpty().ifBlank { album?.string("blurPicUrl").orEmpty() },
            link = "https://music.163.com/#/song?id=$id",
            extra = mapOf("song_id" to id.toString()),
        )
    }

    /**
     * 当前歌曲的相似推荐。网易这个接口匿名可调；实测 limit/offset 都不生效，一次只回几首，
     * 所以只取一批，不做翻页或无限续播。
     */
    override val supportsSimilarSongs: Boolean get() = true

    override suspend fun similarSongs(cookie: String, song: Song, limit: Int): List<Song> {
        val seed = song.extra["song_id"]?.trim().orEmpty().ifBlank { song.id.trim() }
        if (seed.isBlank()) return emptyList()
        val body = buildJsonObject {
            put("songid", seed)
            put("limit", limit.coerceIn(1, 100))
            put("offset", 0)
            put("csrf_token", "")
        }
        val response = weapiPost(SIMI_SONG_API, body, cookie)
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull()
            ?: throw IllegalStateException("网易云相似歌曲返回了无法识别的内容")
        if (root.int("code") != 200) throw IllegalStateException("网易云相似歌曲失败（${root.int("code")}）")
        return similarSongsOf(root, seed)
    }

    /**
     * 相似接口的条目是旧字段名，[heartbeatSong] 已经两种格式都认；这里按 id 去掉种子和重复项。
     * 放开到 internal 只为了直接喂样本 JSON 做单测。
     */
    internal fun similarSongsOf(root: JsonObject, seed: String): List<Song> =
        (root["songs"] as? JsonArray).orEmpty()
            .mapNotNull { (it as? JsonObject)?.let(::heartbeatSong) }
            .filter { it.id != seed }
            .distinctBy { it.id }

    override suspend fun createLogin(type: String): QRCreateResult {
        val response = NativeHttp.postForm(
            QR_KEY_API,
            mapOf("type" to "3"),
            headers = mapOf("Referer" to REFERER),
            randomIp = true,
            userAgent = QR_USER_AGENT,
        )
        val data = json.parseToJsonElement(response.body).jsonObject
        val code = data.int("code")
        val unikey = data.string("unikey")
        if (code != 200 || unikey.isBlank()) throw IllegalStateException("netease qr key api error: code=$code")
        return QRCreateResult(
            sessionId = NativeProviders.newSessionId(info.id),
            session = QRSession(
                key = unikey,
                url = "https://music.163.com/login?codekey=${URLEncoder.encode(unikey, "UTF-8")}",
                imageUrl = "",
            ),
        )
    }

    override suspend fun checkLogin(sessionId: String, key: String): QRCheckResult {
        if (key.isBlank()) throw IllegalArgumentException("netease qr login key is empty")
        val response = NativeHttp.postForm(
            QR_CHECK_API,
            mapOf("key" to key, "type" to "3"),
            headers = mapOf("Referer" to REFERER),
            randomIp = true,
            userAgent = QR_USER_AGENT,
        )
        val data = json.parseToJsonElement(response.body).jsonObject
        val code = data.int("code")
        val status = when (code) {
            800 -> "expired"
            801 -> "waiting"
            802 -> "scanned"
            803 -> "success"
            else -> "failed"
        }
        val cookies = LinkedHashMap<String, String>()
        data.string("cookie").split(';').forEach { part ->
            val index = part.indexOf('=')
            if (index > 0) {
                cookies[part.substring(0, index).trim()] = part.substring(index + 1).trim()
            }
        }
        // Set-Cookie 可能轮换 body 里的登录键，以响应头为准，避免登录成功却马上失效。
        response.cookies.forEach { (name, value) -> if (value.isNotBlank()) cookies[name] = value }
        val cookie = joinCookies(cookies)
        return QRCheckResult(
            status = status,
            message = data.string("message"),
            cookie = if (status == "success") cookie else "",
        )
    }

    /**
     * 搜索：歌曲、歌手、专辑、歌单四类都走这里。
     *
     * 老的 Linux 客户端转发口（`music.163.com/api/linux/forward`）已经整体 502，
     * 换成的网页 eapi `/eapi/cloudsearch/pc`，参数和响应结构与原来一致
     * （`result.songs` / `result.artists` / `result.albums` / `result.playlists`）。
     */
    private suspend fun cloudSearch(
        cookie: String,
        keyword: String,
        type: Int,
        limit: Int,
        offset: Int = 0,
    ): NativeResponse {
        val header = """{"os":"pc","appver":"","osver":"","deviceId":"pyncm!","requestId":"${NativeCrypto.randomString(16)}"}"""
        val payload = buildJsonObject {
            put("s", keyword)
            put("type", type)
            put("offset", offset)
            put("limit", limit)
            put("header", header)
        }.toString()
        return NativeHttp.postForm(
            SEARCH_EAPI,
            mapOf("params" to NativeCrypto.encryptEApi(SEARCH_EAPI, payload)),
            headers = mapOf("Referer" to REFERER),
            cookie = "",
            randomIp = true,
        )
    }

    /**
     * 云盘接口（data/cloud/netease）也走这里，所以是 internal。[randomIp] 默认照旧带随机国内 IP；
     * 云盘上传传 false：同一串上传请求里 IP 来回跳，容易被当成异常环境回 -460。
     */
    internal suspend fun weapiPost(
        url: String,
        body: JsonObject,
        cookie: String,
        sendCookie: Boolean = true,
        randomIp: Boolean = true,
        throwOnError: Boolean = true,
    ): NativeResponse {
        val (params, encSecKey) = NativeCrypto.encryptWeApi(body.toString())
        return NativeHttp.postForm(
            url,
            mapOf("params" to params, "encSecKey" to encSecKey),
            headers = mapOf("Referer" to REFERER),
            cookie = if (sendCookie) cookie else "",
            randomIp = randomIp,
            throwOnError = throwOnError,
        )
    }

    override suspend fun accountInfo(cookie: String): AccountInfo? {
        if (cookie.isBlank()) return null
        val response = weapiPost(USER_ACCOUNT_API, buildJsonObject { put("csrf_token", "") }, cookie)
        val data = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
        if (data.int("code") != 200) return null
        val profile = data["profile"]?.jsonObject ?: return null
        val nickname = profile.string("nickname")
        if (nickname.isBlank()) return null
        // vip/info 才能区分黑胶VIP/黑胶SVIP/音乐包并给出会员等级；profile.vipType 只作兜底
        val vip = runCatching { vipInfo(cookie, profile.long("userId")) }.getOrNull()
        val detail = listOfNotNull(
            neteaseMembershipLabel(vip) ?: neteaseVipLabel(profile.int("vipType")),
            profile.int("level").takeIf { it > 0 }?.let { "Lv.$it" },
        ).joinToString(" · ")
        return AccountInfo(nickname = nickname, avatar = profile.string("avatarUrl"), detail = detail)
    }

    private suspend fun vipInfo(cookie: String, userId: Long): JsonObject? {
        val body = buildJsonObject {
            if (userId > 0) put("userId", userId.toString())
            put("csrf_token", "")
        }
        val response = weapiPost(VIP_INFO_API, body, cookie)
        val root = runCatching { json.parseToJsonElement(response.body).jsonObject }.getOrNull() ?: return null
        if (root.int("code") != 200) return null
        return root["data"] as? JsonObject
    }

    private suspend fun fetchPlaylistDetailLimited(
        cookie: String,
        playlistId: String,
        maxSongs: Int,
        sendCookie: Boolean = true,
    ): Pair<Playlist, List<Song>> {
        val body = buildJsonObject {
            put("id", playlistId)
            put("n", 0)
            put("csrf_token", "")
        }
        val response = weapiPost(PLAYLIST_API, body, cookie, sendCookie = sendCookie)
        val data = json.decodeFromString<NeteasePlaylistResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        val detail = data.playlist ?: throw IllegalStateException("netease playlist not found")
        val playlist = Playlist(
            id = detail.id.toString(),
            name = detail.name,
            cover = detail.coverImgUrl,
            trackCount = detail.trackCount,
            playCount = detail.playCount,
            creator = detail.creator.nickname,
            description = detail.description,
            source = "netease",
            link = "https://music.163.com/#/playlist?id=${detail.id}",
        )
        var ids = detail.trackIds.map { it.id.toString() }
        if (maxSongs > 0 && ids.size > maxSongs) ids = ids.take(maxSongs)
        val songs = mutableListOf<Song>()
        ids.chunked(500).forEach { batch ->
            runCatching { fetchSongsBatch(cookie, batch) }.getOrDefault(emptyList()).let { songs += it }
        }
        return playlist to songs
    }

    private suspend fun fetchSongsBatch(cookie: String, songIds: List<String>): List<Song> {
        if (songIds.isEmpty()) return emptyList()
        val c = buildJsonArray {
            songIds.forEach { id -> add(buildJsonObject { put("id", id) }) }
        }.toString()
        val ids = buildJsonArray {
            songIds.forEach { id -> add(JsonPrimitive(id)) }
        }.toString()
        val body = buildJsonObject {
            put("c", c)
            put("ids", ids)
        }
        val response = weapiPost(DETAIL_API, body, cookie, sendCookie = false)
        val data = json.decodeFromString<NeteaseSongDetailResponse>(response.body)
        // v3/song/detail 的音质权限在兄弟数组 privileges 里，不在 songs 内
        val privileges = data.privileges.associateBy { it.id }
        return data.songs.map { item ->
            val privilege = privileges[item.id] ?: item.privilege
            Song(
                id = item.id.toString(),
                name = item.name,
                artist = item.ar.joinToString("、") { it.name },
                album = item.al.name,
                duration = item.dt / 1000,
                source = "netease",
                cover = item.al.picUrl,
                link = "https://music.163.com/#/song?id=${item.id}",
                extra = buildMap {
                    put("song_id", item.id.toString())
                    val level = privilege.bestLevel().trim().lowercase()
                    if (level.isNotBlank()) put("netease_level", level)
                    // 专辑里的轨号、碟号：切歌过渡判断「同一张专辑的下一轨」用
                    if (item.no > 0) put("track", item.no.toString())
                    item.cd.trim().toIntOrNull()?.takeIf { it > 0 }?.let { put("disc", it.toString()) }
                },
            )
        }
    }

    private suspend fun fetchAlbumDetail(cookie: String, albumId: String): Pair<Playlist, List<Song>> {
        val body = buildJsonObject { put("csrf_token", "") }
        val response = weapiPost(ALBUM_API.format(albumId), body, cookie, sendCookie = false)
        val data = json.decodeFromString<NeteaseAlbumResponse>(response.body)
        if (data.code != 200) throw IllegalStateException("netease api error code: ${data.code}")
        val album = data.album ?: throw IllegalStateException("netease album not found")
        val artistName = album.artist.name.ifBlank { album.artists.joinToString(", ") { it.name } }
        val description = album.description.ifBlank { album.briefDesc }
        val playlist = Playlist(
            id = album.id.toString(),
            name = album.name,
            cover = album.picUrl,
            trackCount = album.size,
            creator = artistName,
            description = description,
            source = "netease",
            link = "https://music.163.com/#/album?id=${album.id}",
            extra = buildMap {
                put("type", "album")
                put("company", album.company)
                put("publish_time", album.publishTime.toString())
                // 专辑页的歌手入口、“更多专辑”用
                val artistId = album.artist.id.takeIf { it > 0 } ?: album.artists.firstOrNull { it.id > 0 }?.id
                if (artistId != null) put("artist_id", artistId.toString())
                val albumType = neteaseAlbumType(album.type, album.subType)
                if (albumType.isNotEmpty()) put("album_type", albumType)
            },
        )
        val songs = data.songs.map { item ->
            val size = when {
                item.privilege.fl >= 320000 && item.h.size > 0 -> item.h.size
                item.privilege.fl >= 192000 && item.m.size > 0 -> item.m.size
                else -> item.l.size
            }
            val duration = item.dt / 1000
            val bitrate = if (duration > 0 && size > 0) (size * 8 / 1000 / duration).toInt() else 128
            Song(
                id = item.id.toString(),
                name = item.name,
                artist = item.ar.joinToString(", ") { it.name },
                album = item.al.name,
                albumId = item.al.id.toString(),
                duration = duration,
                size = size,
                bitrate = bitrate,
                source = "netease",
                cover = item.al.picUrl,
                link = "https://music.163.com/#/song?id=${item.id}",
                extra = buildMap {
                    put("song_id", item.id.toString())
                    put("album_id", item.al.id.toString())
                    if (item.no > 0) put("track", item.no.toString())
                    item.cd.trim().toIntOrNull()?.takeIf { it > 0 }?.let { put("disc", it.toString()) }
                },
            )
        }
        return playlist to songs
    }

    private suspend fun fetchTopListSongs(cookie: String, topListId: String, limit: Int): List<Song> {
        val id = topListId.trim()
        if (id.isBlank()) throw IllegalArgumentException("netease toplist id is empty")
        if (!id.all { it.isDigit() }) throw IllegalArgumentException("invalid netease toplist id: $id")
        val (_, songs) = fetchPlaylistDetailLimited(cookie, id, limit, sendCookie = false)
        return songs.mapIndexed { index, song ->
            song.copy(
                extra = song.extra + mapOf(
                    "toplist_id" to id,
                    "rank" to (index + 1).toString(),
                )
            )
        }
    }

    private suspend fun getEapiStream(cookie: String, songId: String, quality: String): NeteaseStream {
        val id = songId.toIntOrNull() ?: throw IllegalArgumentException("invalid song id: $songId")
        val header = """{"os":"pc","appver":"","osver":"","deviceId":"pyncm!","requestId":"12345678"}"""
        val payload = buildJsonObject {
            put("ids", buildJsonArray { add(JsonPrimitive(id)) })
            put("level", quality)
            put("encodeType", "flac")
            // sky（沉浸环绕声）必须指定沉浸声类型，否则接口不返回地址
            if (quality == "sky") put("immerseType", "c51")
            put("header", header)
        }.toString()
        val params = NativeCrypto.encryptEApi(DOWNLOAD_EAPI, payload)
        val response = NativeHttp.postForm(
            DOWNLOAD_EAPI,
            mapOf("params" to params),
            headers = mapOf("Referer" to REFERER),
            cookie = cookie,
            randomIp = true,
        )
        val item = json.decodeFromString<NeteaseDownloadResponse>(response.body).data.firstOrNull()
            ?: throw IllegalStateException("eapi download url not found")
        val url = item.url
        if (url.isBlank()) throw IllegalStateException("eapi download url not found")
        return NeteaseStream(
            url = url,
            level = item.level.ifBlank { quality },
            ext = item.type.lowercase(Locale.ROOT).ifBlank { extensionFromUrl(url) },
            bitrate = item.br / 1000,
            preview = item.preview,
            extra = item.volumeExtra(),
        )
    }

    private fun songOf(item: NeteaseSearchSong): Song {
        val size = when {
            item.privilege.fl >= 320000 && item.h.size > 0 -> item.h.size
            item.privilege.fl >= 192000 && item.m.size > 0 -> item.m.size
            else -> item.l.size
        }
        val duration = item.dt / 1000
        val bitrate = if (duration > 0 && size > 0) (size * 8 / 1000 / duration).toInt() else 128
        return Song(
            id = item.id.toString(),
            name = item.name,
            artist = item.ar.joinToString("、") { it.name },
            album = item.al.name,
            duration = duration,
            size = size,
            bitrate = bitrate,
            source = "netease",
            cover = item.al.picUrl,
            link = "https://music.163.com/#/song?id=${item.id}",
            extra = buildMap {
                put("song_id", item.id.toString())
                val level = item.privilege.bestLevel().trim().lowercase()
                if (level.isNotBlank()) put("netease_level", level)
            },
            isVip = item.fee != 0 || item.privilege.fee != 0,
        )
    }

    private fun preferredLevels(song: Song): List<String> =
        neteaseLevelCandidates(song.extra["netease_level"] ?: song.extra["level"] ?: "")

    /** 分享文本里夹带链接时，取其中第一个链接；否则返回原链接。 */
    private fun linkUrl(link: String): String =
        NETEASE_URL_PATTERN.find(link)?.value?.trimEnd(*NETEASE_URL_TRAILING)?.takeIf { it.isNotBlank() }
            ?: link.trim()

    internal fun isNeteaseShortLink(link: String): Boolean {
        val host = runCatching { URI(linkUrl(link)).host }.getOrNull()?.lowercase(Locale.ROOT).orEmpty()
        return host == SHORT_LINK_HOST || host.endsWith(".$SHORT_LINK_HOST")
    }

    /**
     * 163cn.tv 分享短链要先跟随一次跳转才能拿到真实地址；结果缓存，一次打开链接只请求一次。
     * [fetchFinalUrl] 默认走网络，测试时注入假实现即可覆盖解析逻辑。
     */
    internal suspend fun resolveNeteaseLink(
        link: String,
        fetchFinalUrl: suspend (String) -> String = { NativeHttp.getResponse(it).finalUrl },
    ): String {
        val url = linkUrl(link)
        if (!isNeteaseShortLink(url)) return link
        shortLinkCache[url]?.let { return it }
        val finalUrl = runCatching { fetchFinalUrl(url) }.getOrNull().orEmpty()
        if (finalUrl.isBlank() || finalUrl == url) return link
        shortLinkCache[url] = finalUrl
        return finalUrl
    }

    internal fun parseNeteaseLink(link: String): Pair<NeteaseLinkKind, String>? {
        val candidates = mutableListOf<String>()
        // 分享文本（“分享单曲《…》: https://… （来自网易云音乐）”）里先取出其中的链接
        NETEASE_URL_PATTERN.find(link)?.value
            ?.trimEnd(*NETEASE_URL_TRAILING)
            ?.takeIf { it.isNotBlank() && it != link }
            ?.let(candidates::add)
        candidates += link
        runCatching {
            val uri = URI(link)
            val path = uri.path
            if (!path.isNullOrBlank() && path != "/") {
                candidates += path + (uri.rawQuery?.let { "?$it" } ?: "")
            }
            val fragment = uri.fragment?.trim()?.removePrefix("!")?.trim()
            if (!fragment.isNullOrBlank()) candidates += fragment
        }
        for (candidate in candidates) {
            val parsed = parseLinkCandidate(candidate)
            if (parsed != null) return parsed
        }
        return null
    }

    private fun parseLinkCandidate(candidate: String): Pair<NeteaseLinkKind, String>? {
        val uri = runCatching { URI(candidate) }.getOrNull() ?: return null
        val segments = uri.path.orEmpty().lowercase().split('/').filter { it.isNotBlank() }
        var kind = when {
            "song" in segments -> NeteaseLinkKind.Song
            "album" in segments -> NeteaseLinkKind.Album
            "playlist" in segments -> NeteaseLinkKind.Playlist
            else -> null
        }
        var id = queryParam(uri, "id")
        // 路径形式 /song/186016、/album/123、/playlist/456：末段就是 id，
        // 与 kind 是否已由路径关键字命中无关
        if (id.isBlank() && segments.size >= 2) {
            val last = segments.last()
            val byPath = when (segments[segments.size - 2]) {
                "song" -> NeteaseLinkKind.Song
                "album" -> NeteaseLinkKind.Album
                "playlist" -> NeteaseLinkKind.Playlist
                else -> null
            }
            if (byPath != null && last.all { it.isDigit() }) {
                kind = byPath
                id = last
            }
        }
        if (kind == null || id.isBlank() || !id.all { it.isDigit() }) return null
        return kind to id
    }

    private fun queryParam(uri: URI, name: String): String {
        val query = uri.rawQuery ?: return ""
        return query.split('&').firstNotNullOfOrNull { part ->
            val index = part.indexOf('=')
            if (index <= 0) return@firstNotNullOfOrNull null
            val key = URLDecoder.decode(part.substring(0, index), "UTF-8")
            if (key != name) return@firstNotNullOfOrNull null
            URLDecoder.decode(part.substring(index + 1), "UTF-8")
        }.orEmpty()
    }

    private fun joinCookies(cookies: Map<String, String>): String =
        cookies.entries.sortedBy { it.key }.joinToString("; ") { "${it.key}=${it.value}" }

    private fun JsonObject.string(key: String): String =
        this[key]?.jsonPrimitive?.content.orEmpty()

    private fun JsonObject.int(key: String): Int =
        this[key]?.jsonPrimitive?.content?.toIntOrNull() ?: 0

    private fun JsonObject.long(key: String): Long =
        this[key]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L

    internal data class NeteaseStream(
        val url: String,
        val level: String,
        val ext: String,
        val bitrate: Int,
        val preview: Boolean = false,
        val extra: Map<String, String> = emptyMap(),
    )

    private fun NeteaseDownloadData.volumeExtra(): Map<String, String> = buildMap {
        gain?.let { put("netease_gain", it.toString()) }
        peak?.let { put("netease_peak", it.toString()) }
        closedGain?.let { put("netease_closed_gain", it.toString()) }
        closedPeak?.let { put("netease_closed_peak", it.toString()) }
    }

    private data class CachedUrl(val stream: NeteaseStream, val expiresAt: Long)

    internal enum class NeteaseLinkKind { Song, Album, Playlist }

    private companion object {
        const val SHORT_LINK_HOST = "163cn.tv"
        const val REFERER = "http://music.163.com/"
        const val SEARCH_EAPI = "https://music.163.com/eapi/cloudsearch/pc"
        const val SEARCH_SUGGEST_API = "https://music.163.com/api/search/suggest/web"
        const val SEARCH_SUGGEST_LIMIT = 10
        const val AUDIO_MATCH_API = "https://interface.music.163.com/api/music/audio/match"
        const val MATCH_ORIGIN = "chrome-extension://pgphbbekcgpfaekhcbjamjjkegcclhhd"
        const val MATCH_USER_AGENT =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
        const val ARTIST_SONGS_API = "https://music.163.com/weapi/v1/artist/songs"
        const val ARTIST_SONG_LIMIT = 500
        const val ARTIST_DETAIL_API = "https://music.163.com/api/v1/artist/%s"
        const val ARTIST_ALBUMS_API = "https://music.163.com/api/artist/albums/%s"
        const val ARTIST_FANS_API = "https://music.163.com/api/artist/follow/count/get"
        const val ARTIST_HEAD_API = "https://music.163.com/api/artist/head/info/get"
        const val ARTIST_AVATAR_SIZE = 800
        /** 没有照片的歌手 picUrl 指向的默认灰图。 */
        const val NETEASE_DEFAULT_ARTIST_PIC = "5639395138885805"
        const val DOWNLOAD_API = "http://music.163.com/weapi/song/enhance/player/url"
        const val DOWNLOAD_EAPI = "https://interface3.music.163.com/eapi/song/enhance/player/url/v1"
        const val DETAIL_API = "https://music.163.com/weapi/v3/song/detail"
        const val PLAYLIST_API = "https://music.163.com/weapi/v3/playlist/detail"
        const val PLAYLIST_TRACKS_API = "https://music.163.com/api/playlist/manipulate/tracks"
        const val PLAYLIST_WRITE_USER_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Mobile/15E148"
        const val CATEGORY_API = "https://music.163.com/weapi/playlist/catalogue"
        const val CATEGORY_PLAYLIST_API = "https://music.163.com/weapi/playlist/list"
        const val USER_PLAYLIST_API = "https://music.163.com/weapi/user/playlist"
        const val SONG_LIKE_API = "https://interface.music.163.com/eapi/song/like"
        const val SONG_LIKE_USER_AGENT = "NeteaseMusic 9.0.90/5038 (iPhone; iOS 16.2; zh_CN)"
        val SONG_LIKE_ACCOUNT_FIELDS = setOf("__csrf", "MUSIC_U", "MUSIC_A", "NMTID")
        const val ALBUM_API = "https://music.163.com/weapi/v1/album/%s"
        const val USER_ACCOUNT_API = "https://music.163.com/weapi/nuser/account/get"
        const val VIP_INFO_API = "https://music.163.com/weapi/music-vip-membership/front/vip/info"
        const val RECOMMENDED_API = "https://music.163.com/weapi/personalized/playlist"
        const val PERSONAL_FM_API = "https://music.163.com/weapi/v1/radio/get"
        const val PLAYMODE_API = "https://music.163.com/weapi/playmode/intelligence/list"
        const val SIMI_SONG_API = "https://music.163.com/weapi/v1/discovery/simiSong"
        const val DAILY_SONGS_API = "https://music.163.com/weapi/v3/discovery/recommend/songs"
        const val DAILY_MODE_ID = "daily"
        const val DAILY_SONG_LIMIT = 30
        const val HEARTBEAT_COUNT = 50
        const val NETEASE_FM_BATCH = 6
        const val NETEASE_FM_ROUNDS = 3
        const val LYRIC_API = "https://music.163.com/weapi/song/lyric"
        const val TOP_LIST_API = "https://music.163.com/api/toplist"
        const val HOT_SONG_TOP_LIST_ID = "3778678"
        const val QR_KEY_API = "https://interface.music.163.com/api/login/qrcode/unikey"
        const val QR_CHECK_API = "https://interface.music.163.com/api/login/qrcode/client/login"
        const val QR_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; WOW64) AppleWebKit/537.36 (KHTML, like Gecko) Safari/537.36 Chrome/91.0.4472.164 NeteaseMusicDesktop/3.0.18.203152"
        const val CACHE_TTL_MS = 10 * 60 * 1000L
    }
}

/** 网易云图片按边长裁成正方形：已有 param 就换掉，没有就加在查询串里。 */
internal fun neteaseImageAt(url: String, size: Int): String {
    val param = "param=${size}y$size"
    val existing = Regex("""([?&])param=\d+y\d+""").find(url)
    if (existing != null) return url.replaceRange(existing.range, existing.groupValues[1] + param)
    return url + (if (url.contains('?')) "&" else "?") + param
}

/** 专辑类型：type 是 专辑 / Single / EP，subType 是 录音室版 / 现场版 / 混音版…，录音室版不另外标。 */
internal fun neteaseAlbumType(type: String, subType: String): String {
    val main = type.trim()
    val sub = subType.trim()
    return when {
        sub.isEmpty() || sub == "录音室版" -> main
        main.isEmpty() -> sub
        else -> "$main · $sub"
    }
}

/** 取流档位从高到低：母带 > 沉浸环绕 > 高清环绕 > Hi-Res > 无损 > 极高。 */
internal val NETEASE_LEVEL_ORDER =listOf("jymaster", "sky", "jyeffect", "hires", "lossless", "exhigh")

/** 探测账号音质权限用的固定曲目与关键词。 */
private const val NETEASE_QUALITY_PROBE_SONG_ID = "496869422"
private const val NETEASE_QUALITY_PROBE_KEYWORD = "周杰伦"

/**
 * 网易云的可选音质档，从高到低。档名与 [NETEASE_LEVEL_ORDER] 是一套：阶梯给界面和
 * 「有没有降档」判断用，档名给取流接口用。移植自 music-lib 的 netease/quality.go。
 */
internal val NETEASE_QUALITY_LADDER: AudioQualityLadder = AudioQualityLadder.of(
    listOf(
        AudioQualityOption(AudioQuality.Master, "超清母带", "wav", vip = true),
        AudioQualityOption(AudioQuality.Spatial, "沉浸环绕声", "flac", vip = true),
        AudioQualityOption(AudioQuality.Vivid, "臻音全景声", "mp3", vip = true),
        AudioQualityOption(AudioQuality.Atmos, "杜比全景声", "flac", vip = true),
        AudioQualityOption(AudioQuality.HiRes, "Hi-Res 无损", "flac", vip = true),
        AudioQualityOption(AudioQuality.Lossless, "无损音质", "flac", vip = true),
        AudioQualityOption(AudioQuality.High, "高品质 320k", "mp3", 320),
        AudioQualityOption(AudioQuality.Higher, "较高品质 192k", "mp3", 192),
        AudioQualityOption(AudioQuality.Standard, "标准音质 128k", "mp3", 128),
    ),
)

/** 音质档 → 取流档位。一档可能对应多个档名（sky 与 jyeffect 都是沉浸环绕声）。 */
internal fun neteaseLevelsForQuality(quality: AudioQuality): List<String> = when (quality) {
    AudioQuality.Master -> listOf("jymaster")
    AudioQuality.Spatial -> listOf("sky", "jyeffect")
    AudioQuality.Vivid -> listOf("vivid")
    AudioQuality.Atmos -> listOf("dolby")
    AudioQuality.HiRes -> listOf("hires")
    AudioQuality.Lossless -> listOf("lossless")
    AudioQuality.High -> listOf("exhigh")
    AudioQuality.Higher -> listOf("higher")
    AudioQuality.Standard -> listOf("standard")
    else -> emptyList()
}

/** 取回来的流实际是哪一档：接口回的 level 优先，退回按格式+码率推断。 */
private val NETEASE_STREAM_QUALITY_BY_LEVEL = mapOf(
    "jymaster" to AudioQuality.Master,
    "sky" to AudioQuality.Spatial,
    "jyeffect" to AudioQuality.Spatial,
    "vivid" to AudioQuality.Vivid,
    "dolby" to AudioQuality.Atmos,
    "hires" to AudioQuality.HiRes,
    "lossless" to AudioQuality.Lossless,
    "exhigh" to AudioQuality.High,
    "higher" to AudioQuality.Higher,
    "standard" to AudioQuality.Standard,
)

internal fun neteaseQualityForLevel(level: String): AudioQuality? =
    NETEASE_STREAM_QUALITY_BY_LEVEL[level.trim().lowercase(Locale.ROOT)]

/**
 * 接口的 level 有时只是请求档位的回声，码率/格式却已经降档。
 * 以格式+码率推断出的更低档为准，避免“请求无损、回 128k、level 仍写 lossless”被当成无损。
 */
internal fun neteaseActualQuality(level: String, ext: String, bitrate: Int): AudioQuality {
    val kbps = bitrate.let { if (it > 100_000) it / 1000 else it }
    val metadata = inferAudioQuality("", ext, kbps, emptyMap())
    val named = neteaseQualityForLevel(level) ?: return metadata
    if (kbps <= 0) return named
    // 空间声/全景声的码率与普通无损有重叠，格式+码率无法证明它们降档，仍需信任平台档名。
    if (named == AudioQuality.Spatial || named == AudioQuality.Vivid || named == AudioQuality.Atmos) return named
    // FLAC VBR 的 900k 既可能是普通无损也可能是 Hi-Res；无损格式信任平台的 Hi-Res/无损/母带档名。
    val format = ext.trim().lowercase(Locale.ROOT)
    if ((format == "flac" || format == "wav") &&
        (named == AudioQuality.Master || named == AudioQuality.HiRes || named == AudioQuality.Lossless)
    ) {
        return named
    }
    val namedRank = NETEASE_QUALITY_LADDER.indexOf(named)
    val metadataRank = NETEASE_QUALITY_LADDER.indexOf(metadata)
    return if (metadataRank >= 0 && (namedRank < 0 || metadataRank > namedRank)) metadata else named
}

internal fun neteasePlayableStream(stream: NetEaseProvider.NeteaseStream): PlayableStream = PlayableStream(
    url = stream.url,
    ext = stream.ext,
    bitrate = stream.bitrate.let { if (it > 100_000) it / 1000 else it },
    level = neteaseActualQuality(stream.level, stream.ext, stream.bitrate).id,
    preview = stream.preview,
    extra = stream.extra,
)

internal fun neteaseAudioMeetsQuality(stream: NetEaseProvider.NeteaseStream, requested: AudioQuality): Boolean =
    NETEASE_QUALITY_LADDER.atLeast(neteaseActualQuality(stream.level, stream.ext, stream.bitrate), requested)

internal fun neteaseStreamBetter(candidate: NetEaseProvider.NeteaseStream, current: NetEaseProvider.NeteaseStream): Boolean {
    val candidateQuality = neteaseActualQuality(candidate.level, candidate.ext, candidate.bitrate)
    val currentQuality = neteaseActualQuality(current.level, current.ext, current.bitrate)
    val candidateRank = NETEASE_QUALITY_LADDER.indexOf(candidateQuality)
    val currentRank = NETEASE_QUALITY_LADDER.indexOf(currentQuality)
    if (candidateRank != currentRank) return candidateRank < currentRank
    return candidate.bitrate > current.bitrate
}

/**
 * 取流尝试的档位序列：从歌曲标注的最高档开始逐级下探到 exhigh。
 * 不能只试两三档：eapi v1 对无权限档位经常直接返回空地址，
 * 一路下探才能让 VIP 拿到无损/Hi-Res，SVIP 拿到母带/沉浸环绕。
 */
internal fun neteaseLevelCandidates(songLevel: String): List<String> {
    val start = when (songLevel.trim().lowercase()) {
        "jymaster", "jm" -> 0
        "sky", "sk" -> 1
        "jyeffect", "je" -> 2
        "hires", "hr" -> 3
        "lossless", "sq", "cd" -> 4
        "exhigh", "higher", "hq", "standard", "std" -> NETEASE_LEVEL_ORDER.lastIndex
        else -> 0
    }
    return NETEASE_LEVEL_ORDER.subList(start, NETEASE_LEVEL_ORDER.size)
}

/**
 * 会员产品与等级的兜底判断。vipType 是十进制位标记：
 * 个位=音乐包，十位=黑胶VIP，百位=黑胶SVIP（如 10/11 是黑胶VIP，110 是黑胶SVIP）。
 */
internal fun neteaseVipLabel(vipType: Int): String? = when {
    vipType <= 0 -> null
    vipType / 100 % 10 > 0 -> "黑胶SVIP"
    vipType / 10 % 10 > 0 -> "黑胶VIP"
    else -> "会员"
}

/**
 * 从 vip/info 的 data 里取会员产品与等级，例如“黑胶SVIP V7”“黑胶VIP V6”“音乐包 V3”。
 * redplus 对应黑胶SVIP，associator 对应黑胶VIP，musicPackage 对应音乐包。
 */
internal fun neteaseMembershipLabel(vip: JsonObject?, now: Long = System.currentTimeMillis()): String? {
    vip ?: return null
    fun intField(key: String): Int = vip[key]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
    // 未开通的产品是 null，不能直接用 jsonObject 强转
    fun packageOf(key: String): JsonObject? = vip[key] as? JsonObject
    fun active(pkg: JsonObject?): Boolean {
        pkg ?: return false
        val code = pkg["vipCode"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        val expire = pkg["expireTime"]?.jsonPrimitive?.content?.toLongOrNull() ?: 0L
        val level = pkg["vipLevel"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0
        return code > 0 && (expire > now || (expire == 0L && level > 0))
    }
    val redVipLevel = intField("redVipLevel")
    val (name, level) = when {
        active(packageOf("redplus")) -> "黑胶SVIP" to (packageOf("redplus")?.levelValue() ?: 0)
        active(packageOf("associator")) -> "黑胶VIP" to (packageOf("associator")?.levelValue() ?: 0)
        active(packageOf("musicPackage")) -> "音乐包" to (packageOf("musicPackage")?.levelValue() ?: 0)
        else -> return null
    }
    val resolvedLevel = level.takeIf { it > 0 } ?: redVipLevel
    return if (resolvedLevel > 0) "$name V$resolvedLevel" else name
}

private fun JsonObject.levelValue(): Int =
    this["vipLevel"]?.jsonPrimitive?.content?.toIntOrNull() ?: 0

@Serializable
private data class NeteaseSearchResponse(val result: NeteaseSearchResult? = null)

@Serializable
private data class NeteaseSearchResult(
    val songs: List<NeteaseSearchSong> = emptyList(),
    val playlists: List<NeteaseSearchPlaylist> = emptyList(),
    val albums: List<NeteaseSearchAlbum> = emptyList(),
    val artists: List<NeteaseSearchArtist> = emptyList(),
)

@Serializable
private data class NeteaseSearchArtist(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val alias: List<String> = emptyList(),
    val albumSize: Int = 0,
    val musicSize: Int = 0,
)

@Serializable
private data class NeteaseArtistSongsResponse(
    val code: Int = 0,
    val more: Boolean = false,
    val songs: List<NeteaseArtistSongRef> = emptyList(),
)

@Serializable
private data class NeteaseArtistSongRef(val id: Long = 0)

@Serializable
private data class NeteaseSearchSong(
    val id: Long = 0,
    val name: String = "",
    val ar: List<NeteaseArtist> = emptyList(),
    val al: NeteaseAlbum = NeteaseAlbum(),
    val dt: Int = 0,
    val fee: Int = 0,
    val privilege: NeteasePrivilege = NeteasePrivilege(),
    val h: NeteaseSize = NeteaseSize(),
    val m: NeteaseSize = NeteaseSize(),
    val l: NeteaseSize = NeteaseSize(),
)

@Serializable
private data class NeteaseArtist(val name: String = "", val id: Long = 0)

@Serializable
private data class NeteaseArtistDetailResponse(
    val code: Int = 0,
    val artist: NeteaseArtistInfo? = null,
    val hotSongs: List<NeteaseSearchSong> = emptyList(),
    val more: Boolean = false,
)

@Serializable
private data class NeteaseArtistInfo(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val img1v1Url: String = "",
    val briefDesc: String = "",
    val trans: String = "",
    val alias: List<String> = emptyList(),
    val musicSize: Int = 0,
    val albumSize: Int = 0,
    val mvSize: Int = 0,
)

@Serializable
private data class NeteaseArtistAlbumsResponse(
    val code: Int = 0,
    val artist: NeteaseArtistInfo? = null,
    val hotAlbums: List<NeteaseArtistAlbum> = emptyList(),
    val more: Boolean = false,
)

@Serializable
private data class NeteaseArtistAlbum(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val size: Int = 0,
    val company: String = "",
    val description: String = "",
    val briefDesc: String = "",
    val publishTime: Long = 0,
    val type: String = "",
    val subType: String = "",
    val artist: NeteaseArtist = NeteaseArtist(),
    val artists: List<NeteaseArtist> = emptyList(),
)

@Serializable
private data class NeteaseAlbum(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
)

@Serializable
private data class NeteasePrivilege(
    val id: Long = 0,
    val fl: Int = 0,
    val pl: Int = 0,
    val fee: Int = 0,
    @SerialName("maxBrLevel") val maxbrLevel: String = "",
    @SerialName("maxbrLevel") val maxbrLevelLegacy: String = "",
    @SerialName("playMaxBrLevel") val playMaxBrLevel: String = "",
    @SerialName("plLevel") val plLevel: String = "",
)

private fun NeteasePrivilege.bestLevel(): String =
    maxbrLevel.ifBlank { maxbrLevelLegacy }.ifBlank { plLevel }

@Serializable
private data class NeteaseSize(val size: Long = 0)

@Serializable
private data class NeteaseCreator(
    val nickname: String = "",
    val userId: Long = 0,
)

@Serializable
private data class NeteaseSearchPlaylist(
    val id: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
    val creator: NeteaseCreator = NeteaseCreator(),
    val trackCount: Int = 0,
    val playCount: Double = 0.0,
    val description: String = "",
)

@Serializable
private data class NeteaseSearchAlbum(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val size: Int = 0,
    val company: String = "",
    val description: String = "",
    val briefDesc: String = "",
    val publishTime: Long = 0,
    val artist: NeteaseArtist = NeteaseArtist(),
    val artists: List<NeteaseArtist> = emptyList(),
)

@Serializable
private data class NeteaseRadioResponse(
    val code: Int = 0,
    val data: List<NeteaseRadioSong> = emptyList(),
)

@Serializable
private data class NeteaseRadioSong(
    val id: Long = 0,
    val name: String = "",
    val artists: List<NeteaseArtist> = emptyList(),
    val album: NeteaseRadioAlbum = NeteaseRadioAlbum(),
    val duration: Long = 0,
    val privilege: NeteasePrivilege = NeteasePrivilege(),
)

@Serializable
private data class NeteaseRadioAlbum(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val blurPicUrl: String = "",
)

@Serializable
private data class NeteaseSongDetailResponse(
    val songs: List<NeteaseDetailSong> = emptyList(),
    val privileges: List<NeteasePrivilege> = emptyList(),
)

@Serializable
private data class NeteaseDetailSong(
    val id: Long = 0,
    val name: String = "",
    val ar: List<NeteaseArtist> = emptyList(),
    val al: NeteaseAlbum = NeteaseAlbum(),
    val dt: Int = 0,
    /** 专辑里的第几轨、第几张碟（cd 是字符串，常见 "01"）。 */
    val no: Int = 0,
    val cd: String = "",
    val privilege: NeteasePrivilege = NeteasePrivilege(),
)

@Serializable
private data class NeteasePlaylistResponse(val code: Int = 0, val playlist: NeteasePlaylistDetail? = null)

@Serializable
private data class NeteasePlaylistDetail(
    val id: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
    val description: String = "",
    val playCount: Long = 0,
    val trackCount: Int = 0,
    val creator: NeteaseCreator = NeteaseCreator(),
    val trackIds: List<NeteaseTrackId> = emptyList(),
    /** 5 = 我喜欢的音乐等特殊歌单，不能按普通歌单加删。 */
    val specialType: Int = 0,
)

@Serializable
private data class NeteaseTrackId(val id: Long = 0)

@Serializable
private data class NeteasePlaylistListResponse(
    val code: Int = 0,
    val playlists: List<NeteaseSearchPlaylist> = emptyList(),
)

@Serializable
private data class NeteaseRecommendedResponse(
    val code: Int = 0,
    val result: List<NeteaseRecommended> = emptyList(),
)

@Serializable
private data class NeteaseRecommended(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val playCount: Double = 0.0,
    val trackCount: Int = 0,
    val copywriter: String = "",
    val alg: String = "",
)

@Serializable
private data class NeteaseCategoryResponse(
    val code: Int = 0,
    val categories: Map<String, String> = emptyMap(),
    val all: NeteaseCategoryAll = NeteaseCategoryAll(),
    val sub: List<NeteaseCategorySub> = emptyList(),
)

@Serializable
private data class NeteaseCategoryAll(
    val name: String = "",
    val hot: Boolean = false,
    val resourceCount: Int = 0,
)

@Serializable
private data class NeteaseCategorySub(
    val name: String = "",
    val category: Int = 0,
    val hot: Boolean = false,
    val resourceCount: Int = 0,
)

@Serializable
private data class NeteaseUserPlaylistResponse(
    val code: Int = 0,
    val playlist: List<NeteaseUserPlaylistItem> = emptyList(),
)

@Serializable
private data class NeteaseUserPlaylistItem(
    val id: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
    val trackCount: Int = 0,
    val playCount: Double = 0.0,
    val description: String = "",
    val subscribed: Boolean = false,
    val specialType: Int = 0,
    val creator: NeteaseCreator = NeteaseCreator(),
)

@Serializable
private data class NeteaseAlbumResponse(
    val code: Int = 0,
    val album: NeteaseAlbumDetail? = null,
    val songs: List<NeteaseAlbumSong> = emptyList(),
)

@Serializable
private data class NeteaseAlbumDetail(
    val id: Long = 0,
    val name: String = "",
    val picUrl: String = "",
    val size: Int = 0,
    val company: String = "",
    val description: String = "",
    val briefDesc: String = "",
    val publishTime: Long = 0,
    val artist: NeteaseArtist = NeteaseArtist(),
    val artists: List<NeteaseArtist> = emptyList(),
    val type: String = "",
    val subType: String = "",
)

@Serializable
private data class NeteaseAlbumSong(
    val id: Long = 0,
    val name: String = "",
    val ar: List<NeteaseArtist> = emptyList(),
    val al: NeteaseAlbum = NeteaseAlbum(),
    val dt: Int = 0,
    val no: Int = 0,
    val cd: String = "",
    val fee: Int = 0,
    val privilege: NeteasePrivilege = NeteasePrivilege(),
    val h: NeteaseSize = NeteaseSize(),
    val m: NeteaseSize = NeteaseSize(),
    val l: NeteaseSize = NeteaseSize(),
)

@Serializable
private data class NeteaseTopListResponse(
    val code: Int = 0,
    val list: List<NeteaseTopList> = emptyList(),
)

@Serializable
private data class NeteaseTopList(
    val id: Long = 0,
    val name: String = "",
    val coverImgUrl: String = "",
    val description: String = "",
    val updateFrequency: String = "",
    val trackCount: Int = 0,
    val playCount: Long = 0,
    @SerialName("ToplistType") val toplistType: String = "",
    val trackUpdateTime: Long = 0,
)

@Serializable
private data class NeteaseDownloadResponse(val data: List<NeteaseDownloadData> = emptyList())

@Serializable
internal data class NeteaseDownloadData(
    val url: String = "",
    val code: Int = 0,
    val br: Int = 0,
    val type: String = "",
    val level: String = "",
    val gain: Double? = null,
    val peak: Double? = null,
    val closedGain: Double? = null,
    val closedPeak: Double? = null,
    val freeTrialInfo: NeteaseFreeTrialInfo? = null,
) {
    /** freeTrialInfo 出现即试听片段：地址能播但只有片段（会员曲未购时返回）。 */
    val preview: Boolean get() = freeTrialInfo != null
}

@Serializable
internal data class NeteaseFreeTrialInfo(val start: Long = 0, val end: Long = 0)

// 网易逐字歌词（YRC）：行 `[行起毫秒,行时长毫秒]`，词 `(词起毫秒,词时长毫秒,0)词`，
// 时间轴均为绝对毫秒。行/词格式与 QQ QRC 同源，移植自 third_party/music-lib lyrics.ParseYRC。
private val NETEASE_YRC_LINE = Regex("""^\[(\d+),(\d+)](.*)$""")
private val NETEASE_YRC_WORD = Regex("""(?:\[\d+,\d+])?\((\d+),(\d+)(?:,\d+)?\)([^(\[]*)""")

/** YRC 转成带 `<mm:ss.SSS>` 逐字标签的增强 LRC；没有可识别的行时返回空串，由调用方回退普通 LRC。 */
internal fun convertYrcToLrc(raw: String): String {
    if (raw.isBlank()) return ""
    val builder = StringBuilder()
    raw.split('\n').forEach { rawLine ->
        val line = rawLine.trim()
        val match = NETEASE_YRC_LINE.find(line) ?: return@forEach
        val start = match.groupValues[1].toIntOrNull() ?: 0
        val content = match.groupValues[3]
        builder.append('[').append(formatYrcTime(start)).append(']')
        var words = 0
        for (wordMatch in NETEASE_YRC_WORD.findAll(content)) {
            val wordStart = wordMatch.groupValues[1].toIntOrNull() ?: 0
            val duration = wordMatch.groupValues[2].toIntOrNull() ?: 0
            val text = wordMatch.groupValues[3]
            if (text.isEmpty()) continue
            builder.append('<').append(formatYrcTime(wordStart)).append('>').append(text)
            if (duration > 0) builder.append("</").append(formatYrcTime(wordStart + duration)).append('>')
            words++
        }
        if (words == 0 && content.isNotBlank()) builder.append(content.trim())
        builder.append('\n')
    }
    return builder.toString().trimEnd('\n')
}

private fun formatYrcTime(milliseconds: Int): String {
    val ms = milliseconds.coerceAtLeast(0)
    return String.format(Locale.ROOT, "%02d:%02d.%03d", ms / 60000, (ms % 60000) / 1000, ms % 1000)
}

private val LYRIC_LAYER_TIME = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
private val LYRIC_LAYER_TAG = Regex("""</?\d{1,3}:\d{1,2}(?:[.:]\d{1,3})?>""")

/**
 * 把翻译、罗马音按行时间叠到原文后面，同一时间戳连续排列，解析层会再把它们并回一句。
 * YRC 的行起始时间和 LRC/翻译层不是同一条时间轴，所以优先用 [reference]（同一次接口返回的 LRC）
 * 按行顺序给每句原文找对应时间，再取翻译；没有 [reference] 或行数对不上时才退回时间戳匹配。
 */
internal fun mergeLyricLayers(
    original: String,
    translation: String = "",
    romaji: String = "",
    reference: String = "",
): String {
    val roman = parseLyricLayer(romaji)
    val trans = parseLyricLayer(translation)
    if (roman.isEmpty() && trans.isEmpty()) return original
    val originalTimes = parseLayerLineTimes(original)
    val referenceTimes = parseLayerLineTimes(reference)
    val anchors = alignLayerTimes(originalTimes, referenceTimes)
    // 翻译层和 LRC 同一时间轴；罗马音在部分 YRC 歌曲里仍跟着 YRC 时间，不能一律用 LRC 对齐。
    val layers = listOf(
        MergeLayer(roman, anchors != null && roman.timelineMatches(referenceTimes) >= roman.timelineMatches(originalTimes)),
        MergeLayer(trans, anchors != null && trans.timelineMatches(referenceTimes) >= trans.timelineMatches(originalTimes)),
    )
    // 不跟参考 LRC 的层按原文时间单调配对一次：同一句译文只能用给一行，缺句时后面的译文不会整体提前。
    for (layer in layers) {
        if (!layer.anchored) layer.matches = matchLayerTimes(originalTimes, layer.times, LAYER_TIME_TOLERANCE_MS)
    }
    var anchorIndex = 0
    var textIndex = 0
    val out = StringBuilder()
    original.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEach
        val times = LYRIC_LAYER_TIME.findAll(trimmed).toList()
        if (times.isEmpty()) {
            out.append(trimmed).append('\n')
            return@forEach
        }
        val text = LYRIC_LAYER_TIME.replace(trimmed, "").trim()
        val hasText = LYRIC_LAYER_TAG.replace(text, "").trim().isNotEmpty()
        for (match in times) {
            val time = parseLayerTime(match)
            val anchor = if (hasText) anchors?.getOrNull(anchorIndex++) ?: -1L else -1L
            out.append('[').append(formatYrcTime(time.toInt())).append(']').append(text).append('\n')
            if (!hasText) continue
            val roman = layers[0].pick(time, anchor, textIndex)?.takeUnless { it == text }
            val trans = layers[1].pick(time, anchor, textIndex)?.takeUnless { it == text || it == roman }
            if (trans != null) {
                if (roman != null) out.append('[').append(formatYrcTime(time.toInt())).append(']').append(roman).append('\n')
                out.append('[').append(formatYrcTime(time.toInt())).append(']').append(trans).append('\n')
            } else if (roman != null) {
                out.append('[').append(formatYrcTime(time.toInt())).append(']').append(roman).append('\n')
                // 解析层把同时间戳的两行当成「原文 + 译文」；只有音译时补一行与原文相同的占位，
                // 否则音译会被误当成译文显示。三层时中间那行才是音译（见 LyricsParser.mergeLayers）。
                out.append('[').append(formatYrcTime(time.toInt())).append(']').append(text).append('\n')
            }
            textIndex++
        }
    }
    return out.toString().trimEnd('\n')
}

/** 一层翻译/音译：原样保留时间到文本的映射，并按时间排序供单调配对使用。 */
private class MergeLayer(val values: Map<Long, String>, val anchored: Boolean) {
    val times: List<Long> = values.keys.sorted()
    val valuesByIndex: List<String> = times.map { values.getValue(it) }
    /** 非 anchored 层用；与 [times] 等长，-1 表示这句没有可信翻译。anchored 层走参考 LRC 的时间，不填这张表。 */
    var matches: IntArray? = null

    /**
     * 取这一行对应的层文本：有参考 LRC 时按锚点时间取；锚点缺失时退回原文时间附近找最近一条；
     * 没有参考 LRC 时用预先算好的单调配对结果，保证同一句译文只给一行。
     */
    fun pick(timeMs: Long, anchor: Long, textIndex: Int): String? = when {
        anchored && anchor >= 0L -> values.at(anchor, LAYER_ANCHOR_TOLERANCE_MS)
        anchored -> values.at(timeMs, LAYER_TIME_TOLERANCE_MS)
        else -> {
            val hit = matches?.getOrNull(textIndex) ?: -1
            if (hit >= 0) valuesByIndex.getOrNull(hit) else null
        }
    }
}

/** 每一条非空歌词行的时间（多时间戳行按出现顺序展开），用于按行对齐 YRC 与 LRC。 */
private fun parseLayerLineTimes(raw: String): List<Long> {
    if (raw.isBlank()) return emptyList()
    val out = ArrayList<Long>()
    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        val times = LYRIC_LAYER_TIME.findAll(trimmed).toList()
        if (times.isEmpty()) return@forEach
        val text = LYRIC_LAYER_TAG.replace(LYRIC_LAYER_TIME.replace(trimmed, ""), "").trim()
        if (text.isEmpty()) return@forEach
        times.forEach { out += parseLayerTime(it) }
    }
    return out
}

/**
 * 按行顺序把原文对齐到参考 LRC：行数相同直接一一对应；不同时用最小时间差对齐，
 * 多出来的行按 [LAYER_ALIGN_GAP_MS] 的代价跳过。返回每条原文对应的时间，-1 表示没有对应行。
 */
private fun alignLayerTimes(original: List<Long>, reference: List<Long>): List<Long>? {
    if (original.isEmpty() || reference.isEmpty()) return null
    if (original.size == reference.size) return reference
    val n = original.size
    val m = reference.size
    val dp = Array(n + 1) { LongArray(m + 1) { Long.MAX_VALUE / 4 } }
    dp[0][0] = 0L
    for (i in 0..n) {
        for (j in 0..m) {
            if (i == 0 && j == 0) continue
            var best = Long.MAX_VALUE / 4
            if (i > 0 && j > 0) {
                best = minOf(best, dp[i - 1][j - 1] + kotlin.math.abs(original[i - 1] - reference[j - 1]))
            }
            if (i > 0) best = minOf(best, dp[i - 1][j] + LAYER_ALIGN_GAP_MS)
            if (j > 0) best = minOf(best, dp[i][j - 1] + LAYER_ALIGN_GAP_MS)
            dp[i][j] = best
        }
    }
    val out = LongArray(n) { -1L }
    var i = n
    var j = m
    while (i > 0 || j > 0) {
        val diagonal = if (i > 0 && j > 0) {
            dp[i - 1][j - 1] + kotlin.math.abs(original[i - 1] - reference[j - 1])
        } else {
            Long.MAX_VALUE / 4
        }
        when {
            i > 0 && j > 0 && dp[i][j] == diagonal -> {
                out[i - 1] = reference[j - 1]
                i--
                j--
            }
            i > 0 && dp[i][j] == dp[i - 1][j] + LAYER_ALIGN_GAP_MS -> i--
            else -> j--
        }
    }
    return out.toList()
}

private const val LAYER_ALIGN_GAP_MS = 1_500L
private const val LAYER_ANCHOR_TOLERANCE_MS = 50L
private const val LAYER_TIME_TOLERANCE_MS = 300L

/**
 * 按时间把一层单调配到原文：总时间差最小、每行最多用一次，差超过 [toleranceMs] 的不配。
 * 返回每条原文对应的层下标（-1 = 没有可靠对应）。
 * 不能对每一行各自「取最近」：相邻两句间隔小于容差时，同一句译文会被上下两行抢走，
 * 缺一句译文就会连带后面的行一起错位。
 */
internal fun matchLayerTimes(original: List<Long>, layer: List<Long>, toleranceMs: Long): IntArray {
    val n = original.size
    val m = layer.size
    val out = IntArray(n) { -1 }
    if (n == 0 || m == 0) return out
    val dp = Array(n + 1) { LongArray(m + 1) { Long.MAX_VALUE / 4 } }
    dp[0][0] = 0L
    for (i in 0..n) {
        for (j in 0..m) {
            if (i == 0 && j == 0) continue
            var best = Long.MAX_VALUE / 4
            if (i > 0) best = minOf(best, dp[i - 1][j] + LAYER_ALIGN_GAP_MS)
            if (j > 0) best = minOf(best, dp[i][j - 1] + LAYER_ALIGN_GAP_MS)
            if (i > 0 && j > 0) {
                val diff = kotlin.math.abs(original[i - 1] - layer[j - 1])
                if (diff <= toleranceMs) best = minOf(best, dp[i - 1][j - 1] + diff)
            }
            dp[i][j] = best
        }
    }
    var i = n
    var j = m
    while (i > 0 && j > 0) {
        val diff = kotlin.math.abs(original[i - 1] - layer[j - 1])
        when {
            diff <= toleranceMs && dp[i][j] == dp[i - 1][j - 1] + diff -> {
                out[i - 1] = j - 1
                i--
                j--
            }
            dp[i][j] == dp[i - 1][j] + LAYER_ALIGN_GAP_MS -> i--
            else -> j--
        }
    }
    return out
}

private fun parseLyricLayer(raw: String): Map<Long, String> {
    if (raw.isBlank()) return emptyMap()
    val out = LinkedHashMap<Long, String>()
    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        val first = LYRIC_LAYER_TIME.find(trimmed) ?: return@forEach
        // LRC 多时间戳行（[00:01][00:30]副歌）表示同一句在几处重复，每个时间戳都要展开，
        // 否则重复副歌只有第一处能配到译文。时间戳在行首连续，最后一个之后才是正文。
        val times = ArrayList<Long>(2)
        var cursor = first.range.first
        while (true) {
            val match = LYRIC_LAYER_TIME.matchAt(trimmed, cursor) ?: break
            times += parseLayerTime(match)
            cursor = match.range.last + 1
        }
        val text = LYRIC_LAYER_TAG.replace(trimmed.substring(cursor), "").trim()
        if (text.isEmpty()) return@forEach
        times.forEach { out[it] = text }
    }
    return out
}

private fun parseLayerTime(match: MatchResult): Long {
    val minutes = match.groupValues[1].toLongOrNull() ?: 0L
    val seconds = match.groupValues[2].toLongOrNull() ?: 0L
    val fraction = match.groupValues[3]
    val millis = when (fraction.length) {
        1 -> fraction.toLongOrNull()?.times(100) ?: 0L
        2 -> fraction.toLongOrNull()?.times(10) ?: 0L
        3 -> fraction.toLongOrNull() ?: 0L
        else -> 0L
    }
    return minutes * 60_000 + seconds * 1_000 + millis
}

/** 这一层有多少行能和给定时间轴对上，用来判断它跟的是 LRC 还是 YRC。 */
private fun Map<Long, String>.timelineMatches(times: List<Long>): Int {
    if (times.isEmpty() || isEmpty()) return 0
    var count = 0
    for (key in keys) {
        if (times.any { kotlin.math.abs(it - key) <= LAYER_ANCHOR_TOLERANCE_MS }) count++
    }
    return count
}

/** 精确时间取不到时允许一个很小的误差：翻译层和 LRC 是同一套时间轴。 */
private fun Map<Long, String>.at(timeMs: Long, toleranceMs: Long): String? {
    this[timeMs]?.let { return it }
    var best: String? = null
    var bestDelta = toleranceMs
    for ((key, value) in this) {
        val delta = kotlin.math.abs(key - timeMs)
        if (delta <= bestDelta) {
            bestDelta = delta
            best = value
        }
    }
    return best
}

@Serializable
private data class NeteaseLyricResponse(
    val code: Int = 0,
    val lrc: NeteaseLyric = NeteaseLyric(),
    val yrc: NeteaseLyric = NeteaseLyric(),
    val tlyric: NeteaseLyric = NeteaseLyric(),
    val romalrc: NeteaseLyric = NeteaseLyric(),
)

@Serializable
private data class NeteaseLyric(val lyric: String = "")
