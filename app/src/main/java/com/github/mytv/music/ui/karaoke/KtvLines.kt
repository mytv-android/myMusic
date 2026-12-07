package com.github.mytv.music.ui.karaoke

import com.github.mytv.music.playback.karaoke.DuetPart
import com.github.mytv.music.playback.karaoke.ScoreLine
import com.github.mytv.music.playback.karaoke.VocalLines
import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.LyricPipeline
import com.github.mytv.music.ui.player.stage.modes.amllVoicePrefix

/** KTV 歌词里的一个字（或一个拉丁单词）：歌曲时间，已加上这首的歌词偏移。 */
data class KWord(val startMs: Long, val endMs: Long, val text: String)

/**
 * KTV 双行歌词的一句。[voice] 是对唱声部（男 / 女 / 合，没有标注是 null），
 * [own] 是不是该你唱：按调音面板里选的声部算，没有对唱标注的歌每句都是。
 */
data class KLine(
    val startMs: Long,
    val endMs: Long,
    val text: String,
    val words: List<KWord>,
    val voice: Char?,
    val own: Boolean,
    val translation: String,
)

object KtvLines {
    /** 间奏阈值（沿用 AMLL）：间隔这么长的下一句前面出倒计时。 */
    const val GAP_MS = 7_000L

    /** 倒计时三个点，每秒灭一个。 */
    const val COUNTDOWN_MS = 3_000L

    /** 只有行时间时一句最长按这么久算，免得一句拖到长间奏的末尾。 */
    private const val MAX_LINE_MS = 8_000L

    /**
     * 歌词行 → KTV 句：去掉署名行（作词、作曲……）和间奏标记、拆出对唱前缀；只有行时间的句子按字数均分句长。
     * 对唱前缀只写在换人的那一句上，后面没写的句子沿用上一个声部。
     */
    fun build(lines: List<LyricLine>, durationMs: Long, part: DuetPart, offsetMs: Long = 0): List<KLine> {
        val sung = lines.filter { it.text.isNotBlank() && !LyricPipeline.excludedFromSplit(it.text) }
        val duet = sung.any { amllVoicePrefix(it.text) != null }
        var voice: Char? = null
        val out = ArrayList<KLine>(sung.size)
        for ((i, line) in sung.withIndex()) {
            val prefix = amllVoicePrefix(line.text)
            if (prefix != null) voice = prefix.first
            val cut = prefix?.second ?: 0
            val text = line.text.substring(cut).trim()
            if (text.isEmpty()) continue
            val nextStart = sung.getOrNull(i + 1)?.timeMs ?: durationMs.takeIf { it > line.timeMs } ?: (line.timeMs + MAX_LINE_MS)
            val words = dropPrefix(line.words, cut)
                .takeIf { it.isNotEmpty() && it.last().endMs > it.first().startMs }
                ?.map { KWord(it.startMs + offsetMs, it.endMs + offsetMs, it.text) }
                ?: evenSplit(text, line.timeMs + offsetMs, minOf(nextStart, line.timeMs + MAX_LINE_MS) + offsetMs)
            val own = when {
                !duet || part == DuetPart.All -> true
                part == DuetPart.Male -> voice != '女'
                else -> voice != '男'
            }
            out += KLine(
                startMs = words.first().startMs,
                endMs = words.last().endMs,
                text = words.joinToString("") { it.text }.trim(),
                words = words,
                voice = voice.takeIf { duet },
                own = own,
                translation = line.translation,
            )
        }
        return out
    }

    /** 逐字时间里去掉对唱前缀占的那几个字。 */
    private fun dropPrefix(words: List<com.github.mytv.music.ui.LyricWord>, count: Int): List<com.github.mytv.music.ui.LyricWord> {
        if (count <= 0 || words.isEmpty()) return words
        var left = count
        val out = ArrayList<com.github.mytv.music.ui.LyricWord>(words.size)
        for (word in words) {
            if (left <= 0) {
                out += word
                continue
            }
            if (word.text.length <= left) {
                left -= word.text.length
            } else {
                out += word.copy(text = word.text.substring(left))
                left = 0
            }
        }
        // 前缀后面的空白一起去掉
        if (out.isNotEmpty()) out[0] = out[0].copy(text = out[0].text.trimStart())
        return out.filter { it.text.isNotEmpty() }
    }

    /** 没有逐字时间：拉丁字母和数字连成一个词，其余每个字一份，空白挂在前一份后面，句长按份数均分。 */
    internal fun evenSplit(text: String, startMs: Long, endMs: Long): List<KWord> {
        val units = ArrayList<StringBuilder>()
        var latin = false
        for (c in text) {
            val isLatin = c.isLetterOrDigit() && c.code < 0x2E80 || c == '\''
            when {
                c.isWhitespace() -> if (units.isEmpty()) Unit else units.last().append(c)
                isLatin && latin && units.isNotEmpty() && !units.last().last().isWhitespace() -> units.last().append(c)
                else -> units += StringBuilder().append(c)
            }
            if (!c.isWhitespace()) latin = isLatin
        }
        if (units.isEmpty()) return listOf(KWord(startMs, endMs.coerceAtLeast(startMs + 1), text))
        val span = (endMs - startMs).coerceAtLeast(units.size.toLong())
        return units.mapIndexed { i, unit ->
            KWord(startMs + span * i / units.size, startMs + span * (i + 1) / units.size, unit.toString())
        }
    }

    /** 歌曲时间 [timeMs] 该唱哪一句：已经开始的最后一句；还没开唱时是 -1。 */
    fun currentIndex(lines: List<KLine>, timeMs: Long): Int {
        var lo = 0
        var hi = lines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].startMs <= timeMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /** 第 [index] 句前要不要出倒计时：第一句，或者和上一句隔了 [GAP_MS] 以上。 */
    fun countsIn(lines: List<KLine>, index: Int): Boolean {
        if (index !in lines.indices) return false
        if (index == 0) return true
        return lines[index].startMs - lines[index - 1].endMs >= GAP_MS
    }

    /** 打分的句子。 */
    fun scoreLines(lines: List<KLine>): List<ScoreLine> = lines.map { ScoreLine(it.startMs, it.endMs, it.own) }

    /**
     * 唱段的人声比例覆盖：对唱时对方的句子留原唱（消除量 0）；外放时自己的句子关掉导唱（消除量 1）。
     * 都不需要时返回 null，整首按人声滑块走。句子时间已经按歌词偏移对上了音频，直接用。
     */
    fun vocalLines(lines: List<KLine>, guideOff: Boolean): VocalLines? {
        val picked = lines.filter { !it.own || guideOff }
        if (picked.isEmpty()) return null
        return VocalLines(
            LongArray(picked.size) { picked[it].startMs },
            LongArray(picked.size) { picked[it].endMs },
            FloatArray(picked.size) { if (picked[it].own) 1f else 0f },
        )
    }
}
