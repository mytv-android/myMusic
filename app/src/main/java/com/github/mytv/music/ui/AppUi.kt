package com.github.mytv.music.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.automirrored.filled.CallMerge
import com.github.mytv.music.ui.components.AppAlertDialog
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.FocusSurface
import com.github.mytv.music.ui.components.PlaylistGroupTabs
import com.github.mytv.music.ui.components.SectionLabel
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.tvFieldFocusExit
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.library.CountTag
import com.github.mytv.music.ui.library.libraryPlaylistGroups
import com.github.mytv.music.ui.library.libraryPlaylistTabCounts
import androidx.compose.material3.toShape
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.Comment
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.FindReplace
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.heading
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.github.mytv.music.ui.adaptive.DialogAvoidsFold
import com.github.mytv.music.aggregate.Availability
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.PlaybackMode
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.availabilityOf
import com.github.mytv.music.data.AudioOutputMode
import com.github.mytv.music.data.AudioQualityNetwork
import com.github.mytv.music.data.CrossfadeAnimation
import com.github.mytv.music.data.CrossfadeMode
import com.github.mytv.music.data.DownloadRecord
import com.github.mytv.music.data.MiniPlayerTarget
import com.github.mytv.music.data.PlaybackIslandMode
import com.github.mytv.music.data.SearchKind
import com.github.mytv.music.data.Playlist
import com.github.mytv.music.data.ProviderInfo
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.stats.StatsFormat
import com.github.mytv.music.data.stats.StatsPeriod
import com.github.mytv.music.data.TopList
import com.github.mytv.music.data.sync.SyncStrategy
import com.github.mytv.music.data.update.InstallResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MusicActions(private val model: MusicViewModel) {
    fun selectChartSource(id: String) = model.selectChartSource(id)
    fun refreshCharts() = model.refreshCharts()
    fun retryCharts() = model.retryCharts()
    fun openChart(chart: TopList) = model.openChart(chart)

    fun selectPlaylistSource(id: String) = model.selectPlaylistSource(id)
    fun refreshPlaylists() = model.refreshPlaylists()
    fun setPlaylistMode(mode: PlaylistMode) = model.setPlaylistMode(mode)
    fun setAggregateGroup(group: String) = model.setAggregateGroup(group)
    fun selectAggregateCategory(category: com.github.mytv.music.ui.playlists.AggregateCategory) =
        model.selectAggregateCategory(category)
    fun clearAggregateCategory() = model.clearAggregateCategory()
    fun loadMoreAggregateSource(providerId: String) = model.loadMoreAggregateSource(providerId)
    fun retryAggregateCategorySource(providerId: String) = model.retryAggregateCategorySource(providerId)
    fun retryAggregateCategoriesSource(providerId: String) = model.retryAggregateCategoriesSource(providerId)
    fun selectListenGroup(group: String) = model.selectListenGroup(group)
    fun refreshListeningModes() = model.refreshListeningModes()
    fun retryListenSource(providerId: String) = model.retryListenSource(providerId)
    fun startAggregateListen() = model.startAggregateListen()
    fun setAggregateListenSelection(selection: Map<String, List<String>>) = model.setAggregateListenSelection(selection)
    fun setAggregateListenWeight(providerId: String, modeId: String, weight: Int) =
        model.setAggregateListenWeight(providerId, modeId, weight)
    fun refreshAggregateListen() = model.refreshAggregateListen()
    fun retryAggregateListen() = model.retryAggregateListen()
    fun playListeningMode(mode: com.github.mytv.music.data.ListeningMode) = model.playListeningMode(mode)
    fun quickListen() = model.quickListen()
    fun setCategoryGroup(group: String) = model.setCategoryGroup(group)
    fun selectCategory(category: com.github.mytv.music.data.PlaylistCategory) = model.selectCategory(category)
    fun clearCategory() = model.clearCategory()
    fun categoryPage(page: Int) = model.categoryPage(page)
    fun openPlaylist(playlist: com.github.mytv.music.data.Playlist, album: Boolean = false) = model.openPlaylist(playlist, album)

    fun openArtist(playlist: com.github.mytv.music.data.Playlist) = model.openArtist(playlist)
    /** 歌手页的专辑卡片、专辑页的“更多专辑”。 */
    fun openAlbum(album: com.github.mytv.music.data.AlbumSummary) = model.openAlbum(album)
    /** 歌曲上的歌手名 → 歌手页；[song] 决定先在哪个平台上找。 */
    fun openArtistByName(name: String, song: Song? = null) = model.openArtistByName(name, song)
    /** 歌曲 → 它所在的专辑页。 */
    fun openAlbumOf(song: Song) = model.openAlbumOf(song)
    fun retryArtist(key: String) = model.retryArtist(key)
    fun loadMoreArtistAlbums(key: String) = model.loadMoreArtistAlbums(key)
    fun playArtist(key: String, shuffle: Boolean = false) = model.playArtist(key, shuffle)
    fun queueArtist(key: String) = model.queueArtist(key)
    fun saveArtistSongs(key: String) = model.saveArtistSongs(key)
    fun playCollection(openPlayer: Boolean = true) = model.playCollection(openPlayer)
    fun saveCollection() = model.saveCollectionToLibrary()
    fun retryCollection() = model.retryCollection()
    fun closeCollection() = model.closeCollection()
    fun loadMoreCategory() = model.loadMoreCategory()
    fun retryCategory() = model.retryCategory()
    fun playChart(chart: TopList) = model.playChart(chart)
    fun playPlaylist(playlist: com.github.mytv.music.data.Playlist, album: Boolean = false) = model.playPlaylist(playlist, album)
    fun queueCollection() = model.enqueueCollection()
    suspend fun coverSeed(url: String): Int? = model.coverSeed(url)

    fun setSearchQuery(value: String) = model.setSearchQuery(value)
    fun loadHotSearchKeywords() = model.loadHotSearchKeywords()
    fun submitSearch(value: String) = model.submitSearch(value)
    fun setSearchKind(kind: SearchKind) = model.setSearchKind(kind)
    fun clearSearch() = model.clearSearch()
    fun removeHistory(query: String) = model.removeSearchHistory(query)
    fun clearHistory() = model.clearSearchHistory()
    fun searchMore() = model.searchMore()
    fun isLink(value: String) = model.isLinkQuery(value)
    fun openLink(value: String) = model.openLink(value)
    fun restoreHistory(items: List<String>) = model.restoreSearchHistory(items)
    fun retryFailedSearch() = model.retryFailedSearch()

    fun openSource(track: CanonicalTrack, queue: List<CanonicalTrack>) = model.openSource(track, queue)
    fun openSourceForSong(song: Song, queue: List<Song>) = model.openSourceForSong(song, queue)
    fun closeSource() = model.closeSource()
    fun chooseSource(providerId: String, remember: Boolean) = model.chooseSource(providerId, remember)
    fun openQuality() = model.openQuality()
    fun closeQuality() = model.closeQuality()
    fun refreshQuality() = model.refreshQuality()
    fun selectQuality(id: String) = model.selectQuality(id)
    fun restoreDefaultQuality() = model.restoreDefaultQuality()
    fun playAlternative(track: CanonicalTrack, source: TrackSource) = model.playAlternative(track, source)
    fun splitSource(track: CanonicalTrack, source: TrackSource) = model.splitSource(track, source)
    fun openMerge(track: CanonicalTrack) = model.openMerge(track)
    fun closeMerge() = model.closeMerge()
    fun mergeTo(track: CanonicalTrack) = model.mergeTo(track)
    fun mergeAlternative(track: CanonicalTrack, source: TrackSource) = model.mergeAlternative(track, source)

    /** [openPlayer] 为 false 时不弹出播放页（详情页海报视图里的播放全部 / 随机 / 大卡上的“播放”）。 */
    fun play(song: Song, queue: List<Song>, openPlayer: Boolean = true) = model.play(song, queue, openPlayer)
    fun playLocalPlaylist(song: Song, queue: List<Song>, playlistId: String, title: String, openPlayer: Boolean = true) =
        model.playLocalPlaylist(song, queue, playlistId, title, openPlayer)
    fun playSavedSongs(records: List<com.github.mytv.music.data.SavedSong>) = model.playSavedSongs(records)
    fun playTrack(track: CanonicalTrack, queue: List<CanonicalTrack>) = model.playTrack(track, queue)
    fun transport(action: String) = model.transport(action)
    fun startRecognition() = model.startRecognition()
    fun dismissRecognition() = model.dismissRecognition()
    fun seek(position: Long) = model.seek(position)
    fun openPlayer() = model.openPlayer(true)
    fun closePlayer() = model.openPlayer(false)
    fun openPosterWall() = model.openPosterWall()
    fun closePosterWall() = model.closePosterWall()
    /** 迷你播放器等“正在播放”入口的点按：按设置打开播放页或海报墙。写着“打开播放页 / 全屏播放”的按钮仍用 [openPlayer]。 */
    fun openNowPlaying() = model.openNowPlaying()
    fun openPlaybackOrigin() = model.openPlaybackOrigin()
    fun consumePlaybackLocate() = model.consumePlaybackLocate()
    fun playQueueIndex(index: Int) = model.playQueueIndex(index)
    fun moveQueueItemNext(index: Int, songKey: String) = model.moveQueueItemNext(index, songKey)
    /** 手机点歌的上移 / 下移：同 Player.moveMediaItem，挪不成返回 false。 */
    fun moveQueueItem(from: Int, to: Int, songKey: String): Boolean = model.moveQueueItem(from, to, songKey)
    fun playSongNext(song: Song) = model.playSongNext(song)
    fun playSongsNext(songs: List<Song>) = model.playSongsNext(songs)
    fun singNow(song: Song) = model.singNow(song)
    fun ensurePlaying() = model.ensurePlaying()
    fun playTracksNext(tracks: List<CanonicalTrack>) = model.playTracksNext(tracks)
    /** 一首接到队列末尾（滑动的「加到播放队列」）。 */
    fun addToQueue(song: Song) = model.addToQueue(song)
    /** 播放队列移出一首；正在放的不能移，返回 null。返回值交给 [restoreQueueItem] 撤销。 */
    fun removeQueueIndex(index: Int, songKey: String? = null): QueueRemoval? = model.removeQueueIndex(index, songKey)
    fun restoreQueueItem(removal: QueueRemoval) = model.restoreQueueItem(removal)
    /** 电视点歌台：聚合搜索、点歌（[next] 是顶歌），返回给手机看的话。 */
    suspend fun searchForKaraoke(query: String): List<CanonicalTrack> = model.searchForKaraoke(query)
    fun orderTrack(track: CanonicalTrack, next: Boolean): String = model.orderTrack(track, next)
    fun orderSong(song: Song, next: Boolean): String = model.orderSong(song, next)
    /** 播放进度（每 100ms），只在需要画进度的叶子里读，见 MusicViewModel.position。 */
    val position: kotlinx.coroutines.flow.StateFlow<Long> get() = model.position
    fun clearQueue() = model.clearQueue()
    fun favorite(song: Song) = model.toggleFavorite(song)
    internal fun addFavorite(song: Song) = model.addFavorite(song)
    /** 多选批量收藏。 */
    fun addFavorites(songs: List<Song>) = model.addFavorites(songs)
    internal fun removeFavorite(song: Song) = model.removeFavorite(song)
    internal fun undoFavorite(removal: kotlinx.coroutines.Deferred<MusicViewModel.FavoriteUndo?>) = model.undoFavorite(removal)
    internal fun supportsNativeFavorite(providerId: String) = model.supportsNativeFavorite(providerId)
    internal suspend fun favoritePlaylistChoices(providerId: String, cookie: String) =
        model.favoritePlaylistChoices(providerId, cookie)
    internal suspend fun saveFavoriteSync(
        providerId: String,
        mode: com.github.mytv.music.data.FavoriteSyncMode,
        playlist: Playlist?,
        cookie: String,
    ) = model.saveFavoriteSync(providerId, mode, playlist, cookie)
    internal suspend fun setFavoriteSyncEnabled(enabled: Boolean) = model.setFavoriteSyncEnabled(enabled)
    internal suspend fun saveAiSettings(settings: com.github.mytv.music.data.ai.AiSettings) =
        model.saveAiSettings(settings)
    internal fun addRecommendation(target: PlaylistRecommendation) = model.addRecommendation(target)
    fun download(song: Song) = model.download(song)
    fun saveCover(song: Song) = model.saveCover(song)
    /** 多选批量：把选中歌曲的封面都存进相册。 */
    fun saveCovers(songs: List<Song>) = model.saveCovers(songs)
    /** 搜索结果批量存封面。 */
    fun saveTrackCovers(tracks: List<CanonicalTrack>) = model.saveTrackCovers(tracks)
    /** 收藏到平台账号（汽水的「我喜欢的音乐」）；平台没实现或没登录时由界面提示。 */
    fun collectOnPlatform(song: Song) = model.collectOnPlatform(song)
    fun openDeepLink() = model.openDeepLink()
    fun supportsComments(song: Song): Boolean = model.supportsComments(song)
    suspend fun comments(song: Song, page: Int, limit: Int = 20) = model.songComments(song, page, limit)
    /** 相似歌曲：平台没实现时界面不显示入口；点开后作为临时歌单详情页，浏览时不写歌单、也不改播放队列。 */
    fun supportsSimilarSongs(song: Song): Boolean = model.supportsSimilarSongs(song)
    fun openSimilarSongs(song: Song) = model.openSimilarSongs(song)
    fun clearError() = model.clearError()
    fun clearNotice() = model.clearNotice()

    fun createPlaylist(name: String) = model.createPlaylist(name)
    fun setLibraryPlaylistSort(value: com.github.mytv.music.data.LibraryPlaylistSort) = model.setLibraryPlaylistSort(value)
    fun toggleLibraryPlaylistReverse() = model.toggleLibraryPlaylistReverse()
    fun renamePlaylist(id: String, name: String) = model.renamePlaylist(id, name)
    fun deletePlaylist(id: String) = model.deletePlaylist(id)
    fun addSongToPlaylist(id: String, song: Song) = model.addSongToPlaylist(id, song)
    fun addSongsToPlaylist(id: String, songs: List<Song>) = model.addSongsToPlaylist(id, songs)
    fun addSongsToNewPlaylist(name: String, songs: List<Song>) = model.addSongsToNewPlaylist(name, songs)

    /** 自建歌单列表（「加到歌单」面板自己取，播放页不用为它多传一层参数）。 */
    val localPlaylists: kotlinx.coroutines.flow.StateFlow<List<LocalPlaylistSummary>> get() = model.localPlaylists
    /** 这首（含同一首的其他平台版本）在哪些自建歌单里，按歌单 id。 */
    fun playlistsContaining(song: Song): kotlinx.coroutines.flow.Flow<Set<String>> = model.playlistsContaining(song)
    /** 「加到歌单」面板的加入 / 移出 / 新建并加入：提示交回面板显示（见 [PlaylistEditResult]）。 */
    fun addSongToPlaylistQuietly(id: String, song: Song) = model.addSongToPlaylistQuietly(id, song)
    fun removeSongFromPlaylist(id: String, song: Song) = model.removeSongFromPlaylistQuietly(id, song)
    fun createPlaylistWithSong(name: String, song: Song) = model.createPlaylistWithSongQuietly(name, song)
    fun createPlaylistWithSongs(name: String, songs: List<Song>) = model.createPlaylistWithSongsQuietly(name, songs)
    fun removeEntry(id: String, position: Int) = model.removePlaylistEntry(id, position)
    fun removeEntries(id: String, positions: List<Int>) = model.removePlaylistEntries(id, positions)
    fun moveEntry(id: String, position: Int, delta: Int) = model.movePlaylistEntry(id, position, delta)
    /** [providerId] 非空时在该平台里搜索（绑定歌单的“添加”用），否则用默认浏览来源。 */
    fun searchLibrary(query: String, providerId: String? = null) = model.searchLibrarySongs(query, providerId)
    fun clearLibrarySearch() = model.clearLibrarySearch()

    /** 平台歌单绑定：同步该平台歌单 / 解除绑定。 */
    fun syncBoundPlaylist(id: String) = model.refreshBoundPlaylist(id, manual = true)
    fun refreshBoundPlaylist(id: String) = model.refreshBoundPlaylist(id)
    fun unbindPlaylist(id: String) = model.unbindPlaylist(id)
    fun checkBoundPlaylistAccess(id: String) = model.checkBoundPlaylistAccess(id)

    /** 绑定歌单的可写状态（按本地歌单 id），详情页据此显示只读 / 可修改。 */
    val boundAccess: kotlinx.coroutines.flow.StateFlow<Map<String, BoundPlaylistAccess>>
        get() = model.boundAccess
    fun playDownload(record: DownloadRecord) = model.playDownloaded(record)
    fun playDownloads(records: List<DownloadRecord>) = model.playDownloaded(records)
    fun deleteDownload(record: DownloadRecord) = model.deleteDownload(record)
    fun exportDownloads(records: List<DownloadRecord>) = model.exportDownloads(records)
    fun restoreEntry(entry: com.github.mytv.music.data.PlaylistEntryEntity) =
        model.insertPlaylistEntry(entry.playlistId, entry.position, entry.songKey, entry.payload)
    fun clearPlayHistory() = model.clearPlayHistory()
    fun removePlayHistory(key: String) = model.removePlayHistory(key)

    // 听歌统计
    val listeningStats get() = model.listeningStats
    val statsBrief get() = model.statsBrief
    fun loadListeningStats(period: StatsPeriod) = model.loadListeningStats(period)
    fun playStatsSong(trackKey: String) = model.playStatsSong(trackKey)
    fun setListeningStatsEnabled(value: Boolean) = model.setListeningStatsEnabled(value)
    fun clearListeningStats() = model.clearListeningStats()
    fun exportListeningStats(period: StatsPeriod, format: StatsFormat, onResult: (Result<String>) -> Unit) =
        model.exportListeningStats(period, format, onResult)
    fun restoreSaved(songs: List<com.github.mytv.music.data.SavedSong>) = model.restoreSavedSongs(songs)
    fun importLink(link: String) = model.openLink(link)

    fun selectProvider(id: String) = model.selectProvider(id)
    fun setTheme(value: String) = model.selectTheme(value)
    fun setLayoutMode(value: com.github.mytv.music.ui.theme.LayoutMode) = model.setLayoutMode(value)
    fun setColorSource(value: com.github.mytv.music.ui.theme.ColorSource) = model.setColorSource(value)
    fun setCustomSeed(value: Int) = model.setCustomSeed(value)
    fun setBrowseStyle(value: com.github.mytv.music.ui.theme.SchemeStyle) = model.setBrowseStyle(value)
    fun setPlayerStyle(value: com.github.mytv.music.ui.theme.SchemeStyle) = model.setPlayerStyle(value)
    fun setContrast(value: Float) = model.setContrast(value)
    fun setInterfaceScale(value: Int) = model.setInterfaceScale(value)
    fun setFontScale(value: com.github.mytv.music.ui.theme.FontScale) = model.setFontScale(value)
    fun setHapticStrength(value: com.github.mytv.music.data.HapticStrength) = model.setHapticStrength(value)
    fun setAmoled(value: Boolean) = model.setAmoled(value)
    fun setBlurMode(value: com.github.mytv.music.ui.theme.BlurMode) = model.setBlurMode(value)
    fun setLyricsBackground(value: com.github.mytv.music.data.LyricsBackgroundMode) = model.setLyricsBackground(value)
    fun setNotificationLyricsMode(value: com.github.mytv.music.data.NotificationLyricsMode) =
        model.setNotificationLyricsMode(value)
    fun setFloatingLyricsEnabled(value: Boolean) = model.setFloatingLyricsEnabled(value)
    fun setFloatingLyricsLocked(value: Boolean) = model.setFloatingLyricsLocked(value)
    fun setPlaybackIslandMode(value: PlaybackIslandMode) = model.setPlaybackIslandMode(value)
    fun setFloatingLyricsColor(textColor: Int? = null, secondaryColor: Int? = null) =
        model.setFloatingLyricsColor(textColor, secondaryColor)
    fun setFloatingLyricsStyle(transform: (com.github.mytv.music.data.FloatingLyricsStyle) -> com.github.mytv.music.data.FloatingLyricsStyle) =
        model.setFloatingLyricsStyle(transform)
    fun setFloatingLyricsFollowCoverColor(value: Boolean) = model.setFloatingLyricsFollowCoverColor(value)
    fun setFloatingLyricsFontScale(value: Float) = model.setFloatingLyricsFontScale(value)
    fun setLyriconProviderEnabled(value: Boolean) = model.setLyriconProviderEnabled(value)
    fun setLyriconSubscriberEnabled(value: Boolean) = model.setLyriconSubscriberEnabled(value)
    fun setSuperLyricEnabled(value: Boolean) = model.setSuperLyricEnabled(value)
    fun setRhythmIntensity(value: com.github.mytv.music.data.RhythmIntensity) = model.setRhythmIntensity(value)
    fun setCoverShape(value: com.github.mytv.music.data.CoverShapeChoice) = model.setCoverShape(value)
    fun setTvAmbientClock(value: Boolean) = model.setTvAmbientClock(value)
    fun setTvPlayerDigitShortcuts(value: Boolean) = model.setTvPlayerDigitShortcuts(value)
    fun setRemoteShortcut(keyCode: Int, longPress: Boolean, action: com.github.mytv.music.data.RemoteShortcutAction) =
        model.setRemoteShortcut(keyCode, longPress, action)
    fun removeRemoteShortcut(keyCode: Int, longPress: Boolean) = model.removeRemoteShortcut(keyCode, longPress)
    fun setTabHidden(route: String, hidden: Boolean) = model.setTabHidden(route, hidden)
    fun setTvDockPrefs(transform: (com.github.mytv.music.data.TvDockPrefs) -> com.github.mytv.music.data.TvDockPrefs) =
        model.setTvDockPrefs(transform)
    fun setTabletopTop(value: com.github.mytv.music.data.TabletopTop) = model.setTabletopTop(value)
    fun setTvProgressStyle(value: com.github.mytv.music.data.TvProgressStyle) = model.setTvProgressStyle(value)
    fun setTvNowPlaying(value: com.github.mytv.music.data.TvNowPlaying) = model.setTvNowPlaying(value)
    fun setKeepScreenOn(value: Boolean) = model.setKeepScreenOn(value)
    fun setTvBackgroundPlay(value: Boolean) = model.setTvBackgroundPlay(value)
    fun setTvQrCorner(value: com.github.mytv.music.data.TvQrCorner) = model.setTvQrCorner(value)
    fun setRhythmOffset(value: Int) = model.setRhythmOffset(value)
    fun setRhythmDebug(value: Boolean) = model.setRhythmDebug(value)
    fun setPosterPrefs(transform: (com.github.mytv.music.data.PosterPrefs) -> com.github.mytv.music.data.PosterPrefs) =
        model.setPosterPrefs(transform)
    fun setSwipePrefs(transform: (com.github.mytv.music.data.SwipePrefs) -> com.github.mytv.music.data.SwipePrefs) =
        model.setSwipePrefs(transform)
    fun setSharePrefs(transform: (com.github.mytv.music.data.SharePrefs) -> com.github.mytv.music.data.SharePrefs) =
        model.setSharePrefs(transform)
    fun setLyricStage(transform: (com.github.mytv.music.data.LyricStagePrefs) -> com.github.mytv.music.data.LyricStagePrefs) =
        model.setLyricStage(transform)
    fun setLyricText(transform: (com.github.mytv.music.data.LyricTextPrefs) -> com.github.mytv.music.data.LyricTextPrefs) =
        model.setLyricText(transform)
    suspend fun lyricMemory(songKey: String) = model.lyricMemory(songKey)
    fun rememberLyric(songKey: String, update: (com.github.mytv.music.data.LyricMemoryEntry) -> com.github.mytv.music.data.LyricMemoryEntry) =
        model.rememberLyric(songKey, update)
    suspend fun lyricMemoryModeCount() = model.lyricMemoryModeCount()
    suspend fun forgetLyricModes() = model.forgetLyricModes()
    suspend fun restoreLyricModes(modes: Map<String, String>) = model.restoreLyricModes(modes)
    fun setCollectionView(value: com.github.mytv.music.data.CollectionView) = model.setCollectionView(value)
    fun setMiniPlayerTarget(value: MiniPlayerTarget) = model.setMiniPlayerTarget(value)
    fun startSleepTimer(minutes: Int) = model.startSleepTimer(minutes)
    fun sleepAfterCurrent() = model.sleepAfterCurrent()
    fun cancelSleepTimer() = model.cancelSleepTimer()
    fun setSleepFade(value: Boolean) = model.setSleepFade(value)
    fun setCrossfadeEnabled(value: Boolean) = model.setCrossfadeEnabled(value)
    fun setCrossfadeSeconds(value: Int) = model.setCrossfadeSeconds(value)
    fun setCrossfadeFromQueue(on: Boolean) = model.setCrossfadeFromQueue(on)
    fun setCrossfadeAnimation(value: CrossfadeAnimation) = model.setCrossfadeAnimation(value)
    fun setCrossfadeMode(value: CrossfadeMode) = model.setCrossfadeMode(value)
    fun setReduceMotion(value: Boolean) = model.setReduceMotion(value)
    fun setVolumeNormalization(value: Boolean) = model.setVolumeNormalization(value)
    fun setPlayerVolume(value: Int) = model.setPlayerVolume(value)
    fun setPlaybackSpeed(value: Float) = model.setPlaybackSpeed(value)
    fun setExclusivePlayback(value: Boolean) = model.setExclusivePlayback(value)
    fun setAutoPlayLast(value: Boolean) = model.setAutoPlayLast(value)
    fun setAudioOutputMode(value: AudioOutputMode) = model.setAudioOutputMode(value)
    fun setAudioQuality(network: AudioQualityNetwork, value: String) = model.setAudioQuality(network, value)
    fun toggleAggregateProvider(id: String) = model.toggleAggregateProvider(id)
    fun moveSource(id: String, delta: Int) = model.moveSource(id, delta)
    fun resetSources() = model.resetSources()
    fun setStartupTab(route: String) = model.setStartupTab(route)
    fun setPlaybackMode(mode: PlaybackMode) = model.setPlaybackMode(mode)
    fun setPinnedProvider(id: String?) = model.setPinnedProvider(id)
    fun setAllowPreview(value: Boolean) = model.setAllowPreview(value)
    fun setStrictMatch(value: Boolean) = model.setMatchStrictness(
        if (value) com.github.mytv.music.aggregate.MatchStrictness.Strict
        else com.github.mytv.music.aggregate.MatchStrictness.Balanced
    )
    fun clearMatchCache() = model.clearMatchCache()
    fun clearMediaCache() = model.clearMediaCache()
    fun setCacheLimit(mb: Int) = model.setCacheLimit(mb)
    fun setSaveWhileListening(value: Boolean) = model.setSaveWhileListening(value)
    fun exportSettingsBackup(uri: Uri) = model.exportSettingsBackup(uri)
    fun exportSettingsBackupToDownload() = model.exportSettingsBackupToDownload()
    fun importSettingsBackup(uri: Uri) = model.importSettingsBackup(uri)
    fun startLogin(providerId: String, type: String = "qq") = model.startLogin(providerId, type)
    fun saveCookie(providerId: String, cookie: String) = model.saveCookie(providerId, cookie)
    fun loginWithPassword(providerId: String, username: String, password: String) =
        model.loginWithPassword(providerId, username, password)
    fun saveSodaSigner(url: String, token: String, enabled: Boolean = true) =
        model.saveSodaSigner(url, token, enabled)

    /** 重置汽水扫码登录的设备身份，见 MusicViewModel.resetSodaLoginDevice。 */
    fun resetSodaLoginDevice() = model.resetSodaLoginDevice()

    /** Apple Music 匿名歌词中转总开关，见 MusicViewModel.setThirdPartyLyrics。 */
    fun setThirdPartyLyrics(value: Boolean) = model.setThirdPartyLyrics(value)
    fun setMetadataFallback(value: Boolean) = model.setMetadataFallback(value)
    fun importLyricFont(slot: Int, uri: Uri) = model.importLyricFont(slot, uri)
    fun clearLyricFont(slot: Int) = model.clearLyricFont(slot)

    /** 播放上报总开关：是否把播放记录回传给平台（见 PlayReporter）。 */
    fun setPlayReportEnabled(value: Boolean) = model.setPlayReportEnabled(value)
    /** 更新线路（见 GithubMirror）。 */
    fun setGithubMirror(value: com.github.mytv.music.data.GithubMirror) = model.setGithubMirror(value)
    fun logout(providerId: String) = model.logout(providerId)
    fun startQrLogin(providerId: String, type: String) = model.startQrLogin(providerId, type)
    fun cancelLogin() = model.cancelLogin()

    /** 登录后导入平台歌单（设计稿 docs/platform-import.html）。 */
    fun openPlatformImport(providerId: String) = model.openPlatformImport(providerId)
    fun dismissPlatformImport(forever: Boolean = false) = model.dismissPlatformImport(forever)
    fun applyPlatformImport(ids: List<String>) = model.applyPlatformImport(ids)
    fun resetPlatformImportPrompt(providerId: String) = model.resetPlatformImportPrompt(providerId)
    val platformImport: kotlinx.coroutines.flow.StateFlow<PlatformImportUi> get() = model.platformImport

    fun syncNow() = model.syncNow()
    fun syncIfStaleOnScreen() = model.syncIfStaleOnScreen()
    /** 打开平台账号页时重新拉一遍各平台的头像、昵称、会员等级。 */
    fun refreshAccountProfiles() = model.refreshAccountProfiles()
    fun syncBoundPlaylistsOnScreen() = model.refreshStaleBoundPlaylists()
    fun connectSync(providerId: String, token: String, remote: String) = model.connectSync(providerId, token, remote)
    fun connectWebDav(account: com.github.mytv.music.data.webdav.WebDavAccount) = model.connectWebDav(account)
    fun testWebDav(account: com.github.mytv.music.data.webdav.WebDavAccount?) = model.testWebDav(account)
    fun resolveInitial(strategy: SyncStrategy) = model.resolveInitialSync(strategy)
    fun cancelInitial() = model.cancelInitialSync()
    fun resolveConflict(id: String, strategy: SyncStrategy) = model.resolveSyncConflict(id, strategy)
    fun setSyncAutoSync(value: Boolean) = model.setSyncAutoSync(value)
    fun setSyncWifiOnly(value: Boolean) = model.setSyncWifiOnly(value)
    fun disconnectSync() = model.disconnectSync()
    fun exportLibrary(uri: Uri) = model.exportLibrary(uri)
    fun importLibrary(uri: Uri, strategy: SyncStrategy = SyncStrategy.Merge) = model.importLibrary(uri, strategy)

    /** 歌单文件导出（设计稿 06 节）。 */
    suspend fun exportPreview(ids: List<String>) = model.exportPreview(ids)
    suspend fun exportFile(preview: com.github.mytv.music.data.transfer.ExportPreview) = model.exportFile(preview)
    fun shareExport(preview: com.github.mytv.music.data.transfer.ExportPreview) = model.shareExport(preview)
    fun saveExport(preview: com.github.mytv.music.data.transfer.ExportPreview, uri: Uri) = model.saveExport(preview, uri)
    val favorites: kotlinx.coroutines.flow.StateFlow<List<com.github.mytv.music.data.SavedSong>> get() = model.favorites

    /** 从文件导入：先嗅探，歌单文件 / 洛雪出预览，整库备份照旧合并。 */
    fun openImport(uri: Uri) = model.openImport(uri)
    fun openImport(bytes: ByteArray, displayName: String, fromPhone: Boolean = false) = model.openImport(bytes, displayName, fromPhone)
    fun applyImport(choices: Map<String, com.github.mytv.music.data.transfer.ImportChoice>) = model.applyImport(choices)
    fun recheckImport() = model.recheckImport()
    fun dismissImport() = model.dismissImport()
    val transfer: kotlinx.coroutines.flow.StateFlow<TransferUi> get() = model.transfer
    val importDone: kotlinx.coroutines.flow.StateFlow<Int> get() = model.importDone

    fun checkUpdates() = model.checkForUpdates()
    suspend fun checkUpdatesNow(): com.github.mytv.music.data.update.UpdateUiState = model.checkForUpdatesNow()
    fun downloadUpdate() = model.downloadUpdate()
    fun installUpdate() = model.installUpdate()
    fun openInstallPermission() = model.openInstallPermission()
    fun openReleasePage() = model.openReleasePage()
    fun clearUpdateError() = model.clearUpdateError()
    fun dismissUpdate() = model.dismissUpdate()
    fun postponeUpdate() = model.postponeUpdate()
    fun reopenUpdatePrompt() = model.reopenUpdatePrompt()

    fun setEqEnabled(value: Boolean) = model.setEqualizerEnabled(value)
    fun selectEqPreset(id: String) = model.selectEqualizerPreset(id)
    fun setEqBand(index: Int, db: Float) = model.setEqualizerBand(index, db)
    fun resetEq() = model.resetEqualizer()
    fun saveEqCustom() = model.saveEqualizerCustom()

    fun diagnostics(): String = model.diagnostics()
    fun exportLog(): String = model.exportLog()
}

/** “正在播放”入口点按后去哪，读屏和 onClickLabel 用。 */
val MiniPlayerTarget.openLabel: String
    get() = when (this) {
        MiniPlayerTarget.Player -> "打开播放页"
        MiniPlayerTarget.PosterWall -> "打开海报墙"
    }

fun coverInitial(title: String): String = title.trim().firstOrNull()?.toString().orEmpty().ifBlank { "音" }

/**
 * 封面。加载前和没有封面时显示取色容器上的首字，不再用固定的大地色。
 * shape 默认按 corner 取圆角；需要 MaterialShapes 裁切时传入 shape。
 */
@Composable
fun Cover(
    url: String,
    key: String,
    size: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = 12.dp,
    fontSize: Float = size.value * 0.36f,
    shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(corner),
) {
    CoverBox(url, key, modifier.size(size), shape, fontSize)
}

@Composable
fun CoverBox(
    url: String,
    key: String,
    modifier: Modifier,
    shape: androidx.compose.ui.graphics.Shape,
    fontSize: Float = 28f,
) {
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            coverInitial(key),
            // 占位首字只是装饰，读屏不念
            modifier = Modifier.clearAndSetSemantics {},
            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
            fontSize = fontSize.sp,
            lineHeight = fontSize.sp,
            fontWeight = FontWeight.Black,
        )
        if (url.isNotBlank()) {
            AsyncImage(
                model = url,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
    }
}

@Composable
fun CoverBanner(url: String, key: String, height: Dp, modifier: Modifier = Modifier) {
    CoverBox(url, key, modifier.fillMaxWidth().height(height), RoundedCornerShape(28.dp), height.value * 0.32f)
}

/** 筛选 chip：选中时变成 16dp 圆角的 secondaryContainer 并带对勾，未选中是 8dp 圆角描边。 */
@Composable
fun MusicChip(
    text: String,
    selected: Boolean = false,
    description: String? = null,
    // 多选用的地方传 Checkbox，其余默认读成单选。
    role: androidx.compose.ui.semantics.Role = androidx.compose.ui.semantics.Role.RadioButton,
    onClick: () -> Unit,
) {
    com.github.mytv.music.ui.components.FilterChip(
        selected = selected,
        onClick = onClick,
        // 同名选项分属不同组时（浏览页 / 播放页风格），用 description 说明是哪一组
        label = { Text(text, if (description != null) Modifier.semantics { contentDescription = description } else Modifier, maxLines = 1) },
        // 多选时读成“复选框”，单选读成“单选按钮”，看 [role]。
        modifier = Modifier.tvFocusRing(RoundedCornerShape(16.dp)).semantics { this.role = role },
        leadingIcon = if (selected) ({ Icon(Icons.Filled.Check, null, Modifier.size(18.dp)) }) else null,
        shape = RoundedCornerShape(if (selected) 16.dp else 8.dp),
    )
}

@Composable
fun InfoNote(text: String, tone: String = "neutral") {
    val (background, color) = when (tone) {
        "green" -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        "amber" -> MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer
        "red" -> MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(16.dp), color = background, modifier = Modifier.fillMaxWidth()) {
        Text(
            text,
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = color,
        )
    }
}

/**
 * 空状态：图标放在 MaterialShapes 裁出的装饰形状里（形状只是装饰，不代表内容类型），
 * 标题 + 说明 + 明确的下一步。[secondaryLabel] 是并排的第二个按钮（电视海报视图的“切回列表视图”），
 * 电视焦点落在第一个按钮上（只有第二个时落在它上面）。
 */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
    focusAction: Boolean = com.github.mytv.music.ui.components.LocalAppWindow.current.isTv,
    secondaryLabel: String? = null,
    onSecondary: (() -> Unit)? = null,
) {
    val actionFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val hasPrimary = actionLabel != null && onAction != null
    if (focusAction && (hasPrimary || (secondaryLabel != null && onSecondary != null))) {
        androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { actionFocus.requestFocus() } }
    }
    Column(
        Modifier.fillMaxWidth().padding(vertical = 40.dp, horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(148.dp)
                .clip(androidx.compose.material3.MaterialShapes.Cookie9Sided.toShape())
                .background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
        }
        Text(
            title,
            Modifier.padding(top = 22.dp),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
        )
        Text(
            message,
            Modifier.padding(top = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        if ((actionLabel != null && onAction != null) || (secondaryLabel != null && onSecondary != null)) {
            androidx.compose.foundation.layout.FlowRow(
                Modifier.padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (actionLabel != null && onAction != null) {
                    Button(onClick = onAction, modifier = Modifier.heightIn(min = 48.dp).focusRequester(actionFocus).tvFocusRing(RoundedCornerShape(24.dp))) {
                        Text(actionLabel)
                    }
                }
                if (secondaryLabel != null && onSecondary != null) {
                    com.github.mytv.music.ui.components.FilledTonalButton(
                        onClick = onSecondary,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .then(if (hasPrimary) Modifier else Modifier.focusRequester(actionFocus))
                            .tvFocusRing(RoundedCornerShape(24.dp)),
                    ) {
                        Text(secondaryLabel)
                    }
                }
            }
        }
    }
}

/** 失败：说明原因，给出重试。 */
@Composable
fun ErrorBlock(message: String, onRetry: (() -> Unit)? = null) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Filled.ErrorOutline, null, tint = MaterialTheme.colorScheme.onErrorContainer)
            Text(
                message,
                Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            if (onRetry != null) {
                com.github.mytv.music.ui.components.FilledTonalButton(
                    onClick = onRetry,
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) { Text("重试") }
            }
        }
    }
}

@Composable
fun InputDialog(
    title: String,
    label: String,
    initial: String = "",
    confirmLabel: String = "确定",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DialogAvoidsFold()
            Text(title, style = MaterialTheme.typography.titleLarge)
        },
        text = {
            OutlinedTextField(
                value,
                { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().tvFieldFocusExit(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(value); onDismiss() },
                enabled = value.isNotBlank(),
                modifier = Modifier.tvFocusRing(CircleShape),
            ) { Text(confirmLabel) }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text("取消") } },
    )
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = "确定",
    danger: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "取消",
) {
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = {
            DialogAvoidsFold()
            Text(title, style = MaterialTheme.typography.titleLarge)
        },
        text = { Text(message, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = {
            TextButton(onClick = { onConfirm(); onDismiss() }, modifier = Modifier.tvFocusRing(CircleShape)) {
                Text(confirmLabel, color = if (danger) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(CircleShape)) { Text(dismissLabel) } },
    )
}

/**
 * 电视海报墙的整页操作（播放全部、切回列表视图、海报墙设置……），接在歌曲操作下面成一组。
 * [title] 是组的小标题“类型 · 标题”，读屏和眼睛都靠它分清哪些是这一首、哪些是整页的。
 */
@androidx.compose.runtime.Immutable
class WallMenu(val title: String, val items: List<WallMenuItem>)

/** 整页操作的一行；[summary] 是第二行（已收藏、已绑定这类状态），没有就空着。 */
@androidx.compose.runtime.Immutable
class WallMenuItem(val icon: ImageVector, val label: String, val onClick: () -> Unit, val summary: String = "")

/**
 * 歌曲操作面板里要不要接整页操作：[menu] 打开面板时才取（墙上的长按回调在页面组合之外设，
 * 直接存菜单会让页面每次重组都写一遍状态），[fromMenuKey] 是菜单键打开的——面板滚到这一组、焦点落在第一行。
 */
@androidx.compose.runtime.Immutable

class WallPageActions(val menu: () -> WallMenu?, val fromMenuKey: Boolean)

/**
 * 单曲菜单「保存封面到相册」：导航层挂上，没挂时菜单里不出这一行。
 * 和 K 歌入口一样走全局动作，省得给每个 TrackActionsSheet 调用点各加一个参数。
 */
object CoverExportUi {
    var save: ((Song) -> Unit)? = null
}

/**
 * 歌曲操作：手机是底部面板，平板是侧边面板，电视是右侧面板。
 * 顶部三个快捷操作（收藏 / 下载 / 加歌单）用大按钮，其余是列表。
 * [wallPage] 只在电视的海报墙里传：墙内焦点在墙自己手里，墙外不放能拿焦点的工具栏，
 * 整页操作接在歌曲操作下面成一组，从任意格长按 OK 或按菜单键都能进。
 */
@Composable
fun TrackActionsSheet(
    song: Song,
    favorite: Boolean,
    playlists: List<LocalPlaylistSummary>,
    onToggleFavorite: () -> Unit,
    onPlayNext: () -> Unit,
    onDownload: () -> Unit,
    onAddToPlaylist: (String) -> Unit,
    onOpenSource: (() -> Unit)?,
    onRemoveFromPlaylist: (() -> Unit)?,
    onDismiss: () -> Unit,
    onMerge: (() -> Unit)? = null,
    wallPage: WallPageActions? = null,
    /**
     * 本地歌的「换一个匹配」。这台设备没有文件、正在用匹配到的平台版本播放时，这是唯一能改匹配的入口
     * （歌曲信息只在本地音乐页里），选好的匹配记进线索表并同步回有文件的设备。非本地歌为 null。
     */
    onRematch: (() -> Unit)? = null,
    /** 在当前面板里切到评论，不关闭外层歌曲操作。 */
    onOpenComments: (() -> Unit)? = null,
    /** “查看歌手：某某”，每位歌手一行（最多 3 位）；参数是点的那位歌手名。 */
    onOpenArtist: ((String) -> Unit)? = null,
    /** “查看专辑：某某”。歌曲没有专辑名时不显示。 */
    onOpenAlbum: (() -> Unit)? = null,
    /** 收藏到平台账号（汽水的「我喜欢的音乐」）；平台没有这个能力时为 null，不显示这一行。 */
    onCollect: (() -> Unit)? = null,
    /** 已经在这位歌手的页面里：不再给他自己那一行。 */
    hideArtist: String = "",
    /** 已经在这张专辑的页面里：不给“查看专辑”。 */
    hideAlbum: String = "",
    /** 最近播放里的“从最近播放删除”（红色，排在最后，和“从歌单移除”同一种行）；别的列表为 null。 */
    onRemoveFromHistory: (() -> Unit)? = null,
) {
    var showPlaylists by remember { mutableStateOf(false) }
    // 打开面板那一刻取一次：面板开着时页面状态变了（比如收藏了），关掉再开才换
    val page = remember(wallPage) { wallPage?.menu?.invoke()?.takeIf { it.items.isNotEmpty() } }
    com.github.mytv.music.ui.components.AdaptiveSheet(
        onDismiss = onDismiss,
        title = if (showPlaylists) "添加到歌单" else song.title,
        subtitle = if (showPlaylists) song.title else song.subtitle,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (!showPlaylists) {
                // 电视面板只有一屏高，接上整页操作就放不下了，要能滚；上下留一点给焦点框放大
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxWidth().verticalScroll(scroll).padding(vertical = 4.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    QuickAction(if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder, if (favorite) "已收藏" else "收藏", favorite, Modifier.weight(1f)) {
                        onToggleFavorite()
                    }
                    QuickAction(Icons.Filled.Download, "下载", false, Modifier.weight(1f)) { onDownload(); onDismiss() }
                    QuickAction(Icons.Filled.LibraryAdd, "加到歌单", false, Modifier.weight(1f), enabled = playlists.isNotEmpty()) { showPlaylists = true }
                }
                Spacer(Modifier.height(12.dp))
                // 直播（电台）没有歌手 / 专辑可看
                val browsable = !song.isLive
                val hiddenArtist = com.github.mytv.music.aggregate.TrackNormalizer.keyOf(hideArtist)
                val artistRows = if (onOpenArtist == null || !browsable) {
                    emptyList()
                } else {
                    com.github.mytv.music.ui.artist.splitArtistNames(song.artist)
                        .filter { hiddenArtist.isEmpty() || com.github.mytv.music.aggregate.TrackNormalizer.keyOf(it) != hiddenArtist }
                        .take(3)
                        .map { name -> SheetRow(Icons.Filled.Person, "查看歌手：$name", false, action = { onOpenArtist(name) }) }
                }
                val albumRow = onOpenAlbum?.takeIf {
                    browsable && song.album.isNotBlank() &&
                        com.github.mytv.music.aggregate.TrackNormalizer.keyOf(song.album) != com.github.mytv.music.aggregate.TrackNormalizer.keyOf(hideAlbum)
                }?.let { SheetRow(Icons.Filled.Album, "查看专辑：${song.album}", false, it) }
                // 「K 歌」：排到下一首、切过去、进 K 歌页（入口由导航层挂上，直播不给）
                val singRow = com.github.mytv.music.ui.karaoke.KaraokeUi.singSong?.takeIf { !song.isLive }?.let { sing ->
                    SheetRow(Icons.Filled.Mic, "K 歌", false, action = { sing(song) })
                }
                val rows = listOfNotNull(SheetRow(Icons.Filled.QueuePlayNext, "下一首播放", false, onPlayNext), singRow) + artistRows + listOfNotNull(
                    albumRow,
                    onCollect?.let { SheetRow(Icons.Filled.FavoriteBorder, "收藏到账号", false, it) },
                    onRematch?.let { SheetRow(Icons.Filled.FindReplace, "换一个匹配", false, it) },
                    onOpenSource?.let { SheetRow(Icons.Filled.SwapHoriz, "选择音源 / 查看其他版本", false, it) },
                    CoverExportUi.save?.takeIf { song.cover.isNotBlank() }?.let { save ->
                        SheetRow(Icons.Filled.Image, "保存封面到相册", false, action = { save(song) })
                    },
                    onOpenComments?.let { SheetRow(Icons.AutoMirrored.Filled.Comment, "查看评论", false, keepOpen = true, action = it) },
                    onMerge?.let { SheetRow(Icons.AutoMirrored.Filled.CallMerge, "合并到…", false, it) },
                    onRemoveFromPlaylist?.let { SheetRow(Icons.Filled.Delete, "从歌单移除", true, it) },
                    onRemoveFromHistory?.let { SheetRow(Icons.Filled.Delete, "从最近播放删除", true, it) },
                )
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    rows.forEachIndexed { index, row ->
                        com.github.mytv.music.ui.components.ListRow(
                            title = row.label,
                            index = index,
                            count = rows.size,
                            onClick = { row.action(); if (!row.keepOpen) onDismiss() },
                            icon = row.icon,
                            iconTone = if (row.danger) com.github.mytv.music.ui.components.IconTone.Error else com.github.mytv.music.ui.components.IconTone.Secondary,
                            danger = row.danger,
                            showChevron = false,
                        )
                    }
                }
                if (page != null) WallPageGroup(page, scroll, wallPage?.fromMenuKey == true, onDismiss)
                }
            } else {
                if (playlists.isEmpty()) {
                    Text("还没有自建歌单，请先在“我的”中新建。", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsIndexed(playlists, key = { _, playlist -> playlist.id }, contentType = { _, _ -> "playlistChoice" }) { index, playlist ->
                        com.github.mytv.music.ui.components.ListRow(
                            title = playlist.name,
                            index = index,
                            count = playlists.size,
                            onClick = { onAddToPlaylist(playlist.id); onDismiss() },
                            icon = Icons.Filled.LibraryAdd,
                            value = "${playlist.trackCount} 首",
                            showChevron = false,
                        )
                    }
                }
                TextButton(onClick = { showPlaylists = false }, modifier = Modifier.padding(top = 8.dp).tvFocusRing(CircleShape)) { Text("返回") }
            }
        }
    }
}

private class SheetRow(
    val icon: ImageVector,
    val label: String,
    val danger: Boolean,
    val action: () -> Unit,
    val keepOpen: Boolean = false,
)

/**
 * 歌曲操作下面的整页操作组：小标题 + 一列行。[focusFirst]（菜单键打开）时面板滚到小标题、焦点落在第一行
 * （电视上焦点行按系统的跟焦规则停在面板约三成高处，小标题就在它上面）。
 * 面板在电视上是滑进来的，内容晚一帧才摆好，焦点请求要等摆好再发，没接住就下一帧再试。
 */
@Composable
private fun WallPageGroup(menu: WallMenu, scroll: androidx.compose.foundation.ScrollState, focusFirst: Boolean, onDismiss: () -> Unit) {
    val firstFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    var groupTop by remember { mutableStateOf(-1) }
    var firstFocused by remember { mutableStateOf(false) }
    if (focusFirst) {
        androidx.compose.runtime.LaunchedEffect(Unit) {
            val top = androidx.compose.runtime.snapshotFlow { groupTop }.first { it >= 0 }
            scroll.scrollTo(top)
            repeat(5) {
                androidx.compose.runtime.withFrameNanos { }
                if (firstFocused) return@LaunchedEffect
                runCatching { firstFocus.requestFocus() }
            }
        }
    }
    Text(
        menu.title,
        Modifier
            .onPlaced { groupTop = it.positionInParent().y.toInt() }
            .padding(start = 4.dp, top = 16.dp, bottom = 8.dp)
            .semantics { heading() },
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        menu.items.forEachIndexed { index, item ->
            com.github.mytv.music.ui.components.ListRow(
                title = item.label,
                index = index,
                count = menu.items.size,
                onClick = { item.onClick(); onDismiss() },
                modifier = if (index == 0) {
                    Modifier.focusRequester(firstFocus).onFocusChanged { firstFocused = it.isFocused }
                } else {
                    Modifier
                },
                icon = item.icon,
                summary = item.summary,
                showChevron = false,
            )
        }
    }
}

/**
 * 单曲勾选模式里一个歌单行的样子：[checked] 已经有这首；[busy] 正在加入 / 移出（转圈，点了不算）；
 * [note] 绑定歌单改动后会怎样（写回网易云音乐 / 改动后解除绑定 / 收藏的歌单不能改）；[locked] 不能改。
 */
@androidx.compose.runtime.Immutable
class PlaylistCheck(val checked: Boolean, val busy: Boolean = false, val note: String = "", val locked: Boolean = false)

/**
 * 电视上面板焦点重试的帧数：面板是 Dialog 窗口，刚组合好时窗口还没拿到焦点，
 * 这时候 [androidx.compose.ui.focus.FocusRequester.requestFocus] 会失败，
 * 只能按帧重试到窗口真的能接焦点为止（约 1 秒，窗口早就绪了）。
 */
private const val PickerFocusRetryFrames = 60

/**
 * 「加到歌单」面板顶部的分组 tab：只在单曲勾选模式传（见 [AddToPlaylistSheet]），不传就是原来的扁平列表。
 * [groups] 是打开那一刻存在的分组 id（空串 = 本地歌单），[selected] 为 null 是「全部」。
 */
@androidx.compose.runtime.Immutable
class PlaylistGrouping(
    val groups: List<String>,
    val selected: String?,
    val providers: List<ProviderInfo>,
    val onSelect: (String?) -> Unit,
)

/**
 * 加入歌单：列出本地歌单，也可以新建一个并直接加入。
 * 默认是多选的批量加入：点一行就加入并关面板。常规单曲入口在 TrackActionsSheet 里。
 *
 * 传了 [checks] 是单曲勾选模式（播放页「加到歌单」，见 [AddToPlaylistSheet]）：每行右边是勾选框，已经有这首的勾上，
 * 点一下由 [onPick] 加入或移出；新建歌单后回到列表；面板不自动关，可以一次加到几个歌单。
 * 传了 [grouping] 时列表上方多一排分组 tab（全部 / 本地 / 各绑定平台），默认选中项由调用方按当前音源算好；
 * 「新建歌单」固定在 tab 下面，任何分组里都能建，建好归「本地」组。
 * [snackbar] 是面板自己的提示条（撤销）：面板是单独的窗口，外壳的 Snackbar 被它盖着，看不见也点不到。
 * [focusId] 是电视上焦点落的那一行（当前分组里第一个还没加入、能改的歌单）：有分组 tab 时从 tab 按确认后落这里，
 * 没有 tab（只有一类歌单）时打开面板就直接落这里；这一组连一个歌单都没有就落在「新建歌单」。
 */
@Composable
fun PlaylistPickerSheet(
    playlists: List<LocalPlaylistSummary>,
    onPick: (String) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
    title: String = "加入歌单",
    subtitle: String = "选中的歌曲会按原来的顺序加入",
    checks: ((String) -> PlaylistCheck)? = null,
    note: String = "",
    snackbar: androidx.compose.material3.SnackbarHostState? = null,
    focusId: String? = null,
    grouping: PlaylistGrouping? = null,
    // 面板顶部的额外内容（本地「AI 推荐」入口），官方面板本身没有这块
    header: (@Composable () -> Unit)? = null,
) {
    var creating by remember { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    val window = com.github.mytv.music.ui.components.LocalAppWindow.current
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val focusRow = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusField = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusTabs = remember { androidx.compose.ui.focus.FocusRequester() }
    val focusNew = remember { androidx.compose.ui.focus.FocusRequester() }
    var rowFocused by remember { mutableStateOf(false) }
    // 「新建歌单」单独一个标志：面板一打开系统会先把焦点放在它上面，要是和目标行共用 rowFocused，
    // 落焦点的循环第一帧就以为已经成功了，目标行永远拿不到焦点
    var newFocused by remember { mutableStateOf(false) }
    var tabFocused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // 分组只在勾选模式、且确实不止一个分组时出现：只有一组时 tab 没有意义（例如全是本地歌单）
    val grouped = checks != null && grouping != null && grouping.groups.size > 1
    val tabs = grouping?.takeIf { grouped }
    // 选中的分组已经不在（歌单解绑 / 删除）时按「全部」显示，和 PlaylistGroupTabs 的内部判断保持一致
    val selected = tabs?.selected?.takeIf { it in tabs.groups }
    val groupedPlaylists = remember(playlists) { libraryPlaylistGroups(playlists) }
    val tabCounts = remember(groupedPlaylists) { libraryPlaylistTabCounts(groupedPlaylists) }
    val sections: List<Pair<String, List<LocalPlaylistSummary>>> = when {
        tabs == null -> listOf("" to playlists)
        selected == null -> groupedPlaylists.toList()
        else -> listOf(selected to playlists.filter { playlistGroupOf(it) == selected })
    }
    // 「全部」下每段有小标题；选中单个分组时不重复显示
    val showSections = tabs != null && selected == null
    val visible = sections.flatMap { it.second }
    // 从 tab 进列表时落哪一行：优先面板给的第一个未加入可改歌单，没有就这一组的第一行
    val rowTarget = focusId?.takeIf { id -> visible.any { it.id == id } } ?: visible.firstOrNull()?.id
    fun sectionName(groupId: String): String =
        if (groupId.isBlank()) "本地歌单" else providerName(tabs?.providers.orEmpty(), groupId)
    fun submit() {
        if (name.isBlank()) return
        onCreate(name.trim())
        if (checks == null) {
            onDismiss()
        } else {
            // 勾选模式建好就回到列表，新歌单排在最前、已经勾上
            creating = false
            name = ""
            // 新建的歌单归本地组：还停在平台页签上它会被分组过滤掉、看不见，切回「本地」
            tabs?.onSelect?.invoke("")
        }
    }
    /** 从 tab 进入列表：滚到目标行并拿焦点；这一组没有歌单就落在「新建歌单」上。 */
    fun enterList() {
        if (tabs == null) return
        if (rowTarget == null) {
            runCatching { focusNew.requestFocus() }
            return
        }
        // 「全部」下段标题也占一个 Lazy 项，目标行在 LazyColumn 里的位置要加上前面所有标题和歌单
        var lazyIndex = 0
        if (showSections) {
            for ((_, group) in sections) {
                if (group.isEmpty()) continue
                lazyIndex++ // 段标题
                val at = group.indexOfFirst { it.id == rowTarget }
                if (at >= 0) {
                    lazyIndex += at
                    break
                }
                lazyIndex += group.size
            }
        } else {
            lazyIndex = visible.indexOfFirst { it.id == rowTarget }.coerceAtLeast(0)
        }
        // 面板是滑进来的、切分组会重排列表，晚几帧再滚/请求焦点，没接住就下一帧再试
        scope.launch {
            rowFocused = false
            repeat(PickerFocusRetryFrames) {
                androidx.compose.runtime.withFrameNanos { }
                if (rowFocused) return@launch
                runCatching { listState.scrollToItem(lazyIndex) }
                runCatching { focusRow.requestFocus() }
            }
        }
    }
    // 电视：打开或新建完回到列表时焦点落哪。
    // 有分组 tab 时先落选中的 tab，按确认键再进列表（见 [enterList]）；
    // 没有 tab 的单曲勾选模式（只有一类歌单）直接落目标行，这一组连一个歌单都没有就落「新建歌单」——
    // 不然面板打开了却拿不到焦点。批量加入模式没有可落的目标行，仍交给方向键自己走
    androidx.compose.runtime.LaunchedEffect(grouped, creating) {
        if (!window.isTv || creating) return@LaunchedEffect
        if (tabs != null) {
            tabFocused = false
            repeat(PickerFocusRetryFrames) {
                androidx.compose.runtime.withFrameNanos { }
                if (tabFocused) return@LaunchedEffect
                runCatching { focusTabs.requestFocus() }
            }
            // tab 上要不到焦点时不干等着：面板是单独的窗口，窗口还没拿到输入焦点时对可横向滚动的
            // tab 行请求焦点会被静默拒绝（重试多久都没用）。退回列表里的目标行，面板照样能直接遥控操作，
            // 想切分组按一下上键就回到 tab 行
            if (rowTarget != null) runCatching { focusRow.requestFocus() }
            return@LaunchedEffect
        }
        if (checks == null) return@LaunchedEffect
        rowFocused = false
        repeat(PickerFocusRetryFrames) {
            androidx.compose.runtime.withFrameNanos { }
            if (rowFocused) return@LaunchedEffect
            if (rowTarget == null) {
                // 这一组连一个歌单都没有：等「新建歌单」真的拿到焦点才算完
                if (newFocused) return@LaunchedEffect
                runCatching { focusNew.requestFocus() }
            } else {
                runCatching { listState.scrollToItem(visible.indexOfFirst { it.id == rowTarget }.coerceAtLeast(0)) }
                runCatching { focusRow.requestFocus() }
            }
        }
    }
    // 换分组时列表回到顶部：每个 tab 都从第一个看起
    androidx.compose.runtime.LaunchedEffect(selected) {
        runCatching { listState.scrollToItem(0) }
    }
    com.github.mytv.music.ui.components.AdaptiveSheet(
        onDismiss = onDismiss,
        title = if (creating) "新建歌单" else title,
        subtitle = if (creating) "" else subtitle,
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            if (creating) {
                // 点掉的「新建歌单」行已经不在了，焦点直接放进输入框（电视上不然会丢）。
                // 电视遥控器的方向键在输入框里只挪光标，走不到旁边的「创建并加入」，所以键盘的完成键也能建
                androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { focusField.requestFocus() } }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    Modifier.fillMaxWidth().focusRequester(focusField).tvFieldFocusExit().tvFocusRing(RoundedCornerShape(4.dp)),
                    singleLine = true,
                    placeholder = { Text("歌单名称") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                        imeAction = androidx.compose.ui.text.input.ImeAction.Done,
                    ),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { submit() }),
                    trailingIcon = {
                        TextButton(
                            onClick = ::submit,
                            enabled = name.isNotBlank(),
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp)),
                        ) { Text("创建并加入") }
                    },
                )
                TextButton(onClick = { creating = false }, modifier = Modifier.padding(top = 8.dp).tvFocusRing(CircleShape)) { Text("返回") }
            } else {
                if (tabs != null) {
                    // 分组 tab：默认选中项由调用方按当前音源算好，这里只负责显示和切换
                    PlaylistGroupTabs(
                        groups = tabs.groups,
                        selected = selected,
                        providers = tabs.providers,
                        onSelect = tabs.onSelect,
                        counts = tabCounts,
                        containerColor = if (window.isTv) {
                            MaterialTheme.colorScheme.surfaceContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        focus = focusTabs,
                        onFocusChange = { tabFocused = it },
                        onConfirm = ::enterList,
                    )
                    Spacer(Modifier.height(8.dp))
                }
                // 本地「AI 推荐」入口插在 tab 与「新建歌单」之间；只有一个分组时没有 tab，入口照样显示
                header?.invoke()
                // 新建歌单固定在分组 tab 下面：任何分组里都能建，建好归「本地」组
                com.github.mytv.music.ui.components.ListRow(
                    title = "新建歌单",
                    index = 0,
                    count = 1,
                    onClick = { creating = true },
                    modifier = Modifier.fillMaxWidth().then(
                        // 电视上这一行是「这个分组里一个歌单都没有」时的焦点落点，有没有 tab 都要能接
                        if (window.isTv) {
                            Modifier.focusRequester(focusNew).onFocusChanged { newFocused = it.isFocused }
                        } else {
                            Modifier
                        },
                    ),
                    icon = Icons.Filled.Add,
                    summary = if (checks != null) "建好后直接把这首加进去" else "",
                    singleLine = true,
                    showChevron = false,
                )
                // 这一行搬出了 LazyColumn，补上和列表里一样的缝，不然和第一个歌单贴在一起
                Spacer(Modifier.height(2.dp))
                LazyColumn(
                    // 加了 tab 以后手机底部面板会顶到屏幕上半屏，列表高度压一点让总高基本不变
                    Modifier.fillMaxWidth().heightIn(max = if (window.isPhone && tabs != null) 332.dp else 380.dp),
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (tabs != null && visible.isEmpty()) {
                        item(key = "pickerEmpty", contentType = "pickerEmpty") {
                            Column(
                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Text(
                                    "这个分组还没有歌单",
                                    Modifier.padding(top = 12.dp),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    "可以新建本地歌单，或切到「全部」查看。",
                                    Modifier.padding(top = 4.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    sections.forEach { (groupId, group) ->
                        if (group.isEmpty()) return@forEach
                        // 「全部」下按组插小标题，和歌单库的样子一致
                        if (showSections) {
                            item(key = "head:$groupId", contentType = "pickerSection") {
                                SectionLabel(sectionName(groupId), trailing = { CountTag("${group.size} 个") })
                            }
                        }
                        itemsIndexed(group, key = { _, playlist -> playlist.id }, contentType = { _, _ -> "pickerPlaylist" }) { index, playlist ->
                            if (checks == null) {
                                com.github.mytv.music.ui.components.ListRow(
                                    title = playlist.name,
                                    index = index,
                                    count = group.size,
                                    onClick = { onPick(playlist.id); onDismiss() },
                                    icon = Icons.AutoMirrored.Filled.QueueMusic,
                                    value = "${playlist.trackCount} 首",
                                    showChevron = false,
                                )
                            } else {
                                val check = checks(playlist.id)
                                com.github.mytv.music.ui.components.ListRow(
                                    title = playlist.name,
                                    index = index,
                                    count = group.size,
                                    onClick = if (check.locked) null else ({ if (!check.busy) onPick(playlist.id) }),
                                    // 行内勾选框不带语义，勾没勾由整行提供（同 SwitchRow）；只读不是另一种「未勾选」
                                    modifier = Modifier
                                        .then(
                                            if (playlist.id == rowTarget) {
                                                Modifier.focusRequester(focusRow).onFocusChanged { rowFocused = it.isFocused }
                                            } else {
                                                Modifier
                                            },
                                        )
                                        .semantics {
                                            if (check.locked) {
                                                stateDescription = "只读"
                                            } else {
                                                role = androidx.compose.ui.semantics.Role.Checkbox
                                                toggleableState = androidx.compose.ui.state.ToggleableState(check.checked)
                                            }
                                        },
                                    selected = check.checked,
                                    singleLine = true,
                                    leading = {
                                        if (playlist.linkCover.isNotBlank()) {
                                            Cover(playlist.linkCover, playlist.name, size = 40.dp)
                                        } else {
                                            com.github.mytv.music.ui.components.ToneIcon(
                                                Icons.AutoMirrored.Filled.QueueMusic,
                                                tone = if (check.checked) {
                                                    com.github.mytv.music.ui.components.IconTone.Primary
                                                } else {
                                                    com.github.mytv.music.ui.components.IconTone.Secondary
                                                },
                                            )
                                        }
                                    },
                                    summary = listOf("${playlist.trackCount} 首", check.note).filter { it.isNotBlank() }.joinToString(" · "),
                                    showChevron = false,
                                    trailing = {
                                        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                                            when {
                                                check.busy -> CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp)
                                                check.locked -> Icon(
                                                    Icons.Filled.Lock,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(20.dp),
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                )
                                                else -> androidx.compose.material3.Checkbox(
                                                    checked = check.checked,
                                                    onCheckedChange = null,
                                                )
                                            }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
                // 提示出现时才留高度，并压在说明区上；平时不为了空 Snackbar 白白撑高面板
                Box(Modifier.fillMaxWidth().heightIn(min = if (snackbar?.currentSnackbarData != null) 72.dp else 0.dp)) {
                    if (note.isNotBlank()) {
                        Text(
                            note,
                            Modifier.padding(start = 4.dp, end = 4.dp, top = 12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    snackbar?.let { androidx.compose.material3.SnackbarHost(it, Modifier.align(Alignment.BottomCenter)) }
                }
            }
        }
    }
}

@Composable
private fun QuickAction(
    icon: ImageVector,
    label: String,
    on: Boolean,
    modifier: Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    FocusSurface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(72.dp).tvFocusRing(RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Column(
            Modifier.fillMaxSize().alpha(if (enabled) 1f else 0.38f),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(icon, null)
            Text(label, style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

/**
 * 合并到…：单选列表 + 取消 / 合并。手机和平板都是居中对话框（平板 440dp），电视默认焦点在“合并”。
 */
@Composable
fun MergeDialog(track: CanonicalTrack, candidates: List<CanonicalTrack>, onMerge: (CanonicalTrack) -> Unit, onDismiss: () -> Unit) {
    var selected by rememberSaveable(track.id) { mutableStateOf(candidates.firstOrNull()?.id) }
    val confirmFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    val tv = com.github.mytv.music.ui.components.LocalAppWindow.current.isTv
    androidx.compose.runtime.LaunchedEffect(tv) { if (tv) runCatching { confirmFocus.requestFocus() } }
    AppAlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 440.dp),
        title = {
            DialogAvoidsFold()
            Text("合并到…")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "把「${track.title} · ${track.artistLabel}」并入另一条结果。只影响本机，可以在换源面板里拆分回来。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (candidates.isEmpty()) {
                    Text("没有其他可合并的曲目", style = MaterialTheme.typography.bodyMedium)
                }
                LazyColumn(
                    Modifier.width(360.dp).heightIn(max = 360.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    itemsIndexed(candidates, key = { _, target -> target.id }, contentType = { _, _ -> "mergeChoice" }) { index, target ->
                        val on = selected == target.id
                        com.github.mytv.music.ui.components.ListRow(
                            title = target.title,
                            index = index,
                            count = candidates.size,
                            onClick = { selected = target.id },
                            // 行内 RadioButton 不带语义，单选状态由整行提供
                            modifier = Modifier.semantics {
                                role = androidx.compose.ui.semantics.Role.RadioButton
                                this.selected = on
                            },
                            summary = "${target.subtitle} · ${target.sources.size} 个平台",
                            selected = on,
                            showChevron = false,
                            leading = { androidx.compose.material3.RadioButton(selected = on, onClick = null) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { candidates.find { it.id == selected }?.let(onMerge) },
                enabled = selected != null,
                modifier = Modifier.focusRequester(confirmFocus).tvFocusRing(RoundedCornerShape(20.dp)),
            ) { Text("合并") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.tvFocusRing(RoundedCornerShape(20.dp))) { Text("取消") }
        },
    )
}

fun availabilityLabel(status: Availability): String = when (status) {
    Availability.Playable -> "完整"
    Availability.PreviewOnly -> "试听"
    Availability.VipOnly -> "VIP"
    Availability.Unavailable -> "无源"
    Availability.Unknown -> "待检测"
}

fun formatTime(ms: Long): String =
    String.format(Locale.ROOT, "%02d:%02d", (ms / 60000).coerceAtLeast(0), ((ms / 1000) % 60).coerceAtLeast(0))

fun formatDuration(seconds: Int): String =
    if (seconds <= 0) "" else String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)

private val MonthDayFormat = SimpleDateFormat("MM-dd", Locale.getDefault())

fun relativeTime(millis: Long): String {
    if (millis <= 0) return ""
    val delta = System.currentTimeMillis() - millis
    return when {
        delta < 60_000 -> "刚刚"
        delta < 3_600_000 -> "${delta / 60_000} 分钟前"
        delta < 86_400_000 -> "${delta / 3_600_000} 小时前"
        delta < 7L * 86_400_000 -> "${delta / 86_400_000} 天前"
        else -> MonthDayFormat.format(Date(millis))
    }
}

fun formatBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f GB", bytes / 1024.0 / 1024 / 1024)
    bytes >= 1024L * 1024 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1024.0 / 1024)
    bytes >= 1024L -> String.format(Locale.ROOT, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}

fun providerMark(name: String): String = when {
    name.contains("网易") -> "网易"
    name.contains("QQ") -> "QQ"
    name.contains("酷狗") -> "酷狗"
    name.contains("酷我") -> "酷我"
    name.contains("咪咕") -> "咪咕"
    name.contains("汽水") -> "汽水"
    name.contains("Apple") -> "Apple"
    name.startsWith("Bili", ignoreCase = true) -> "B站"
    name.contains("千千") -> "千千"
    name.contains("5sing", ignoreCase = true) -> "5sing"
    name.contains("Jamendo", ignoreCase = true) -> "Jam"
    name.contains("JOOX", ignoreCase = true) -> "JOOX"
    else -> name.take(2)
}

fun providerName(providers: List<com.github.mytv.music.data.ProviderInfo>, id: String): String =
    providers.find { it.id == id }?.name ?: when (id) {
        "netease" -> "网易云音乐"
        "qq" -> "QQ 音乐"
        "kugou" -> "酷狗音乐"
        "kuwo" -> "酷我音乐"
        "migu" -> "咪咕音乐"
        "apple" -> "Apple Music"
        "soda" -> "汽水音乐"
        "bilibili" -> "Bilibili"
        "joox" -> "JOOX"
        "fivesing" -> "5sing"
        "qianqian" -> "千千音乐"
        "local" -> "本地"
        "lx" -> "洛雪"
        else -> id
    }
