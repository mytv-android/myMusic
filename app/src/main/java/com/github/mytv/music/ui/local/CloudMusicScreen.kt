package com.github.mytv.music.ui.local

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.github.mytv.music.MyMusicApp
import com.github.mytv.music.data.cloud.CloudProvider
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.PageScaffold
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.library.TvDefaultFocus
import com.github.mytv.music.ui.library.TwoColumns
import com.github.mytv.music.ui.library.withGutter
import kotlinx.coroutines.launch

/**
 * 「我的 › 云端音乐」：网易云盘卡片、WebDAV 和 QQ 云盘入口，以及网易云盘里本机没有的歌。
 * 从本地音乐页拆出来单独一页，不跟着本机文件扫描走。
 */
@Composable
fun CloudMusicScreen(
    actions: MusicActions,
    playingKey: String?,
    onBack: () -> Unit,
    onOpenAccounts: () -> Unit,
    onConnectWebDav: () -> Unit,
    onOpenCloudList: (CloudProvider) -> Unit,
) {
    val library = rememberLocalLibrary() ?: return
    val window = LocalAppWindow.current
    val index by library.index.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val netease = rememberCloudList(CloudProvider.NeteaseCloud, CloudProvider.NeteaseCloud in index.clouds)
    val links = remember(index) { CloudLinks(index) }
    val entryActions = rememberCloudEntryActions(library, actions)
    val nickname = rememberNeteaseNickname()
    val webDav = rememberWebDavInfo()
    val firstFocus = remember { FocusRequester() }
    TvDefaultFocus(firstFocus)
    val header: LazyListScope.() -> Unit = {
        localCloudHeader(
            index = index,
            netease = netease,
            neteaseName = nickname,
            webDavLabel = webDav?.hostLabel,
            onOpenAccounts = onOpenAccounts,
            onConnectWebDav = onConnectWebDav,
            onOpenList = onOpenCloudList,
            firstFocus = firstFocus,
        )
    }
    val list: LazyListScope.() -> Unit = {
        localCloudNeteaseList(
            index = index,
            netease = netease,
            links = links,
            playing = playingKey,
            onPlay = { entry, localId -> entryActions?.play(entry, localId, index) },
            onDelete = { entry, localId -> entryActions?.confirm = Triple(entry, localId, netease) },
            onLoadMore = {
                (context.applicationContext as? MyMusicApp)?.let { app -> scope.launch { netease.load(app, reset = false) } }
            },
        )
    }
    PageScaffold(
        title = "云端音乐",
        subtitle = CloudProvider.entries.filter { it in index.clouds }.joinToString("、") { it.label }
            .ifBlank { "把本地歌传到云盘，换设备也能播" },
        onBack = onBack,
    ) { padding ->
        when {
            window.twoPane -> TwoColumns(padding, if (window.isTv) 360.dp else 380.dp, header, list)
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = padding.withGutter(window.gutter),
                verticalArrangement = Arrangement.spacedBy(SegmentGap),
            ) {
                header()
                list()
            }
        }
    }
    entryActions?.let { CloudDeleteConfirm(it, index) }
}
