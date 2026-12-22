package com.github.mytv.music.ui

import java.util.Locale

data class LyricWord(
    val startMs: Long,
    val endMs: Long,
    val text: String,
)

data class LyricLine(
    val timeMs: Long,
    val text: String,
    val words: List<LyricWord> = emptyList(),
    /** 同一时间戳的最后一层文本（翻译；只有两层时也可能是罗马音）：QQ、酷我、网易云都按原文、罗马音、翻译的顺序写。 */
    val translation: String = "",
    /** 同一时间戳有三层时中间那层（罗马音），或者打开“自动转写”后补上的罗马音；没有就是空串。 */
    val romanization: String = "",
)

data class ParsedLyrics(
    val lines: List<LyricLine>,
    val raw: String,
    val synced: Boolean,
)

/**
 * 整首歌词的时间轴平移 [deltaMs]（正数＝歌词晚出现），逐字时间一起移，不早于 0。
 * 没有同步时间轴的歌词原样返回；只用于播放页显示，不写回原文。
 */
fun ParsedLyrics.offsetBy(deltaMs: Long): ParsedLyrics {
    if (deltaMs == 0L || !synced) return this
    return copy(
        lines = lines.map { line ->
            line.copy(
                timeMs = (line.timeMs + deltaMs).coerceAtLeast(0L),
                words = line.words.map { word ->
                    val start = (word.startMs + deltaMs).coerceAtLeast(0L)
                    word.copy(startMs = start, endMs = (word.endMs + deltaMs).coerceAtLeast(start + 1L))
                },
            )
        },
    )
}

object LyricsParser {    private val lineTimeRegex = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    // 逐字标签：<起>文字</止>；只有起标签的来源（旧增强 LRC）仍按下一个字或行尾推算结束时间。
    private val wordTimeRegex = Regex("""<(/?)(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private val offsetRegex = Regex("""\[offset:([+-]?\d+)]""", RegexOption.IGNORE_CASE)

    fun parse(raw: String): ParsedLyrics {
        if (raw.isBlank()) return ParsedLyrics(emptyList(), raw, false)
        val offset = offsetRegex.find(raw)?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
        val lines = mutableListOf<LyricLine>()
        raw.lineSequence().forEach { sourceLine ->
            val timestamps = lineTimeRegex.findAll(sourceLine).toList()
            if (timestamps.isEmpty()) return@forEach
            val inlineWords = parseInlineWords(sourceLine, timestamps, offset)
            if (inlineWords != null) {
                val display = inlineWords.joinToString("") { it.text }.trim()
                if (display.isNotBlank()) {
                    lines += LyricLine(parseTime(timestamps.first(), offset), display, inlineWords)
                }
                return@forEach
            }
            val content = lineTimeRegex.replace(sourceLine, "").trim()
            if (content.isBlank()) return@forEach
            val words = parseWords(content, offset)
            val display = words.joinToString("") { it.text }.trim().ifBlank { wordTimeRegex.replace(content, "").trim() }
            for (timestamp in timestamps) {
                val time = parseTime(timestamp, offset)
                val shiftedWords = if (words.isEmpty()) {
                    emptyList()
                } else {
                    val delta = time - parseTime(timestamps.first(), offset)
                    words.map { it.copy(startMs = it.startMs + delta, endMs = it.endMs + delta) }
                }
                lines += LyricLine(time, display, shiftedWords)
            }
        }
        val sorted = lines.filter { it.text.isNotBlank() }.sortedBy { it.timeMs }
        if (sorted.isEmpty()) return ParsedLyrics(emptyList(), raw, false)
        val merged = mergeLayers(sorted)
        return ParsedLyrics(merged.mapIndexed { index, line -> clampWordEnds(line, merged.getOrNull(index + 1)?.timeMs) }, raw, true)
    }

    fun activeLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        val index = lines.indexOfLast { it.timeMs <= positionMs }
        return if (index < 0) 0 else index
    }

    private fun parseWords(content: String, offset: Long): List<LyricWord> {
        val matches = wordTimeRegex.findAll(content).toList()
        if (matches.isEmpty()) return emptyList()
        val words = mutableListOf<LyricWord>()
        val firstTagStart = matches.first().range.first
        if (firstTagStart > 0) {
            val prefix = content.substring(0, firstTagStart).trim()
            if (prefix.isNotBlank()) {
                val start = parseWordTime(matches.first(), offset) - 400
                words += LyricWord(start.coerceAtLeast(0), start + 400, prefix)
            }
        }
        var wordStart = -1L
        var textStart = 0
        for (match in matches) {
            val time = parseWordTime(match, offset)
            val text = content.substring(textStart, match.range.first)
            if (wordStart >= 0L && text.isNotEmpty()) {
                words += LyricWord(wordStart, time.coerceAtLeast(wordStart + 1), text)
            }
            // </止> 结束当前字；<起> 开一个新字。没有止标签时由下一个起标签收尾。
            wordStart = if (match.groupValues[1] == "/") -1L else time
            textStart = match.range.last + 1
        }
        if (wordStart >= 0L) {
            val text = content.substring(textStart)
            if (text.isNotEmpty()) words += LyricWord(wordStart, wordStart + 5_000, text)
        }
        return words
    }

    /**
     * 行内逐字时间标签：`[00:24.670]徘[00:24.980]徊…[00:25.320]`，时间在字前，末尾的空标签是最后一个字的结束。
     * 第一个标签须在行首，且后面至少有一个标签前已有正文，才和 `[00:01.00][00:05.00]副歌` 这种重复行区分开。
     */
    private fun parseInlineWords(sourceLine: String, timestamps: List<MatchResult>, offset: Long): List<LyricWord>? {
        if (timestamps.size < 2) return null
        if (sourceLine.substring(0, timestamps.first().range.first).isNotBlank()) return null
        var interleaved = false
        for (i in 1 until timestamps.size) {
            if (sourceLine.substring(timestamps[i - 1].range.last + 1, timestamps[i].range.first).isNotBlank()) {
                interleaved = true
                break
            }
        }
        if (!interleaved) return null
        val starts = timestamps.map { parseTime(it, offset) }
        val words = mutableListOf<LyricWord>()
        for (i in timestamps.indices) {
            val textEnd = if (i + 1 < timestamps.size) timestamps[i + 1].range.first else sourceLine.length
            val text = sourceLine.substring(timestamps[i].range.last + 1, textEnd)
            if (text.isBlank()) continue
            val start = starts[i]
            val end = if (i + 1 < timestamps.size) starts[i + 1] else start + 5_000
            words += LyricWord(start, end.coerceAtLeast(start + 1), text)
        }
        return words
    }

    /**
     * 同一时间戳的连续几行并成一句：第一行是原文，最后一行是翻译（只有两层时也可能是罗马音，分不出来，照旧当翻译）；
     * 三层及以上时第二行是罗马音（各平台都按原文、罗马音、翻译的顺序写）。和原文一样的层不算。
     */
    private fun mergeLayers(lines: List<LyricLine>): List<LyricLine> {
        val out = ArrayList<LyricLine>(lines.size)
        var i = 0
        while (i < lines.size) {
            val head = lines[i]
            var j = i + 1
            while (j < lines.size && lines[j].timeMs == head.timeMs) j++
            val original = head.text.trim()
            val extra = if (j - i > 1) lines[j - 1].text.trim() else ""
            val middle = if (j - i > 2) lines[i + 1].text.trim() else ""
            out += head.copy(
                translation = extra.takeUnless { it == original }.orEmpty(),
                romanization = middle.takeUnless { it == original || it == extra }.orEmpty(),
            )
            i = j
        }
        return out
    }

    /** 没有止标签的来源按 +5 秒兜底；这里再按下一行压一下，最多唱到下一句开始。 */
    private fun clampWordEnds(line: LyricLine, nextLineMs: Long?): LyricLine {
        if (nextLineMs == null || line.words.isEmpty()) return line
        var changed = false
        val words = line.words.map { word ->
            if (word.endMs > nextLineMs) {
                changed = true
                word.copy(endMs = nextLineMs.coerceAtLeast(word.startMs + 1))
            } else {
                word
            }
        }
        return if (changed) line.copy(words = words) else line
    }

    private fun parseTime(match: MatchResult, offset: Long): Long {
        val minutes = match.groupValues.getOrNull(1)?.toLongOrNull() ?: 0L
        val seconds = match.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L
        val fraction = match.groupValues.getOrNull(3).orEmpty()
        return parseTime(minutes, seconds, fraction, offset)
    }

    /** 逐字标签的斜杠和起止标记在分组 1，时间在分组 2..4。 */
    private fun parseWordTime(match: MatchResult, offset: Long): Long {
        val minutes = match.groupValues.getOrNull(2)?.toLongOrNull() ?: 0L
        val seconds = match.groupValues.getOrNull(3)?.toLongOrNull() ?: 0L
        val fraction = match.groupValues.getOrNull(4).orEmpty()
        return parseTime(minutes, seconds, fraction, offset)
    }

    private fun parseTime(minutes: Long, seconds: Long, fraction: String, offset: Long): Long {
        val millis = when (fraction.length) {
            1 -> fraction.toLongOrNull()?.times(100) ?: 0L
            2 -> fraction.toLongOrNull()?.times(10) ?: 0L
            3 -> fraction.toLongOrNull() ?: 0L
            else -> 0L
        }
        return (minutes * 60_000 + seconds * 1_000 + millis + offset).coerceAtLeast(0)
    }

    fun formatTime(milliseconds: Long): String {
        val totalSeconds = milliseconds.coerceAtLeast(0) / 1_000
        return String.format(Locale.ROOT, "%d:%02d", totalSeconds / 60, totalSeconds % 60)
    }
}
