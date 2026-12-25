package com.github.mytv.music.ui

import com.github.mytv.music.aggregate.AggregateFeedMetadata
import com.github.mytv.music.aggregate.CanonicalCollection
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.ProviderSearchState
import com.github.mytv.music.aggregate.SearchStatus
import com.github.mytv.music.data.AlbumSummary
import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.PlaylistCategory
import com.github.mytv.music.data.PlaylistEntity
import com.github.mytv.music.data.PlaylistEntryEntity
import com.github.mytv.music.data.SearchKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.TopList
import com.github.mytv.music.data.playlist.PlaylistSongHit
import com.github.mytv.music.ui.playlists.AggregateCategory
import com.github.mytv.music.ui.playlists.CategoryBranch

enum class PlaylistMode { Recommend, Category, Listening }

/**
 * 聚合分类页里一个来源的加载状态。每个来源单独请求、单独报错和重试，
 * 一个平台失败时不抹掉其他平台已经取回的歌单。
 */
data class AggregateCategorySourceUi(
    val branch: CategoryBranch,
    val playlists: List<Playlist> = emptyList(),
    /** 已成功加载到的页码；0 表示还没加载。 */
    val page: Int = 0,
    val loading: Boolean = false,
    val error: String = "",
    /** 上一次返回满一页才认为可能还有；平台没给总数时不按总数推算。 */
    val hasMore: Boolean = true,
)

/** 选中的聚合分类：按来源分组展示原生歌单，不把不同平台的歌单合成一个来源。 */
data class AggregateCategoryUi(
    val category: AggregateCategory,
    val sources: List<AggregateCategorySourceUi> = emptyList(),
) {
    val loading: Boolean get() = sources.any { it.loading }
    val anyHasMore: Boolean get() = sources.any { it.hasMore }
}

/** 全音源听歌模式里的一个平台；同名模式也各自留在这里，不按名称合并。 */
data class ListenSourceUi(
    val providerId: String,
    val providerName: String,
    val modes: List<ListeningMode> = emptyList(),
    val loading: Boolean = false,
    val error: String = "",
)

data class AggregateListenUi(
    /** 每个平台勾选的模式，可同时勾多个；混排时平台固定顺序、平台内按目录顺序。 */
    val selectedModes: Map<String, List<String>> = emptyMap(),
    /** 每条「平台 · 模式」轨道的推荐频率 1–3，键见 AggregateFeedMixer.laneKey；缺省按普通。 */
    val weights: Map<String, Int> = emptyMap(),
    val settingsReady: Boolean = false,
    val active: Boolean = false,
    val starting: Boolean = false,
    val appending: Boolean = false,
    /** 各轨道最近一次失败，键见 laneKey；只有整个平台都失败才进总错误块。 */
    val sourceErrors: Map<String, String> = emptyMap(),
    val message: String = "",
    val retryable: Boolean = false,
)

data class ChartsUiState(
    val providerId: String = "",
    val providerName: String = "",
    val supported: Boolean = true,
    val charts: List<TopList> = emptyList(),
    val featuredSongs: List<Song> = emptyList(),
    val hotSongs: List<Song> = emptyList(),
    val loading: Boolean = false,
    val error: String = "",
    val loadedAt: Long = 0L,
)

data class PlaylistsUiState(
    val providerId: String = "",
    val providerName: String = "",
    val mode: PlaylistMode = PlaylistMode.Recommend,
    val canRecommend: Boolean = true,
    val canCategorize: Boolean = true,
    /** 当前筛选是「全部音源」；此时 [providerId] 是虚拟 id，绝不能拿去请求平台。 */
    val allSources: Boolean = false,
    val recommendations: List<Playlist> = emptyList(),
    val recommendationsLoading: Boolean = false,
    val recommendationsError: String = "",
    val categories: List<PlaylistCategory> = emptyList(),
    val categoriesLoading: Boolean = false,
    val categoriesError: String = "",
    val categoryGroup: String = "全部",
    val selectedCategoryId: String = "",
    val selectedCategoryName: String = "",
    val categoryPlaylists: List<Playlist> = emptyList(),
    val categoryPage: Int = 1,
    val categoryLoading: Boolean = false,
    val categoryError: String = "",
    val categoryOpen: Boolean = false,
    /** 全音源分类汇总；每项保留各平台原生分类，进入后分别按来源取数。 */
    val aggregateCategories: List<AggregateCategory> = emptyList(),
    val aggregateCategoriesLoading: Boolean = false,
    val aggregateCategoriesError: String = "",
    /** 分类列表拉取失败的具体来源：其余来源仍可浏览，可按来源单独重试。 */
    val aggregateSourceErrors: Map<String, String> = emptyMap(),
    val aggregateGroup: String = "全部",
    val aggregateSelectedKey: String = "",
    /** 选中的聚合分类；null 表示还在分类总览。 */
    val aggregateCategory: AggregateCategoryUi? = null,
    /** 全音源听歌模式：按平台分组，各组独立加载与报错。 */
    val listenSources: List<ListenSourceUi> = emptyList(),
    val aggregateListen: AggregateListenUi = AggregateListenUi(),
    val listenSourcesLoading: Boolean = false,
    val canListen: Boolean = false,
    val listenModes: List<ListeningMode> = emptyList(),
    val listenLoading: Boolean = false,
    val listenError: String = "",
    val listenGroup: String = "全部",
    /** 正在播放的听歌模式 id，卡片上给一个“正在播放”标记。 */
    val listenActive: String = "",
    /** 正在起播的模式 id，卡片上显示转圈。 */
    val listenStarting: String = "",
    val quickListenStarting: Boolean = false,
) {
    val listenGroups: List<String> get() = listenModes.map { it.group }.filter { it.isNotBlank() }.distinct()
    val visibleListenModes: List<ListeningMode>
        get() = if (listenGroup.isBlank() || listenGroup == "全部") listenModes
        else listenModes.filter { it.group == listenGroup }
}

data class SearchUiState(
    val query: String = "",
    val submittedQuery: String = "",
    /** 每提交一次搜索加一：手机面板替电视提交时，搜索页据此收起输入、露出结果（同一个词再搜一次也算）。 */
    val submission: Int = 0,
    val kind: SearchKind = SearchKind.Song,
    val aggregateGroups: List<CanonicalTrack> = emptyList(),
    val aggregateCollections: List<CanonicalCollection> = emptyList(),
    val providerStates: Map<String, ProviderSearchState> = emptyMap(),
    val collectionProviderStates: Map<String, ProviderSearchState> = emptyMap(),
    val aggregateStatus: SearchStatus = SearchStatus.Idle,
    val collectionStatus: SearchStatus = SearchStatus.Idle,
    val loading: Boolean = false,
    val hasMore: Boolean = false,
    val page: Int = 1,
    val error: String = "",
    /** [SearchKind.MyPlaylists] 的结果：全歌单并集里找过的歌，带它所在的歌单名。 */
    val myPlaylistHits: List<PlaylistSongHit> = emptyList(),
    /** 输入中的平台候选词（联想）；提交或清空后清掉。 */
    val suggestions: List<String> = emptyList(),
    /** 搜索首页的热门搜索词；加载一次后在进程内复用。 */
    val hotKeywords: List<String> = emptyList(),
) {
    val hasQuery: Boolean get() = submittedQuery.isNotBlank()
    val landing: Boolean get() = submittedQuery.isBlank()
}

/** 听歌模式队列里每首歌 extra 上的标记，值是模式 id；换队列后靠它判断还要不要继续续流。 */
const val LISTENING_FEED_MARK = "listening_mode"

/**
 * 正在续流的听歌模式，海报墙据此把队列排成带子。[modeId] 等于队列里歌曲 extra 的 [LISTENING_FEED_MARK]；
 * [appending] 为 true 时正在队尾续取下一批。换队列（play）后变回 null，App 重启后也是 null。
 */
data class ListeningFeedUi(
    val modeId: String,
    val name: String,
    val providerId: String,
    val providerName: String,
    val appending: Boolean,
    val aggregate: Boolean = false,
) {
    /** 这首歌是不是这条推荐流里的：正在放的歌属于它时，海报墙才按带子排。 */
    fun owns(song: Song?): Boolean = song?.extra?.get(if (aggregate) AggregateFeedMetadata.SESSION else LISTENING_FEED_MARK) == modeId
}

enum class CollectionKind { Chart, Playlist, Album, Artist, Similar }

/** 登录平台的账号资料；资料接口拿不到时 detail 为空，界面只显示“已登录”。 */
data class AccountProfile(
    val providerId: String,
    val nickname: String = "",
    val avatar: String = "",
    val detail: String = "",
)

/**
 * 把平台返回的资料变成账号卡片要显示的那份。
 *
 * 昵称为空是合法情况：Apple Music 只暴露订阅状态，不向网页端给昵称和头像
 * （见 `AppleProvider.accountInfo`）。这时候昵称退回平台名，会员等级照样要显示，
 * 所以判成功看的是「接口通了」，不是「拿到了昵称」。
 */
fun accountProfileOf(providerId: String, platformName: String, info: com.github.mytv.music.data.native.AccountInfo): AccountProfile =
    AccountProfile(
        providerId = providerId,
        nickname = info.nickname.trim().ifBlank { platformName },
        avatar = info.avatar,
        detail = info.detail,
    )

data class CollectionUiState(
    /** 详情页 key（`类型|平台|id`），路由参数和 MusicViewModel 的分页缓存都按它找这一页。 */
    val key: String = "",
    val kind: CollectionKind = CollectionKind.Playlist,
    val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val cover: String = "",
    val source: String = "",
    val sourceName: String = "",
    val songs: List<Song> = emptyList(),
    val loading: Boolean = false,
    val error: String = "",
    /** 专辑页头部：发行时间、厂牌、类型、简介、主歌手；平台没给时为 null。 */
    val album: AlbumSummary? = null,
    /** 专辑页底部“更多专辑”：同一歌手的其他专辑（不含这张）。 */
    val moreAlbums: List<AlbumSummary> = emptyList(),
)

data class LocalPlaylistSummary(
    val id: String,
    val name: String,
    val trackCount: Int,
    val updatedAt: Long,
    val dirty: Boolean,
    /** 绑定的平台歌单（provider + 平台 id）；非空表示跟随平台更新。 */
    val linkProvider: String = "",
    val linkId: String = "",
    val linkCover: String = "",
    val linkSyncedAt: Long = 0L,
    /** 总览“最近添加”排序用；编辑歌曲只改 updatedAt，不改创建时间。 */
    val createdAt: Long = updatedAt,
) {
    val bound get() = linkProvider.isNotBlank() && linkId.isNotBlank()
}

/**
 * 「加到歌单」面板里点一下（加入、移出、新建并加入）的结果。面板是单独的窗口，外壳的 Snackbar 被它盖着，
 * 提示由面板自己显示：[changed] 为 false 时 [text] 是原因，[error] 为 true 是失败（登录、收藏的歌单、平台出错）；
 * [removed] 是移出的原条目，撤销时按原位置插回。
 */
data class PlaylistEditResult(
    val changed: Boolean,
    val text: String = "",
    val error: Boolean = false,
    val removed: List<PlaylistEntryEntity> = emptyList(),
)

/** 播放队列移出的一首：撤销时按原位置（队列变短了放末尾）插回。[track] 是聚合曲目，旧数据对不上时为 null。 */
data class QueueRemoval(val index: Int, val song: Song, val track: CanonicalTrack?)

data class LocalPlaylistDetail(
    val playlist: PlaylistEntity,
    val entries: List<PlaylistEntryEntity>,
    val songs: List<Song>,
    val songByPosition: Map<Int, Song> = emptyMap(),
)

data class LibrarySearchUiState(
    val query: String = "",
    val results: List<Song> = emptyList(),
    val loading: Boolean = false,
    val error: String = "",
)

sealed interface UiEvent {
    data class OpenCollection(val title: String, val key: String) : UiEvent
    /** 从迷你播放器回到当前队列所属的自建歌单。 */
    data class OpenLocalPlaylist(val id: String) : UiEvent

    /** 打开歌手页；[key] 见 ArtistPages。 */
    data class OpenArtist(val key: String) : UiEvent
    data class Message(val text: String) : UiEvent

    /**
     * 只在本机的本地歌加进了已同步的歌单 / 收藏：提示一句，带“上传”按钮（设计稿第 ② 张底部）。
     * [ids] 是要提示上传的那几首的本地身份，点了打开上传面板。只提示，从不自动上传。
     */
    data class UploadPrompt(val text: String, val ids: List<String>) : UiEvent

    /** 收藏已经落库，只是后台自动分类失败；提示里要说明收藏保留，别让用户以为没收藏上。 */
    data class AiClassificationFailed(val title: String) : UiEvent
    /** 收藏后 AI 把歌写进了平台云歌单：提示条带“撤销”，点了只移除本次新增的那一条。 */
    class AiClassified(val text: String, val undo: () -> Unit) : UiEvent
}

data class LinkPreview(val link: Boolean, val text: String)

/** 从文件导入的进度（设计稿 06 节 ⑬）：读文件 → 预览 → 写库。外壳按它挂导入预览面板，从哪一页导入都盖在上面。 */
sealed interface TransferUi {
    data object Idle : TransferUi

    /** 读文件、本地匹配、咪咕换取；[step] 是面板上的进度文字。 */
    data class Reading(val fileName: String, val step: String, val fromPhone: Boolean = false) : TransferUi

    data class Preview(val plan: com.github.mytv.music.data.transfer.ImportPlan) : TransferUi

    data class Applying(val plan: com.github.mytv.music.data.transfer.ImportPlan) : TransferUi
}

/**
 * 登录成功后问一次「把这些歌单导入成绑定歌单」（设计稿 docs/platform-import.html）。
 * 列表拿回来才出面板；[songs] 是空表示还没拉、或者这个平台没有歌单。
 */
data class PlatformImportUi(
    val provider: String = "",
    val providerName: String = "",
    /** 平台给的全部歌单，按平台返回的顺序。 */
    val playlists: List<com.github.mytv.music.data.Playlist> = emptyList(),
    /** 已经绑过同一平台歌单的远端 id，这些行灰掉。 */
    val boundIds: Set<String> = emptySet(),
    /** 同名普通歌单会合并进去的名字。 */
    val mergeableNames: Set<String> = emptySet(),
    val loading: Boolean = false,
    val error: String = "",
    /** 正在导入第几个 / 共几个；null 表示不在导入。 */
    val applying: Pair<Int, Int>? = null,
) {
    val open get() = provider.isNotBlank()
}
