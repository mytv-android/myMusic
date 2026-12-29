package com.github.mytv.music.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.mytv.music.aggregate.QualityPickerState
import com.github.mytv.music.aggregate.ResolvedStreamOption
import com.github.mytv.music.data.isAudioQualityDowngrade
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.playback.CrossfadeStatus
import com.github.mytv.music.playback.inferQuality
import com.github.mytv.music.ui.MusicActions
import com.github.mytv.music.ui.MusicUiState
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.ProviderIcon
import com.github.mytv.music.ui.components.SegmentGap
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.TvFocusFill
import com.github.mytv.music.ui.components.requestFocusWithRetry
import com.github.mytv.music.ui.components.segmentShape
import com.github.mytv.music.ui.components.tvFocusRing
import java.util.Locale

/** 当前平台、当前歌曲、当前这一次播放的临时音质；全局偏好仍在设置页。 */
@Composable
fun QualityPickerSheet(state: MusicUiState, actions: MusicActions) {
    val picker = state.qualityPicker
    if (!picker.open) return
    val track = picker.track ?: return
    val source = picker.source ?: return
    val tv = LocalAppWindow.current.isTv
    val transition by CrossfadeStatus.transition.collectAsState()
    val busy = picker.switchingId.isNotBlank()
    val focus = remember { FocusRequester() }
    val focusId = picker.options.firstOrNull { it.id != picker.currentId }?.id
        ?: picker.options.firstOrNull()?.id

    AdaptiveSheet(
        onDismiss = actions::closeQuality,
        title = "播放音质",
        subtitle = listOf(track.title, track.artistLabel).filter { it.isNotBlank() }.joinToString(" · "),
    ) {
        LaunchedEffect(tv, picker.mediaId, picker.resolved) {
            if (tv && picker.resolved && focusId != null) focus.requestFocusWithRetry()
        }
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp),
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.secondaryContainer)
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                ProviderIcon(source.providerId, source.actualProviderName, size = 40.dp)
                Column(Modifier.weight(1f)) {
                    Text(
                        source.actualProviderName,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                    Text(
                        if (picker.loading) "仅当前歌曲 · 正在解析可用音质" else "仅当前歌曲 · 已解析 ${picker.options.size} 档",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                    )
                }
            }
            if (picker.loading) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                )
            }
            Spacer(Modifier.height(10.dp))
            // 偏好和实际分开写：偏好来自设置（或当前网络），实际只用播放器解出的格式，不拿请求档冒充
            QualityNote(qualitySummary(picker, state), error = false)
            if (picker.error.isNotBlank()) QualityNote(picker.error, error = true)
            if (transition != null) QualityNote("切歌过渡结束后可切换音质", error = false)
            Column(verticalArrangement = Arrangement.spacedBy(SegmentGap)) {
                picker.options.forEachIndexed { index, option ->
                    QualityRow(
                        option = option,
                        current = option.id == picker.currentId,
                        switching = option.id == picker.switchingId,
                        enabled = !busy && transition == null,
                        index = index,
                        count = picker.options.size,
                        onClick = { actions.selectQuality(option.id) },
                        modifier = if (option.id == focusId) Modifier.focusRequester(focus) else Modifier,
                    )
                }
            }
            if (!picker.loading && picker.options.size == 1) {
                Spacer(Modifier.height(10.dp))
                QualityNote("当前歌曲只解析到这一档。你的全局音质没有改变。", error = false)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (picker.defaultOption != null && picker.currentId != picker.defaultOption.id) {
                    TextButton(
                        onClick = actions::restoreDefaultQuality,
                        enabled = !busy,
                        modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                    ) { Text("恢复本次默认") }
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = actions::refreshQuality,
                    enabled = !busy,
                    modifier = Modifier.heightIn(min = 48.dp).tvFocusRing(RoundedCornerShape(24.dp)),
                ) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("重新解析")
                }
            }
        }
    }
}

@Composable
private fun QualityRow(
    option: ResolvedStreamOption,
    current: Boolean,
    switching: Boolean,
    enabled: Boolean,
    index: Int,
    count: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    TvFocusFill { fill ->
        val shape = segmentShape(index, count, selected = fill.focused)
        val container = if (current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh
        val content = if (current) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface
        val variant = if (current) content.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant
        Row(
            modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .tvFocusRing(shape, scale = 1.02f)
                .clip(shape)
                .background(container)
                .then(fill.paint)
                .clickable(enabled = enabled, onClick = onClick)
                .semantics {
                    role = Role.Button
                    stateDescription = when {
                        switching -> "正在切换"
                        current -> "当前音质，仅当前歌曲"
                        else -> ""
                    }
                }
                .padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        option.label,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                        color = content,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (option.isDefault) QualityBadge("默认")
                    if (current && !option.isDefault) QualityBadge("本首")
                    if (option.stream.preview) QualityBadge("试听")
                }
                val detail = qualityDetail(option)
                if (detail.isNotBlank()) {
                    Text(detail, style = MaterialTheme.typography.bodyMedium, color = variant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            when {
                switching -> LoadingIndicator(Modifier.size(32.dp))
                current -> Icon(Icons.Filled.Check, null, tint = MaterialTheme.colorScheme.primary)
                else -> Text("切换", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun QualityBadge(text: String) {
    Text(
        text,
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
        fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun QualityNote(text: String, error: Boolean) {
    val container = if (error) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (error) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(if (error) Icons.Filled.ErrorOutline else Icons.Filled.Info, null, tint = content)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = content)
    }
}

private fun qualityDetail(option: ResolvedStreamOption): String = listOfNotNull(
    option.stream.ext.takeIf { it.isNotBlank() }?.uppercase(Locale.ROOT),
    option.stream.bitrate.takeIf { it > 0 }?.let { "$it kbps" },
).joinToString(" · ")

/** 面板顶部摘要：偏好是选的那一档，实际是播放器真正解出的格式；没有解码时只说未识别。 */
private fun qualitySummary(picker: QualityPickerState, state: MusicUiState): String {
    val preference = picker.defaultOption?.requested ?: AudioQuality.Auto
    val decoded = state.decodedAudio
    val actual = when {
        picker.switchingId.isNotBlank() -> "切换中"
        decoded?.label?.isNotBlank() == true -> decoded.label
        else -> "未识别"
    }
    // 手动切档是用户自己的选择，不算平台降档；只有停在默认档位时才判断「实际低于偏好」。
    // 档位高低按明确的质量等级比较，不要求偏好出现在平台能力表里；无法比较时如实不提示。
    val onDefaultOption = picker.currentId == picker.defaultOption?.id
    val downgraded = onDefaultOption && isAudioQualityDowngrade(decoded?.inferQuality(), preference) == true
    return "偏好：${preference.preferenceLabel} · 实际：$actual" + if (downgraded) "（低于偏好）" else ""
}
