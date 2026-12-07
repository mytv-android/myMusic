package com.github.mytv.music.playback.karaoke

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.nio.channels.FileChannel
import kotlin.math.floor

/**
 * 一首歌的人声轨：单声道 16 位，内存映射读，不占堆。音频线程按歌曲时间取样（线性插值）。
 *
 * 文件格式（小端）：魔数 `MVOX`、版本、采样率、帧数、增益（float），然后是 PCM。
 */
class StemTrack private constructor(
    val mediaId: String,
    val sampleRate: Int,
    private val samples: ShortBuffer,
    private val channel: FileChannel?,
    /** 缓存文件；内存里现成的轨道是 null。 */
    val file: File? = null,
) : Closeable {
    val frames: Int = samples.limit()
    val durationMs: Long get() = frames * 1000L / sampleRate

    /** 歌曲时间（秒）处的人声，范围约 −1..1；超出轨道范围是 0。 */
    fun sampleAt(seconds: Double): Float {
        val position = seconds * sampleRate
        if (position < 0.0) return 0f
        val index = floor(position).toInt()
        if (index + 1 >= frames) return 0f
        val fraction = (position - index).toFloat()
        val a = samples.get(index).toFloat()
        val b = samples.get(index + 1).toFloat()
        return (a + (b - a) * fraction) * SCALE
    }

    /** 从第 [start] 帧起读 [count] 帧到 [out]（越界补零）。 */
    fun read(start: Int, out: FloatArray, count: Int) {
        for (i in 0 until count) {
            val index = start + i
            out[i] = if (index in 0 until frames) samples.get(index) * SCALE else 0f
        }
    }

    override fun close() {
        runCatching { channel?.close() }
    }

    companion object {
        private const val MAGIC = 0x584F564D // "MVOX"
        const val VERSION = 1
        const val HEADER_BYTES = 20
        private const val SCALE = 1f / 32768f

        fun open(mediaId: String, file: File): StemTrack? = runCatching {
            val raf = RandomAccessFile(file, "r")
            val channel = raf.channel
            val map = channel.map(FileChannel.MapMode.READ_ONLY, 0, channel.size()).order(ByteOrder.LITTLE_ENDIAN)
            if (map.getInt(0) != MAGIC || map.getInt(4) != VERSION) {
                channel.close()
                return null
            }
            val rate = map.getInt(8)
            val frames = map.getInt(12)
            map.position(HEADER_BYTES)
            val pcm = map.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            pcm.limit(minOf(frames, pcm.capacity()))
            StemTrack(mediaId, rate, pcm, channel, file)
        }.getOrNull()

        /** 测试和内存里现成的人声轨。 */
        fun ofSamples(mediaId: String, sampleRate: Int, pcm: ShortArray): StemTrack =
            StemTrack(mediaId, sampleRate, ShortBuffer.wrap(pcm), null)

        fun writeHeader(raf: RandomAccessFile, sampleRate: Int, frames: Int) {
            val header = java.nio.ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN)
            header.putInt(MAGIC).putInt(VERSION).putInt(sampleRate).putInt(frames).putFloat(1f)
            raf.seek(0)
            raf.write(header.array())
        }
    }
}
