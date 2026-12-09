package com.github.mytv.music.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

@Serializable
data class ProviderInfo(
    @SerialName("ID") val id: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("Search") val search: Boolean = false,
    @SerialName("Download") val download: Boolean = false,
    @SerialName("Lyrics") val lyrics: Boolean = false,
    @SerialName("ParseSong") val parseSong: Boolean = false,
    @SerialName("SearchPlaylist") val searchPlaylist: Boolean = false,
    @SerialName("RecommendedPlaylists") val recommendedPlaylists: Boolean = false,
    @SerialName("PlaylistSongs") val playlistSongs: Boolean = false,
    @SerialName("ParsePlaylist") val parsePlaylist: Boolean = false,
    @SerialName("SearchAlbum") val searchAlbum: Boolean = false,
    @SerialName("SearchArtist") val searchArtist: Boolean = false,
    @SerialName("AlbumSongs") val albumSongs: Boolean = false,
    @SerialName("ParseAlbum") val parseAlbum: Boolean = false,
    @SerialName("UserPlaylists") val userPlaylists: Boolean = false,
    @SerialName("QRLogin") val qrLogin: Boolean = false,
    /** 支持用户名 + 密码登录（music.op.wiki 的 MHub 账号）。 */
    @SerialName("PasswordLogin") val passwordLogin: Boolean = false,
    @SerialName("PlaylistCategories") val playlistCategories: Boolean = false,
    @SerialName("TopLists") val topLists: Boolean = false,
    @SerialName("TopListSongs") val topListSongs: Boolean = false,
    @SerialName("HotSongs") val hotSongs: Boolean = false,
    @SerialName("ListeningModes") val listeningModes: Boolean = false,
    /** 能往平台歌单里加歌 / 删歌；没有这个能力的平台编辑绑定歌单仍然解绑。 */
    @SerialName("PlaylistWrite") val playlistWrite: Boolean = false,
    /** 能把整张歌单的新顺序写回平台；只对自建歌单有效。 */
    @SerialName("PlaylistReorder") val playlistReorder: Boolean = false,
    /** 能读取歌曲评论；只读公开评论，不提供点赞或发布。 */
    @SerialName("Comments") val comments: Boolean = false,
    /** 这个平台有没有需要用户登录的能力；纯公开 API 的平台（music.op.wiki）为 false。 */
    @SerialName("LoginRequired") val loginRequired: Boolean = true,
    @SerialName("Unstable") val unstable: String = "",
    @SerialName("Note") val note: String = "",
)

@Serializable
data class Song(
    val id: String = "",
    val name: String = "",
    val artist: String = "",
    val album: String = "",
    @SerialName("album_id") val albumId: String = "",
    val duration: Int = 0,
    val size: Long = 0,
    val bitrate: Int = 0,
    val source: String = "",
    val url: String = "",
    val ext: String = "",
    val cover: String = "",
    val link: String = "",
    val extra: Map<String, String> = emptyMap(),
    @SerialName("is_invalid") val isInvalid: Boolean = false,
    @SerialName("is_vip") val isVip: Boolean = false,
) {
    val key get() = "$source:$id"

    /** 直播流（云听电台）：没有时长，播放器里不显示进度、不参与听歌计时。 */
    val isLive get() = extra["live"] == "1"
    val title get() = name.ifBlank { "未命名歌曲" }
    /** B 站把 UP 主单独放在 extra，artist 仍保留标题里拆出的歌手，供聚合匹配使用。 */
    val uploader get() = extra["uploader"].orEmpty()
    val displayArtist get() = if (source == "bilibili") uploader.ifBlank { artist } else artist
    val subtitle get() = listOf(displayArtist, album).filter { it.isNotBlank() }.joinToString(" · ")
}

@Serializable
data class Playlist(
    val id: String = "",
    val name: String = "",
    val cover: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("play_count") val playCount: Long = 0,
    val creator: String = "",
    val description: String = "",
    val source: String = "",
    val link: String = "",
    val extra: Map<String, String> = emptyMap(),
)

/**
 * 听歌模式：平台按场景 / 心情 / 风格预置的入口，点进去是服务端实时生成的推荐流，
 * 不是固定曲目表。和歌单的区别在于没有确定的歌曲列表，每次开播都会重新出歌。
 */
@Serializable
data class ListeningMode(
    val id: String = "",
    val name: String = "",
    val cover: String = "",
    val subtitle: String = "",
    val source: String = "",
    val group: String = "",
    val extra: Map<String, String> = emptyMap(),
)

@Serializable
data class TopList(
    val id: String = "",
    val name: String = "",
    val cover: String = "",
    val description: String = "",
    @SerialName("update_frequency") val updateFrequency: String = "",
    @SerialName("track_count") val trackCount: Int = 0,
    @SerialName("play_count") val playCount: Long = 0,
    val source: String = "",
    val link: String = "",
    val extra: Map<String, JsonElement> = emptyMap(),
)

@Serializable
data class PlaylistCategory(
    val id: String = "",
    val name: String = "",
    val group: String = "",
    val source: String = "",
    /** 平台给的真实歌单数；null 表示平台没有提供，界面不能当成 0 或自行推算。 */
    val count: Int? = null,
    val hot: Boolean = false,
)

@Serializable
data class CollectionResult(val item: Playlist = Playlist(), val songs: List<Song> = emptyList())

@Serializable
data class QRSession(val key: String = "", val url: String = "", @SerialName("image_url") val imageUrl: String = "")

@Serializable
data class QRCreateResult(@SerialName("session_id") val sessionId: String = "", val session: QRSession = QRSession())

@Serializable
data class QRCheckResult(
    val status: String = "",
    val message: String = "",
    val cookie: String = "",
    /** 二维码被平台刷新时带回新图（QQ 的官方登录页会自己换码），界面跟着换。 */
    @SerialName("image_url") val imageUrl: String = "",
)

enum class RepeatMode { Off, All, One }
enum class SearchKind(val label: String) {
    Song("单曲"),
    Playlist("歌单"),
    Album("专辑"),
    Artist("歌手"),
    /** 全歌单找歌：只在自己歌单（自建 + 绑定 + 收藏）的并集里找，不联网。 */
    MyPlaylists("我的歌单"),
    Link("链接"),
}
