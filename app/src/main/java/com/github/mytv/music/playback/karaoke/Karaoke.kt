package com.github.mytv.music.playback.karaoke

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.Closeable
import java.util.concurrent.atomic.AtomicIntegerArray
import java.util.concurrent.atomic.AtomicLongArray
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.pow

/** 伴奏从哪来：自动择优，平台伴奏版 > 本机分离 > 实时消人声。 */
enum class AccompanimentSource { Instrumental, Stem, Live }

/** 一种来源此刻的状态，面板行尾显示它。 */
enum class SourceState { Idle, Working, Ready, Unavailable, NotInstalled, Failed }

data class SourceStatus(val state: SourceState = SourceState.Idle, val percent: Int = 0)

data class KaraokeState(
    /** 伴唱开着：处理链开始按 [vocalPercent] 减人声。会话级，换歌、收起播放页都保留，退出应用清掉。 */
    val enabled: Boolean = false,
    /** 人声留多少：100 原唱、30 导唱、0 伴奏。 */
    val vocalPercent: Int = Karaoke.PRESET_GUIDE,
    /** 升降调（半音），只管当前这首，换歌归零。 */
    val keyShift: Int = 0,
    val mediaId: String = "",
    /** 现在实际在用的来源；没有人声轨又是单声道歌时为 null。 */
    val active: AccompanimentSource? = AccompanimentSource.Live,
    val live: SourceStatus = SourceStatus(SourceState.Ready),
    val stem: SourceStatus = SourceStatus(),
    val instrumental: SourceStatus = SourceStatus(),
    /** K 歌整页开着。 */
    val stage: Boolean = false,
    /**
     * 平台伴奏版是「直接放」的那种：对不上原曲，按原曲时间线整段换成伴奏版。
     * 这时人声比例只有原唱 / 伴奏两档，没有音准线和打分。
     */
    val direct: Boolean = false,
) {
    /** 实际听到的人声比例：直接放时只有 100（原曲）和 0（伴奏版）两档。 */
    val effectivePercent: Int
        get() = if (direct) (if (vocalPercent >= 50) Karaoke.PRESET_ORIGINAL else Karaoke.PRESET_ACCOMPANIMENT) else vocalPercent

    /** 放的是真伴奏轨（平台伴奏版或分离出的伴奏）；否则只是在原曲上实时消人声。 */
    val realAccompaniment: Boolean
        get() = active == AccompanimentSource.Instrumental || active == AccompanimentSource.Stem
}

/**
 * 一首歌挂上的伴奏：[track] 是立体声伴奏轨，已经按原曲的时间线和响度对好（离线做完，播放时只按歌曲时间取样）；
 * [vocal] 是单声道的干净人声（原曲 − 伴奏，或分离模型的人声），只拿来提参考音高，不参与播放。
 * [aligned] 为 false 是对不上原曲、用户选了「直接放」的伴奏版：人声比例只有两档，也没有人声参考。
 */
class Accompaniment(
    val track: StemTrack,
    val vocal: StemTrack?,
    val aligned: Boolean,
) : Closeable {
    val mediaId: String get() = track.mediaId

    override fun close() {
        track.close()
        vocal?.close()
    }
}

/**
 * 伴唱处理器送出去的声音（升降调之前），串音判定拿它当参考。音频线程调用，实现只能做拷贝之类的轻活。
 * [samples] 是交错立体声 [frames] 帧；[songTimeUs] 是第一帧的歌曲时间（微秒），还没对上时间时是 [Long.MIN_VALUE]。
 */
fun interface OutputTap {
    fun onOutput(samples: FloatArray, frames: Int, sampleRate: Int, songTimeUs: Long)
}

/**
 * K 歌 / 伴唱的会话状态。界面改它，音频线程（[com.github.mytv.music.playback.VocalMixAudioProcessor]）
 * 每个处理块读一次 volatile 字段，不加锁。
 *
 * 有真伴奏轨（[Accompaniment]）时输出 = (1 − v) × 伴奏轨 + v × 原曲，v 是人声比例；
 * 没有时退回实时消人声：输出 = 原曲 − (1 − v) × 中置估计，在处理器里现算。
 */
object Karaoke {
    const val PRESET_ORIGINAL = 100
    const val PRESET_GUIDE = 30
    const val PRESET_ACCOMPANIMENT = 0
    const val KEY_RANGE = 6

    private val mutableState = MutableStateFlow(KaraokeState())
    val state: StateFlow<KaraokeState> = mutableState.asStateFlow()

    /** 处理链是否进入减人声状态。 */
    @Volatile
    var armed = false
        private set

    @Volatile
    private var baseRemoval = 1f - PRESET_GUIDE / 100f

    /** K 歌模式按句覆盖人声比例（对唱时对方的句子、外放时自己的句子）；null 时整首一个比例。 */
    @Volatile
    var lines: VocalLines? = null

    @Volatile
    private var accompaniment: Accompaniment? = null

    /** 串音判定的参考信号；K 歌页开着时由打分那边挂上。 */
    @Volatile
    var outputTap: OutputTap? = null

    private val slotMedia = AtomicReferenceArray<String?>(2)
    private val slotGeneration = AtomicIntegerArray(2)
    private val slotChangedAt = AtomicLongArray(longArrayOf(Long.MIN_VALUE / 2, Long.MIN_VALUE / 2))
    private val liveOk = AtomicReferenceArray<Boolean?>(2)

    /** 当前歌换了：给伴奏来源（分离、找伴奏版）一个重新查的机会。 */
    @Volatile
    var onMediaChanged: ((String) -> Unit)? = null

    fun setEnabled(on: Boolean) {
        armed = on
        mutableState.update { it.copy(enabled = on) }
    }

    fun setVocalPercent(percent: Int) {
        val value = percent.coerceIn(0, 100)
        baseRemoval = 1f - value / 100f
        mutableState.update { it.copy(vocalPercent = value) }
    }

    fun setKey(semitones: Int) {
        mutableState.update { it.copy(keyShift = semitones.coerceIn(-KEY_RANGE, KEY_RANGE)) }
    }

    /** 进 K 歌页之前的人声比例：退出时比例回到它（伴唱本身一律关掉）。 */
    @Volatile
    private var percentBeforeStage: Int? = null

    /**
     * 进 K 歌整页：记下进来前的人声比例，伴唱没开就按 [enterPercent] 打开。
     * 已经在页里（页里换歌、重复进）不重记。
     */
    fun enterStage(enterPercent: Int) {
        val now = state.value
        if (!now.stage) percentBeforeStage = now.vocalPercent
        if (!now.enabled) {
            setVocalPercent(enterPercent)
            setEnabled(true)
        }
        setStage(true)
    }

    /**
     * 开关 K 歌页。关掉（×、返回、电视「再按一次退出」、队列放完）一律回到原唱：伴唱关、原调；
     * 人声比例回到进来前的值，下次开伴唱还是它。不去还原「进来前开没开」——进 K 歌的入口在伴唱面板里，
     * 面板上点任何一档都会先打开伴唱，记下来的「进来前」往往已经是伴奏。
     */
    fun setStage(open: Boolean) {
        val wasOpen = state.value.stage
        mutableState.update { it.copy(stage = open) }
        if (open) return
        lines = null
        val before = percentBeforeStage
        percentBeforeStage = null
        if (!wasOpen) return
        if (before != null) setVocalPercent(before)
        setEnabled(false)
        setKey(0)
    }

    /** 升降调换算成 Sonic 的音高倍数。 */
    fun pitchFor(semitones: Int): Float = 2f.pow(semitones / 12f)

    val pitch: Float get() = pitchFor(state.value.keyShift)

    /** 音频线程：这一刻要减掉多少人声（0 = 不减，1 = 全减）。 */
    fun removalAt(songTimeMs: Long): Float = lines?.removalAt(songTimeMs, baseRemoval) ?: baseRemoval

    /** 音频线程：这一路正在放的歌有没有挂上的伴奏轨。 */
    fun accompanimentFor(source: Int): Accompaniment? = accompaniment?.takeIf { it.mediaId == slotMedia.get(source) }

    /** 音频线程：这一路送出去的声音交给 [outputTap]（只交当前这首的）。 */
    fun tapOutput(source: Int, samples: FloatArray, frames: Int, sampleRate: Int, songTimeUs: Long) {
        val tap = outputTap ?: return
        if (slotMedia.get(source) != state.value.mediaId) return
        tap.onOutput(samples, frames, sampleRate, songTimeUs)
    }

    fun slotGeneration(source: Int): Int = slotGeneration.get(source)

    fun slotChangedWithin(source: Int, ms: Long): Boolean =
        nowMs() - slotChangedAt.get(source) < ms

    private fun nowMs(): Long = System.nanoTime() / 1_000_000

    /** 播放服务：某一路播放器换了歌（含预载那一路）。 */
    fun onSlotMedia(source: Int, mediaId: String?) {
        if (slotMedia.get(source) == mediaId) return
        slotMedia.set(source, mediaId)
        slotChangedAt.set(source, nowMs())
        slotGeneration.incrementAndGet(source)
        liveOk.set(source, null)
    }

    /** 播放服务：会话播放器的当前歌。升降调只管这一首，换歌归零。 */
    fun onCurrentMedia(mediaId: String) {
        if (mediaId == state.value.mediaId) return
        // 句子覆盖是上一首的：K 歌页给新歌算好之前按整首比例走
        lines = null
        val current = accompaniment
        if (current != null && current.mediaId != mediaId) {
            accompaniment = null
            current.close()
        }
        mutableState.update {
            it.copy(
                mediaId = mediaId,
                keyShift = 0,
                live = SourceStatus(SourceState.Ready),
                stem = SourceStatus(),
                instrumental = SourceStatus(),
                active = AccompanimentSource.Live,
                direct = false,
            )
        }
        if (mediaId.isNotEmpty()) onMediaChanged?.invoke(mediaId)
    }

    /** 音频线程：这一路的歌是不是单声道（单声道没法实时消人声）。 */
    fun reportLive(source: Int, ok: Boolean) {
        if (liveOk.get(source) == ok) return
        liveOk.set(source, ok)
        val media = slotMedia.get(source) ?: return
        if (media != state.value.mediaId) return
        mutableState.update {
            it.copy(live = SourceStatus(if (ok) SourceState.Ready else SourceState.Unavailable)).withActive()
        }
    }

    /** 伴奏轨准备好了（或清掉）：处理器会在 0.3 秒里从实时消人声淡到它。 */
    fun attachAccompaniment(value: Accompaniment?, kind: AccompanimentSource) {
        val old = accompaniment
        if (value != null && value.mediaId != state.value.mediaId) {
            value.close()
            return
        }
        accompaniment = value
        if (old != null && old !== value) old.close()
        mutableState.update {
            val status = SourceStatus(if (value != null) SourceState.Ready else SourceState.Idle)
            when (kind) {
                AccompanimentSource.Instrumental -> it.copy(instrumental = status, direct = value?.aligned == false)
                AccompanimentSource.Stem -> it.copy(stem = status, direct = false)
                AccompanimentSource.Live -> it
            }.withActive(value?.let { kind })
        }
    }

    val currentAccompaniment: Accompaniment? get() = accompaniment

    /** 当前这首的干净人声（单声道，原曲时间线），提参考音高用；没有就是 null。 */
    val currentVocal: StemTrack? get() = accompaniment?.vocal

    fun updateSource(kind: AccompanimentSource, status: SourceStatus, mediaId: String) {
        if (mediaId != state.value.mediaId) return
        mutableState.update {
            when (kind) {
                AccompanimentSource.Instrumental -> it.copy(instrumental = status)
                AccompanimentSource.Stem -> it.copy(stem = status)
                AccompanimentSource.Live -> it.copy(live = status)
            }
        }
    }

    private fun KaraokeState.withActive(stemKind: AccompanimentSource? = null): KaraokeState {
        val kind = stemKind ?: accompaniment?.let {
            if (instrumental.state == SourceState.Ready) AccompanimentSource.Instrumental else AccompanimentSource.Stem
        }
        return copy(active = kind ?: if (live.state == SourceState.Unavailable) null else AccompanimentSource.Live)
    }
}

/**
 * 按句覆盖人声比例：区间按开始时间排好，不重叠。[removal] 是要减掉的量（1 = 全减）。
 * 不在任何区间里时用整首的比例。
 */
class VocalLines(
    private val starts: LongArray,
    private val ends: LongArray,
    private val removal: FloatArray,
) {
    fun removalAt(timeMs: Long, fallback: Float): Float {
        var lo = 0
        var hi = starts.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (starts[mid] <= timeMs) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (found >= 0 && timeMs < ends[found]) removal[found] else fallback
    }
}
