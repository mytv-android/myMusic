package com.github.mytv.music.data.native

import com.github.mytv.music.data.AlbumDetail
import com.github.mytv.music.data.CollectionResult
import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.PlaylistCategory
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.TopList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.Locale

private val MIGU_INFO = ProviderInfo(
    id = "migu",
    name = "咪咕音乐",
    search = true,
    download = true,
    lyrics = true,
    parseSong = true,
    searchPlaylist = true,
    recommendedPlaylists = false,
    playlistSongs = true,
    parsePlaylist = true,
    searchAlbum = true,
    albumSongs = true,
    parseAlbum = true,
    userPlaylists = false,
    qrLogin = false,
    playlistCategories = true,
    topLists = true,
    topListSongs = true,
    hotSongs = true,
    listeningModes = true,
)

/** 版权号换歌每批的个数，和洛雪 createGetMusicInfosTask 一样。 */
internal const val RESOURCE_BATCH = 100
private const val RESOURCE_BATCH_TIMEOUT_MS = 10_000L

/** 去空、去重后按 [RESOURCE_BATCH] 个一批。 */
internal fun resourceBatches(ids: List<String>): List<List<String>> =
    ids.map { it.trim() }.filter { it.isNotEmpty() }.distinct().chunked(RESOURCE_BATCH)

class MiguProvider : BaseNativeProvider(MIGU_INFO) {
    private val json = NativeHttp.json
    /** 音质探测结果按 cookie 缓存：从高往低逐档取流，不能每次进设置页都重跑。 */
    private val availableQualityCache = java.util.concurrent.ConcurrentHashMap<String, List<AudioQualityOption>>()

    override val supportsSearchPagination: Boolean = true

    override suspend fun searchSongs(cookie: String, keyword: String): List<Song> =
        searchSongsInternal(cookie, keyword, 1, 10)

    override suspend fun searchSongsPage(cookie: String, keyword: String, page: Int, limit: Int): SongSearchPage {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val songs = searchSongsInternal(cookie, keyword, safePage, safeLimit)
        return SongSearchPage(songs, safePage, songs.size >= safeLimit)
    }

    private suspend fun searchSongsInternal(cookie: String, keyword: String, page: Int, limit: Int): List<Song> {
        val body = miguGet(
            SEARCH_URL,
            mapOf(
                "ua" to "Android_migu",
                "version" to "5.0.1",
                "text" to keyword,
                "pageNo" to page.toString(),
                "pageSize" to limit.toString(),
                "searchSwitch" to """{"song":1,"album":0,"singer":0,"tagSong":0,"mvSong":0,"songlist":0,"bestShow":1}""",
            ),
            cookie,
            sendCookie = false,
        )
        return json.decodeFromString<MiguSearchResponse>(body).songResultData.result.mapNotNull(::convertItem)
    }

    override suspend fun parseSong(cookie: String, link: String): Song {
        val contentId = SONG_LINK.find(link)?.groupValues?.getOrNull(1)
            ?: throw IllegalArgumentException("invalid migu link")
        val song = fetchSongDetail(cookie, contentId)
        val audio = runCatching { resolveMiguStream(cookie, song, AudioQuality.Auto) }.getOrNull()
        return if (audio != null) {
            song.copy(url = audio.url, ext = audio.ext, bitrate = audio.bitrate)
        } else {
            song
        }
    }

    override suspend fun downloadUrl(cookie: String, song: Song, quality: AudioQuality): String {
        if (song.source.isNotBlank() && song.source != "migu") throw IllegalArgumentException("source mismatch")
        return resolveMiguStream(cookie, song, quality).url
    }

    private suspend fun resolveMiguStream(cookie: String, song: Song, quality: AudioQuality): MiguAudioInfo =
        if (quality != AudioQuality.Auto) {
            downloadAtQuality(cookie, song, quality)
        } else {
            fetchBestMiguAudioInfo(cookie, song)
        }

    /** Auto 先把接口实际回来的档都收齐，再尝试把最佳地址改写到更高档；不能只看 URL 非空。 */
    private suspend fun fetchBestMiguAudioInfo(cookie: String, song: Song): MiguAudioInfo {
        val tones = MIGU_QUALITY_CANDIDATES.flatMap { it.tones }.distinct()
        var best: MiguAudioInfo? = null
        for (tone in tones) {
            val info = fetchMiguAudioInfo(cookie, song, tone) ?: continue
            if (info.preview) continue
            val current = best
            if (current == null || miguAudioInfoBetter(info, current)) best = info
        }
        val explicit = best ?: throw IllegalStateException("migu returned no full download quality")
        for (candidate in MIGU_QUALITY_CANDIDATES) {
            if (MIGU_QUALITY_LADDER.atLeast(explicit.quality, candidate.option.value)) break
            val rewritten = miguRewrittenToneUrl(explicit.url, candidate.tones.first()) ?: continue
            if (!miguDirectUrlPlayable(cookie, rewritten)) continue
            return miguAudioInfo(rewritten, candidate.tones.first(), bitrate = 0, preview = false)
                ?: continue
        }
        return explicit
    }

    override suspend fun accountInfo(cookie: String): AccountInfo? {
        if (cookie.isBlank()) return null
        val jar = parseCookie(cookie)
        var nickname = decodeCookieField(jar["migu_music_nickname"])
        var avatar = normalizeMiguAvatar(jar["migu_music_avatar"])
        if (nickname.isBlank()) {
            val info = runCatching { fetchMiguUserInfo(cookie) }.getOrNull()
            nickname = info?.first.orEmpty()
            avatar = avatar.ifBlank { info?.second.orEmpty() }
        }
        if (nickname.isBlank()) return null
        val platinum = jar["migu_music_platinum"].orEmpty() == "1"
        return AccountInfo(
            nickname = nickname,
            avatar = avatar,
            detail = if (platinum) "白金会员" else "",
        )
    }

    private suspend fun fetchMiguUserInfo(cookie: String): Pair<String, String>? {
        val body = miguGet(
            "https://music.migu.cn/v3/api/user/getUserInfo",
            mapOf("_" to System.currentTimeMillis().toString()),
            cookie,
            USER_AGENT,
            "https://music.migu.cn/",
        )
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        if (root["success"]?.jsonPrimitive?.content != "true") return null
        val user = ((root["data"] as? JsonObject)?.get("user") as? JsonObject) ?: return null
        val nickname = user["nickname"]?.jsonPrimitive?.content.orEmpty()
        val avatar = (user["avatar"] as? JsonObject)?.get("midAvatar")?.jsonPrimitive?.content.orEmpty()
        return nickname to normalizeMiguAvatar(avatar)
    }

    private fun parseCookie(cookie: String): Map<String, String> = buildMap {
        for (part in cookie.split(';')) {
            val trimmed = part.trim()
            val index = trimmed.indexOf('=')
            if (index <= 0) continue
            put(trimmed.substring(0, index).trim(), trimmed.substring(index + 1).trim())
        }
    }

    private fun decodeCookieField(value: String?): String {
        var text = value.orEmpty().trim()
        repeat(2) {
            text = runCatching { URLDecoder.decode(text, "UTF-8") }.getOrDefault(text)
        }
        return text
    }

    private fun normalizeMiguAvatar(value: String?): String {
        var url = decodeCookieField(value)
        if (url.startsWith("//")) url = "https:$url"
        return url
    }

    override suspend fun lyrics(cookie: String, song: Song): String {
        if (song.source != "migu") throw IllegalArgumentException("source mismatch")
        val contentId = song.extra["content_id"]?.takeIf { it.isNotBlank() }
            ?: song.id.split("|").firstOrNull().orEmpty()
        if (contentId.isBlank()) throw IllegalStateException("invalid migu song id")
        val body = miguGet(
            RESOURCE_INFO_URL,
            mapOf("resourceId" to contentId, "resourceType" to "2"),
            cookie,
            sendCookie = false,
        )
        val resource = json.decodeFromString<MiguLyricResponse>(body).resource.firstOrNull()
            ?: throw IllegalStateException("resource info not found")
        val lyricUrl = resource.lrcUrl.ifBlank { resource.lyricUrl }
        if (lyricUrl.isBlank()) throw IllegalStateException("lyric url not found")
        val lrc = NativeHttp.get(
            lyricUrl.replaceFirst("http://", "https://"),
            headers = mapOf("Referer" to "https://y.migu.cn/"),
            cookie = "",
            userAgent = MIGU_LYRIC_USER_AGENT,
        )
        // 翻译是单独一份同时间轴的 LRC（trcUrl），咪咕不会把它并进 lrcUrl
        if (resource.trcUrl.isBlank()) return lrc
        val trc = runCatching {
            NativeHttp.get(
                resource.trcUrl.replaceFirst("http://", "https://"),
                headers = mapOf("Referer" to "https://y.migu.cn/"),
                cookie = cookie,
                userAgent = MIGU_LYRIC_USER_AGENT,
            )
        }.getOrNull().orEmpty()
        if (trc.isBlank()) return lrc
        return mergeLyricLayers(original = lrc, translation = dropMiguLyricMeta(trc))
    }

    /**
     * 咪咕的译文文件开头也有一份「歌曲名 / 歌手名 / 作词 / 作曲」，时间挤在 00:00.00，
     * 和原词那几行（00:00.03~08）错位，合并后会把这几个标题行对到一起。
     * 译文只留正文。
     */
    internal fun dropMiguLyricMeta(lrc: String): String =
        lrc.lineSequence()
            .filterNot { line ->
                MIGU_LYRIC_META_PREFIXES.any { prefix -> line.substringAfter(']').trim().startsWith(prefix) }
            }
            .joinToString("\n")

    override suspend fun searchPlaylists(cookie: String, keyword: String): List<Playlist> =
        searchMiguPlaylists(cookie, keyword, 1, 10)

    override suspend fun playlistSongs(cookie: String, id: String): List<Song> {
        val playlistId = id.trim()
        if (playlistId.isBlank()) throw IllegalArgumentException("playlist id is empty")
        val songs = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        var page = 1
        while (page <= 20) {
            val body = miguGet(
                PLAYLIST_SONGS_URL,
                mapOf("pageNo" to page.toString(), "pageSize" to "50", "playlistId" to playlistId),
                cookie,
                sendCookie = false,
            )
            val response = json.decodeFromString<MiguSongsPageResponse>(body)
            if (response.code.isNotBlank() && response.code != "000000") {
                throw IllegalStateException("migu api error: ${response.info} (code ${response.code})")
            }
            if (response.data.songList.isEmpty()) break
            val before = songs.size
            response.data.songList.forEach { item ->
                val song = convertItem(item) ?: return@forEach
                val key = song.extra["content_id"].orEmpty().ifBlank { item.contentId }.ifBlank { song.id }.ifBlank { "${song.name}|${song.artist}" }
                if (seen.add(key)) songs += song
            }
            if (response.data.songList.size < 50 || songs.size == before) break
            if (response.data.totalCount > 0 && songs.size >= response.data.totalCount) break
            page += 1
        }
        if (songs.isEmpty()) throw IllegalStateException("playlist has no playable songs")
        return songs
    }

    override suspend fun parsePlaylist(cookie: String, link: String): CollectionResult {
        val id = PLAYLIST_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(link)?.groupValues?.getOrNull(1)
        } ?: link.takeIf { it.isNotBlank() && !it.contains("/") }
        ?: throw IllegalArgumentException("invalid migu playlist link")
        return fetchPlaylistDetail(cookie, id)
    }

    override suspend fun searchAlbums(cookie: String, keyword: String): List<Playlist> {
        val body = miguGet(
            SEARCH_URL,
            mapOf(
                "ua" to "Android_migu",
                "version" to "5.0.1",
                "text" to keyword,
                "pageNo" to "1",
                "pageSize" to "10",
                "searchSwitch" to """{"song":0,"album":1,"singer":0,"tagSong":0,"mvSong":0,"songlist":0,"bestShow":1}""",
            ),
            cookie,
            sendCookie = false,
        )
        return json.decodeFromString<MiguAlbumSearchResponse>(body).albumResultData.result.mapNotNull { item ->
            val id = item.id.trim()
            if (id.isBlank()) return@mapNotNull null
            Playlist(
                id = id,
                name = item.name.trim(),
                cover = pickImage(item.imgItems),
                creator = item.singer.trim(),
                description = item.desc.trim().ifBlank { item.publishDate.trim() },
                source = "migu",
                link = miguAlbumLink(id),
                extra = mapOf(
                    "type" to "album",
                    "album_id" to id,
                    "resource_type" to item.resourceType.trim().ifBlank { "2003" },
                    "publish_date" to item.publishDate.trim(),
                ),
            )
        }.ifEmpty { throw IllegalStateException("no albums found") }
    }

    override suspend fun albumSongs(cookie: String, id: String): List<Song> =
        fetchAlbumSongs(cookie, id).first

    /** 专辑页要头部资料，走 parseAlbum 用的那条详情链路（多一次资源信息请求）。 */
    override suspend fun albumDetail(cookie: String, id: String): AlbumDetail {
        val result = fetchAlbumDetail(cookie, id)
        return AlbumDetail(result.item.toLooseAlbumSummary(), result.songs)
    }

    override suspend fun parseAlbum(cookie: String, link: String): CollectionResult {
        val id = ALBUM_PATTERNS.firstNotNullOfOrNull { pattern ->
            pattern.find(link)?.groupValues?.getOrNull(1)
        } ?: throw IllegalArgumentException("invalid migu album link")
        return fetchAlbumDetail(cookie, id)
    }

    override suspend fun categories(cookie: String): List<PlaylistCategory> {
        val result = mutableListOf(
            PlaylistCategory(id = "", name = "全部", group = "全部", source = "migu")
        )
        CATEGORY_KEYWORDS.forEach { item ->
            result += PlaylistCategory(
                id = item.first,
                name = item.first,
                group = item.second,
                source = "migu",
                hot = item.third,
            )
        }
        return result
    }

    override suspend fun categoryPlaylists(cookie: String, id: String, page: Int, limit: Int): List<Playlist> {
        val category = id.trim().ifBlank { "华语" }
        val playlists = searchMiguPlaylists(cookie, category, page.coerceAtLeast(1), limit.coerceAtLeast(1))
        if (playlists.isEmpty()) throw IllegalStateException("no category playlists found")
        return playlists.map { it.copy(extra = it.extra + ("category_id" to category)) }
    }

    override suspend fun topLists(cookie: String): List<TopList> {
        val errors = mutableListOf<String>()
        for (endpoint in TOP_LIST_INDEX_APIS) {
            val body = runCatching { miguGet(endpoint, emptyMap(), cookie, sendCookie = false) }.getOrElse {
                errors += it.message.orEmpty()
                continue
            }
            val response = runCatching { json.decodeFromString<MiguRankIndexResponse>(body) }.getOrElse {
                errors += it.message.orEmpty()
                continue
            }
            if (response.code.isNotBlank() && response.code != "000000") {
                errors += response.info.ifBlank { response.code }
                continue
            }
            val seen = mutableSetOf<String>()
            val lists = response.data.contents.flatMap { group ->
                val groupName = group.style.trim().ifBlank { "咪咕榜单" }
                group.contents.mapNotNull { item ->
                    val rankId = item.rankId.trim()
                    val name = item.rankName.trim()
                    if (rankId.isBlank() || name.isBlank() || !seen.add(rankId)) return@mapNotNull null
                    TopList(
                        id = rankId,
                        name = name,
                        cover = normalizeImage(item.imageUrl),
                        description = "咪咕音乐 · $groupName",
                        source = "migu",
                        link = "https://music.migu.cn/v5/#/rankDetail?id=$rankId&playlistType=charts",
                        extra = mapOf(
                            "rank_id" to kotlinx.serialization.json.JsonPrimitive(rankId),
                            "group" to kotlinx.serialization.json.JsonPrimitive(groupName),
                            "toplist_type" to kotlinx.serialization.json.JsonPrimitive("rank"),
                        ),
                    )
                }
            }
            if (lists.isNotEmpty()) return lists
            errors += "migu toplist index is empty"
        }
        throw IllegalStateException("migu toplist failed: ${errors.joinToString("; fallback: ")}")
    }

    override suspend fun topListSongs(cookie: String, id: String): List<Song> =
        fetchTopListSongs(cookie, id, 0)

    override suspend fun hotSongs(cookie: String, limit: Int): List<Song> {
        val safeLimit = when {
            limit <= 0 -> 50
            limit > 50 -> 50
            else -> limit
        }
        return fetchTopListSongs(cookie, HOT_SONG_TOP_LIST_ID, safeLimit)
    }

    /** 畅听页：上半是听歌模式，下半是场景选择，都是服务端算出来的推荐入口。 */
    override suspend fun listeningModes(cookie: String): List<ListeningMode> {
        val body = miguGet(
            LISTEN_FREELY_TAB_URL,
            emptyMap(),
            cookie,
            userAgent = ANDROID_UA,
            referer = "https://music.migu.cn/",
        )
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull()
            ?: throw IllegalStateException("咪咕听歌模式返回了无法解析的内容")
        val blocks = root["data"] as? JsonArray ?: throw IllegalStateException("咪咕听歌模式没有数据")
        val modes = mutableListOf<ListeningMode>()
        blocks.forEach { blockElement ->
            val block = blockElement as? JsonObject ?: return@forEach
            val groupName = block.stringOrEmpty("title").ifBlank { "听歌模式" }
            val entries = block["content"] as? JsonArray ?: return@forEach
            entries.forEach { entryElement ->
                val entry = entryElement as? JsonObject ?: return@forEach
                val modelId = entry.stringOrEmpty("modelId").trim()
                val name = entry.stringOrEmpty("title").trim()
                if (modelId.isEmpty() || name.isEmpty()) return@forEach
                modes += ListeningMode(
                    id = "model:$modelId",
                    name = name,
                    cover = entry.stringOrEmpty("img").trim(),
                    subtitle = entry.stringOrEmpty("subTitle").trim(),
                    source = info.id,
                    group = groupName,
                    extra = mapOf("model_id" to modelId),
                )
            }
        }
        if (modes.isEmpty()) throw IllegalStateException("咪咕暂时没有可用的听歌模式")
        return modes
    }

    /** 每次 5 首；未登录时服务端只回空壳，按需要登录提示。 */
    override suspend fun listeningModeSongs(cookie: String, mode: ListeningMode): List<Song> {
        val modelId = mode.extra["model_id"]?.trim()?.takeIf { it.all { ch -> ch in '0'..'9' } }
            ?: mode.id.substringAfter(':').takeIf { it.all { ch -> ch in '0'..'9' } }
            ?: throw IllegalArgumentException("invalid migu listening mode: ${mode.id}")
        val body = miguGet(
            LISTEN_FREELY_SONG_URL,
            mapOf("modelId" to modelId),
            cookie,
            userAgent = ANDROID_UA,
            referer = "https://music.migu.cn/",
        )
        val songs = extractListenSongs(body)
        if (songs.isEmpty()) {
            throw IllegalStateException(if (cookie.isBlank()) "「${mode.name}」需要登录后播放" else "「${mode.name}」暂时没有歌曲")
        }
        return songs
    }

    /**
     * 畅听出歌的返回结构没有公开文档，按候选路径找歌曲数组；
     * 找不到时退回全树搜索，挑第一个看起来像歌曲列表的数组。
     */
    private fun extractListenSongs(body: String): List<Song> {
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return emptyList()
        if (root.stringOrEmpty("code").isNotBlank() && root.stringOrEmpty("code") != "000000") return emptyList()
        val data = root["data"] ?: return emptyList()
        val candidates = listOf("songList", "songs", "resourceList", "list", "songlist", "items")
        val lists = if (data is JsonObject) {
            candidates.mapNotNull { key -> data[key] as? JsonArray }
        } else if (data is JsonArray) {
            listOf(data)
        } else {
            emptyList()
        }
        val songs = lists.firstNotNullOfOrNull { array ->
            decodeListenArray(array).takeIf { it.isNotEmpty() }
        }
        if (songs != null) return songs
        return findSongArray(data)?.let(::decodeListenArray).orEmpty()
    }

    private fun decodeListenArray(array: JsonArray): List<Song> = array.mapNotNull { element ->
        (element as? JsonObject)?.let { item ->
            runCatching { json.decodeFromJsonElement<MiguSongItem>(item) }.getOrNull()
        }
    }.mapNotNull(::convertListenItem)

    /** 全树找第一个整组都是歌曲对象的数组。 */
    private fun findSongArray(element: JsonElement): JsonArray? {
        val array = element as? JsonArray
        if (array != null) {
            val objects = array.filterIsInstance<JsonObject>()
            val looksLikeSongs = objects.isNotEmpty() && objects.size == array.size && objects.all { item ->
                item.containsKey("contentId") || item.containsKey("songName") || item.containsKey("songId")
            }
            if (looksLikeSongs) return array
        }
        val children: List<JsonElement> = when (element) {
            is JsonObject -> element.values.toList()
            is JsonArray -> element.toList()
            else -> emptyList()
        }
        for (child in children) {
            findSongArray(child)?.let { return it }
        }
        return null
    }

    private fun JsonObject.stringOrEmpty(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()

    /** 畅听队列拿不到格式表，按默认 PQ 组装；播放地址在真正播放时再解析。 */
    private fun convertListenItem(item: MiguSongItem): Song? {
        val contentId = firstNonEmpty(item.contentId, item.copyrightId, item.id)
        val songName = firstNonEmpty(item.name, item.songName)
        if (contentId.isBlank() || songName.isBlank()) return null
        val albumName = item.albums.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: item.album
        val cover = normalizeImage(
            pickImage(item.imgItems).ifBlank { pickImage(item.albumImgs) }
                .ifBlank { item.img1 }.ifBlank { item.img2 }.ifBlank { item.img3 },
        )
        val extra = buildMap {
            put("content_id", contentId)
            put("resource_type", "2")
            put("format_type", "PQ")
            if (item.copyrightId.isNotBlank()) put("copyright_id", item.copyrightId)
            if (item.songId.isNotBlank()) put("song_id", item.songId)
            if (item.albumId.isNotBlank()) put("album_id", item.albumId)
        }
        return Song(
            id = "$contentId|2|PQ",
            name = songName,
            artist = collectArtistNames(item).joinToString(" / "),
            album = albumName,
            albumId = item.albumId.ifBlank { item.albums.firstOrNull()?.id.orEmpty() },
            duration = item.duration,
            source = info.id,
            cover = cover,
            link = "https://music.migu.cn/v3/music/song/$contentId",
            extra = extra,
        )
    }

    private suspend fun searchMiguPlaylists(cookie: String, keyword: String, page: Int, limit: Int): List<Playlist> {
        val body = miguGet(
            SEARCH_URL,
            mapOf(
                "ua" to "Android_migu",
                "version" to "5.0.1",
                "text" to keyword,
                "pageNo" to page.coerceAtLeast(1).toString(),
                "pageSize" to limit.coerceAtLeast(1).toString(),
                "searchSwitch" to """{"song":0,"album":0,"singer":0,"tagSong":0,"mvSong":0,"songlist":1,"bestShow":1}""",
            ),
            cookie,
            sendCookie = false,
        )
        return json.decodeFromString<MiguPlaylistSearchResponse>(body).songListResultData.result.mapNotNull { item ->
            val id = item.id.trim()
            val name = item.name.trim()
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            Playlist(
                id = id,
                name = name,
                cover = item.musicListPicUrl.trim().ifBlank { pickImage(item.imgItems) },
                trackCount = item.musicNum.toIntOrNull() ?: 0,
                playCount = item.playNum.toLongOrNull() ?: 0,
                creator = item.userName.trim().ifBlank { item.ownerName.trim() },
                source = "migu",
                link = miguPlaylistLink(id),
                extra = mapOf(
                    "type" to "playlist",
                    "playlist_id" to id,
                    "resource_type" to item.resourceType.trim().ifBlank { "2021" },
                ),
            )
        }
    }

    private suspend fun fetchPlaylistDetail(cookie: String, id: String): CollectionResult {
        val playlistId = id.trim()
        if (playlistId.isBlank()) throw IllegalArgumentException("playlist id is empty")
        val songs = playlistSongs(cookie, playlistId)
        val playlist = runCatching { fetchPlaylistInfo(cookie, playlistId) }.getOrElse {
            Playlist(
                id = playlistId,
                name = playlistId,
                trackCount = songs.size,
                source = "migu",
                link = miguPlaylistLink(playlistId),
                extra = mapOf("type" to "playlist", "playlist_id" to playlistId),
            )
        }.let { info ->
            info.copy(
                trackCount = if (info.trackCount > 0) info.trackCount else songs.size,
                cover = info.cover.ifBlank { songs.firstOrNull()?.cover.orEmpty() },
            )
        }
        return CollectionResult(playlist, songs)
    }

    private suspend fun fetchPlaylistInfo(cookie: String, id: String): Playlist {
        val body = miguGet(
            RESOURCE_INFO_URL,
            mapOf("needSimple" to "00", "resourceType" to "2021", "resourceId" to id),
            cookie,
            sendCookie = false,
        )
        val response = json.decodeFromString<MiguPlaylistInfoResponse>(body)
        if (response.code.isNotBlank() && response.code != "000000") {
            throw IllegalStateException("migu api error: ${response.info} (code ${response.code})")
        }
        val info = response.resource.firstOrNull() ?: throw IllegalStateException("migu playlist info not found")
        val playlistId = info.musicListId.trim().ifBlank { id }
        return Playlist(
            id = playlistId,
            name = info.title.trim().ifBlank { playlistId },
            cover = info.originalImgUrl.trim()
                .ifBlank { info.imgItem.img }
                .ifBlank { info.imgItem.webpImg }
                .ifBlank { info.imgItem.imgOri },
            trackCount = info.musicNum,
            playCount = info.opNumItem.playNum.toLong(),
            creator = info.ownerName,
            description = info.summary,
            source = "migu",
            link = miguPlaylistLink(playlistId),
            extra = mapOf(
                "type" to "playlist",
                "playlist_id" to playlistId,
                "resource_type" to info.resourceType.ifBlank { "2021" },
            ),
        )
    }

    private suspend fun fetchAlbumSongs(cookie: String, id: String): Pair<List<Song>, Int> {
        val albumId = id.trim()
        if (albumId.isBlank()) throw IllegalArgumentException("album id is empty")
        val songs = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        var total = 0
        var page = 1
        while (page <= 20) {
            val body = miguGet(
                ALBUM_SONGS_URL,
                mapOf("albumId" to albumId, "pageNo" to page.toString(), "pageSize" to "50"),
                cookie,
                sendCookie = false,
            )
            val response = json.decodeFromString<MiguSongsPageResponse>(body)
            if (response.code.isNotBlank() && response.code != "000000") {
                throw IllegalStateException("migu api error: ${response.info} (code ${response.code})")
            }
            if (total == 0) total = response.data.totalCount
            if (response.data.songList.isEmpty()) break
            val before = songs.size
            response.data.songList.forEach { item ->
                val song = convertItem(item) ?: return@forEach
                val key = song.extra["content_id"].orEmpty().ifBlank { item.contentId }.ifBlank { song.id }.ifBlank { "${song.name}|${song.artist}" }
                if (seen.add(key)) songs += song
            }
            if (response.data.songList.size < 50 || songs.size == before) break
            if (total > 0 && songs.size >= total) break
            page += 1
        }
        if (songs.isEmpty()) throw IllegalStateException("album has no playable songs")
        return songs to total
    }

    private suspend fun fetchAlbumDetail(cookie: String, id: String): CollectionResult {
        val albumId = id.trim()
        if (albumId.isBlank()) throw IllegalArgumentException("album id is empty")
        val (songs, total) = fetchAlbumSongs(cookie, albumId)
        val body = miguGet(
            RESOURCE_INFO_URL,
            mapOf("needSimple" to "00", "resourceType" to "2003", "resourceId" to albumId),
            cookie,
            sendCookie = false,
        )
        val response = json.decodeFromString<MiguAlbumInfoResponse>(body)
        if (response.code.isNotBlank() && response.code != "000000") {
            throw IllegalStateException("migu api error: ${response.info} (code ${response.code})")
        }
        val info = response.resource.firstOrNull() ?: throw IllegalStateException("album not found")
        val resolvedId = info.albumId.trim().ifBlank { albumId }
        val trackCount = info.totalCount.trim().toIntOrNull()?.takeIf { it > 0 }
            ?: total.takeIf { it > 0 }
            ?: songs.size
        val album = Playlist(
            id = resolvedId,
            name = info.title.trim(),
            cover = pickImage(info.imgItems),
            trackCount = trackCount,
            creator = info.singer.trim(),
            description = info.summary.trim(),
            source = "migu",
            link = miguAlbumLink(resolvedId),
            extra = mapOf(
                "type" to "album",
                "album_id" to resolvedId,
                "resource_type" to info.resourceType.trim().ifBlank { "2003" },
                "publish_time" to info.publishTime.trim(),
                "publish_date" to info.publishDate.trim(),
                "publish_corp" to info.publishCorp.trim(),
                "publish_company" to info.publishCompany.trim(),
                "album_alias" to info.albumAliasName.trim(),
                "album_class" to info.albumClass.trim(),
                "language" to info.language.trim(),
                "translate_name" to info.translateName.trim(),
            ),
        )
        return CollectionResult(album, songs)
    }

    private suspend fun fetchTopListSongs(cookie: String, id: String, limit: Int): List<Song> {
        val rankId = id.trim()
        if (rankId.isBlank()) throw IllegalArgumentException("migu toplist id is empty")
        if (!rankId.all { it.isDigit() }) throw IllegalArgumentException("invalid migu toplist id: $rankId")
        val songs = mutableListOf<Song>()
        val seen = mutableSetOf<String>()
        var page = 1
        while (page <= 10) {
            val body = miguGet(TOP_LIST_SONGS_API, mapOf("pageNo" to page.toString(), "rankId" to rankId), cookie, sendCookie = false)
            val response = json.decodeFromString<MiguRankInfoResponse>(body)
            if (response.code.isNotBlank() && response.code != "000000") {
                throw IllegalStateException("migu toplist songs api error: ${response.info} (code ${response.code})")
            }
            if (response.data.contents.isEmpty()) break
            for (item in response.data.contents) {
                val songData = item.songData.trim()
                if (songData.isBlank()) continue
                val songItem = runCatching { json.decodeFromString<MiguSongItem>(songData) }.getOrNull() ?: continue
                val song = convertItem(songItem) ?: continue
                val key = song.extra["content_id"].orEmpty().ifBlank { song.id }.ifBlank { "${song.name}|${song.artist}" }
                if (!seen.add(key)) continue
                val ranked = song.copy(
                    extra = song.extra + buildMap {
                        put("rank", (songs.size + 1).toString())
                        put("toplist_id", rankId)
                        if (item.score.isNotBlank()) put("rank_score", item.score)
                    }
                )
                songs += ranked
                if (limit > 0 && songs.size >= limit) return songs
            }
            if (!response.data.hasNextPage) break
            page += 1
        }
        if (songs.isEmpty()) throw IllegalStateException("migu toplist $rankId has no songs")
        return songs
    }

    private suspend fun fetchSongDetail(cookie: String, contentId: String): Song {
        val body = miguGet(
            RESOURCE_INFO_URL,
            mapOf("resourceType" to "2", "resourceId" to contentId),
            cookie,
            sendCookie = false,
        )
        val response = json.decodeFromString<MiguSongDetailResponse>(body)
        val item = response.resource.firstOrNull() ?: throw IllegalStateException("song detail not found")
        return convertItem(item) ?: throw IllegalStateException("no valid format found for this song")
    }

    /**
     * 洛雪导出的咪咕歌只有歌曲 id（songId）和版权号，没有本应用放歌要的 contentId：照洛雪 mg_musicInfo.js
     * 批量查 resourceinfo.do（resourceId 填 songId，用「|」连，每批 100 个），换成能放的 Song。
     * 这个接口认 songId，不认版权号（实测版权号查回来是空的）。
     * key 是查询用的 songId，换不到的不在结果里。匿名调用；每批 10 秒，失败只记日志、这一批走兜底，不重试。
     * [onBatch] 每换完一批回调一次（已完成批数、总批数），预览面板显示进度。
     */
    internal suspend fun songsBySongId(
        songIds: List<String>,
        onBatch: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): Map<String, Song> {
        val batches = resourceBatches(songIds)
        val out = LinkedHashMap<String, Song>()
        batches.forEachIndexed { index, batch ->
            try {
                val body = withTimeout(RESOURCE_BATCH_TIMEOUT_MS) {
                    NativeHttp.postForm(
                        RESOURCE_INFO_URL.replaceFirst("http://", "https://") + "?resourceType=2",
                        mapOf("resourceId" to batch.joinToString("|")),
                        headers = mapOf("Referer" to REFERER),
                        userAgent = USER_AGENT,
                    ).body
                }
                out.putAll(parseResourceInfo(body))
            } catch (error: TimeoutCancellationException) {
                com.github.mytv.music.AppLog.w("Migu", "resource batch ${index + 1}/${batches.size} timed out")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                com.github.mytv.music.AppLog.w("Migu", "resource batch ${index + 1}/${batches.size} failed: ${error.message}")
            }
            onBatch(index + 1, batches.size)
        }
        return out
    }

    /** resourceinfo.do 的返回：每项按 songId 归位；没有可用格式的不出现。 */
    internal fun parseResourceInfo(body: String): Map<String, Song> {
        val response = runCatching { json.decodeFromString<MiguSongDetailResponse>(body) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, Song>()
        for (item in response.resource) {
            if (item.songId.isBlank() || item.songId in out) continue
            val song = runCatching { convertItem(item) }.getOrNull() ?: continue
            out[item.songId] = song
        }
        return out
    }

    private fun convertItem(item: MiguSongItem): Song? {
        val formats = collectFormats(item)
        if (formats.isEmpty()) return null
        val artists = collectArtistNames(item)
        val songName = firstNonEmpty(item.name, item.songName)
        val albumName = item.albums.firstOrNull()?.name?.takeIf { it.isNotBlank() } ?: item.album
        var duration = item.duration.toLong()
        val candidates = mutableListOf<MiguCandidate>()
        formats.forEachIndexed { index, format ->
            val size = firstNonZero(
                format.androidSize,
                format.asize,
                format.size,
                format.isize,
            ).toLongOrNull() ?: 0L
            val ext = firstNonEmpty(format.androidFileType, format.fileType).ifBlank {
                formatExt(format.formatType, firstNonEmpty(format.aformat, format.iformat))
            }
            if (duration == 0L && size > 0) {
                val bitrate = when (format.formatType.uppercase(Locale.ROOT)) {
                    "PQ" -> 128_000L
                    "HQ" -> 320_000L
                    "LQ" -> 64_000L
                    else -> 0L
                }
                if (bitrate > 0) duration = size * 8 / bitrate
            }
            val price = format.price.toIntOrNull() ?: 0
            val tags = format.showTag.ifEmpty { format.showTags }
            val vipTag = tags.any { it.equals("vip", ignoreCase = true) } ||
                item.downloadTags.any { it.equals("vip", ignoreCase = true) }
            val hiddenPaid = item.chargeAuditions == "1" && price >= 200
            candidates += MiguCandidate(
                index = index,
                size = size,
                ext = ext,
                rank = formatRank(format.formatType),
                vip = vipTag || hiddenPaid,
            )
        }
        if (candidates.isEmpty()) return null
        val best = candidates.maxWith(compareBy<MiguCandidate> { it.rank }.thenBy { it.size })
        val bestFormat = formats[best.index]
        val bitrate = if (duration > 0 && best.size > 0) (best.size * 8 / 1000 / duration).toInt() else 0
        val cover = normalizeImage(
            pickImage(item.imgItems).ifBlank { pickImage(item.albumImgs) }
                .ifBlank { item.img1 }.ifBlank { item.img2 }.ifBlank { item.img3 }
        )
        val linkId = firstNonEmpty(item.contentId, item.copyrightId)
        val extra = buildMap {
            put("content_id", item.contentId)
            put("resource_type", bestFormat.resourceType)
            put("format_type", bestFormat.formatType)
            if (item.copyrightId.isNotBlank()) put("copyright_id", item.copyrightId)
            if (item.songId.isNotBlank()) put("song_id", item.songId)
            if (item.albumId.isNotBlank()) put("album_id", item.albumId)
        }
        return Song(
            id = "${item.contentId}|${bestFormat.resourceType}|${bestFormat.formatType}",
            name = songName,
            artist = artists.joinToString(" / "),
            album = albumName,
            size = best.size,
            duration = duration.toInt(),
            bitrate = bitrate,
            source = "migu",
            ext = best.ext,
            cover = cover,
            link = "https://music.migu.cn/v3/music/song/$linkId",
            extra = extra,
            isVip = item.chargeAuditions == "1" || best.vip,
        )
    }

    private fun collectFormats(item: MiguSongItem): List<MiguRateFormat> {
        val groups = mutableListOf<List<MiguRateFormat>>()
        groups += item.newRateFormats
        groups += item.rateFormats
        groups += item.audioFormats
        if (item.z3dCode.formatType.isNotBlank()) {
            groups += listOf(
                MiguRateFormat(
                    formatType = item.z3dCode.formatType,
                    resourceType = item.z3dCode.resourceType,
                    size = item.z3dCode.size,
                    androidSize = item.z3dCode.androidSize,
                    isize = item.z3dCode.isize,
                    asize = item.z3dCode.asize,
                    fileType = item.z3dCode.fileType,
                    androidFileType = item.z3dCode.androidFileType,
                    iformat = item.z3dCode.iformat,
                    aformat = item.z3dCode.aformat,
                    price = item.z3dCode.price,
                )
            )
        }
        val seen = mutableSetOf<String>()
        val result = mutableListOf<MiguRateFormat>()
        groups.forEach { group ->
            group.forEach { format ->
                val key = "${format.formatType.uppercase(Locale.ROOT)}|${format.resourceType.trim()}"
                if (key == "|" || !seen.add(key)) return@forEach
                result += format
            }
        }
        return result
    }

    private fun collectArtistNames(item: MiguSongItem): List<String> {
        val names = mutableListOf<String>()
        val seen = mutableSetOf<String>()
        fun append(name: String) {
            val value = name.trim()
            if (value.isNotBlank() && seen.add(value)) names += value
        }
        item.singers.forEach { append(it.name) }
        item.singerList.forEach { append(it.name) }
        item.artists.forEach { append(it.name) }
        if (names.isEmpty()) item.singer.split('|').forEach(::append)
        return names
    }

    private fun pickImage(items: List<MiguImageItem>): String {
        for (preferred in listOf("02", "01", "03")) {
            items.firstOrNull { it.imgSizeType == preferred && it.img.isNotBlank() }?.let { return it.img }
        }
        return items.firstOrNull { it.img.isNotBlank() }?.img.orEmpty()
    }

    private fun normalizeImage(image: String): String {
        val value = image.trim()
        return when {
            value.isBlank() -> ""
            value.startsWith("http://") || value.startsWith("https://") -> value
            value.startsWith("//") -> "https:$value"
            value.startsWith("/") -> "https://d.musicapp.migu.cn$value"
            else -> value
        }
    }

    private fun normalizeDownloadUrl(raw: String): String {
        val value = raw.trim()
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("ftp://218.200.160.122:21/") -> "https://freetyst.nf.migu.cn/" + value.removePrefix("ftp://218.200.160.122:21/")
            else -> value
        }
    }

    private fun isEncryptedDirectUrl(url: String): Boolean {
        val path = runCatching { java.net.URI(url).path }.getOrNull().orEmpty()
        return path.contains("wav_3d/") && !path.contains("wav_3d_60s/")
    }

    /**
     * 按档位取流：只请求这一档对应的 tone，接口回的档位对不上就报错，
     * 不把低档地址当成功——会员区里最常见的就是「请求 ZQ32 回了 HQ」。
     * [fallbackTones] 打开时还会问歌曲自带档和 HQ/PQ，用它们的地址改写路径升档。
     */
    private suspend fun downloadAtQuality(
        cookie: String,
        song: Song,
        quality: AudioQuality,
        fallbackTones: Boolean = true,
    ): MiguAudioInfo {
        val candidate = MIGU_QUALITY_CANDIDATES.firstOrNull { it.option.value == quality }
            ?: throw IllegalStateException("unsupported migu audio quality: ${quality.id}")
        val parts = song.id.split("|")
        val contentId = song.extra["content_id"]?.takeIf { it.isNotBlank() } ?: parts.getOrNull(0).orEmpty()
        if (contentId.isBlank()) throw IllegalStateException("invalid id structure and missing content id")

        // 接口拒绝显式 VIP tone 时仍会回低档地址，低档地址改写路径就是拿高档的正路；
        // 所以除了目标 tone，还要把歌曲自带的档和 HQ/PQ 一起问一遍。
        val sourceTone = normalizeTone(song.extra["format_type"].orEmpty().ifBlank { parts.getOrNull(2).orEmpty() })
        val requestTones = buildList {
            addAll(candidate.tones)
            if (fallbackTones) {
                add(sourceTone)
                add("HQ")
                add("PQ")
            }
        }.filter { it.isNotBlank() }.distinct()

        var firstUsable: MiguAudioInfo? = null
        for (tone in requestTones) {
            val info = fetchMiguAudioInfo(cookie, song, tone) ?: continue
            if (info.preview) continue
            val current = firstUsable
            if (current == null || miguAudioInfoBetter(info, current)) firstUsable = info
            if (MIGU_QUALITY_LADDER.atLeast(info.quality, quality)) return info
        }
        // 接口拒了显式 VIP tone 时，同一个文件其实能靠改写 CDN 路径加到高档。
        val base = firstUsable
        if (fallbackTones && base != null) {
            val rewritten = miguRewrittenToneUrl(base.url, candidate.tones.first())
            if (rewritten != null && miguDirectUrlPlayable(cookie, rewritten)) {
                miguAudioInfo(rewritten, candidate.tones.first(), bitrate = 0, preview = false)?.let { return it }
            }
        }
        val actual = firstUsable?.quality?.id ?: "none"
        throw IllegalStateException("migu returned $actual instead of ${quality.id}")
    }

    /** 单 tone 取流，并按响应 formatType / CDN 路径还原实际档位。 */
    private suspend fun fetchMiguAudioInfo(cookie: String, song: Song, tone: String): MiguAudioInfo? {
        val parts = song.id.split("|")
        val contentId = song.extra["content_id"]?.takeIf { it.isNotBlank() } ?: parts.getOrNull(0).orEmpty()
        if (contentId.isBlank()) return null
        val resourceType = song.extra["resource_type"]?.takeIf { it.isNotBlank() }
            ?: parts.getOrNull(1).orEmpty().ifBlank { "2" }
        val copyrightId = song.extra["copyright_id"].orEmpty()
        val songId = song.extra["song_id"].orEmpty()
        val albumId = song.extra["album_id"].orEmpty().ifBlank { song.albumId }
        val params = buildMap {
            put("netType", "01")
            put("resourceType", resourceType)
            put("contentId", contentId)
            put("toneFlag", tone)
            if (copyrightId.isNotBlank()) put("copyrightId", copyrightId)
            if (songId.isNotBlank()) put("songId", songId)
            if (albumId.isNotBlank()) put("albumId", albumId)
        }
        val body = runCatching { miguGet(LISTEN_URL, params, cookie, ANDROID_UA, "https://music.migu.cn/") }
            .getOrNull() ?: return null
        val response = runCatching { json.decodeFromString<MiguListenResponse>(body) }.getOrNull() ?: return null
        if (response.code.isNotBlank() && response.code != "000000") return null
        val url = normalizeDownloadUrl(response.data.url)
        if (url.isBlank() || isEncryptedDirectUrl(url)) return null
        val actualTone = normalizeTone(response.data.formatType)
            .ifBlank { miguToneFromUrl(url) }
            .ifBlank { tone }
        val bitrate = miguResponseBitrate(response.data, actualTone, song)
        return miguAudioInfo(url, actualTone, bitrate, preview = miguTrialUrl(url))
    }

    private fun miguResponseBitrate(data: MiguListenData, tone: String, song: Song): Int {
        val explicit = data.bitrate.let { if (it > 100_000) it / 1000 else it }
        if (explicit > 0) return explicit
        val format = collectFormats(data.songItem).firstOrNull { normalizeTone(it.formatType) == tone }
        val size = format?.let { firstNonZero(it.androidSize, it.asize, it.size, it.isize).toLongOrNull() }
            ?.takeIf { it > 0 }
            ?: data.fileSize.takeIf { it > 0 }
            ?: 0L
        val duration = data.duration.takeIf { it > 0 }
            ?: data.songItem.duration.takeIf { it > 0 }
            ?: song.duration.takeIf { it > 0 }
            ?: 0
        if (size > 0 && duration > 0) return (size * 8 / 1000 / duration).toInt()
        return miguNominalBitrate(tone)
    }

    /**
     * 地址是否真的能播：只读前 64 字节看音频文件头。咪咕的 CDN 对没有版权的改写路径
     * 会回 200 的错误页，不验文件头就会把 HTML 当音频交给播放器。
     *
     * 这里自己开连接而不用 [NativeHttp]：那个接口会把整个响应体读完，一首无损就是几十 MB，
     * 只为了 64 字节不值得。
     */
    private suspend fun miguDirectUrlPlayable(cookie: String, url: String): Boolean =
        withContext(Dispatchers.IO) {
            runCatching {
                val connection = (java.net.URI(url).toURL().openConnection() as java.net.HttpURLConnection).apply {
                    connectTimeout = 5_000
                    readTimeout = 8_000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", ANDROID_UA)
                    setRequestProperty("Referer", "https://music.migu.cn/")
                    setRequestProperty("Range", "bytes=0-63")
                    if (cookie.isNotBlank()) setRequestProperty("Cookie", cookie)
                }
                try {
                    if (connection.responseCode !in 200..299) return@runCatching false
                    val header = ByteArray(64)
                    val read = connection.inputStream.use { it.read(header) }
                    if (read < 4) return@runCatching false
                    val magic = String(header, 0, 4, Charsets.ISO_8859_1)
                    magic == "fLaC" ||
                        (magic == "RIFF" && read >= 12 &&
                            String(header, 8, 4, Charsets.ISO_8859_1) == "WAVE") ||
                        magic == "OggS" ||
                        (read >= 12 && String(header, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
                        ((header[0].toInt() and 0xff) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0) ||
                        (read >= 3 && String(header, 0, 3, Charsets.ISO_8859_1) == "ID3")
                } finally {
                    connection.disconnect()
                }
            }.getOrDefault(false)
        }

    /**
     * 从最高档往下探，第一档能取到就用「该档及以下」作为账号可用档位。
     * 咪咕会把 FLAC 通过改写普通地址给出，逐档看 VIP 标记不如真实取流准。
     */
    override suspend fun availableQualityOptions(cookie: String): List<AudioQualityOption> {
        val cacheKey = NativeCrypto.md5Hex(cookie)
        availableQualityCache[cacheKey]?.let { return it }
        var result: List<AudioQualityOption> = emptyList()
        for (option in MIGU_QUALITY_LADDER.options) {
            val playable = try {
                downloadAtQuality(cookie, MIGU_QUALITY_PROBE_SONG, option.value, fallbackTones = false)
                true
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                false
            }
            if (playable) {
                result = MIGU_QUALITY_LADDER.ladderFrom(option.value)
                break
            }
        }
        if (result.isNotEmpty() || cookie.isBlank()) availableQualityCache[cacheKey] = result
        return result
    }

    override suspend fun playableStream(cookie: String, song: Song, workDir: File, quality: AudioQuality): PlayableStream {
        // Auto 也重新取流，避免旧地址绕过当前账号权益、音质偏好或已经过期。
        return miguPlayableStream(resolveMiguStream(cookie, song, quality))
    }

    private fun normalizeTone(value: String): String {
        val tone = value.trim().removePrefix(".").uppercase(Locale.ROOT)
        return if (tone in TONE_EXTENSIONS) tone else ""
    }

    private fun formatExt(formatType: String, formatCode: String): String {
        return when (formatType.trim().uppercase(Locale.ROOT)) {
            "SQ", "ZQ", "ZQ24" -> "flac"
            "ZQ32", "Z3D", "3D60" -> "wav"
            "I3D" -> "m4a"
            "PQ", "HQ", "LQ" -> "mp3"
            else -> if (formatCode.startsWith("011")) "flac" else "mp3"
        }
    }

    private fun formatRank(formatType: String): Int = when (formatType.trim().uppercase(Locale.ROOT)) {
        "ZQ32" -> 80
        "ZQ", "ZQ24" -> 75
        "SQ" -> 70
        "HQ" -> 60
        "I3D", "Z3D" -> 50
        "3D60" -> 40
        "PQ" -> 30
        "LQ" -> 20
        else -> 10
    }

    private fun miguAlbumLink(id: String) = "https://music.migu.cn/v3/music/album/$id"

    private fun miguPlaylistLink(id: String) =
        "https://music.migu.cn/v5/#/playlist?playlistId=$id&playlistType=ordinary"

    private fun firstNonEmpty(vararg values: String): String = values.firstOrNull { it.trim().isNotBlank() }?.trim().orEmpty()

    private fun firstNonZero(vararg values: String): String =
        values.firstOrNull { it.trim().isNotBlank() && it.trim() != "0" }?.trim().orEmpty()

    private suspend fun miguGet(
        url: String,
        params: Map<String, String>,
        cookie: String,
        userAgent: String = USER_AGENT,
        referer: String = REFERER,
        sendCookie: Boolean = true,
    ): String {
        val full = if (params.isEmpty()) url else "$url?${encodeParams(params)}"
        return NativeHttp.get(
            full,
            headers = buildMap {
                put("Referer", referer)
                if (userAgent == ANDROID_UA) {
                    put("channel", ANDROID_CHANNEL)
                    put("version", ANDROID_VERSION)
                }
            },
            cookie = if (sendCookie) cookie else "",
            userAgent = userAgent,
        )
    }

    private fun encodeParams(params: Map<String, String>): String =
        params.entries.joinToString("&") { (key, value) ->
            "${URLEncoder.encode(key, "UTF-8")}=${URLEncoder.encode(value, "UTF-8")}"
        }

    private data class MiguCandidate(
        val index: Int,
        val size: Long,
        val ext: String,
        val rank: Int,
        val vip: Boolean,
    )

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (iPhone; CPU iPhone OS 9_1 like Mac OS X) AppleWebKit/601.1.46 (KHTML, like Gecko) Version/9.0 Mobile/13B143 Safari/601.1"
        const val ANDROID_UA = "Android_migu/7.41.13 okhttp/3.12.13"
        const val MIGU_LYRIC_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Safari/537.36"
        const val ANDROID_CHANNEL = "0146832"
        const val ANDROID_VERSION = "7.41.13"
        const val REFERER = "http://music.migu.cn/"
        const val SEARCH_URL = "http://pd.musicapp.migu.cn/MIGUM2.0/v1.0/content/search_all.do"
        const val RESOURCE_INFO_URL = "http://c.musicapp.migu.cn/MIGUM2.0/v1.0/content/resourceinfo.do"
        const val PLAYLIST_SONGS_URL = "https://app.c.nf.migu.cn/MIGUM3.0/resource/playlist/song/v2.0"
        const val ALBUM_SONGS_URL = "https://app.c.nf.migu.cn/MIGUM2.0/v1.0/content/queryAlbumSong"
        const val LISTEN_URL = "https://c.musicapp.migu.cn/MIGUM2.0/v2.1/content/listen-url"
        const val LISTEN_FREELY_TAB_URL = "https://app.c.nf.migu.cn/bmw/page/view/listen-freely/v1.0"
        const val LISTEN_FREELY_SONG_URL = "https://app.c.nf.migu.cn/resource-dataloader/recommend/listen-freely/v2.0"
        const val TOP_LIST_SONGS_API = "https://app.c.nf.migu.cn/bmw/rank/rank-info/v1.0"
        const val HOT_SONG_TOP_LIST_ID = "83048887"
        val TOP_LIST_INDEX_APIS = listOf(
            "https://app.u.nf.migu.cn/bmw/rank/rank-index/v2.0",
            "https://app.c.nf.migu.cn/pc/bmw/rank/rank-index/v1.0",
        )
        val TONE_EXTENSIONS = setOf("LQ", "PQ", "HQ", "SQ", "ZQ", "ZQ24", "ZQ32", "Z3D", "I3D", "3D60")
        val SONG_LINK = Regex("""music\.migu\.cn/v3/music/song/(\d+)""")
        /** 咪咕译文文件里的歌曲信息行，合并翻译时丢掉。 */
        val MIGU_LYRIC_META_PREFIXES = listOf("歌曲名", "歌手名", "作词", "作曲", "编曲", "制作人")
        val PLAYLIST_PATTERNS = listOf(
            Regex("""playlistId=(\d+)"""),
            Regex("""musicListId=(\d+)"""),
            Regex("""(?:playlist|songlist)/(\d+)"""),
        )
        val ALBUM_PATTERNS = listOf(
            Regex("""music\.migu\.cn/(?:v3|v5)/music/album/(\d+)"""),
            Regex("""albumId=(\d+)"""),
            Regex("""resourceId=(\d+)"""),
        )
        val CATEGORY_KEYWORDS = listOf(
            Triple("华语", "语种", true),
            Triple("欧美", "语种", true),
            Triple("日语", "语种", false),
            Triple("韩语", "语种", false),
            Triple("粤语", "语种", false),
            Triple("流行", "风格", true),
            Triple("摇滚", "风格", true),
            Triple("民谣", "风格", true),
            Triple("电子", "风格", false),
            Triple("说唱", "风格", false),
            Triple("古风", "风格", false),
            Triple("轻音乐", "风格", false),
            Triple("影视", "场景", true),
            Triple("ACG", "场景", false),
            Triple("治愈", "场景", false),
            Triple("运动", "场景", false),
            Triple("学习", "场景", false),
            Triple("睡前", "场景", false),
        )
    }
}

/**
 * 咪咕试听地址：CDN 路径里带 `_60s` 段（如 `wav_3d_60s/`）的是 60 秒片段，
 * 付费曲未购时接口会照常给地址、但只是片段，标记出来让解析器换源。
 */
internal fun miguTrialUrl(url: String): Boolean {
    val path = runCatching { java.net.URI(url).path }.getOrNull().orEmpty()
    return Regex("/[^/]*_60s/").containsMatchIn(path)
}

internal data class MiguAudioInfo(
    val url: String,
    val tone: String,
    val quality: AudioQuality,
    val ext: String,
    val bitrate: Int,
    val preview: Boolean = false,
)

internal fun miguQualityForTone(tone: String): AudioQuality? = when (tone.trim().uppercase(Locale.ROOT)) {
    "ZQ32" -> AudioQuality.Master
    "Z3D", "I3D", "3D60" -> AudioQuality.Spatial
    "ZQ24", "ZQ" -> AudioQuality.HiRes
    "SQ" -> AudioQuality.Lossless
    "HQ" -> AudioQuality.High
    "PQ" -> AudioQuality.Standard
    "LQ" -> AudioQuality.Low
    else -> null
}

internal fun miguNominalBitrate(tone: String): Int = when (tone.trim().uppercase(Locale.ROOT)) {
    "HQ" -> 320
    "PQ" -> 128
    "LQ" -> 64
    else -> 0
}

internal fun miguAudioInfo(
    url: String,
    tone: String,
    bitrate: Int = 0,
    preview: Boolean = false,
): MiguAudioInfo? {
    val normalizedTone = tone.trim().uppercase(Locale.ROOT)
    val quality = miguQualityForTone(normalizedTone) ?: return null
    val normalizedBitrate = bitrate.let { if (it > 100_000) it / 1000 else it }
    return MiguAudioInfo(
        url = url,
        tone = normalizedTone,
        quality = quality,
        ext = MIGU_TONE_EXTENSIONS[normalizedTone] ?: extensionFromUrl(url),
        bitrate = normalizedBitrate.takeIf { it > 0 } ?: miguNominalBitrate(normalizedTone),
        preview = preview || miguTrialUrl(url),
    )
}

internal fun miguPlayableStream(info: MiguAudioInfo): PlayableStream = PlayableStream(
    url = info.url,
    ext = info.ext.ifBlank { extensionFromUrl(info.url) },
    bitrate = info.bitrate,
    level = info.quality.id,
    preview = info.preview,
)

internal fun miguAudioMeetsQuality(info: MiguAudioInfo, requested: AudioQuality): Boolean =
    MIGU_QUALITY_LADDER.atLeast(info.quality, requested)

internal fun miguAudioInfoBetter(candidate: MiguAudioInfo, current: MiguAudioInfo): Boolean {
    val candidateRank = MIGU_QUALITY_LADDER.indexOf(candidate.quality)
    val currentRank = MIGU_QUALITY_LADDER.indexOf(current.quality)
    if (candidateRank != currentRank) return candidateRank < currentRank
    return candidate.bitrate > current.bitrate
}

/** 一个音质档与它的 tone 参数；同一档可能有多个 tone（24bit 有 ZQ24 和 ZQ 两种写法）。 */
internal data class MiguQualityCandidate(val option: AudioQualityOption, val tones: List<String>) {
    fun matchesTone(tone: String): Boolean {
        val normalized = tone.trim().uppercase(Locale.ROOT)
        return tones.any { it == normalized }
    }
}

internal val MIGU_QUALITY_CANDIDATES: List<MiguQualityCandidate> = listOf(
    MiguQualityCandidate(AudioQualityOption(AudioQuality.Master, "32bit 母带", "wav", vip = true), listOf("ZQ32")),
    MiguQualityCandidate(AudioQualityOption(AudioQuality.Spatial, "空间音频", "wav", vip = true), listOf("Z3D", "I3D", "3D60")),
    MiguQualityCandidate(AudioQualityOption(AudioQuality.HiRes, "24bit 无损", "flac", vip = true), listOf("ZQ24", "ZQ")),
    MiguQualityCandidate(AudioQualityOption(AudioQuality.Lossless, "无损音质", "flac", vip = true), listOf("SQ")),
    MiguQualityCandidate(AudioQualityOption(AudioQuality.High, "高品质 320k", "mp3", 320), listOf("HQ")),
    MiguQualityCandidate(AudioQualityOption(AudioQuality.Standard, "标准音质 128k", "mp3", 128), listOf("PQ")),
    MiguQualityCandidate(AudioQualityOption(AudioQuality.Low, "低品质 64k", "mp3", 64), listOf("LQ")),
)

/** 咪咕的可选音质档，从高到低。移植自 music-lib 的 migu/quality.go。 */
internal val MIGU_QUALITY_LADDER: AudioQualityLadder =
    AudioQualityLadder.of(MIGU_QUALITY_CANDIDATES.map { it.option })

/** 从 CDN 路径反推档位；路径里没有已知目录时返回空串。 */
internal fun miguToneFromUrl(url: String): String {
    val path = runCatching { java.net.URI(url).path }.getOrNull().orEmpty()
    // flac_24bit 必须在 flac 之前判，否则 24bit 会被认成普通无损
    for (tone in listOf("ZQ32", "ZQ24", "SQ", "HQ", "LQ", "PQ")) {
        val tonePath = MIGU_TONE_PATHS[tone] ?: continue
        if (path.contains(tonePath)) return tone
    }
    return ""
}

/** 档位 → CDN 目录与扩展名；和 Go 侧 miguTonePaths / miguToneExtensions 一致。 */
internal val MIGU_TONE_PATHS = mapOf(
    "LQ" to "全曲试听/Mp3_64_22_16",
    "PQ" to "标清高清/MP3_128_16_Stero",
    "HQ" to "标清高清/MP3_320_16_Stero",
    "SQ" to "歌曲下载/flac",
    "ZQ" to "歌曲下载/flac_24bit",
    "ZQ24" to "歌曲下载/flac_24bit",
    "ZQ32" to "歌曲下载/wav_32bit",
)

internal val MIGU_TONE_EXTENSIONS = mapOf(
    "LQ" to "mp3",
    "PQ" to "mp3",
    "HQ" to "mp3",
    "SQ" to "flac",
    "ZQ" to "flac",
    "ZQ24" to "flac",
    "ZQ32" to "wav",
    "Z3D" to "wav",
    "I3D" to "m4a",
    "3D60" to "wav",
)

/** 空间音频三个 tone 走加密地址，目录改写拿不到明文。 */
private val MIGU_UNREWRITABLE_TONES = setOf("Z3D", "I3D", "3D60")

/**
 * 把 CDN 路径里的音质目录换成目标档（`歌曲下载/flac` → `歌曲下载/wav_32bit`）。
 * 咪咕按目录区分档位，同一文件改路径就能拿到更高档；空间音频走加密地址，不能改写。
 */
internal fun miguRewrittenToneUrl(rawUrl: String, tone: String): String? {
    val targetPath = MIGU_TONE_PATHS[tone.trim().uppercase(Locale.ROOT)] ?: return null
    val targetExt = MIGU_TONE_EXTENSIONS[tone.trim().uppercase(Locale.ROOT)] ?: return null
    if (tone.trim().uppercase(Locale.ROOT) in MIGU_UNREWRITABLE_TONES) return null
    val parsed = runCatching { java.net.URI(rawUrl) }.getOrNull() ?: return null
    val path = parsed.path ?: return null
    val sourcePath = MIGU_TONE_PATHS.entries
        .sortedWith(compareByDescending<Map.Entry<String, String>> { it.value.length })
        .firstOrNull { path.contains(it.value) }?.value ?: return null
    var newPath = path.replaceFirst(sourcePath, targetPath)
    if (newPath == path) return null
    val oldExt = newPath.substringAfterLast('/', "").substringAfterLast('.', "")
    if (oldExt.isNotEmpty()) newPath = newPath.removeSuffix(".$oldExt")
    newPath += ".$targetExt"
    return runCatching {
        java.net.URI(parsed.scheme, parsed.authority, newPath, parsed.query, parsed.fragment).toString()
    }.getOrNull()
}

/** 探测用的固定曲目：热歌、版权清楚，各档基本齐全。 */
internal val MIGU_QUALITY_PROBE_SONG: Song = Song(
    id = "600902000006889366|2|HQ",
    albumId = "1138997327",
    source = "migu",
    extra = mapOf(
        "content_id" to "600902000006889366",
        "resource_type" to "2",
        "format_type" to "HQ",
        "copyright_id" to "60054701923",
    ),
)

@Serializable
private data class MiguSearchResponse(val songResultData: MiguSongResult = MiguSongResult())

@Serializable
private data class MiguSongResult(val result: List<MiguSongItem> = emptyList())

@Serializable
private data class MiguSongItem(
    val id: String = "",
    val name: String = "",
    val songName: String = "",
    val songId: String = "",
    val singers: List<MiguArtistItem> = emptyList(),
    val artists: List<MiguArtistItem> = emptyList(),
    val singerList: List<MiguArtistItem> = emptyList(),
    val albums: List<MiguAlbumItem> = emptyList(),
    val albumId: String = "",
    val album: String = "",
    val singer: String = "",
    val contentId: String = "",
    val copyrightId: String = "",
    val chargeAuditions: String = "",
    val downloadTags: List<String> = emptyList(),
    val imgItems: List<MiguImageItem> = emptyList(),
    val albumImgs: List<MiguImageItem> = emptyList(),
    val newRateFormats: List<MiguRateFormat> = emptyList(),
    val rateFormats: List<MiguRateFormat> = emptyList(),
    val audioFormats: List<MiguRateFormat> = emptyList(),
    val z3dCode: MiguZ3DCode = MiguZ3DCode(),
    val img1: String = "",
    val img2: String = "",
    val img3: String = "",
    val duration: Int = 0,
)

@Serializable
private data class MiguArtistItem(val id: String = "", val name: String = "")

@Serializable
private data class MiguAlbumItem(val id: String = "", val name: String = "")

@Serializable
private data class MiguImageItem(val imgSizeType: String = "", val img: String = "")

@Serializable
private data class MiguRateFormat(
    val formatType: String = "",
    val resourceType: String = "",
    val size: String = "",
    val androidSize: String = "",
    val isize: String = "",
    val asize: String = "",
    val fileType: String = "",
    val androidFileType: String = "",
    val iformat: String = "",
    val aformat: String = "",
    val price: String = "",
    val showTag: List<String> = emptyList(),
    val showTags: List<String> = emptyList(),
)

@Serializable
private data class MiguZ3DCode(
    val formatType: String = "",
    val resourceType: String = "",
    val size: String = "",
    val androidSize: String = "",
    val isize: String = "",
    val asize: String = "",
    val fileType: String = "",
    val androidFileType: String = "",
    val iformat: String = "",
    val aformat: String = "",
    val price: String = "",
    val androidFileKey: String = "",
    val iosFileKey: String = "",
    val iosSize: String = "",
    val iosFileType: String = "",
    val url: String = "",
    val iosUrl: String = "",
    val androidUrl: String = "",
    val h5Url: String = "",
)

@Serializable
private data class MiguPlaylistSearchResponse(
    val songListResultData: MiguPlaylistSearchResult = MiguPlaylistSearchResult(),
)

@Serializable
private data class MiguPlaylistSearchResult(val result: List<MiguPlaylistSearchItem> = emptyList())

@Serializable
private data class MiguPlaylistSearchItem(
    val id: String = "",
    val name: String = "",
    val musicNum: String = "",
    val userName: String = "",
    val ownerName: String = "",
    val musicListPicUrl: String = "",
    val playNum: String = "",
    val resourceType: String = "",
    val imgItems: List<MiguImageItem> = emptyList(),
)

@Serializable
private data class MiguAlbumSearchResponse(
    val albumResultData: MiguAlbumSearchResult = MiguAlbumSearchResult(),
)

@Serializable
private data class MiguAlbumSearchResult(val result: List<MiguAlbumSearchItem> = emptyList())

@Serializable
private data class MiguAlbumSearchItem(
    val id: String = "",
    val resourceType: String = "",
    val name: String = "",
    val singer: String = "",
    val publishDate: String = "",
    val desc: String = "",
    val imgItems: List<MiguImageItem> = emptyList(),
)

@Serializable
private data class MiguSongsPageResponse(
    val code: String = "",
    val info: String = "",
    val data: MiguSongsPage = MiguSongsPage(),
)

@Serializable
private data class MiguSongsPage(
    val songList: List<MiguSongItem> = emptyList(),
    val totalCount: Int = 0,
)

@Serializable
private data class MiguPlaylistInfoResponse(
    val code: String = "",
    val info: String = "",
    val resource: List<MiguPlaylistInfo> = emptyList(),
)

@Serializable
private data class MiguPlaylistInfo(
    val musicListId: String = "",
    val title: String = "",
    val summary: String = "",
    val musicNum: Int = 0,
    val originalImgUrl: String = "",
    val ownerName: String = "",
    val resourceType: String = "",
    val imgItem: MiguPlaylistImage = MiguPlaylistImage(),
    val opNumItem: MiguPlaylistOpNum = MiguPlaylistOpNum(),
)

@Serializable
private data class MiguPlaylistImage(
    val img: String = "",
    val imgOri: String = "",
    val webpImg: String = "",
)

@Serializable
private data class MiguPlaylistOpNum(val playNum: Int = 0)

@Serializable
private data class MiguAlbumInfoResponse(
    val code: String = "",
    val info: String = "",
    val resource: List<MiguAlbumInfo> = emptyList(),
)

@Serializable
private data class MiguAlbumInfo(
    val resourceType: String = "",
    val albumId: String = "",
    val imgItems: List<MiguImageItem> = emptyList(),
    val title: String = "",
    val singer: String = "",
    val summary: String = "",
    val totalCount: String = "",
    val publishTime: String = "",
    val publishCorp: String = "",
    val albumAliasName: String = "",
    val albumClass: String = "",
    val language: String = "",
    val publishCompany: String = "",
    val publishDate: String = "",
    val translateName: String = "",
)

@Serializable
private data class MiguSongDetailResponse(val resource: List<MiguSongItem> = emptyList())

@Serializable
private data class MiguLyricResponse(val resource: List<MiguLyricResource> = emptyList())

@Serializable
private data class MiguLyricResource(
    val lrcUrl: String = "",
    val lyricUrl: String = "",
    /** 译文 LRC，和 lrcUrl 同一时间轴；没有翻译时为空。 */
    val trcUrl: String = "",
)

@Serializable
private data class MiguListenResponse(
    val code: String = "",
    val info: String = "",
    val data: MiguListenData = MiguListenData(),
)

@Serializable
private data class MiguListenData(
    val url: String = "",
    val formatType: String = "",
    val bitrate: Int = 0,
    val fileSize: Long = 0,
    val duration: Int = 0,
    val dialogInfo: MiguDialogInfo = MiguDialogInfo(),
    val songItem: MiguSongItem = MiguSongItem(),
)

@Serializable
private data class MiguDialogInfo(val text: String = "")

@Serializable
private data class MiguRankIndexResponse(
    val code: String = "",
    val info: String = "",
    val data: MiguRankIndexData = MiguRankIndexData(),
)

@Serializable
private data class MiguRankIndexData(val contents: List<MiguRankGroup> = emptyList())

@Serializable
private data class MiguRankGroup(
    val view: String = "",
    val style: String = "",
    val contents: List<MiguRankBrief> = emptyList(),
)

@Serializable
private data class MiguRankBrief(
    val view: String = "",
    val rankId: String = "",
    val rankName: String = "",
    val imageUrl: String = "",
)

@Serializable
private data class MiguRankInfoResponse(
    val code: String = "",
    val info: String = "",
    val data: MiguRankInfoData = MiguRankInfoData(),
)

@Serializable
private data class MiguRankInfoData(
    val title: String = "",
    val desc: String = "",
    val updateTime: String = "",
    val totalCount: Int = 0,
    val hasNextPage: Boolean = false,
    val contents: List<MiguRankInfoItem> = emptyList(),
)

@Serializable
private data class MiguRankInfoItem(
    val resType: String = "",
    val resId: String = "",
    val txt: String = "",
    val txt2: String = "",
    val txt3: String = "",
    val score: String = "",
    val songData: String = "",
)
