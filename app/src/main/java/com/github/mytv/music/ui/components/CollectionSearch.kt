package com.github.mytv.music.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.github.mytv.music.aggregate.TrackNormalizer
import com.github.mytv.music.data.Song

/** 歌单内检索：多个关键词按 AND 匹配歌名、歌手和专辑，结果保持原顺序。 */
fun songMatchesCollectionQuery(song: Song, query: String): Boolean = filterCollectionSongs(listOf(song), query).isNotEmpty()

fun filterCollectionSongs(songs: List<Song>, query: String): List<Song> {
    val terms = query.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }.map(TrackNormalizer::keyOf).filter { it.isNotBlank() }
    if (terms.isEmpty()) return songs
    return songs.filter { song ->
        val text = TrackNormalizer.keyOf(listOf(song.name, song.artist, song.album).joinToString(" "))
        terms.all(text::contains)
    }
}

/**
 * 点搜索打开输入框时把焦点和键盘直接给它，不用再点一下。
 * 只认「从关到开」：转屏、从播放页返回时输入框本来就开着，不再弹一次键盘。
 */
@Composable
fun rememberSearchFocus(open: Boolean): FocusRequester {
    val field = remember { FocusRequester() }
    var wasOpen by remember { mutableStateOf(open) }
    LaunchedEffect(open) {
        val opened = open && !wasOpen
        wasOpen = open
        if (opened) field.requestFocusWithRetry()
    }
    return field
}

/**
 * 检索结果用自己的滚动位置：换个关键词就从第一条看起，关掉检索回到原来滑到的地方（[list] 没动过）。
 */
@Composable
fun rememberSearchListState(query: String, list: LazyListState): LazyListState {
    val results = rememberSaveable(query, saver = LazyListState.Saver) { LazyListState() }
    return if (query.isBlank()) list else results
}

/**
 * 把检索框固定在列表上方，列表滑到哪里它都在。[top] 是列表顶上要让开的高度（顶栏、状态栏）：
 * 有 [pinned] 时由它让开，列表从它下面开始；没有时原样交给列表，照旧滚到顶栏后面。
 * [horizontal] 只是 [pinned] 的左右留白，列表自己留。
 */
@Composable
fun PinnedAboveList(top: Dp, pinned: (@Composable () -> Unit)?, horizontal: Dp = 0.dp, list: @Composable (top: Dp) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        if (pinned != null) Column(Modifier.fillMaxWidth().padding(horizontal = horizontal).padding(top = top)) { pinned() }
        // 留 4dp：电视上第一行的焦点框会放大一点，贴着上沿会被裁掉
        Box(Modifier.fillMaxWidth().weight(1f)) { list(if (pinned != null) 4.dp else top) }
    }
}

@Composable
fun CollectionSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索本页歌名、歌手或专辑",
) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        modifier = modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(4.dp)),
        textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = { Text(placeholder, maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { onQueryChange("") }, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "清空检索") }
        }),
        singleLine = true,
    )
}
