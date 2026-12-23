package com.github.mytv.music.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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

@Composable
fun CollectionSearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "搜索本页歌名、歌手或专辑",
) {
    val tv = LocalAppWindow.current.isTv
    val fieldModifier = modifier.fillMaxWidth().tvFieldFocusExit().tvFocusRing(RoundedCornerShape(4.dp))
    if (!tv) {
        OutlinedTextField(
            value = query,
            onValueChange = onQueryChange,
            modifier = fieldModifier,
            textStyle = MaterialTheme.typography.bodyMedium,
            placeholder = { Text(placeholder, maxLines = 1) },
            leadingIcon = { Icon(Icons.Filled.Search, null) },
            trailingIcon = if (query.isEmpty()) null else ({
                IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Close, "清空检索") }
            }),
            singleLine = true,
        )
        return
    }

    val state = rememberTextFieldState(query)
    var editing by remember { mutableStateOf(false) }
    val keyboard = LocalSoftwareKeyboardController.current
    BackHandler(enabled = editing) {
        editing = false
        keyboard?.hide()
    }
    val currentQuery by rememberUpdatedState(query)
    val currentOnQueryChange by rememberUpdatedState(onQueryChange)
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect { value ->
            if (value != currentQuery) currentOnQueryChange(value)
        }
    }
    LaunchedEffect(query) {
        if (query != state.text.toString()) state.edit { replace(0, length, query) }
    }
    OutlinedTextField(
        state = state,
        modifier = fieldModifier
            .onFocusChanged { if (!it.hasFocus) editing = false }
            .onPreviewKeyEvent { event ->
                val confirm = event.key == Key.DirectionCenter || event.key == Key.Enter || event.key == Key.NumPadEnter
                if (confirm) {
                    if (event.type == KeyEventType.KeyDown) {
                        if (editing) keyboard?.show() else editing = true
                    }
                    true
                } else {
                    false
                }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) editing = true
                    }
                }
            },
        // 浏览态不建立输入会话，方向键才会继续走应用焦点；确认键 / 点击切到输入态，离开后回浏览态。
        readOnly = !editing,
        keyboardOptions = KeyboardOptions(showKeyboardOnFocus = editing),
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = { Text(placeholder, maxLines = 1) },
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (query.isEmpty()) null else ({
            IconButton(onClick = { onQueryChange("") }) { Icon(Icons.Filled.Close, "清空检索") }
        }),
    )
}
