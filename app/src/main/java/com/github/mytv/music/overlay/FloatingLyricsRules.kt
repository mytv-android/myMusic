package com.github.mytv.music.overlay

import android.view.WindowManager.LayoutParams
import com.github.mytv.music.data.FloatingLyricsStyle
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.poster.linearWords
import com.github.mytv.music.widget.PlaybackSnapshot
import com.github.mytv.music.widget.WidgetLyrics
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.math.pow
import kotlin.math.roundToInt

internal fun floatingLyricsWindowFlags(locked: Boolean): Int =
    LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        (if (locked) LayoutParams.FLAG_NOT_TOUCHABLE else 0)

// Android 12 起，不降低不可信悬浮窗的不透明度时，系统会拦截穿透到下层应用的触摸。
internal fun floatingLyricsWindowAlpha(locked: Boolean, maximumObscuringOpacity: Float?): Float =
    if (locked && maximumObscuringOpacity != null) maximumObscuringOpacity.coerceIn(0f, 1f) else 1f

internal data class FloatingLyricsContent(
    val primary: String,
    val sublines: List<String>,
    val playing: Boolean,
    val songKey: String? = null,
    val lineStartMs: Long? = null,
    val nextStartMs: Long? = null,
    val words: List<FloatingLyricWord> = emptyList(),
) {
    val canControl: Boolean get() = songKey != null
}

internal fun floatingLyricsContent(
    snapshot: PlaybackSnapshot?,
    now: Long,
    style: FloatingLyricsStyle = FloatingLyricsStyle(),
): FloatingLyricsContent {
    if (snapshot == null) {
        return FloatingLyricsContent("myMusic 悬浮歌词", listOf("还没有播放歌曲"), playing = false)
    }
    val position = snapshot.positionAt(now)
    val lines = WidgetLyrics.lines(snapshot)
    val index = lines.indexOfLast { it.line.timeMs <= position }.coerceAtLeast(0)
    val line = lines.getOrNull(index)?.line
    val next = lines.getOrNull(index + 1)?.line
    val sublines = if (line == null) {
        listOf(WidgetLyrics.placeholder(snapshot))
    } else {
        floatingLyricsSublines(
            line.translation,
            line.romanization,
            next?.text.orEmpty(),
            showTranslation = style.showTranslation,
            showRomanization = style.showRomanization,
            showNextLine = style.showNextLine,
            twoLines = style.twoSublines,
        ).ifEmpty { listOf(snapshot.song.artist).filter(String::isNotBlank) }
    }
    val lineEnd = next?.timeMs ?: snapshot.durationMs.takeIf { line != null && it > line.timeMs }
    return FloatingLyricsContent(
        primary = line?.text?.trim()?.takeIf { it.isNotEmpty() } ?: snapshot.song.title.ifBlank { "未命名歌曲" },
        sublines = sublines,
        playing = snapshot.playing,
        songKey = snapshot.song.key,
        lineStartMs = line?.timeMs,
        nextStartMs = next?.timeMs,
        words = if (style.karaoke && line != null) {
            floatingLyricWords(line, lineEnd ?: (line.timeMs + 5_000L))
        } else emptyList(),
    )
}

internal fun floatingLyricsSublines(
    translation: String,
    romanization: String,
    next: String,
    showTranslation: Boolean = true,
    showRomanization: Boolean = false,
    showNextLine: Boolean = true,
    twoLines: Boolean = false,
): List<String> {
    // 独立开关决定显示哪几种，条数仍由双副行开关限制；默认单条时按翻译、音译、下一句的顺序取第一条，
    // 翻译为空才会轮到下一句，和旧版「单条：翻译或下一句」一致。
    val candidates = buildList {
        if (showTranslation) add(translation)
        if (showRomanization) add(romanization)
        if (showNextLine) add(next)
    }
    return candidates.map(String::trim).filter(String::isNotEmpty).distinct().take(if (twoLines) 2 else 1)
}

internal data class FloatingLyricWord(val start: Int, val end: Int, val startMs: Long, val endMs: Long) {
    fun progress(positionMs: Long): Float =
        ((positionMs - startMs).toFloat() / (endMs - startMs)).coerceIn(0f, 1f)
}

internal fun floatingLyricWords(line: LyricLine, endMs: Long): List<FloatingLyricWord> {
    val text = line.text.trim()
    if (text.isEmpty() || endMs <= line.timeMs) return emptyList()
    val source = line.words.joinToString("") { it.text }
    // 文本变换后，原始逐字下标可能已经失效；这时沿用海报墙的整句扫色算法。
    val matches = source.trim() == text
    val words = if (matches) line.words else linearWords(text, line.timeMs, endMs)
    var offset = if (matches) source.trimStart().length - source.length else 0
    var previousStart = line.timeMs
    return words.mapNotNull { word ->
        val start = offset.coerceAtLeast(0)
        offset += word.text.length
        val end = offset.coerceAtMost(text.length)
        if (start >= end || word.text.isBlank()) return@mapNotNull null
        // 只夹紧异常的时间戳，保留同句里其他有效的逐字时间。
        val startMs = word.startMs.coerceIn(previousStart, endMs - 1)
        previousStart = startMs
        FloatingLyricWord(start, end, startMs, word.endMs.coerceIn(startMs + 1, endMs))
    }
}

internal fun floatingLyricsRefreshDelay(content: FloatingLyricsContent?, snapshot: PlaybackSnapshot?, now: Long): Long {
    if (content == null || snapshot?.playing != true) return 500L
    val position = snapshot.positionAt(now)
    if (snapshot.durationMs > 0 && position >= snapshot.durationMs) return 500L
    val word = content.words.firstOrNull { it.endMs > position }
    val untilWord = word?.let { (it.startMs - position).coerceAtLeast(32L) } ?: 500L
    val untilLine = content.nextStartMs?.minus(position) ?: 500L
    // 只有扫色进行时每 32ms 重绘；暂停、行间空档和间奏继续低频更新。
    return minOf(untilWord, untilLine).coerceIn(16L, 500L)
}

internal fun floatingLyricsServiceAllowed(television: Boolean, enabled: Boolean, hasPermission: Boolean): Boolean =
    !television && enabled && hasPermission

/** 权限失效时立即清除共享挂窗状态；调用方只需同步关闭持久开关并停止服务。 */
internal suspend fun stopFloatingLyricsForRevokedPermission(
    hasPermission: Boolean,
    overlayAttached: MutableStateFlow<Boolean>,
    saveEnabled: suspend (Boolean) -> Unit,
): Boolean {
    if (hasPermission) return false
    overlayAttached.value = false
    saveEnabled(false)
    return true
}

internal val FLOATING_LYRICS_WIDTH_RANGE = 50..95
internal val FLOATING_LYRICS_ALPHA_RANGE = 10..100

internal fun floatingLyricsTextColor(argb: Int, alphaPercent: Int): Int {
    val alpha = (argb ushr 24) * alphaPercent.coerceIn(FLOATING_LYRICS_ALPHA_RANGE) / 100
    return (argb and 0x00FFFFFF) or (alpha shl 24)
}

internal fun floatingLyricsWidth(screenWidth: Int, percent: Int, controlsWidth: Int): Int =
    (screenWidth * percent.coerceIn(FLOATING_LYRICS_WIDTH_RANGE) / 100)
        .coerceIn(controlsWidth.coerceAtMost(screenWidth), screenWidth)

internal data class FloatingLyricsPosition(val x: Int, val y: Int)

/** 整根悬浮条都留在屏幕里；悬浮条比屏幕还宽 / 高时贴左上，不出现负的可拖范围。 */
internal fun clampFloatingLyricsPosition(
    x: Int,
    y: Int,
    viewWidth: Int,
    viewHeight: Int,
    screenWidth: Int,
    screenHeight: Int,
): FloatingLyricsPosition {
    val maxX = (screenWidth - viewWidth).coerceAtLeast(0)
    val maxY = (screenHeight - viewHeight).coerceAtLeast(0)
    return FloatingLyricsPosition(x.coerceIn(0, maxX), y.coerceIn(0, maxY))
}

/**
 * 桌面歌词字号倍率的取值范围：设置里的滑块、写进设置时的夹紧、悬浮窗读数时都用它，
 * 所以设置页显示的字号和悬浮窗实际画出来的字号永远一致。
 */
val FLOATING_LYRICS_FONT_SCALE_RANGE = 0.7f..1.8f

fun clampFloatingLyricsFontScale(value: Float): Float =
    value.coerceIn(FLOATING_LYRICS_FONT_SCALE_RANGE.start, FLOATING_LYRICS_FONT_SCALE_RANGE.endInclusive)

/** 当前句的字号（sp）：基准 20sp 乘倍率。 */
fun floatingLyricsPrimaryTextSize(fontScale: Float): Float = 20f * clampFloatingLyricsFontScale(fontScale)

/** 下面那行（翻译 / 下一句 / 歌手）的字号（sp）：基准 13sp 乘同一个倍率，比例不变。 */
fun floatingLyricsSecondaryTextSize(fontScale: Float): Float = 13f * clampFloatingLyricsFontScale(fontScale)

/** 主行最多 1 行或 2 行；长句换行比横向滚动更稳。 */
val FLOATING_LYRICS_PRIMARY_MAX_LINES = 1..2

fun clampFloatingLyricsPrimaryMaxLines(value: Int): Int =
    value.coerceIn(FLOATING_LYRICS_PRIMARY_MAX_LINES.first, FLOATING_LYRICS_PRIMARY_MAX_LINES.last)

internal fun floatingLyricsCoverSeed(
    followCoverColor: Boolean,
    seed: Int,
    seedCover: String,
    cover: String,
): Int? = seed.takeIf { followCoverColor && it != 0 && cover.isNotBlank() && seedCover == cover }

internal fun floatingLyricsCoverTextColor(seed: Int): Int {
    fun linear(value: Int): Double {
        val v = value / 255.0
        return if (v <= 0.04045) v / 12.92 else ((v + 0.055) / 1.055).pow(2.4)
    }
    fun encode(value: Double): Int {
        val v = value.coerceIn(0.0, 1.0)
        val s = if (v <= 0.0031308) v * 12.92 else 1.055 * v.pow(1.0 / 2.4) - 0.055
        return (s * 255).roundToInt().coerceIn(0, 255)
    }
    val r = linear((seed shr 16) and 0xFF)
    val g = linear((seed shr 8) and 0xFF)
    val b = linear(seed and 0xFF)
    val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
    if (luminance >= 0.35) return seed or 0xFF000000.toInt()
    val mix = (0.35 - luminance) / (1 - luminance)
    fun lift(channel: Double) = channel + (1 - channel) * mix
    return (0xFF shl 24) or (encode(lift(r)) shl 16) or (encode(lift(g)) shl 8) or encode(lift(b))
}
