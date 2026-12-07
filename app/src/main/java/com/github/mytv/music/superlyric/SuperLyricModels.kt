package com.github.mytv.music.superlyric

import android.os.Build
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.LyricSubline
import com.github.mytv.music.data.LyricTextPrefs
import com.github.mytv.music.data.Song

/** 播放层的一帧输入；只保留会影响 SuperLyric 歌词文档的字段。 */
internal data class SuperLyricTrackInput(
    val song: Song?,
    val durationMs: Long,
    val lyricsRaw: String,
    val lyricsReady: Boolean,
    val lyricText: LyricTextPrefs,
    val subline: LyricSubline,
    val enabled: Boolean,
)

/** 隔离 SuperLyricApi 的类加载：Android 6/7 只持有这个接口，不加载 4.0 AAR 的实现类。 */
internal interface SuperLyricSink {
    suspend fun update(input: SuperLyricTrackInput)
    fun destroy()
}

/** 通过反射延迟加载 API 实现，避免 Android 6/7 在校验 MusicViewModel 时碰到 4.0 AAR。 */
internal object SuperLyricLoader {
    fun createIfSupported(): SuperLyricSink? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return null
        return runCatching {
            Class.forName("com.github.mytv.music.superlyric.SuperLyricPublisher")
                .getDeclaredConstructor()
                .newInstance() as? SuperLyricSink
        }.onFailure {
            AppLog.w("SuperLyric", "发布器加载失败：${it.javaClass.simpleName}: ${it.message}")
        }.getOrNull()
    }
}
