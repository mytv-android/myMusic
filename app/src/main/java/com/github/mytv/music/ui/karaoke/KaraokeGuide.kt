package com.github.mytv.music.ui.karaoke

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.mytv.music.ui.components.IconTone
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.ToneIcon
import com.github.mytv.music.ui.components.tvFocusRing

/**
 * K 歌使用引导：第一次进 K 歌页自动盖一层遮罩弹出来，之后可以从「更多 › 使用引导」或调音面板再打开。
 * 介绍人声三档、伴奏自动查找的触发和换法、音准线打分条件、工具栏、歌词导入和重唱 / 切歌。
 * 内容可滚动，字号放大时不会被裁掉；电视上焦点直接落在「知道了」。
 */
@Composable
internal fun KaraokeGuideOverlay(onDismiss: () -> Unit) {
    val window = LocalAppWindow.current
    val dismiss by rememberUpdatedState(onDismiss)
    val focus = remember { FocusRequester() }
    BackHandler { dismiss() }
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f))
            .focusProperties { canFocus = false }
            .pointerInput(Unit) { detectTapGestures { dismiss() } }
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = if (window.isTv) 620.dp else 460.dp).fillMaxWidth().heightIn(max = maxHeight),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            shadowElevation = 8.dp,
        ) {
            Column(Modifier.fillMaxWidth()) {
                Row(
                    Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    ToneIcon(Icons.Filled.Mic, IconTone.Primary)
                    Column {
                        Text("K 歌使用引导", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                        Text(
                            "这些按钮和自动功能都是做什么的",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Column(
                    Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp)
                        .padding(vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    GuideItem(
                        Icons.Filled.Mic,
                        "原唱 · 导唱 · 伴奏",
                        "三档决定留多少原唱人声：原唱 100%、导唱 30%、伴奏 0%。",
                    )
                    GuideItem(
                        Icons.Filled.MusicNote,
                        "伴奏自动查找",
                        "开启伴唱、进入 K 歌或换歌时会自动在已启用的平台里搜「歌名 伴奏」，最多试 3 个平台；要求同名、同歌手、时长差不超过 2 秒，对齐成功才用。找不到就换本机分离，再不行用实时消人声。在「更多 › 伴奏来源 › 平台伴奏版」里可以改自动查找关键词，也可以手动挑一版。",
                    )
                    GuideItem(
                        Icons.Filled.GraphicEq,
                        "音准线与打分",
                        "只有拿到人声轨（平台伴奏版或本机分离）并且接了话筒时才会出现。没有音准线时只显示放大的双行歌词。",
                    )
                    GuideItem(
                        Icons.Filled.Tune,
                        "工具栏",
                        "升降调只管当前这首；录音开着会收进话筒，唱完可以试听、调好再保存；调音里有话筒音量、耳返、混响、人声对齐、歌词时间、打分难度和对唱声部。",
                    )
                    GuideItem(
                        Icons.Filled.Replay,
                        "重唱 · 暂停 · 切歌",
                        "中间是播放 / 暂停，左右是重唱和切歌；下一首会显示已点数量，「更多」里也能提前结束演唱。",
                    )
                }
                Box(
                    Modifier.fillMaxWidth().padding(24.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) {
                    Button(
                        onClick = dismiss,
                        modifier = Modifier.focusRequester(focus).tvFocusRing(CircleShape),
                    ) { Text("知道了") }
                }
            }
        }
    }
    if (window.isTv) LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
}

@Composable
private fun GuideItem(icon: ImageVector, title: String, body: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        ToneIcon(icon, IconTone.Secondary, size = 36.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
