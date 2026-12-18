package com.github.mytv.music.ui.karaoke

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.mytv.music.data.LyricStagePrefs
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.PitchNote
import com.github.mytv.music.ui.ParsedLyrics
import com.github.mytv.music.ui.components.LocalAppWindow
import com.github.mytv.music.ui.player.TvFrameGate
import com.github.mytv.music.ui.player.stage.LyricStage
import com.github.mytv.music.ui.player.stage.LyricVisualizer
import com.github.mytv.music.ui.player.stage.StageInsets
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * 逐帧的歌曲时间：播放中按 [clock] 外推、每帧一次；暂停时每 100ms 跟一下进度（暂停中拖进度也会动），不占帧回调。
 * 电视上限 30 帧，和背景、逐字歌词同一节拍。只在绘制阶段读，逐帧变化不触发组合。
 */
@Composable
internal fun rememberFrameTime(clock: SongClock): State<Long> {
    val now = remember { mutableLongStateOf(clock.now()) }
    val tv = LocalAppWindow.current.isTv
    LaunchedEffect(clock, tv) {
        while (true) {
            if (clock.playing) {
                withFrameNanos { frame ->
                    if (!tv || TvFrameGate.due(frame)) now.longValue = clock.now()
                }
            } else {
                now.longValue = clock.now()
                delay(100)
            }
        }
    }
    return now
}

private const val LANE_PAST_MS = 1_500L
private const val LANE_FUTURE_MS = 3_500L
private const val JUDGE_MS = 1_300L

/** 音准线的音高范围：参考音 5%–95% 分位外各放 2 个半音，至少一个八度。 */
internal fun laneRange(notes: List<PitchNote>): IntRange {
    if (notes.isEmpty()) return 57..69
    val sorted = notes.map { it.midi }.sorted()
    var lo = sorted[(sorted.size * 0.05).toInt().coerceIn(0, sorted.lastIndex)] - 2
    var hi = sorted[(sorted.size * 0.95).toInt().coerceIn(0, sorted.lastIndex)] + 2
    if (hi - lo < 12) {
        val grow = 12 - (hi - lo)
        lo -= grow / 2
        hi += grow - grow / 2
    }
    return lo..hi
}

/** [notes] 里歌曲时间 [t] 处的参考音（按开始时间排好序）。 */
internal fun noteAt(notes: List<PitchNote>, t: Long): PitchNote? {
    var lo = 0
    var hi = notes.size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        val note = notes[mid]
        when {
            t < note.startMs -> hi = mid - 1
            t >= note.endMs -> lo = mid + 1
            else -> return note
        }
    }
    return null
}

/** 把唱的音高挪到离 [target] 最近的那个八度：男声唱女声歌低八度也画在参考音旁边。 */
internal fun foldOctave(midi: Float, target: Float): Float = midi + 12f * ((target - midi) / 12f).roundToInt()

/**
 * 音准线：参考音是横条（没唱到的亮、过去的暗），唱准的那段染主色，话筒音高是一条轨迹，
 * 播放头在左边 30% 处；一句唱完右上角飘评语。参考音和轨迹都跟着升降调平移。
 */
@Composable
internal fun PitchLane(
    session: KaraokeSession,
    now: State<Long>,
    keyShift: Int,
    toleranceCents: Float,
    modifier: Modifier = Modifier,
) {
    val notes = session.notes
    val range = remember(notes) { laneRange(notes) }
    val measurer = rememberTextMeasurer(cacheSize = 8)
    val primary = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val trailColor = MaterialTheme.colorScheme.tertiary
    val judgeStyle = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Black, color = primary)
    Canvas(modifier.clip(RoundedCornerShape(20.dp)).clearAndSetSemantics { contentDescription = "音准线" }) {
        drawRect(onSurface.copy(alpha = 0.06f))
        val t = now.value
        val w = size.width
        val h = size.height
        val start = t - LANE_PAST_MS
        val end = t + LANE_FUTURE_MS
        val xOf = { ms: Long -> (ms - start).toFloat() / (end - start) * w }
        val lo = range.first + keyShift
        val span = (range.last - range.first).toFloat()
        val pad = 10.dp.toPx()
        val yOf = { midi: Float -> (pad + (1f - (midi - lo) / span) * (h - pad * 2)).coerceIn(pad, h - pad) }
        val bar = ((h - pad * 2) / span * 0.72f).coerceIn(5.dp.toPx(), 12.dp.toPx())
        val radius = CornerRadius(bar / 2)
        val playhead = xOf(t)
        // 半音格线：每个八度的 C 一道
        var c = ((lo + 11) / 12) * 12
        while (c <= lo + span) {
            val y = yOf(c.toFloat())
            drawLine(onSurface.copy(alpha = 0.06f), Offset(0f, y), Offset(w, y), 1.dp.toPx())
            c += 12
        }
        // 参考音
        var i = firstNoteEndingAfter(notes, start)
        while (i < notes.size && notes[i].startMs < end) {
            val note = notes[i]
            val y = yOf((note.midi + keyShift).toFloat()) - bar / 2
            val x0 = xOf(note.startMs)
            val x1 = xOf(note.endMs)
            if (x0 < playhead) {
                drawRoundRect(onSurface.copy(alpha = 0.14f), Offset(x0, y), Size(minOf(x1, playhead) - x0, bar), radius)
            }
            if (x1 > playhead) {
                val from = maxOf(x0, playhead)
                drawRoundRect(onSurface.copy(alpha = 0.34f), Offset(from, y), Size(x1 - from, bar), radius)
            }
            i++
        }
        // 唱准的部分染主色；轨迹画在参考音旁边的八度上
        val trail = session.trail
        val path = Path()
        var pen = false
        var lastTime = Long.MIN_VALUE
        var current: Float? = null
        for (k in 0 until trail.size) {
            val time = trail.time(k)
            if (time < start || time > t) {
                pen = false
                continue
            }
            val midi = trail.midi(k)
            if (midi.isNaN()) {
                pen = false
                continue
            }
            val ref = noteAt(notes, time)
            // 判准和打分一样对连续音高（音符条画在取整的半音上）
            val target = ref?.let { it.pitch + keyShift } ?: (lo + span / 2)
            val folded = foldOctave(midi, target)
            if (ref != null && abs(folded - target) * 100f <= toleranceCents) {
                val y = yOf((ref.midi + keyShift).toFloat()) - bar / 2
                drawRect(primary, Offset(xOf(time), y), Size(xOf(time + 12) - xOf(time), bar))
            }
            val x = xOf(time)
            val y = yOf(folded)
            if (pen && time - lastTime <= 60) path.lineTo(x, y) else path.moveTo(x, y)
            pen = true
            lastTime = time
            current = if (t - time < 120) y else null
        }
        drawPath(path, trailColor, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawLine(onSurface.copy(alpha = 0.5f), Offset(playhead, 0f), Offset(playhead, h), 1.dp.toPx())
        current?.let { drawCircle(trailColor, 5.dp.toPx(), Offset(playhead, it)) }
        // 评语：右上角，1.3 秒淡出
        session.judge?.let { flash ->
            val age = android.os.SystemClock.uptimeMillis() - flash.atMs
            if (age in 0 until JUDGE_MS) {
                val layout = measurer.measure("${flash.label} ${flash.score}", judgeStyle)
                val alpha = 1f - (age.toFloat() / JUDGE_MS).let { it * it }
                val lift = 8.dp.toPx() * age / JUDGE_MS
                drawText(layout, topLeft = Offset(w - layout.size.width - 14.dp.toPx(), 8.dp.toPx() - lift), alpha = alpha)
            }
        }
    }
}

private fun firstNoteEndingAfter(notes: List<PitchNote>, t: Long): Int {
    var lo = 0
    var hi = notes.size
    while (lo < hi) {
        val mid = (lo + hi) ushr 1
        if (notes[mid].endMs <= t) lo = mid + 1 else hi = mid
    }
    return lo
}

/**
 * KTV 双行歌词：第 1、3、5… 句在上行靠左，第 2、4、6… 句在下行靠右。正在唱的那句逐字填主色，
 * 另一行提前放下一句（换句后 400ms 淡入）。开唱前和长间奏后，下一句上方出三个点倒计时。
 * 对唱时句首带声部标签，该你唱的标签是主色；对方的句子填色用前景色。
 */
@Composable
internal fun KtvLyrics(
    lines: List<KLine>,
    now: State<Long>,
    fontSize: TextUnit,
    showTranslation: Boolean,
    modifier: Modifier = Modifier,
) {
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val primary = MaterialTheme.colorScheme.primary
    val onPrimary = MaterialTheme.colorScheme.onPrimary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val variant = MaterialTheme.colorScheme.onSurfaceVariant
    val lineStyle = remember(fontSize) { TextStyle(fontSize = fontSize, fontWeight = FontWeight.Black, color = onSurface) }
    val transStyle = remember(fontSize) { TextStyle(fontSize = fontSize * 0.5f, fontWeight = FontWeight.Medium) }
    val tagStyle = remember(fontSize) { TextStyle(fontSize = fontSize * 0.5f, fontWeight = FontWeight.Black, textAlign = TextAlign.Center) }
    val description = remember(lines) { lines.joinToString("\n") { it.text } }
    Canvas(modifier.semantics { contentDescription = description.take(200) }) {
        if (lines.isEmpty()) return@Canvas
        val t = now.value
        val cur = KtvLines.currentIndex(lines, t)
        val gapShown = cur >= 0 && KtvLines.countsIn(lines, cur + 1) && t > lines[cur].endMs + 1_500
        val first = when {
            cur < 0 -> 0
            gapShown -> cur + 1
            else -> cur
        }
        val fadeFrom = when {
            cur < 0 -> Long.MIN_VALUE / 2
            gapShown -> lines[cur].endMs + 1_500
            else -> lines[cur].startMs
        }
        val fontPx = fontSize.toPx()
        val rowHeight = fontPx * 1.3f + if (showTranslation) fontPx * 0.75f else 0f
        val gap = fontPx * 0.55f
        val dots = fontPx * 0.7f
        val block = dots + rowHeight * 2 + gap
        val top = ((size.height - block) / 2).coerceAtLeast(0f) + dots
        for (index in first..first + 1) {
            val line = lines.getOrNull(index) ?: continue
            val row = index % 2
            val y = top + row * (rowHeight + gap)
            val alpha = if (index == first && !gapShown) 1f else ((t - fadeFrom) / 400f).coerceIn(0f, 1f)
            if (alpha <= 0f) continue
            drawKtvLine(
                measurer, line, y, rightAligned = row == 1, now = t, sung = index == cur,
                lineStyle = lineStyle, transStyle = transStyle, tagStyle = tagStyle, showTranslation = showTranslation,
                primary = primary, onPrimary = onPrimary, onSurface = onSurface, variant = variant, alpha = alpha,
            )
            // 倒计时三个点：这一句还没开唱、离开唱不到 3 秒、前面是开头或长间奏
            val before = line.startMs - t
            if (before in 1..KtvLines.COUNTDOWN_MS && KtvLines.countsIn(lines, index)) {
                val lit = ceil(before / 1000.0).toInt()
                val r = (fontPx * 0.13f).coerceAtLeast(3.dp.toPx())
                val cy = y - dots * 0.55f
                for (d in 0 until 3) {
                    val cx = if (row == 0) r + d * r * 3.2f else size.width - r - (2 - d) * r * 3.2f
                    drawCircle(if (d < lit) primary else onSurface.copy(alpha = 0.18f), r, Offset(cx, cy), alpha = alpha)
                }
            }
        }
    }
}

/**
 * K 歌的歌词区：选了歌词动画（和全屏歌词页同一份设置）时由 [LyricStage] 画，歌词带着逐字时间，
 * 填色、发光、位移全按字走；经典模式、没有同步歌词或区域太矮时退回 [KtvLyrics] 的 KTV 双行。
 * 歌词来自 [KtvLines]，所以这首的偏移、间奏剔除、对唱声部已经算好，舞台直接按歌词时间对上音频。
 */
@Composable
internal fun KaraokeLyrics(
    mode: LyricVisualizer,
    lyrics: ParsedLyrics,
    loading: Boolean,
    position: State<Long>,
    playing: Boolean,
    song: Song,
    prefs: LyricStagePrefs,
    textSp: Float,
    session: KaraokeSession,
    now: State<Long>,
    fontSize: TextUnit,
    showTranslation: Boolean,
    lyricsReady: Boolean,
    modifier: Modifier = Modifier,
) {
    val insets = remember { StageInsets() }
    LyricStage(
        mode = mode,
        lyrics = lyrics,
        loading = loading,
        position = position,
        playing = playing,
        song = song,
        prefs = prefs,
        textSp = textSp,
        insets = insets,
        modifier = modifier,
    ) { classic ->
        if (session.lines.isEmpty()) {
            Box(classic, contentAlignment = Alignment.Center) {
                Text(
                    if (lyricsReady) "这首没有歌词" else "正在取歌词",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            KtvLyrics(session.lines, now, fontSize, showTranslation, classic)
        }
    }
}

private fun DrawScope.drawKtvLine(
    measurer: TextMeasurer,
    line: KLine,
    y: Float,
    rightAligned: Boolean,
    now: Long,
    sung: Boolean,
    lineStyle: TextStyle,
    transStyle: TextStyle,
    tagStyle: TextStyle,
    showTranslation: Boolean,
    primary: Color,
    onPrimary: Color,
    onSurface: Color,
    variant: Color,
    alpha: Float,
) {
    val fontPx = lineStyle.fontSize.toPx()
    val layout = measurer.measure(AnnotatedString(line.text), lineStyle, softWrap = false, maxLines = 1, constraints = Constraints())
    val tagWidth = if (line.voice != null) fontPx * 1.15f else 0f
    val tagGap = if (line.voice != null) fontPx * 0.3f else 0f
    val available = size.width - tagWidth - tagGap
    val scale = (available / layout.size.width).coerceAtMost(1f)
    val textWidth = layout.size.width * scale
    val textX = if (rightAligned) size.width - textWidth else tagWidth + tagGap
    // 声部标签
    line.voice?.let { voice ->
        val tagX = if (rightAligned) textX - tagGap - tagWidth else 0f
        val tagH = fontPx * 0.9f
        val tagY = y + (layout.size.height * scale - tagH) / 2
        drawRoundRect(
            if (line.own) primary else onSurface.copy(alpha = 0.22f),
            Offset(tagX, tagY), Size(tagWidth, tagH), CornerRadius(tagH / 2), alpha = alpha,
        )
        val tag = measurer.measure(voice.toString(), tagStyle.copy(color = if (line.own) onPrimary else onSurface))
        drawText(tag, topLeft = Offset(tagX + (tagWidth - tag.size.width) / 2, tagY + (tagH - tag.size.height) / 2), alpha = alpha)
    }
    val fill = if (sung) fillX(layout, line, now) else if (now >= line.endMs) layout.size.width.toFloat() else 0f
    val fillColor = if (line.own) primary else onSurface
    val baseColor = if (line.own) onSurface else onSurface.copy(alpha = 0.55f)
    translate(textX, y) {
        scale(scale, scale, pivot = Offset.Zero) {
            drawText(layout, color = baseColor, alpha = alpha)
            if (fill > 0f && (sung || now < line.endMs + 400)) {
                clipRect(right = fill) { drawText(layout, color = fillColor, alpha = alpha) }
            }
        }
    }
    if (showTranslation && line.translation.isNotBlank()) {
        val trans = measurer.measure(AnnotatedString(line.translation), transStyle.copy(color = variant), softWrap = false, maxLines = 1, constraints = Constraints())
        val ts = (size.width / trans.size.width).coerceAtMost(1f)
        val tw = trans.size.width * ts
        translate(if (rightAligned) size.width - tw else 0f, y + layout.size.height * scale + fontPx * 0.1f) {
            scale(ts, ts, pivot = Offset.Zero) { drawText(trans, alpha = alpha) }
        }
    }
}

/** 逐字填色到哪：当前字按字内进度插值，字的位置从排版结果里取。 */
private fun fillX(layout: TextLayoutResult, line: KLine, now: Long): Float {
    val length = line.text.length
    var offset = 0
    for (word in line.words) {
        val from = offset.coerceAtMost(length)
        val to = (offset + word.text.length).coerceAtMost(length)
        offset += word.text.length
        if (now >= word.endMs) continue
        val x0 = layout.getHorizontalPosition(from, true)
        if (now <= word.startMs) return x0
        val x1 = layout.getHorizontalPosition(to, true)
        val p = (now - word.startMs).toFloat() / (word.endMs - word.startMs).coerceAtLeast(1)
        return x0 + (x1 - x0) * p
    }
    return layout.size.width.toFloat()
}

/** 总分圈：主色弧是总分，中间写分数；还没打出分时是「–」。 */
@Composable
internal fun ScoreRing(total: Int?, modifier: Modifier = Modifier, ring: Dp = 40.dp) {
    val primary = MaterialTheme.colorScheme.primary
    val track = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.15f)
    Box(modifier.size(ring).semantics { contentDescription = if (total == null) "还没有分数" else "总分 $total" }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(ring)) {
            val stroke = (ring.toPx() * 0.085f).coerceAtLeast(3.dp.toPx())
            val inset = stroke / 2
            val arc = Size(size.width - stroke, size.height - stroke)
            drawArc(track, 0f, 360f, false, Offset(inset, inset), arc, style = Stroke(stroke))
            if (total != null) {
                drawArc(primary, -90f, 360f * total / 100f, false, Offset(inset, inset), arc, style = Stroke(stroke, cap = StrokeCap.Round))
            }
        }
        Text(
            total?.toString() ?: "–",
            Modifier.clearAndSetSemantics {},
            style = if (ring >= 72.dp) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Black,
        )
    }
}

/** 平板、书本姿态左栏的成绩卡：大分数圈 + 音准 / 节奏 / 完整三条。 */
@Composable
internal fun ScoreCard(session: KaraokeSession, modifier: Modifier = Modifier) {
    val summary = session.summary
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        ScoreRing(session.total, ring = 88.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ScoreBar("音准", summary?.pitch)
            ScoreBar("节奏", summary?.rhythm)
            ScoreBar("完整", summary?.completeness)
        }
    }
}

@Composable
internal fun ScoreBar(label: String, value: Int?) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        LinearProgressIndicator(
            progress = { (value ?: 0) / 100f },
            modifier = Modifier.weight(1f).height(6.dp),
            drawStopIndicator = {},
        )
        Text(
            value?.toString() ?: "–",
            Modifier.width(28.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
        )
    }
}

internal val KtvSizePhone = 27.sp
internal val KtvSizePhoneLarge = 31.sp
