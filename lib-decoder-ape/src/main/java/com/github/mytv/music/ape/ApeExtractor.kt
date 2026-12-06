package com.github.mytv.music.ape

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.util.ParsableByteArray
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorInput
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.media3.extractor.TrackOutput
import java.io.IOException

/**
 * Monkey's Audio（.ape）提取器。
 *
 * APE 的每一帧本身就是一个压缩单位，帧边界由头部 seek table 给出；这里把压缩帧
 * 一帧一帧喂给内嵌的官方解码器（lib-decoder-ape），在提取阶段直接产出 PCM。
 * 这样播放器不用再为 APE 单独注册渲染器，seek 也按 seek table 精确到帧。
 */
@UnstableApi
internal class ApeExtractor : Extractor {

    private lateinit var extractorOutput: ExtractorOutput
    private lateinit var trackOutput: TrackOutput
    private var header: ApeHeader? = null
    private var decoder: ApeDecoderJni? = null
    private var seekMap: ApeSeekMap? = null

    private var pendingFrame = 0
    private var fedThrough = 0L
    private var skipToDataStart = false
    private val feedBuffer = ByteArray(64 * 1024)

    override fun sniff(input: ExtractorInput): Boolean = ApeHeader.sniff(input)

    override fun init(output: ExtractorOutput) {
        extractorOutput = output
        trackOutput = output.track(0, C.TRACK_TYPE_AUDIO)
        output.endTracks()
    }

    override fun read(input: ExtractorInput, seekPosition: PositionHolder): Int {
        if (header == null) {
            parseAndInit(input)
        }
        val ape = header ?: return Extractor.RESULT_END_OF_INPUT
        val native = decoder ?: return Extractor.RESULT_END_OF_INPUT

        if (skipToDataStart) {
            val dataStart = ape.seekBytes[0]
            val missing = dataStart - input.position
            if (missing > 0) input.skipFully(missing.toInt())
            fedThrough = input.position
            skipToDataStart = false
        }

        if (pendingFrame >= ape.totalFrames) return Extractor.RESULT_END_OF_INPUT

        val frame = pendingFrame
        feedThrough(input, native, feedTarget(ape, frame))

        val blocks = ape.frameBlocks(frame)
        val pcm = ByteArray(blocks * ape.blockAlign)
        val got = native.decode(frame.toLong() * ape.blocksPerFrame, blocks, pcm)
        if (got <= 0) {
            throw IOException("APE 帧解码失败（frame=$frame, code=$got）")
        }

        val size = minOf(pcm.size, got * ape.blockAlign)
        trackOutput.sampleData(ParsableByteArray(pcm, size), size)
        trackOutput.sampleMetadata(
            ape.frameStartTimeUs(frame),
            C.BUFFER_FLAG_KEY_FRAME,
            size,
            0,
            null,
        )

        pendingFrame++
        native.trim(maxOf(ape.seekBytes[0], ape.seekBytes[frame] - KEEP_BEHIND_BYTES))
        return Extractor.RESULT_CONTINUE
    }

    override fun seek(position: Long, timeUs: Long) {
        val ape = header ?: return
        val map = seekMap ?: return
        val frame = map.frameForPosition(position)

        decoder?.close()
        val native = newDecoder()
        if (!native.open(ape.headerBytes, ape.fileLength)) {
            native.close()
            throw ParserException.createForMalformedContainer("APE 解码器初始化失败", null)
        }
        decoder = native
        pendingFrame = frame

        val dataStart = ape.seekBytes[0]
        if (position < dataStart) {
            fedThrough = dataStart
            skipToDataStart = true
        } else {
            fedThrough = position
            skipToDataStart = false
        }
    }

    override fun release() {
        decoder?.close()
        decoder = null
        header = null
        seekMap = null
    }

    private fun parseAndInit(input: ExtractorInput) {
        val parsed = ApeHeader.parse(input)
        val native = newDecoder()
        if (!native.open(parsed.headerBytes, parsed.fileLength)) {
            native.close()
            throw ParserException.createForMalformedContainer("APE 解码器初始化失败", null)
        }
        header = parsed
        decoder = native
        fedThrough = input.position
        pendingFrame = 0

        val map = ApeSeekMap(parsed)
        seekMap = map
        extractorOutput.seekMap(map)
        trackOutput.format(buildFormat(parsed))
    }

    /** 没有对应 ABI 的 .so 时抛 ParserException，而不是让 UnsatisfiedLinkError 冒到播放器外。 */
    private fun newDecoder(): ApeDecoderJni =
        try {
            ApeDecoderJni()
        } catch (error: LinkageError) {
            throw ParserException.createForMalformedContainer("APE 解码器不可用", error)
        }

    private fun buildFormat(header: ApeHeader): Format {
        val encoding = when {
            header.isFloat -> C.ENCODING_PCM_FLOAT
            header.bitsPerSample == 8 -> C.ENCODING_PCM_8BIT
            header.bitsPerSample == 16 -> C.ENCODING_PCM_16BIT
            header.bitsPerSample == 24 -> C.ENCODING_PCM_24BIT
            header.bitsPerSample == 32 -> C.ENCODING_PCM_32BIT
            else -> C.ENCODING_PCM_16BIT
        }
        return Format.Builder()
            .setSampleMimeType(MimeTypes.AUDIO_RAW)
            .setPcmEncoding(encoding)
            .setChannelCount(header.channels)
            .setSampleRate(header.sampleRate)
            .build()
    }

    /**
     * GetData 解码当前帧时会顺带把下一帧读到解码线程的缓冲里，所以至少要喂到
     * 下下帧起点；帧尾还多读 4 字节做对齐，留 8 字节余量。
     */
    private fun feedTarget(header: ApeHeader, frame: Int): Long {
        val nextNext = frame + 2
        return if (nextNext < header.totalFrames) {
            minOf(header.fileLength, header.seekBytes[nextNext] + 8)
        } else {
            header.fileLength
        }
    }

    private fun feedThrough(input: ExtractorInput, native: ApeDecoderJni, target: Long) {
        while (fedThrough < target) {
            val chunk = minOf(feedBuffer.size.toLong(), target - fedThrough).toInt()
            input.readFully(feedBuffer, 0, chunk)
            native.feed(fedThrough, feedBuffer, chunk)
            fedThrough += chunk
        }
    }

    private class ApeSeekMap(private val header: ApeHeader) : SeekMap {
        private val aligned = LongArray(header.totalFrames) { header.alignedSeek(it) }

        override fun isSeekable(): Boolean = true

        override fun getDurationUs(): Long = header.durationUs

        override fun getSeekPoints(timeUs: Long): SeekMap.SeekPoints {
            val frame = frameForTimeUs(timeUs)
            return SeekMap.SeekPoints(SeekPoint(header.frameStartTimeUs(frame), aligned[frame]))
        }

        fun frameForTimeUs(timeUs: Long): Int {
            if (timeUs <= 0) return 0
            val clamped = timeUs.coerceAtMost(header.durationUs.coerceAtLeast(0))
            val block = clamped * header.sampleRate / 1_000_000L
            return (block / header.blocksPerFrame).toInt().coerceIn(0, header.totalFrames - 1)
        }

        fun frameForPosition(position: Long): Int {
            if (position <= aligned[0]) return 0
            var low = 0
            var high = aligned.size - 1
            while (low < high) {
                val mid = (low + high + 1) ushr 1
                if (aligned[mid] <= position) low = mid else high = mid - 1
            }
            return low
        }
    }

    private companion object {
        const val KEEP_BEHIND_BYTES = 4L * 1024 * 1024
    }
}
