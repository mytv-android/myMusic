package com.github.mytv.music.ape

import androidx.media3.common.C
import androidx.media3.common.ParserException
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.ExtractorInput
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException

/**
 * APE 文件头。
 *
 * 只支持 3.98 之后的格式（APE 4.x 的 descriptor + header + seek table）。
 * seek table 按帧存 32 位偏移，值相对于 "MAC " 标识；加上前面的 ID3 垃圾字节
 * 才是绝对文件偏移，和官方 SDK 的 GetSeekByte 一致。
 */
@UnstableApi
internal class ApeHeader(
    val headerBytes: ByteArray,
    val fileLength: Long,
    val version: Int,
    val totalFrames: Int,
    val blocksPerFrame: Int,
    val finalFrameBlocks: Int,
    val bitsPerSample: Int,
    val channels: Int,
    val sampleRate: Int,
    val formatFlags: Int,
    val seekBytes: LongArray,
    val terminatingBytes: Int,
) {
    val blockAlign: Int = (bitsPerSample / 8).coerceAtLeast(1) * channels
    val totalBlocks: Long =
        if (totalFrames == 0) 0L else (totalFrames - 1L) * blocksPerFrame + finalFrameBlocks
    val durationUs: Long = if (sampleRate <= 0) C.TIME_UNSET else totalBlocks * 1_000_000L / sampleRate

    val isFloat: Boolean = (formatFlags and FLAG_FLOATING_POINT) != 0

    fun frameBlocks(frame: Int): Int =
        if (frame == totalFrames - 1) finalFrameBlocks else blocksPerFrame

    fun frameStartTimeUs(frame: Int): Long =
        frame.toLong() * blocksPerFrame * 1_000_000L / sampleRate

    /** 官方 SDK 解码从 4 字节对齐的位置起读，seek table 的余数由位偏移补回。 */
    fun alignedSeek(frame: Int): Long {
        val seek = seekBytes[frame]
        return seek - ((seek - seekBytes[0]) % 4)
    }

    companion object {
        private const val MAGIC = "MAC "
        private const val MAX_SCAN_BYTES = 1024 * 1024
        private const val MAX_HEADER_BYTES = 4 * 1024 * 1024
        private const val DESCRIPTOR_BYTES = 52
        private const val HEADER_BYTES = 24
        private const val FLAG_FLOATING_POINT = 1 shl 12

        fun sniff(input: ExtractorInput): Boolean {
            val probe = ByteArray(4)
            if (!input.peekFully(probe, 0, probe.size, true)) {
                input.resetPeekPosition()
                return false
            }
            val isApe = matches(probe)
            val maybeId3 = probe[0] == 'I'.code.toByte() &&
                probe[1] == 'D'.code.toByte() &&
                probe[2] == '3'.code.toByte()
            if (isApe || !maybeId3) {
                input.resetPeekPosition()
                return isApe
            }

            // 少数 APE 前面带 ID3v2：按标签长度直接跳到标签后面找 "MAC "，
            // 不为普通带 ID3 的 MP3 扫 1MB。
            var found = false
            try {
                input.resetPeekPosition()
                val id3 = ByteArray(10)
                if (input.peekFully(id3, 0, id3.size, true) && isSyncSafe(id3)) {
                    val size = ((id3[6].toInt() and 0x7F) shl 21) or
                        ((id3[7].toInt() and 0x7F) shl 14) or
                        ((id3[8].toInt() and 0x7F) shl 7) or
                        (id3[9].toInt() and 0x7F)
                    val footer = if ((id3[5].toInt() and 0x10) != 0) 10 else 0
                    val tagEnd = 10 + size + footer
                    input.resetPeekPosition()
                    input.advancePeekPosition(tagEnd)
                    val window = ByteArray(64 * 1024)
                    val count = input.peek(window, 0, window.size)
                    found = count > 0 && containsMagic(window, 0, count)
                }
            } catch (_: IOException) {
                found = false
            } finally {
                input.resetPeekPosition()
            }
            return found
        }

        private fun isSyncSafe(id3: ByteArray): Boolean =
            (0..9).all { (id3[it].toInt() and 0x80) == 0 }

        private fun matches(bytes: ByteArray): Boolean =
            bytes.size >= 4 &&
                bytes[0] == 'M'.code.toByte() &&
                bytes[1] == 'A'.code.toByte() &&
                bytes[2] == 'C'.code.toByte() &&
                bytes[3] == ' '.code.toByte()

        private fun containsMagic(bytes: ByteArray, from: Int, to: Int): Boolean {
            var i = from
            while (i + 4 <= to) {
                if (bytes[i] == 'M'.code.toByte() &&
                    bytes[i + 1] == 'A'.code.toByte() &&
                    bytes[i + 2] == 'C'.code.toByte() &&
                    bytes[i + 3] == ' '.code.toByte()
                ) {
                    return true
                }
                i++
            }
            return false
        }

        /**
         * 从文件开头读出头信息；会一直消费到第一帧的位置。
         * 调用前 [ExtractorInput] 必须位于文件开头。
         */
        fun parse(input: ExtractorInput): ApeHeader {
            val header = ByteArrayOutputStream(4096)
            var magic = ByteArray(4)
            readFully(input, magic, header, "读不到 APE 标识")
            var magicOffset = 0L
            if (!matches(magic)) {
                // 线性扫描，最多 1MB；实际上只有带 ID3v2 的 APE 会走到这里。
                var window = magic
                var found = false
                while (magicOffset < MAX_SCAN_BYTES) {
                    val next = input.readByte(header)
                    window = byteArrayOf(window[1], window[2], window[3], next)
                    magicOffset++
                    if (matches(window)) {
                        magic = window
                        found = true
                        break
                    }
                }
                if (!found) {
                    throw ParserException.createForMalformedContainer("不是 APE 文件", null)
                }
            }

            // descriptor 结构本身以 cID[4] 开头，magic 已经读过了，剩下的 48 字节拼回去。
            val descriptor = magic + readExact(input, DESCRIPTOR_BYTES - 4, header)
            val version = readLe16(descriptor, 4)
            if (version < 3980) {
                throw ParserException.createForUnsupportedContainerFeature("不支持 APE $version（需要 3.98+）")
            }
            val descriptorBytes = readLe32(descriptor, 8)
            val headerBlockBytes = readLe32(descriptor, 12)
            val seekTableBytes = readLe32(descriptor, 16)
            val headerDataBytes = readLe32(descriptor, 20)
            val frameDataBytes = readLe32(descriptor, 24) or (readLe32(descriptor, 28) shl 32)
            val terminatingBytes = readLe32(descriptor, 32).toInt()

            if (descriptorBytes !in DESCRIPTOR_BYTES.toLong()..MAX_HEADER_BYTES.toLong()) {
                throw ParserException.createForMalformedContainer("APE descriptor 长度异常", null)
            }
            if (headerBlockBytes !in HEADER_BYTES.toLong()..MAX_HEADER_BYTES.toLong()) {
                throw ParserException.createForMalformedContainer("APE header 长度异常", null)
            }
            if (seekTableBytes <= 0L || seekTableBytes % 4L != 0L || seekTableBytes > MAX_HEADER_BYTES) {
                throw ParserException.createForMalformedContainer("APE seek table 异常", null)
            }
            if (headerDataBytes < 0 || headerDataBytes > MAX_HEADER_BYTES) {
                throw ParserException.createForMalformedContainer("APE header data 长度异常", null)
            }

            skipExact(input, descriptorBytes - DESCRIPTOR_BYTES, header)
            val apeHeader = readExact(input, HEADER_BYTES, header)
            skipExact(input, headerBlockBytes - HEADER_BYTES, header)

            val formatFlags = readLe16(apeHeader, 2)
            val blocksPerFrame = readLe32(apeHeader, 4).toInt()
            val finalFrameBlocks = readLe32(apeHeader, 8).toInt()
            val totalFrames = readLe32(apeHeader, 12).toInt()
            val bitsPerSample = readLe16(apeHeader, 16)
            val channels = readLe16(apeHeader, 18)
            val sampleRate = readLe32(apeHeader, 20).toInt()

            if (totalFrames <= 0 || blocksPerFrame <= 0 || finalFrameBlocks <= 0 ||
                channels <= 0 || sampleRate <= 0 || bitsPerSample !in intArrayOf(8, 16, 24, 32)
            ) {
                throw ParserException.createForMalformedContainer("APE 头字段无效", null)
            }

            val seekTable = readExact(input, seekTableBytes.toInt(), header)
            val seekBytes = LongArray(seekTable.size / 4) { index ->
                readLe32(seekTable, index * 4) + magicOffset
            }
            if (seekBytes.size < totalFrames) {
                throw ParserException.createForMalformedContainer("APE seek table 比帧数短", null)
            }
            for (i in seekBytes.indices) {
                if (seekBytes[i] < 0 || (i > 0 && seekBytes[i] < seekBytes[i - 1])) {
                    throw ParserException.createForMalformedContainer("APE seek table 不单调", null)
                }
            }

            // 原始文件的 WAV/AIFF 头；官方 SDK 解析时要读，但我们不用它的值。
            skipExact(input, headerDataBytes, header)

            val dataStart = seekBytes[0]
            val position = input.position
            if (dataStart < position) {
                throw ParserException.createForMalformedContainer("APE 帧数据起点异常", null)
            }
            if (dataStart > position) {
                skipExact(input, dataStart - position, header)
            }

            val knownLength = input.length
            val fileLength = if (knownLength != C.LENGTH_UNSET.toLong() && knownLength >= dataStart) {
                knownLength
            } else {
                dataStart + frameDataBytes + terminatingBytes
            }

            return ApeHeader(
                headerBytes = header.toByteArray(),
                fileLength = fileLength,
                version = version,
                totalFrames = totalFrames,
                blocksPerFrame = blocksPerFrame,
                finalFrameBlocks = finalFrameBlocks,
                bitsPerSample = bitsPerSample,
                channels = channels,
                sampleRate = sampleRate,
                formatFlags = formatFlags,
                seekBytes = seekBytes,
                terminatingBytes = terminatingBytes,
            )
        }

        private fun readExact(input: ExtractorInput, size: Int, sink: ByteArrayOutputStream): ByteArray {
            if (size < 0) throw ParserException.createForMalformedContainer("APE 长度字段无效", null)
            val bytes = ByteArray(size)
            try {
                input.readFully(bytes, 0, size)
            } catch (e: EOFException) {
                throw ParserException.createForMalformedContainer("APE 文件被截断", e)
            }
            sink.write(bytes)
            return bytes
        }

        private fun skipExact(input: ExtractorInput, size: Long, sink: ByteArrayOutputStream) {
            if (size <= 0) return
            if (size > MAX_HEADER_BYTES) {
                throw ParserException.createForMalformedContainer("APE 跳过的头部过大", null)
            }
            var remaining = size.toInt()
            val buffer = ByteArray(minOf(remaining, 64 * 1024))
            while (remaining > 0) {
                val chunk = minOf(remaining, buffer.size)
                try {
                    input.readFully(buffer, 0, chunk)
                } catch (e: EOFException) {
                    throw ParserException.createForMalformedContainer("APE 文件被截断", e)
                }
                sink.write(buffer, 0, chunk)
                remaining -= chunk
            }
        }

        private fun readFully(
            input: ExtractorInput,
            target: ByteArray,
            sink: ByteArrayOutputStream,
            message: String,
        ) {
            try {
                input.readFully(target, 0, target.size)
            } catch (e: EOFException) {
                throw ParserException.createForMalformedContainer(message, e)
            }
            sink.write(target)
        }

        private fun ExtractorInput.readByte(sink: ByteArrayOutputStream): Byte {
            val one = ByteArray(1)
            try {
                readFully(one, 0, 1)
            } catch (e: EOFException) {
                throw ParserException.createForMalformedContainer("APE 文件被截断", e)
            }
            sink.write(one)
            return one[0]
        }

        private fun readLe16(bytes: ByteArray, offset: Int): Int =
            (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

        private fun readLe32(bytes: ByteArray, offset: Int): Long =
            (bytes[offset].toLong() and 0xFF) or
                ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
                ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
                ((bytes[offset + 3].toLong() and 0xFF) shl 24)
    }
}
