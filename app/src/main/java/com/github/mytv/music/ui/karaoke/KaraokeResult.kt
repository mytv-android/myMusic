package com.github.mytv.music.ui.karaoke

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.github.mytv.music.ui.components.AdaptiveSheet
import com.github.mytv.music.ui.components.Button
import com.github.mytv.music.ui.components.FilledTonalButton
import com.github.mytv.music.ui.components.IconButton
import com.github.mytv.music.ui.components.LocalAppSnackbar
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.components.TextButton
import com.github.mytv.music.ui.components.tvFocusRing
import com.github.mytv.music.ui.player.share.CardPixels
import com.github.mytv.music.ui.player.share.SHARE_ALBUM
import com.github.mytv.music.ui.player.share.SHARE_CARD_WIDTH
import com.github.mytv.music.ui.player.share.ScaledToFit
import com.github.mytv.music.ui.player.share.captureLayer
import com.github.mytv.music.ui.player.share.recordInto
import com.github.mytv.music.ui.player.share.rememberShareImages
import com.github.mytv.music.ui.player.share.saveToGallery
import com.github.mytv.music.ui.player.share.shareImageIntent
import com.github.mytv.music.ui.player.share.writeShareCache
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 电视上结算页停这么久自动唱下一首。 */
private const val AUTO_NEXT_SECONDS = 8

/**
 * 结算页：九瓣曲奇等级、总分、音准 / 节奏 / 完整三项、唱得最好的一句和每句柱状图；再唱一次、唱下一首、保存录音 / 试听。
 * 手机竖排；电视、平板、横屏左右排。电视上有下一首时焦点默认在「唱下一首」，8 秒后自动开唱，焦点挪走就不倒数。
 */
@Composable
internal fun KaraokeResultPage(
    result: StageResult,
    onClose: () -> Unit,
    onAgain: () -> Unit,
    onNext: () -> Unit,
    onOpenTake: (play: Boolean) -> Unit,
) {
    val window = LocalAppWindow.current
    var sharing by remember { mutableStateOf(false) }
    val wide = window.isTv || (window.widthDp >= 600 && window.widthDp > window.heightDp)
    BackHandler(onBack = onClose)
    val first = remember { FocusRequester() }
    var countdown by remember(result) { mutableIntStateOf(if (window.isTv && result.next != null) AUTO_NEXT_SECONDS else 0) }
    val next by rememberUpdatedState(onNext)
    LaunchedEffect(result) {
        while (countdown > 0) {
            delay(1_000)
            // 焦点挪到别的按钮上时倒数已经清零
            if (countdown <= 0) break
            countdown--
            if (countdown == 0) next()
        }
    }
    if (window.isTv) LaunchedEffect(result) { runCatching { first.requestFocus() } }
    val buttons = ResultButtons(
        result = result,
        countdown = countdown,
        first = first,
        onAgain = onAgain,
        onNext = onNext,
        onOpenTake = onOpenTake,
        stopCountdown = { countdown = 0 },
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .pointerInput(Unit) { detectTapGestures { } }
            .then(if (window.isTv) Modifier.focusProperties { onExit = { cancelFocusChange() } }.focusGroup() else Modifier),
    ) {
        if (wide) {
            WideResult(result, buttons, onClose, onShare = { sharing = true }.takeIf { !window.isTv && result.total != null })
        } else {
            PhoneResult(result, buttons, onClose, onShare = { sharing = true }.takeIf { result.total != null })
        }
    }
    if (sharing) ScoreShareSheet(result) { sharing = false }
}

private class ResultButtons(
    val result: StageResult,
    val countdown: Int,
    val first: FocusRequester,
    val onAgain: () -> Unit,
    val onNext: () -> Unit,
    val onOpenTake: (Boolean) -> Unit,
    val stopCountdown: () -> Unit,
)

@Composable
private fun PhoneResult(result: StageResult, b: ResultButtons, onClose: () -> Unit, onShare: (() -> Unit)?) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        ResultHeader(result, onClose, onShare)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            GradeBadge(result.grade, 150.dp, 64.sp, Modifier.padding(top = 8.dp))
            TotalText(result.total, 44.sp)
            ResultCards(result)
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                result.next?.let { next ->
                    Button(onClick = b.onNext, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.SkipNext, null, Modifier.size(18.dp))
                        Text("唱下一首 · ${next.name}", Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(onClick = b.onAgain, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                        Icon(Icons.Filled.Replay, null, Modifier.size(18.dp))
                        Text("再唱一次", Modifier.padding(start = 8.dp))
                    }
                    if (result.take != null) {
                        val save: @Composable () -> Unit = {
                            Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                            Text("保存录音", Modifier.padding(start = 8.dp))
                        }
                        if (result.next == null) {
                            Button(onClick = { b.onOpenTake(false) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { save() }
                        } else {
                            FilledTonalButton(onClick = { b.onOpenTake(false) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { save() }
                        }
                    }
                }
                if (result.take != null) {
                    TextButton(onClick = { b.onOpenTake(true) }, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("试听录音") }
                }
            }
        }
    }
}

@Composable
private fun WideResult(result: StageResult, b: ResultButtons, onClose: () -> Unit, onShare: (() -> Unit)?) {
    val window = LocalAppWindow.current
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        if (!window.isTv) ResultHeader(result, onClose, onShare)
        Row(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (window.isTv) 72.dp else 32.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (window.isTv) 56.dp else 40.dp),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                GradeBadge(result.grade, if (window.isTv) 200.dp else 160.dp, if (window.isTv) 86.sp else 68.sp)
                TotalText(result.total, if (window.isTv) 52.sp else 44.sp)
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (window.isTv) {
                    Text(
                        buildAnnotatedString {
                            append(result.song.name)
                            if (result.song.artist.isNotBlank()) {
                                append(" · ")
                                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append(result.song.artist) }
                            }
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ResultCards(result)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    val shape = RoundedCornerShape(24.dp)
                    result.next?.let { next ->
                        Button(
                            onClick = b.onNext,
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .widthIn(max = 360.dp)
                                .focusRequester(b.first)
                                .tvFocusRing(shape),
                        ) {
                            Icon(Icons.Filled.SkipNext, null, Modifier.size(18.dp))
                            val label = if (b.countdown > 0) "唱下一首 · ${next.name}（${b.countdown} 秒）" else "唱下一首 · ${next.name}"
                            Text(label, Modifier.padding(start = 8.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    FilledTonalButton(
                        onClick = b.onAgain,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .then(if (result.next == null) Modifier.focusRequester(b.first) else Modifier)
                            .onFocusChanged { if (it.isFocused && result.next != null) b.stopCountdown() }
                            .tvFocusRing(shape),
                    ) {
                        Icon(Icons.Filled.Replay, null, Modifier.size(18.dp))
                        Text("再唱一次", Modifier.padding(start = 8.dp))
                    }
                    if (result.take != null) {
                        FilledTonalButton(
                            onClick = { b.onOpenTake(false) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .onFocusChanged { if (it.isFocused) b.stopCountdown() }
                                .tvFocusRing(shape),
                        ) {
                            Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                            Text("保存录音", Modifier.padding(start = 8.dp))
                        }
                        if (!window.isTv) {
                            TextButton(onClick = { b.onOpenTake(true) }) { Text("试听录音") }
                        }
                    }
                }
            }
        }
    }
}

/** 顶行：关闭、「演唱结果」+ 歌名、分享。 */
@Composable
private fun ResultHeader(result: StageResult, onClose: () -> Unit, onShare: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onClose, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Close, "关闭") }
        Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            Text("演唱结果", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                listOf(result.song.name, result.song.artist).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (onShare != null) {
            IconButton(onClick = onShare, modifier = Modifier.tvFocusRing(CircleShape)) { Icon(Icons.Filled.Share, "分享成绩") }
        }
    }
}

/** 等级：九瓣曲奇形里写 S / A / B / C；没打分（只录了音）时是话筒。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GradeBadge(grade: String?, size: Dp, letter: TextUnit, modifier: Modifier = Modifier, container: Color = MaterialTheme.colorScheme.primaryContainer, content: Color = MaterialTheme.colorScheme.onPrimaryContainer) {
    Box(
        modifier
            .size(size)
            .clip(MaterialShapes.Cookie9Sided.toShape())
            .background(container)
            .semantics { contentDescription = if (grade == null) "录音" else "等级 $grade" },
        contentAlignment = Alignment.Center,
    ) {
        if (grade == null) {
            Icon(Icons.Filled.Mic, null, Modifier.size(size * 0.4f), tint = content)
        } else {
            Text(grade, Modifier.clearAndSetSemantics {}, fontSize = letter, fontWeight = FontWeight.Black, color = content)
        }
    }
}

@Composable
private fun TotalText(total: Int?, size: TextUnit) {
    if (total == null) return
    Text(
        buildAnnotatedString {
            append(total.toString())
            withStyle(SpanStyle(fontSize = size * 0.45f, fontWeight = FontWeight.Bold)) { append(" 分") }
        },
        fontSize = size,
        fontWeight = FontWeight.Black,
    )
}

/** 三项分一张卡，唱得最好的一句和每句柱状图一张卡。 */
@Composable
private fun ResultCards(result: StageResult) {
    val summary = result.summary ?: return
    val shape = RoundedCornerShape(24.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ScoreBar("音准", summary.pitch)
        ScoreBar("节奏", summary.rhythm)
        ScoreBar("完整", summary.completeness)
    }
    if (result.lineScores.isEmpty()) return
    Column(
        Modifier.fillMaxWidth().clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        result.bestLine?.let { line ->
            Text("唱得最好的一句", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(line, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(result.bestScore.toString(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Black, color = MaterialTheme.colorScheme.primary)
            }
        }
        LineBars(result.lineScores, MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f), Modifier.fillMaxWidth().height(48.dp))
    }
}

/** 每句一根柱：高度按 50–100 分映射，不到 80 分的淡一档。 */
@Composable
internal fun LineBars(scores: List<Int>, high: Color, low: Color, modifier: Modifier = Modifier) {
    Canvas(modifier.semantics { contentDescription = "每句得分" }) {
        if (scores.isEmpty()) return@Canvas
        val gap = (size.width / scores.size * 0.25f).coerceAtMost(4.dp.toPx())
        val bar = (size.width - gap * (scores.size - 1)) / scores.size
        val radius = CornerRadius((bar / 2).coerceAtMost(3.dp.toPx()))
        scores.forEachIndexed { i, score ->
            val h = size.height * ((score - 50).coerceIn(4, 50) / 50f)
            drawRoundRect(
                if (score >= 80) high else low,
                Offset(i * (bar + gap), size.height - h),
                Size(bar, h),
                radius,
            )
        }
    }
}

// ---------- 成绩分享卡 ----------

/** 分享成绩：预览「K 歌成绩」卡，存到相册或系统分享。导出沿用歌词分享卡的管线。 */
@Composable
private fun ScoreShareSheet(result: StageResult, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val snackbar = LocalAppSnackbar.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    val images by rememberShareImages(result.song.cover, null) {}
    var busy by remember { mutableStateOf(false) }
    val name = "karaoke-${System.currentTimeMillis()}.png"
    fun export(save: Boolean) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val bitmap = captureLayer(layer) ?: return@launch
                if (save) {
                    val ok = saveToGallery(context, bitmap, name) != null
                    snackbar.showSnackbar(if (ok) "已保存到相册 Pictures/$SHARE_ALBUM" else "保存失败")
                } else {
                    val file = writeShareCache(context, bitmap, name)
                    val text = listOf(result.song.name, result.song.artist).filter { it.isNotBlank() }.joinToString(" - ") +
                        (result.total?.let { " · K 歌 $it 分" } ?: "")
                    runCatching { context.startActivity(shareImageIntent(context, file, text, "分享成绩")) }
                }
            } finally {
                busy = false
            }
        }
    }
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted -> if (granted) export(true) }
    AdaptiveSheet(onDismiss = onDismiss, title = "分享成绩") {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Box(Modifier.fillMaxWidth().heightIn(max = 460.dp), contentAlignment = Alignment.Center) {
                ScaledToFit(allowUpscale = false) {
                    CardPixels { ScoreShareCard(result, images.art, Modifier.recordInto(layer)) }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalButton(
                    onClick = {
                        val needs = Build.VERSION.SDK_INT < 29 &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED
                        if (needs) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else export(true)
                    },
                    enabled = images.ready && !busy,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Filled.Download, null, Modifier.size(18.dp))
                    Text("存到相册", Modifier.padding(start = 8.dp))
                }
                Button(onClick = { export(false) }, enabled = images.ready && !busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) {
                    Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
                    Text("分享", Modifier.padding(start = 8.dp))
                }
            }
        }
    }
}

/** 「K 歌成绩」卡：720px 宽，按像素排版（放在 [CardPixels] 里）。 */
@Composable
private fun ScoreShareCard(result: StageResult, cover: ImageBitmap?, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val summary = result.summary
    Column(
        modifier
            .width(SHARE_CARD_WIDTH.dp)
            .clip(RoundedCornerShape(40.dp))
            .background(scheme.surfaceContainer)
            .padding(48.dp),
        verticalArrangement = Arrangement.spacedBy(36.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            if (cover != null) {
                Image(cover, null, Modifier.size(112.dp).clip(RoundedCornerShape(24.dp)), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f)) {
                Text(result.song.name, fontSize = 40.sp, lineHeight = 48.sp, fontWeight = FontWeight.Black, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (result.song.artist.isNotBlank()) {
                    Text(result.song.artist, fontSize = 26.sp, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(40.dp)) {
            GradeBadge(result.grade, 200.dp, 96.sp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                result.total?.let { total ->
                    Text(
                        buildAnnotatedString {
                            append(total.toString())
                            withStyle(SpanStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold)) { append(" 分") }
                        },
                        fontSize = 80.sp,
                        lineHeight = 88.sp,
                        fontWeight = FontWeight.Black,
                        color = scheme.onSurface,
                    )
                }
                if (summary != null) {
                    CardScoreBar("音准", summary.pitch)
                    CardScoreBar("节奏", summary.rhythm)
                    CardScoreBar("完整", summary.completeness)
                }
            }
        }
        if (result.lineScores.isNotEmpty()) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(scheme.surfaceContainerHigh).padding(28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text("唱得最好的一句", fontSize = 24.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
                result.bestLine?.let { line ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Text(line, Modifier.weight(1f), fontSize = 34.sp, lineHeight = 44.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(result.bestScore.toString(), fontSize = 34.sp, fontWeight = FontWeight.Black, color = scheme.primary)
                    }
                }
                LineBars(result.lineScores, scheme.primary, scheme.onSurface.copy(alpha = 0.22f), Modifier.fillMaxWidth().height(96.dp))
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("myMusic · K 歌", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = scheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun CardScoreBar(label: String, value: Int) {
    val scheme = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(label, fontSize = 24.sp, color = scheme.onSurfaceVariant)
        Box(Modifier.weight(1f).height(12.dp).clip(CircleShape).background(scheme.onSurface.copy(alpha = 0.12f))) {
            Box(Modifier.fillMaxWidth(value / 100f).height(12.dp).clip(CircleShape).background(scheme.primary))
        }
        Text(value.toString(), Modifier.width(44.dp), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = scheme.onSurface)
    }
}
