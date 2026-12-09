package com.github.mytv.music.ui.stats

import android.content.ClipData
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.stats.StatsExport
import com.github.mytv.music.data.stats.StatsFormat
import com.github.mytv.music.data.stats.StatsPeriod
import com.github.mytv.music.ui.AppNav
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.ListRow
import kotlinx.coroutines.launch

/**
 * 导出面板：选范围，导出 JSON / CSV，复制给 AI 用的提示词。
 * 文件落到 Download/myMusic，和歌曲导出在同一个目录。
 */
@Composable
fun StatsExportSheet(
    app: AppNav,
    initialPeriod: StatsPeriod,
    onDismiss: () -> Unit,
    onExported: (Result<String>) -> Unit,
) {
    var period by remember { mutableStateOf(initialPeriod) }
    var busy by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf("") }
    val clipboard = LocalClipboard.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()

    fun export(format: StatsFormat) {
        if (busy) return
        busy = true
        app.actions.exportListeningStats(period, format) { result ->
            busy = false
            onExported(result)
        }
    }

    AdaptiveSheet(
        onDismiss = onDismiss,
        title = "导出听歌数据",
        subtitle = "文件保存到 Download/myMusic",
    ) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            StatsPeriodChips(
                period,
                { period = it },
                options = listOf(StatsPeriod.Today, StatsPeriod.Week, StatsPeriod.Month, StatsPeriod.Year, StatsPeriod.All),
            )
            if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                ListRow(
                    title = "JSON 数据",
                    index = 0,
                    count = 4,
                    icon = Icons.Filled.Code,
                    summary = "汇总 + 每一次播放的原始记录，适合交给 AI",
                    onClick = if (busy) null else ({ export(StatsFormat.Json) }),
                )
                ListRow(
                    title = "CSV 表格",
                    index = 1,
                    count = 4,
                    icon = Icons.Filled.Description,
                    summary = "每次播放一行，Excel / Numbers 能直接打开",
                    onClick = if (busy) null else ({ export(StatsFormat.Csv) }),
                )
                ListRow(
                    title = "复制 AI 提示词",
                    index = 2,
                    count = 4,
                    icon = Icons.Filled.ContentCopy,
                    summary = "连同 JSON 一起发给 AI，让它生成动态 HTML 周报 / 年报",
                    onClick = {
                        scope.launch {
                            clipboard.setClipEntry(ClipEntry(ClipData.newPlainText("听歌统计 AI 提示词", StatsExport.PROMPT)))
                            snackbar.showSnackbar("已复制 AI 提示词")
                        }
                    },
                )
                ListRow(
                    title = "查看数据字段",
                    index = 3,
                    count = 4,
                    icon = Icons.Filled.Info,
                    summary = if (expanded == "schema") "收起" else "schema 1 的字段说明",
                    onClick = { expanded = if (expanded == "schema") "" else "schema" },
                )
            }
            if (expanded == "schema") {
                CodeBlock(StatsExport.SCHEMA)
            }
            Text(
                "提示词里已经写明尺寸、模块和“不要编造”等要求；换成年报时把周报那段的尺寸和模块说明改掉即可。",
                Modifier.padding(top = 14.dp, bottom = 24.dp),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun CodeBlock(text: String) {
    Text(
        text,
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(12.dp)
            .horizontalScroll(rememberScrollState()),
        fontFamily = FontFamily.Monospace,
        fontSize = 11.5.sp,
        lineHeight = 17.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
