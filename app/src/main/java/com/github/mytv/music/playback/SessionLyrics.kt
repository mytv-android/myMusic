package com.github.mytv.music.playback

import com.github.mytv.music.ui.LyricLine
import com.github.mytv.music.ui.LyricsParser
import java.util.Locale

/**
 * 把 myMusic 已经解析好的同步歌词转成标准 LRC 文本，放进 MediaSession 的 session extras，
 * 供第三方 TV 桌面（如 AC+ TV Launcher）直接按 PlaybackState.position 渲染滚动歌词。
 *
 * 只输出可同步的歌词；纯文本、空词或未解析出时间轴时不发布任何字段。
 */
internal object SessionLyrics {
    const val KEY_LRC = "com.mytv.mymusic.extra.LYRIC_LRC"
    const val KEY_TRANSLATION = "com.mytv.mymusic.extra.LYRIC_TRANSLATION"

    /**
     * 输入原始歌词（含多平台叠加的翻译/罗马音），返回要写进 session extras 的键值：
     * 原文标准 LRC 固定有；有译文时另带一份译文 LRC（没有就省略这个键）。
     */
    fun extras(raw: String): Map<String, String> {
        val parsed = LyricsParser.parse(raw)
        if (!parsed.synced) return emptyMap()
        return extrasFor(parsed.lines)
    }

    /** 从已经解析好的行重建标准 LRC；保留行的顺序与同时间戳重复行，空文本跳过。 */
    fun extrasFor(lines: List<LyricLine>): Map<String, String> {
        val original = StringBuilder()
        val translation = StringBuilder()
        for (line in lines) {
            val text = line.text.trim()
            if (text.isNotEmpty()) {
                original.append('[').append(formatTime(line.timeMs)).append(']').append(text).append('\n')
            }
            val translated = line.translation.trim()
            if (translated.isNotEmpty()) {
                translation.append('[').append(formatTime(line.timeMs)).append(']').append(translated).append('\n')
            }
        }
        if (original.isEmpty()) return emptyMap()
        val result = LinkedHashMap<String, String>(2)
        result[KEY_LRC] = original.toString().trimEnd('\n')
        if (translation.isNotEmpty()) {
            result[KEY_TRANSLATION] = translation.toString().trimEnd('\n')
        }
        return result
    }

    /** 标准 LRC 时间戳 `mm:ss.xx`，百分秒向下取整；分钟两位起，超过 99 分钟自然扩展。 */
    fun formatTime(milliseconds: Long): String {
        val safe = milliseconds.coerceAtLeast(0L)
        val minutes = safe / 60_000
        val seconds = (safe / 1_000) % 60
        val centiseconds = (safe % 1_000) / 10
        return String.format(Locale.ROOT, "%02d:%02d.%02d", minutes, seconds, centiseconds)
    }
}
