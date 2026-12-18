package com.github.mytv.music.playback.karaoke

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 打分难度，照 Performous 的四档：和参考音差 [fullCents] 音分以内满分，到 [zeroCents] 线性降到 0。
 * 按名字存；老版本按序号存的「专业」（35 / 105 音分）归到最接近的「困难」。
 */
enum class ScoreLevel(val label: String, val fullCents: Float, val zeroCents: Float) {
    Off("关", 0f, 0f),
    Easy("简单", 100f, 200f),
    Standard("标准", 50f, 150f),
    Hard("困难", 50f, 100f),
    Expert("专家", 21.5f, 50f),
    ;

    /** 音准线上算「唱准」染色的范围（音分）。 */
    val toleranceCents: Float get() = fullCents

    companion object {
        /** 存下来的名字；认不出时按老版本的序号（关、简单、标准、专业）换到最接近的档。 */
        fun fromStored(name: String?, legacyOrdinal: Int): ScoreLevel {
            entries.firstOrNull { it.name == name }?.let { return it }
            if (name == "Pro") return Hard
            return when (legacyOrdinal) {
                0 -> Off
                1 -> Easy
                3 -> Hard
                else -> Standard
            }
        }
    }
}

/** 混响预设：只加在人声上。 */
enum class ReverbPreset(val label: String) { Off("关"), Ktv("KTV"), Studio("录音棚"), Concert("演唱会") }

/** 对唱时我唱哪一部分。 */
enum class DuetPart(val label: String) { All("全部"), Male("男声"), Female("女声") }

/** 本机分离用哪个模型（文件和参数见 SeparationEngine）。存序号，只往后加。 */
enum class SeparationModel(val label: String) { Standard("标准"), HighQuality("高质量") }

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
    val separationModel: SeparationModel = SeparationModel.Standard,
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
            score = ScoreLevel.fromStored(sp.getString("score_level", null), sp.getInt("score", ScoreLevel.Standard.ordinal)),
            reverb = ReverbPreset.entries.getOrElse(sp.getInt("reverb", ReverbPreset.Ktv.ordinal)) { ReverbPreset.Ktv },
            micGain = sp.getFloat("mic_gain", 1f),
            monitor = sp.getBoolean("monitor", false),
            duet = DuetPart.entries.getOrElse(sp.getInt("duet", 0)) { DuetPart.All },
            showTranslation = sp.getBoolean("translation", false),
            stemCacheMb = sp.getInt("stem_cache_mb", 1024),
            separationModel = SeparationModel.entries.getOrElse(sp.getInt("separation_model", 0)) { SeparationModel.Standard },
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
            ?.putString("score_level", next.score.name)
            ?.putInt("reverb", next.reverb.ordinal)
            ?.putFloat("mic_gain", next.micGain)
            ?.putBoolean("monitor", next.monitor)
            ?.putInt("duet", next.duet.ordinal)
            ?.putBoolean("translation", next.showTranslation)
            ?.putInt("stem_cache_mb", next.stemCacheMb)
            ?.putInt("separation_model", next.separationModel.ordinal)
            ?.putBoolean("guide_seen", next.guideSeen)
            ?.apply()
    }

    /**
     * 人声对齐（毫秒，正数 = 人声晚到）：按输出设备记，校准（[MicCalibration]）或手调。
     * 话筒帧按采集时间戳、歌曲时间按输出端，两头的延迟都已经扣过，这里只剩校准残差，默认 0；
     * 老版本存的 `align_` 是两头都没扣的总延迟，换了键不再用。
     */
    fun alignMs(device: String): Int = prefs?.getInt("align2_$device", 0) ?: 0

    fun setAlignMs(device: String, value: Int) {
        prefs?.edit()?.putInt("align2_$device", value)?.apply()
    }

    /** 串音增益（dB，话筒电平 − 送出去的电平）：按输出设备记，校准时测；没测过时外放按 [SPEAKER_COUPLING_DB] 估，耳机按没有。 */
    fun couplingDb(device: String): Float {
        val fallback = if (device == OutputRoute.Speaker.key) SPEAKER_COUPLING_DB else NO_COUPLING_DB
        return prefs?.getFloat("coupling_$device", fallback) ?: fallback
    }

    fun setCouplingDb(device: String, value: Float) {
        prefs?.edit()?.putFloat("coupling_$device", value)?.apply()
    }

    /** 测不到串音（耳机、话筒听不见喇叭）。 */
    const val NO_COUPLING_DB = -90f

    /** 外放没校准过时的估计：手机喇叭到手机话筒偏保守地按强耦合算。 */
    const val SPEAKER_COUPLING_DB = -15f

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
