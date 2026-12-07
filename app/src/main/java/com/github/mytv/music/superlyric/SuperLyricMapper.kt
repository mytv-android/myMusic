package com.github.mytv.music.superlyric

import android.os.Build
import androidx.annotation.RequiresApi
import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.Song
import com.github.mytv.music.ui.LyricPipeline
import com.github.mytv.music.ui.ParsedLyrics
import com.hchen.superlyricapi.model.Line as SuperLyricLine
import com.hchen.superlyricapi.model.Lyric
import com.hchen.superlyricapi.model.Word as SuperLyricWord

/** 把应用内已解析的歌词转成 SuperLyricApi 的全量文档；无词或尚未就绪时不发布。 */
@RequiresApi(Build.VERSION_CODES.O)
internal object SuperLyricMapper {
    fun prepare(input: SuperLyricTrackInput): Lyric? {
        val song = input.song ?: return null
        if (!input.lyricsReady) return null
        val parsed = LyricPipeline.prepare(input.lyricsRaw, input.lyricText)
        return toLyric(song, input.durationMs, parsed, input.subline)
    }

    fun toLyric(song: Song, durationMs: Long, lyrics: ParsedLyrics, subline: LyricSubline): Lyric? {
        if (lyrics.lines.isEmpty()) return null
        val effectiveDuration = durationMs.takeIf { it > 0 } ?: song.duration * 1000L
        val hasRomanization = lyrics.lines.any { it.romanization.isNotBlank() }
        val displayTranslation = subline != LyricSubline.Romanization || !hasRomanization
        val displayRoma = subline != LyricSubline.Translation && hasRomanization
        val lines = lyrics.lines.mapIndexedNotNull { index, line ->
            if (line.text.isBlank()) return@mapIndexedNotNull null
            val begin = line.timeMs.coerceAtLeast(0)
            val nextBegin = lyrics.lines.getOrNull(index + 1)?.timeMs?.coerceAtLeast(0)
            val lastWordEnd = line.words.maxOfOrNull { it.endMs }?.coerceAtLeast(0)
            // 行模型没有结束时间：普通行唱到下一句，末句落到歌曲时长；逐字结束标签始终保留。
            val lineEnd = nextBegin?.takeIf { it > begin } ?: effectiveDuration.takeIf { it > begin }
            val end = maxOf(lineEnd ?: 0, lastWordEnd ?: 0).takeIf { it > begin } ?: (begin + 1)
            SuperLyricLine(
                text = line.text,
                start = begin,
                end = end,
                words = line.words.map { word ->
                    val wordBegin = word.startMs.coerceAtLeast(0)
                    SuperLyricWord(
                        text = word.text,
                        start = wordBegin,
                        end = word.endMs.coerceAtLeast(wordBegin),
                    )
                },
                translation = line.translation.takeIf { displayTranslation && it.isNotBlank() },
                phonetic = line.romanization.takeIf { displayRoma && it.isNotBlank() },
            )
        }
        if (lines.isEmpty()) return null
        return Lyric(
            id = song.key,
            title = song.title,
            artist = song.artist,
            album = song.album,
            duration = effectiveDuration.coerceAtLeast(0),
            lines = lines,
        )
    }
}
