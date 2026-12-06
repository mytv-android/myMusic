package com.github.mytv.music.data.sync

import com.github.mytv.music.data.PlaylistEntryEntity
import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.SavedSong
import com.github.mytv.music.data.SavedSongTombstone
import com.github.mytv.music.data.Song
import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.time.Instant

const val SCHEMA = "mymusic.library"
/**
 * 3：本地歌多了 local / remote / match 三组线索（设计稿第 08 节）。旧版本读到 3 会停在“请先更新应用”，
 * 这是有意的：旧客户端不认识这几个字段，写回时会把别的设备记下的云端位置和匹配结果丢掉。
 * 洛雪音源（[SyncSnapshot.lxSources]）是 v3 里的可选字段，不升版本：老客户端会忽略它。
 */
const val SCHEMA_VERSION = 3

/** 从这一版起歌单带绑定信息（[SyncPlaylist.link]）。 */
const val LINK_SCHEMA_VERSION = 3

@Serializable
data class SyncSnapshot(
    val schema: String = SCHEMA,
    val version: Int = SCHEMA_VERSION,
    val deviceId: String = "",
    val updatedAt: String = SyncTime.nowIso(),
    val playlists: List<SyncPlaylist> = emptyList(),
    val favorites: List<SyncFavorite> = emptyList(),
    val cookies: List<SyncCookie> = emptyList(),
    /** 洛雪自定义音源，连脚本正文一起同步：本机导入的脚本没有地址，丢了只能重新导入。 */
    val lxSources: List<SyncLxSource> = emptyList(),
    /**
     * 汽水的一整套设备身份。它和 [cookies] 里那条汽水 Cookie 是**同一套凭据**：
     * 护照服务按 `device_id` 做风控并按它补发 `odin_tt`，会话也签给这个身份，业务请求
     * 的设备指纹又是另一份——三份各用各的话，另一台设备在服务端眼里就是「拿着别人签发
     * 的会话 + 一个陌生设备」。老同步文件没有这一项（null），本机保持自己那份。
     */
    val sodaIdentity: SyncSodaIdentity? = null,
    /**
     * 网易云播放上报（weblog）的设备号。它和 [cookies] 里那条网易云 Cookie 是**同一套
     * 凭据**：这个值直接拼进 Cookie 头和 `MUSIC_U` 一起发，服务端按它把同一个账号的播放
     * 归并成「最近播放 / 听歌排行」。Cookie 整份同步而设备号各进程各一份的话，另一台设备
     * 拿着同一个 MUSIC_U 却每重启报一个新设备号，历史永远攒不起来。老文件 null，本机保持。
     */
    val neteaseIdentity: SyncNeteaseIdentity? = null,
)

/**
 * 汽水的一整套设备身份：扫码登录的护照身份（`device_id` 16 位 / `install_id` 15 位
 * 纯数字）+ 播放上报与业务请求用的设备指纹。
 *
 * 轮换（设置里的「重置登录设备」）会写一个新的 [updatedAt]，同步按它判新旧。
 * [reportDeviceId] 允许为空：另一台设备可能没开播放上报，空的那份不该把本机已有的
 * 指纹抹掉——抹了业务请求又会退化成「每次都是一个新设备号」。
 */
@Serializable
data class SyncSodaIdentity(
    val deviceId: String = "",
    val installId: String = "",
    val reportDeviceId: String = "",
    val updatedAt: String = SyncTime.nowIso(),
)

fun SyncSodaIdentity.changeTimeMillis(): Long = SyncTime.toMillis(updatedAt)

/** 登录身份是主，两个字段缺一个就不算可用；上报指纹可以空。 */
fun SyncSodaIdentity.isUsable(): Boolean = deviceId.isNotBlank() && installId.isNotBlank()

/**
 * 网易云播放上报的设备号（32 位随机串）。只有一个值，比汽水那套简单：
 * 轮换就写一个新的 [updatedAt]，同步按它判新旧。
 */
@Serializable
data class SyncNeteaseIdentity(
    val deviceId: String = "",
    val updatedAt: String = SyncTime.nowIso(),
)

fun SyncNeteaseIdentity.changeTimeMillis(): Long = SyncTime.toMillis(updatedAt)

fun SyncNeteaseIdentity.isUsable(): Boolean = deviceId.isNotBlank()

/** 洛雪自定义音源。[script] 是脚本正文，[deletedAt] 非空表示删除的墓碑。 */
@Serializable
data class SyncLxSource(
    val id: String,
    val name: String = "",
    val description: String = "",
    val version: String = "",
    val author: String = "",
    val homepage: String = "",
    val sourceUrl: String = "",
    val scriptHash: String = "",
    val script: String = "",
    val enabled: Boolean = true,
    /** 导入顺序就是洛雪内部的尝试顺序。 */
    val position: Int = 0,
    val updatedAt: String = SyncTime.nowIso(),
    val deletedAt: String? = null,
)

fun SyncLxSource.changeTimeMillis(): Long = SyncTime.toMillis(deletedAt ?: updatedAt)

@Serializable
data class SyncPlaylist(
    val id: String,
    val name: String,
    val createdAt: String = SyncTime.nowIso(),
    val updatedAt: String = SyncTime.nowIso(),
    val deletedAt: String? = null,
    val tracks: List<SyncTrack> = emptyList(),
    /**
     * 绑定的平台歌单（v3 起随歌单同步），null 表示没绑定。以前绑定只留在本机：一台设备上编辑会自动解绑，
     * 另一台还绑着，它的定时刷新就拿平台内容把那边加的歌冲掉再推回去。
     */
    val link: SyncLink? = null,
    /** 只在内存里：false 表示读自 v2 文件，那时还不同步绑定，合并和写库时沿用本机的绑定。 */
    @Transient val linkKnown: Boolean = true,
)

/** 平台歌单绑定；刷新时间（link_synced_at）是每台设备自己的节流，不进同步文件。 */
@Serializable
data class SyncLink(
    val provider: String,
    val id: String,
    val cover: String = "",
) {
    val bound: Boolean get() = provider.isNotBlank() && id.isNotBlank()
}

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SyncTrack(
    val key: String,
    val provider: String = "",
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val durationSec: Int = 0,
    val cover: String = "",
    /** Subsonic 的 coverArt / mbid / isrc；其它源保持空，不写进同步文件。 */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val extra: Map<String, String> = emptyMap(),
    /** Subsonic 原始文件后缀，供另一台设备下载时命名；其它源不写。 */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val ext: String = "",
    // v3：只有本地歌（key 是 local:sha256:…）才有；平台歌是 null，不写进文件，免得每首多十几个字节
    @EncodeDefault(EncodeDefault.Mode.NEVER) val local: SyncLocal? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val remote: SyncRemote? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val match: SyncMatch? = null,
) {
    val hasRefs: Boolean get() = local != null || remote != null || match != null

    fun toSong(): Song = Song(
        id = id,
        name = title,
        artist = artist,
        album = album,
        duration = durationSec,
        source = provider,
        cover = cover.ifBlank {
            if (provider.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX)) {
                com.github.mytv.music.data.subsonic.SubsonicCoverUris.create(provider, extra["subsonic_cover"].orEmpty())
            } else {
                ""
            }
        },
        extra = extra,
        ext = ext,
    )
}

/**
 * 本地文件的线索。[hash] 就是本地身份（首尾各 64KB + 大小的指纹），和 key 去掉 `local:` 一样；
 * [device] 是文件所在设备的名字（例如“Pixel 8”），哪里都放不了时界面写“只在 Pixel 8 上”。
 * 不放文件路径：路径只在那台设备上有意义，还会暴露目录结构。
 */
@Serializable
data class SyncLocal(
    val hash: String = "",
    val fileName: String = "",
    val fileSize: Long = 0,
    val device: String = "",
) {
    val isEmpty: Boolean get() = hash.isBlank() && fileName.isBlank() && fileSize <= 0 && device.isBlank()
}

/**
 * 云端副本的位置（规格 3.2）：provider 是 netease_cloud / qq_cloud / webdav。
 * 只记位置，不记播放地址、账号和密码；另一台设备用自己登录的账号去取。
 * status 只同步 ready 和 deleted：上传中、失败是这台设备自己的事，404 也只记在本机（换了账号也会 404）。
 */
@Serializable
data class SyncRemote(
    val provider: String,
    val id: String,
    val playableId: String = "",
    val status: String = "ready",
    val uploadedAt: String = "",
)

/**
 * 匹配结果（规格 3.3）：只记平台和 ID，另一台设备按它现取封面和歌词，不同步歌词正文。
 *
 * 用户点了「不匹配」也要同步出去，否则别的设备快照里还留着旧匹配，合并时会把它“复活”：
 * 记成 [METHOD_REJECTED]、置信度 1（和手选一样算用户的决定）、平台和 ID 留空。
 * 所有读匹配的地方（解析、徽标、显示）都把它当成“没有匹配”。
 */
@Serializable
data class SyncMatch(
    val provider: String,
    val id: String,
    val confidence: Float = 0f,
    /** tag / audio / manual / none；用户在「换一个匹配」里选的置信度记 1，合并时总能盖过自动匹配。 */
    val method: String = "",
    val matchedAt: String = "",
) {
    /** 用户点过「不匹配」。 */
    val rejected: Boolean get() = method == METHOD_REJECTED

    companion object {
        /** 同步文件里“用户拒绝了匹配”的写法；旧版本读到只会当成平台为空、没法用的匹配。 */
        const val METHOD_REJECTED = "none"
        const val METHOD_MANUAL = "manual"
        const val METHOD_TAG = "tag"

        fun rejection(matchedAt: String): SyncMatch = SyncMatch("", "", 1f, METHOD_REJECTED, matchedAt)
    }
}

/** 建快照时一首本地歌要带上的线索；[cover] 是能公开的封面网址（匹配到的平台封面），本机封面缓存不算。 */
data class SyncTrackRefs(
    val local: SyncLocal? = null,
    val remote: SyncRemote? = null,
    val match: SyncMatch? = null,
    val cover: String = "",
)

/** 收藏歌曲；deletedAt 非空表示取消收藏的墓碑。 */
@Serializable
data class SyncFavorite(
    val key: String,
    val addedAt: String = SyncTime.nowIso(),
    val deletedAt: String? = null,
    val track: SyncTrack? = null,
)

/** 平台账号 Cookie；deletedAt 非空表示退出登录的墓碑。 */
@Serializable
data class SyncCookie(
    val provider: String,
    val value: String = "",
    val updatedAt: String = SyncTime.nowIso(),
    val deletedAt: String? = null,
)

fun SyncFavorite.changeTimeMillis(): Long = SyncTime.toMillis(deletedAt ?: addedAt)

fun SyncCookie.changeTimeMillis(): Long =
    maxOf(SyncTime.toMillis(updatedAt), SyncTime.toMillis(deletedAt))

object SyncJson {
    val format = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        // 紧凑输出：歌单多时体积能小四成左右，WebDAV 常见的 1 MB 上传上限更容易过；
        // 解码不依赖缩进，旧版本写下的带缩进基线照常能读。
    }

    fun encode(snapshot: SyncSnapshot): String = format.encodeToString(snapshot)

    fun decode(raw: String): SyncSnapshot {
        val snapshot = runCatching { format.decodeFromString<SyncSnapshot>(raw) }
            .getOrElse { throw SyncException(SyncFailureKind.Corrupt, "同步文件无法读取，本机数据没有改动。") }
        if (snapshot.schema != SCHEMA) {
            throw SyncException(SyncFailureKind.Corrupt, "同步文件格式不受支持：${snapshot.schema}")
        }
        if (snapshot.version > SCHEMA_VERSION) {
            throw SyncException(SyncFailureKind.Corrupt, "同步文件版本高于当前应用，请先更新应用。")
        }
        // v2 文件没有绑定这一项：标成“不知道”，免得 link=null 被当成“另一台设备解除了绑定”
        if (snapshot.version < LINK_SCHEMA_VERSION) {
            return snapshot.copy(playlists = snapshot.playlists.map { it.copy(linkKnown = false) })
        }
        return snapshot
    }

    fun encodePlaylist(playlist: SyncPlaylist?): String =
        if (playlist == null) "null" else format.encodeToString(playlist)

    fun decodePlaylist(raw: String): SyncPlaylist? =
        if (raw == "null") null else runCatching { format.decodeFromString<SyncPlaylist>(raw) }.getOrNull()
}

object SyncTime {
    fun nowIso(): String = Instant.ofEpochMilli(System.currentTimeMillis()).toString()

    fun toIso(millis: Long): String = Instant.ofEpochMilli(millis).toString()

    fun toMillis(value: String?): Long = runCatching { Instant.parse(value.orEmpty()).toEpochMilli() }.getOrDefault(0L)
}

fun buildSnapshot(
    playlists: List<PlaylistEntity>,
    entries: List<PlaylistEntryEntity>,
    deviceId: String,
    includeDeleted: Boolean = true,
    favorites: List<SavedSong> = emptyList(),
    favoriteTombstones: List<SavedSongTombstone> = emptyList(),
    cookies: Map<String, String> = emptyMap(),
    cookieUpdatedAt: Map<String, Long> = emptyMap(),
    /** 本地歌的线索，按 Song.key（local:sha256:…）查；平台歌不在里面。 */
    localRefs: Map<String, SyncTrackRefs> = emptyMap(),
    lxSources: List<SyncLxSource> = emptyList(),
    /** 汽水的一整套设备身份；没生成过就传 null，老客户端看到会忽略。 */
    sodaIdentity: SyncSodaIdentity? = null,
    /** 网易云播放上报的设备号；没生成过就传 null，老客户端看到会忽略。 */
    neteaseIdentity: SyncNeteaseIdentity? = null,
    /**
     * 绑定歌单是否连镜像曲目一起写。同步/上传默认 false（只带绑定）；整库导出和本机处理前备份
     * 用 true——那是换机/回滚用的完整备份，不能指望对方还连得上平台。
     */
    includeBoundTracks: Boolean = false,
): SyncSnapshot {
    val entriesByPlaylist = entries.groupBy { it.playlistId }
    return SyncSnapshot(
        deviceId = deviceId,
        playlists = playlists
            .filter { includeDeleted || it.deletedAt == null }
            .map { playlist ->
                val link = playlist.takeIf { it.bound && it.deletedAt == null }
                    ?.let {
                        SyncLink(
                            it.linkProvider,
                            it.linkId,
                            it.linkCover.takeIf { cover -> isWebUrl(cover) || com.github.mytv.music.data.subsonic.SubsonicCoverUris.isPortable(cover) }.orEmpty(),
                        )
                    }
                // 绑定歌单的内容在平台那边：只同步绑定，镜像曲目不带进文件。
                // 另一台设备按绑定自己去平台刷新，同步文件也不会被几千首的绑定歌单撑大。
                val tracks = if (playlist.deletedAt != null || (link != null && !includeBoundTracks)) emptyList() else {
                    entriesByPlaylist[playlist.id].orEmpty()
                        .sortedBy { it.position }
                        .mapNotNull { entry -> entry.toSyncTrack(localRefs) }
                }
                SyncPlaylist(
                    id = playlist.id,
                    name = playlist.name,
                    createdAt = SyncTime.toIso(playlist.createdAt),
                    updatedAt = SyncTime.toIso(playlist.updatedAt),
                    deletedAt = playlist.deletedAt?.let(SyncTime::toIso),
                    tracks = tracks,
                    link = link,
                )
            },
        favorites = favorites.mapNotNull { it.toSyncFavorite(localRefs) } +
            favoriteTombstones
                .filter { tombstone -> favorites.none { it.key == tombstone.key } }
                .filter { includeDeleted }
                .map { tombstone ->
                    SyncFavorite(
                        key = tombstone.key,
                        addedAt = SyncTime.toIso(tombstone.deletedAt),
                        deletedAt = SyncTime.toIso(tombstone.deletedAt),
                    )
                },
        cookies = cookies.entries
            .map { (provider, value) ->
                SyncCookie(
                    provider = provider,
                    value = value,
                    updatedAt = SyncTime.toIso(cookieUpdatedAt[provider] ?: 0L),
                )
            } + cookieUpdatedAt
            .filterKeys { it !in cookies }
            .map { (provider, time) ->
                SyncCookie(
                    provider = provider,
                    value = "",
                    updatedAt = SyncTime.toIso(time),
                    deletedAt = SyncTime.toIso(time),
                )
            }
            .filter { includeDeleted },
        lxSources = lxSources,
        sodaIdentity = sodaIdentity,
        neteaseIdentity = neteaseIdentity,
    )
}

private fun SavedSong.toSyncFavorite(localRefs: Map<String, SyncTrackRefs>): SyncFavorite? {
    val song = runCatching { entryJson.decodeFromString<Song>(payload) }.getOrNull() ?: return null
    return SyncFavorite(
        key = key,
        addedAt = SyncTime.toIso(updatedAt),
        track = song.toSyncTrack(localRefs),
    )
}

private val entryJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }

private fun PlaylistEntryEntity.toSyncTrack(localRefs: Map<String, SyncTrackRefs>): SyncTrack? {
    val song = runCatching { entryJson.decodeFromString<Song>(payload) }.getOrNull() ?: return null
    return song.toSyncTrack(localRefs)
}

/**
 * 歌单条目 / 收藏 → 同步文件里的一首。本地歌另外挂上线索；封面只留网址，
 * 本机封面缓存（file://）这类路径一律不出设备——旧数据里万一还留着也在这里拦下。
 */
internal fun Song.toSyncTrack(localRefs: Map<String, SyncTrackRefs> = emptyMap()): SyncTrack {
    val local = source == LOCAL_TRACK_PROVIDER
    val refs = if (local) localRefs[key] else null
    // 本地歌用匹配到的平台封面：换了匹配，别的设备上的封面跟着换
    val shownCover = when {
        local -> refs?.cover?.takeIf(::isWebUrl) ?: cover.takeIf(::isWebUrl).orEmpty()
        source.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX) &&
            com.github.mytv.music.data.subsonic.SubsonicCoverUris.isPortable(cover) -> cover
        else -> cover.takeIf(::isWebUrl).orEmpty()
    }
    return SyncTrack(
        key = key,
        provider = source,
        id = id,
        title = title,
        artist = artist,
        album = album,
        durationSec = duration,
        cover = shownCover,
        extra = if (source.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX)) {
            extra.filterKeys { it in setOf("subsonic_cover", "mbid", "isrc", "track", "disc", "year") }
        } else {
            emptyMap()
        },
        ext = if (source.startsWith(com.github.mytv.music.data.subsonic.SUBSONIC_PROVIDER_PREFIX)) ext else "",
        local = refs?.local?.takeUnless { it.isEmpty },
        remote = refs?.remote,
        match = refs?.match,
    )
}

/** 本地歌的 Song.source；和 data.local.LOCAL_SOURCE 同值，同步层不反过来依赖本地音乐库。 */
const val LOCAL_TRACK_PROVIDER = "local"

internal fun isWebUrl(value: String): Boolean =
    value.startsWith("https://", ignoreCase = true) || value.startsWith("http://", ignoreCase = true)

fun SyncTrack.toSongStub(): Song = toSong()

fun playlistSignature(playlist: SyncPlaylist?): String {
    if (playlist == null) return "null"
    return buildString {
        append(playlist.name).append('|')
        append(playlist.deletedAt.orEmpty()).append('|')
        val link = playlist.link?.takeIf { it.bound }
        if (link != null) {
            // 绑定歌单的曲目由平台决定，同步文件里也只带绑定：签名不算曲目，
            // 平台刷新（镜像换了一批歌）不会被当成“本机改过”去推一次。
            append("link:").append(link.provider).append(':').append(link.id)
        } else {
            playlist.tracks.forEach { append(it.key).append(',').append(it.title).append(',').append(it.artist).append(';') }
        }
    }
}

fun favoriteSignature(favorite: SyncFavorite?): String {
    if (favorite == null) return "null"
    return buildString {
        append(favorite.key).append('|')
        append(favorite.addedAt).append('|')
        append(favorite.deletedAt.orEmpty()).append('|')
        favorite.track?.let { append(it.title).append(',').append(it.artist) }
    }
}

fun cookieSignature(cookie: SyncCookie?): String {
    if (cookie == null) return "null"
    if (cookie.deletedAt != null || cookie.value.isBlank()) return "${cookie.provider}|deleted"
    return "${cookie.provider}|${sha256(cookie.value.toByteArray(Charsets.UTF_8))}"
}

/**
 * 整份快照的指纹：两边一样就不用上传。本地歌的线索（云端位置、匹配）单独算一段——
 * 只改了线索也要上传，但不能算进 [playlistSignature]：那是判断歌单冲突用的，
 * 两台设备各自给同一首歌换了匹配不该弹冲突，按 [SyncRefMerge] 的规则合并就行。
 */
fun snapshotSignature(snapshot: SyncSnapshot): String = buildString {
    append(snapshot.playlists.sortedBy { it.id }.joinToString("\n") { "${it.id}:${playlistSignature(it)}" })
    append("\n--favorites--\n")
    append(snapshot.favorites.sortedBy { it.key }.joinToString("\n") { "${it.key}:${favoriteSignature(it)}" })
    append("\n--cookies--\n")
    append(snapshot.cookies.sortedBy { it.provider }.joinToString("\n") { "${it.provider}:${cookieSignature(it)}" })
    append("\n--refs--\n")
    append(refsSignature(snapshot))
    append("\n--lx--\n")
    append(snapshot.lxSources.sortedBy { it.id }.joinToString("\n") { "${it.id}:${it.scriptHash}:${it.enabled}:${it.deletedAt}" })
    append("\n--soda-identity--\n")
    // 设备身份也算内容：轮换过要和别处一样被认出「本机改过」
    val identity = snapshot.sodaIdentity
    append(if (identity == null) "-" else "${identity.deviceId}:${identity.installId}:${identity.reportDeviceId}")
    append("\n--netease-identity--\n")
    val netease = snapshot.neteaseIdentity
    append(netease?.deviceId ?: "-")
}

/** 所有带线索的本地歌：key + 三组线索，排好序；同一首在几个歌单里出现只算一次。 */
fun refsSignature(snapshot: SyncSnapshot): String =
    snapshot.activeTracks()
        .filter { it.hasRefs }
        .map { track -> "${track.key}|${track.local}|${track.remote}|${track.match}" }
        .distinct()
        .sorted()
        .joinToString("\n")

/** 没删的歌单里的歌 + 还在的收藏里的歌。 */
fun SyncSnapshot.activeTracks(): Sequence<SyncTrack> =
    playlists.asSequence().filter { it.deletedAt == null }.flatMap { it.tracks.asSequence() } +
        favorites.asSequence().filter { it.deletedAt == null }.mapNotNull { it.track }

fun sha256(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
