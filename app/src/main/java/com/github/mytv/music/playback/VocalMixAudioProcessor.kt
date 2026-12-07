package com.github.mytv.music.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.AudioProcessor.UnhandledAudioFormatException
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.github.mytv.music.playback.karaoke.CenterExtractor
import com.github.mytv.music.playback.karaoke.Karaoke
import com.github.mytv.music.playback.karaoke.StemTrack
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.exp

/**
 * 伴唱：处理链最前面一级，输出 = 原曲 − (1 − 人声比例) × 人声轨。
 *
 * 人声轨两种：
 * - 实时消人声：短时傅里叶变换（sqrt-sine 窗、50% 重叠，帧长约 46ms），逐频点估左右声道里
 *   「相位一致、响度相当」的中置成分，只在 120Hz–8kHz 里取，作为人声估计。单声道歌左右完全一样，
 *   估出来就是整首歌，所以检测到单声道就停用（报给 [Karaoke.reportLive]）；
 * - [StemTrack]：平台伴奏版或本机分离换算出的人声轨，按 pts 对齐取样。准备好后 0.3 秒淡过去。
 *
 * 「直接放」的平台伴奏版（立体声 [StemTrack]，对不上原曲、减不出人声时用户自己选的）：不算人声，
 * 按同一条时间线整段换成伴奏版，人声比例只分两档（≥ 50% 原曲、其余伴奏版），同样 0.3 秒淡过去。
 *
 * 伴唱关着时原样直通、零延迟；开着时多一个跳步（约 23ms）的延迟。开关切换时先 8ms 淡出、
 * 换路、再 8ms 淡入，听不到咔哒。时间：[RhythmAudioSink] 在每个缓冲进来时报 pts（[onSinkInput]），
 * 这里按采样数往后推，跳转（flush）后重新对齐；无缝接下一首时按输出段偏移换算回歌曲时间。
 *
 * 全部在音频渲染线程上调用。
 */
@UnstableApi
internal class VocalMixAudioProcessor(private val source: Int) : BaseAudioProcessor() {
    private var channels = 0
    private var rate = 0
    private var floatPcm = false

    // 短时傅里叶变换
    private var n = 0
    private var hop = 0
    private var extractor: CenterExtractor? = null
    private var frameL = FloatArray(0)
    private var frameR = FloatArray(0)
    private var ola = FloatArray(0)
    private var pos = 0

    // 直通时也记着最近 n 帧，开伴唱时拿来垫进分析帧
    private var historyL = FloatArray(0)
    private var historyR = FloatArray(0)
    private var historyPos = 0

    private var armed = false
    private var fadeGain = 1f
    private var fadeStep = 0f
    private var switching = false

    // 时间
    private var reportedPtsUs = C.TIME_UNSET
    private var seenPtsUs = C.TIME_UNSET
    private var anchorPtsUs = C.TIME_UNSET
    private var anchorIndex = 0L
    private var totalIn = 0L
    private var offsetUs = C.TIME_UNSET
    private var previousOffsetUs = 0L
    private var offsetFromIndex = 0L

    // 人声轨
    private var stemHold = false
    private var holdGeneration = 0
    private var stemMix = 0f
    private var stemStep = 0f
    private var removal = 0f
    private var removalCoefficient = 0f

    // 直接放的伴奏版；淡出那 0.3 秒还要接着读它
    private var direct: StemTrack? = null
    private var directMix = 0f

    // 单声道检测
    private var midEnergy = 0.0
    private var sideEnergy = 0.0
    private var analyzedFrames = 0L
    private var liveOk = true
    private var liveDecided = false

    private var out = FloatArray(0)
    private var outCount = 0

    // 这段流的尾巴补过零了没有。AudioProcessingPipeline 每轮都会再调一次 queueEndOfStream，
    // 每次都补就永远有新输出、永远不结束：播放器放着无尽的静音过了结尾也不切歌
    private var drained = false

    /** [RhythmAudioSink.handleBuffer]：这个缓冲开头的 pts（渲染器时间，含输出段偏移）。 */
    fun onSinkInput(presentationTimeUs: Long) {
        reportedPtsUs = presentationTimeUs
    }

    /** [RhythmAudioSink.setOutputStreamOffsetUs]：输出换到播放列表的下一项。 */
    fun onOutputStreamOffset(outputStreamOffsetUs: Long) {
        if (offsetUs == C.TIME_UNSET) {
            offsetUs = outputStreamOffsetUs
            previousOffsetUs = outputStreamOffsetUs
            offsetFromIndex = 0
        } else if (outputStreamOffsetUs != offsetUs) {
            previousOffsetUs = offsetUs
            offsetUs = outputStreamOffsetUs
            offsetFromIndex = totalIn
        }
        onNewStream()
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != C.ENCODING_PCM_16BIT && encoding != C.ENCODING_PCM_FLOAT) {
            throw UnhandledAudioFormatException(inputAudioFormat)
        }
        channels = inputAudioFormat.channelCount
        rate = inputAudioFormat.sampleRate
        floatPcm = encoding == C.ENCODING_PCM_FLOAT
        n = CenterExtractor.frameSize(rate)
        hop = n / 2
        extractor = CenterExtractor(n, rate)
        frameL = FloatArray(n)
        frameR = FloatArray(n)
        ola = FloatArray(n)
        historyL = FloatArray(n)
        historyR = FloatArray(n)
        fadeStep = 1f / (FADE_SECONDS * rate)
        stemStep = 1f / (STEM_FADE_SECONDS * rate)
        removalCoefficient = (1.0 - exp(-1.0 / (REMOVAL_SMOOTH_SECONDS * rate))).toFloat()
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val bytesPerFrame = channels * if (floatPcm) 4 else 2
        val frames = inputBuffer.remaining() / bytesPerFrame
        if (frames == 0) return
        syncAnchor()
        val supported = channels in 1..2
        if (!supported) {
            // 多声道：不处理，原样交出去
            val output = replaceOutputBuffer(inputBuffer.remaining())
            output.put(inputBuffer)
            output.flip()
            totalIn += frames
            return
        }
        ensureOut(frames + n)
        outCount = 0
        val order = inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until frames) {
            val l: Float
            val r: Float
            if (floatPcm) {
                l = order.float
                r = if (channels == 2) order.float else l
            } else {
                l = order.short / 32768f
                r = if (channels == 2) order.short / 32768f else l
            }
            pushSample(l, r)
        }
        writeOutput()
    }

    override fun onQueueEndOfStream() {
        if (drained || !armed || channels !in 1..2) return
        drained = true
        // 管线里还压着 n − hop + pos 帧真实声音，补零把它们推出来
        val pending = n - hop + pos
        ensureOut(pending + n)
        outCount = 0
        while (outCount < pending) pushSample(0f, 0f, countInput = false)
        outCount = pending
        writeOutput()
    }

    override fun onFlush() {
        drained = false
        anchorPtsUs = C.TIME_UNSET
        seenPtsUs = C.TIME_UNSET
        historyL.fill(0f)
        historyR.fill(0f)
        if (armed) {
            resetPipeline(fromHistory = false)
            // 跳转后从静音缓缓起来
            fadeGain = 0f
        }
    }

    override fun onReset() {
        drained = false
        armed = false
        switching = false
        fadeGain = 1f
        reportedPtsUs = C.TIME_UNSET
        seenPtsUs = C.TIME_UNSET
        anchorPtsUs = C.TIME_UNSET
        offsetUs = C.TIME_UNSET
        totalIn = 0
        stemMix = 0f
        removal = 0f
        onNewStream()
    }

    private fun onNewStream() {
        // 上一首的伴奏版不能淡进这一首
        direct = null
        directMix = 0f
        midEnergy = 0.0
        sideEnergy = 0.0
        analyzedFrames = 0
        liveOk = channels == 2
        liveDecided = channels != 2
        if (channels == 1) Karaoke.reportLive(source, false)
        // 无缝接歌时渲染器先于界面换到下一首：等服务报上新歌再认人声轨，免得把上一首的人声减到这首上
        stemHold = !Karaoke.slotChangedWithin(source, STEM_HOLD_GRACE_MS)
        holdGeneration = Karaoke.slotGeneration(source)
    }

    private fun syncAnchor() {
        val reported = reportedPtsUs
        if (reported == C.TIME_UNSET || reported == seenPtsUs) return
        seenPtsUs = reported
        val anchor = anchorPtsUs
        if (anchor == C.TIME_UNSET || rate == 0) {
            anchorPtsUs = reported
            anchorIndex = totalIn
            return
        }
        val expected = anchor + (totalIn - anchorIndex) * 1_000_000L / rate
        if (abs(reported - expected) > RESYNC_US) {
            anchorPtsUs = reported
            anchorIndex = totalIn
        }
    }

    /** 第 [index] 个输入帧对应的歌曲时间（微秒）；还没对上 pts 时返回 [C.TIME_UNSET]。 */
    private fun songTimeUs(index: Long): Long {
        val anchor = anchorPtsUs
        if (anchor == C.TIME_UNSET) return C.TIME_UNSET
        val pts = anchor + (index - anchorIndex) * 1_000_000L / rate
        val offset = when {
            offsetUs == C.TIME_UNSET -> 0L
            index >= offsetFromIndex -> offsetUs
            else -> previousOffsetUs
        }
        return pts - offset
    }

    private fun pushSample(l: Float, r: Float, countInput: Boolean = true) {
        if (countInput) {
            historyL[historyPos] = l
            historyR[historyPos] = r
            historyPos = (historyPos + 1) % n
        }
        val want = Karaoke.armed
        if (!armed) {
            if (want != switching) switching = want
            if (switching) {
                fadeGain -= fadeStep
                if (fadeGain <= 0f) {
                    fadeGain = 0f
                    armed = true
                    switching = false
                    resetPipeline(fromHistory = true)
                    removal = 0f
                }
            } else if (fadeGain < 1f) {
                fadeGain = (fadeGain + fadeStep).coerceAtMost(1f)
            }
            emit(l * fadeGain, r * fadeGain)
            if (countInput) totalIn++
            return
        }
        if (countInput) totalIn++
        frameL[n - hop + pos] = l
        frameR[n - hop + pos] = r
        pos++
        if (pos == hop) processFrame()
    }

    private fun resetPipeline(fromHistory: Boolean) {
        pos = 0
        ola.fill(0f)
        extractor?.reset()
        if (fromHistory) {
            // 最近 n − hop 帧垫进分析帧的前段（新样本从 n − hop 开始写）
            val keep = n - hop
            for (k in 0 until keep) {
                val h = (historyPos - keep + k + n) % n
                frameL[k] = historyL[h]
                frameR[k] = historyR[h]
            }
            for (k in keep until n) {
                frameL[k] = 0f
                frameR[k] = 0f
            }
        } else {
            frameL.fill(0f)
            frameR.fill(0f)
        }
    }

    private fun processFrame() {
        val firstIndex = totalIn - n
        val track = Karaoke.stemFor(source)?.takeIf { !holdStem() }
        val stem = track?.takeIf { !it.direct }
        val directNow = track?.takeIf { it.direct }
        if (directNow != null) direct = directNow
        val stemTarget = if (stem != null) 1f else 0f
        val directTarget = if (directNow != null) 1f else 0f
        val needLive = liveOk && (stemMix < 1f || stemTarget < 1f) && (directMix < 1f || directTarget < 1f)
        if (needLive) analyzeCenter()
        val timeUs = songTimeUs(firstIndex)
        val asked = if (timeUs == C.TIME_UNSET) 0f else Karaoke.removalAt(timeUs / 1000)
        // 直接放时只有原曲 / 伴奏版两档
        val target = if (directNow != null) (if (asked >= 0.5f) 1f else 0f) else asked
        val playing = direct
        val want = Karaoke.armed
        for (m in 0 until hop) {
            stemMix = when {
                stemMix < stemTarget -> (stemMix + stemStep).coerceAtMost(1f)
                stemMix > stemTarget -> (stemMix - stemStep).coerceAtLeast(0f)
                else -> stemMix
            }
            directMix = when {
                directMix < directTarget -> (directMix + stemStep).coerceAtMost(1f)
                directMix > directTarget -> (directMix - stemStep).coerceAtLeast(0f)
                else -> directMix
            }
            val live = if (needLive) ola[m] else 0f
            var vocal = live * (1f - stemMix)
            val t = if (timeUs != C.TIME_UNSET) (timeUs + m * 1_000_000L / rate) / 1_000_000.0 else -1.0
            if (stemMix > 0f && stem != null && t >= 0.0) {
                vocal += stem.sampleAt(t) * stemMix
            }
            removal += (target - removal) * removalCoefficient
            if (!want) {
                fadeGain -= fadeStep
            } else if (fadeGain < 1f) {
                fadeGain = (fadeGain + fadeStep).coerceAtMost(1f)
            }
            val g = fadeGain.coerceAtLeast(0f)
            var outL = frameL[m] - removal * vocal
            var outR = frameR[m] - removal * vocal
            if (directMix > 0f && playing != null && t >= 0.0) {
                // 原曲 ↔ 伴奏版按人声比例两档淡入淡出，整体再和上面的人声轨路线按 directMix 交叉淡化
                val dL = frameL[m] + removal * (playing.sampleAt(t, 0) - frameL[m])
                val dR = frameR[m] + removal * (playing.sampleAt(t, 1) - frameR[m])
                outL += (dL - outL) * directMix
                outR += (dR - outR) * directMix
            }
            emit(outL * g, outR * g)
        }
        if (directMix <= 0f && directNow == null) direct = null
        // 往前挪一个跳步
        System.arraycopy(frameL, hop, frameL, 0, n - hop)
        System.arraycopy(frameR, hop, frameR, 0, n - hop)
        System.arraycopy(ola, hop, ola, 0, n - hop)
        java.util.Arrays.fill(ola, n - hop, n, 0f)
        pos = 0
        if (!want && fadeGain <= 0f) {
            // 关掉伴唱：淡完了切回直通，从下一帧开始零延迟
            armed = false
            fadeGain = 0f
            stemMix = 0f
            directMix = 0f
            direct = null
            removal = 0f
        }
    }

    private fun holdStem(): Boolean {
        if (stemHold && Karaoke.slotGeneration(source) != holdGeneration) stemHold = false
        return stemHold
    }

    /** 估一帧的中置成分，合成后叠进 [ola]。 */
    private fun analyzeCenter() {
        val extractor = extractor ?: return
        extractor.analyze(frameL, frameR, ola)
        detectMono(extractor.mid, extractor.side)
    }

    private fun detectMono(mid: Double, side: Double) {
        if (liveDecided) return
        if (mid < 1e-6) return
        midEnergy += mid
        sideEnergy += side
        analyzedFrames++
        if (analyzedFrames * hop < MONO_DECIDE_SECONDS * rate) return
        val ok = sideEnergy > midEnergy * MONO_SIDE_RATIO
        liveDecided = true
        liveOk = ok
        Karaoke.reportLive(source, ok)
    }

    private fun ensureOut(frames: Int) {
        val need = frames * 2
        if (out.size < need) out = FloatArray(need)
    }

    private fun emit(l: Float, r: Float) {
        val i = outCount * 2
        if (i + 1 >= out.size) out = out.copyOf(out.size * 2)
        out[i] = l
        out[i + 1] = r
        outCount++
    }

    private fun writeOutput() {
        val bytes = outCount * channels * if (floatPcm) 4 else 2
        val output = replaceOutputBuffer(bytes)
        output.order(ByteOrder.LITTLE_ENDIAN)
        for (i in 0 until outCount) {
            val l = out[i * 2]
            val r = out[i * 2 + 1]
            if (floatPcm) {
                output.putFloat(l)
                if (channels == 2) output.putFloat(r)
            } else {
                output.putShort(toPcm16(l))
                if (channels == 2) output.putShort(toPcm16(r))
            }
        }
        output.flip()
    }

    private fun toPcm16(value: Float): Short =
        (value * 32768f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()

    internal companion object {
        const val FADE_SECONDS = 0.008f
        const val STEM_FADE_SECONDS = 0.3f
        const val REMOVAL_SMOOTH_SECONDS = 0.08
        const val RESYNC_US = 60_000L
        const val STEM_HOLD_GRACE_MS = 2_000L
        const val MONO_DECIDE_SECONDS = 2L
        const val MONO_SIDE_RATIO = 1e-4
    }
}
