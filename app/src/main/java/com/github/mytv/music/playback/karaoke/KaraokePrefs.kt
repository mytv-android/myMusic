package com.github.mytv.music.playback.karaoke

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 打分难度：音准容差（音分）。 */
enum class ScoreLevel(val label: String, val toleranceCents: Float) {
    Off("关", 0f),
    Easy("简单", 100f),
    Standard("标准", 50f),
    Pro("专业", 35f),
}

/** 混响预设：只加在人声上。 */
enum class ReverbPreset(val label: String) { Off("关"), Ktv("KTV"), Studio("录音棚"), Concert("演唱会") }

/** 对唱时我唱哪一部分。 */
enum class DuetPart(val label: String) { All("全部"), Male("男声"), Female("女声") }

data class KaraokeSettings(
    val preferInstrumental: Boolean = true,
    /** 进 K 歌时的人声比例。 */
    val enterPercent: Int = Karaoke.PRESET_ACCOMPANIMENT,
    /** 外放时自己唱的句子关掉导唱（免得话筒收进原唱）。 */
    val speakerGuideOff: Boolean = true,
    val score: ScoreLevel = ScoreLevel.Standard,
    val reverb: ReverbPreset = ReverbPreset.Ktv,
    val micGain: Float = 1f,
    val monitor: Boolean = false,
    val duet: DuetPart = DuetPart.All,
    val showTranslation: Boolean = false,
    val stemCacheMb: Int = 1024,
    /** K 歌使用引导已经看过（第一次进 K 歌页自动弹一次）。 */
    val guideSeen: Boolean = false,
)

/**
 * K 歌设置：本机偏好（延迟、话筒都跟设备走），不进同步。人声对齐按输出设备记、歌词时间按歌记。
 */
object KaraokePrefs {
    private var prefs: SharedPreferences? = null
    private val mutable = MutableStateFlow(KaraokeSettings())
    val state: StateFlow<KaraokeSettings> = mutable.asStateFlow()

    fun init(context: Context) {
        val sp = context.getSharedPreferences("karaoke", Context.MODE_PRIVATE)
        prefs = sp
        mutable.value = KaraokeSettings(
            preferInstrumental = sp.getBoolean("prefer_instrumental", true),
            enterPercent = sp.getInt("enter_percent", Karaoke.PRESET_ACCOMPANIMENT),
            speakerGuideOff = sp.getBoolean("speaker_guide_off", true),
            score = ScoreLevel.entries.getOrElse(sp.getInt("score", ScoreLevel.Standard.ordinal)) { ScoreLevel.Standard },
            reverb = ReverbPreset.entries.getOrElse(sp.getInt("reverb", ReverbPreset.Ktv.ordinal)) { ReverbPreset.Ktv },
            micGain = sp.getFloat("mic_gain", 1f),
            monitor = sp.getBoolean("monitor", false),
            duet = DuetPart.entries.getOrElse(sp.getInt("duet", 0)) { DuetPart.All },
            showTranslation = sp.getBoolean("translation", false),
            stemCacheMb = sp.getInt("stem_cache_mb", 1024),
            guideSeen = sp.getBoolean("guide_seen", false),
        )
    }

    fun update(transform: (KaraokeSettings) -> KaraokeSettings) {
        val next = transform(mutable.value)
        mutable.value = next
        prefs?.edit()
            ?.putBoolean("prefer_instrumental", next.preferInstrumental)
            ?.putInt("enter_percent", next.enterPercent)
            ?.putBoolean("speaker_guide_off", next.speakerGuideOff)
            ?.putInt("score", next.score.ordinal)
            ?.putInt("reverb", next.reverb.ordinal)
            ?.putFloat("mic_gain", next.micGain)
            ?.putBoolean("monitor", next.monitor)
            ?.putInt("duet", next.duet.ordinal)
            ?.putBoolean("translation", next.showTranslation)
            ?.putInt("stem_cache_mb", next.stemCacheMb)
            ?.putBoolean("guide_seen", next.guideSeen)
            ?.apply()
    }

    /** 人声对齐（毫秒，正数 = 人声晚到）：按输出设备记。 */
    fun alignMs(device: String): Int = prefs?.getInt("align_$device", 0) ?: 0

    fun setAlignMs(device: String, value: Int) {
        prefs?.edit()?.putInt("align_$device", value)?.apply()
    }

    /** 歌词时间（毫秒，正数 = 歌词往后挪）：按歌记。 */
    fun lyricOffsetMs(mediaId: String): Int = prefs?.getInt("lyric_${mediaId.hashCode()}", 0) ?: 0

    fun setLyricOffsetMs(mediaId: String, value: Int) {
        prefs?.edit()?.putInt("lyric_${mediaId.hashCode()}", value)?.apply()
    }

    /** 用户在选伴奏面板里给这首歌定的自动查找关键词；没改过是空串（用默认的「歌名 伴奏」）。 */
    fun autoQuery(mediaId: String): String =
        prefs?.getString("auto_query_${mediaId.hashCode()}", "").orEmpty()

    fun setAutoQuery(mediaId: String, value: String) {
        if (mediaId.isBlank()) return
        val key = "auto_query_${mediaId.hashCode()}"
        val editor = prefs?.edit() ?: return
        if (value.isBlank()) editor.remove(key) else editor.putString(key, value)
        editor.apply()
    }
}
