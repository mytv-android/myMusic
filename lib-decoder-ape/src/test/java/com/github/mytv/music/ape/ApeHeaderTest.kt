package com.github.mytv.music.ape

import androidx.media3.common.C
import androidx.media3.extractor.ExtractorInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.EOFException

class ApeHeaderTest {

    @Test
    fun parsesModernHeaderAndSeekTable() {
        val data = buildApe(id3Bytes = 0)
        val header = ApeHeader.parse(FakeExtractorInput(data))

        assertEquals(3990, header.version)
        assertEquals(3, header.totalFrames)
        assertEquals(4096, header.blocksPerFrame)
        assertEquals(1000, header.finalFrameBlocks)
        assertEquals(2, header.channels)
        assertEquals(44100, header.sampleRate)
        assertEquals(4, header.blockAlign)
        assertEquals(9192L, header.totalBlocks)
        assertEquals(9192L * 1_000_000L / 44100L, header.durationUs)
        assertEquals(88, header.headerBytes.size)
        assertEquals(listOf(88L, 188L, 288L), header.seekBytes.toList())
        assertEquals(4096, header.frameBlocks(0))
        assertEquals(1000, header.frameBlocks(2))
    }

    @Test
    fun handlesId3JunkBeforeMagic() {
        val data = buildApe(id3Bytes = 10)
        assertTrue(ApeHeader.sniff(FakeExtractorInput(data)))

        val header = ApeHeader.parse(FakeExtractorInput(data))
        assertEquals(98, header.headerBytes.size)
        assertEquals(listOf(98L, 198L, 298L), header.seekBytes.toList())
        assertEquals(data.size.toLong(), header.fileLength)
    }

    @Test
    fun sniffFindsPlainApeAndRejectsOtherData() {
        assertTrue(ApeHeader.sniff(FakeExtractorInput(buildApe(id3Bytes = 0))))
        assertFalse(ApeHeader.sniff(FakeExtractorInput(ByteArray(64) { 0x55 })))
    }

    private fun buildApe(id3Bytes: Int): ByteArray {
        val out = ByteArrayOutputStream()
        if (id3Bytes > 0) {
            require(id3Bytes >= 10)
            out.write("ID3".toByteArray(Charsets.US_ASCII))
            out.write(byteArrayOf(4, 0, 0))
            val size = id3Bytes - 10
            out.write(
                byteArrayOf(
                    ((size shr 21) and 0x7F).toByte(),
                    ((size shr 14) and 0x7F).toByte(),
                    ((size shr 7) and 0x7F).toByte(),
                    (size and 0x7F).toByte(),
                ),
            )
            repeat(size) { out.write(0) }
        }

        val descriptor = ByteArray(52)
        "MAC ".toByteArray(Charsets.US_ASCII).copyInto(descriptor, 0)
        putLe16(descriptor, 4, 3990)
        putLe16(descriptor, 6, 1351)
        putLe32(descriptor, 8, 52)
        putLe32(descriptor, 12, 24)
        putLe32(descriptor, 16, 12)
        putLe32(descriptor, 20, 0)
        putLe32(descriptor, 24, 300)
        putLe32(descriptor, 28, 0)
        putLe32(descriptor, 32, 0)
        out.write(descriptor)

        val header = ByteArray(24)
        putLe16(header, 0, 2000)
        putLe16(header, 2, 0)
        putLe32(header, 4, 4096)
        putLe32(header, 8, 1000)
        putLe32(header, 12, 3)
        putLe16(header, 16, 16)
        putLe16(header, 18, 2)
        putLe32(header, 20, 44100)
        out.write(header)

        val seekTable = ByteArray(12)
        putLe32(seekTable, 0, 88)
        putLe32(seekTable, 4, 188)
        putLe32(seekTable, 8, 288)
        out.write(seekTable)

        repeat(300) { out.write(0) }
        return out.toByteArray()
    }

    private fun putLe16(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
    }

    private fun putLe32(target: ByteArray, offset: Int, value: Int) {
        target[offset] = (value and 0xFF).toByte()
        target[offset + 1] = ((value shr 8) and 0xFF).toByte()
        target[offset + 2] = ((value shr 16) and 0xFF).toByte()
        target[offset + 3] = ((value shr 24) and 0xFF).toByte()
    }

    private class FakeExtractorInput(private val data: ByteArray) : ExtractorInput {
        private var position = 0
        private var peekPosition = 0

        override fun read(target: ByteArray, offset: Int, length: Int): Int {
            if (position >= data.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, data.size - position)
            System.arraycopy(data, position, target, offset, count)
            position += count
            return count
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (position + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            System.arraycopy(data, position, target, offset, length)
            position += length
            return true
        }

        override fun readFully(target: ByteArray, offset: Int, length: Int) {
            readFully(target, offset, length, false)
        }

        override fun skip(length: Int): Int {
            val count = minOf(length, data.size - position)
            position += count
            return count
        }

        override fun skipFully(length: Int, allowEndOfInput: Boolean): Boolean {
            if (position + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            position += length
            return true
        }

        override fun skipFully(length: Int) {
            skipFully(length, false)
        }

        override fun peek(target: ByteArray, offset: Int, length: Int): Int {
            if (peekPosition >= data.size) return C.RESULT_END_OF_INPUT
            val count = minOf(length, data.size - peekPosition)
            System.arraycopy(data, peekPosition, target, offset, count)
            peekPosition += count
            return count
        }

        override fun peekFully(target: ByteArray, offset: Int, length: Int, allowEndOfInput: Boolean): Boolean {
            if (peekPosition + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            System.arraycopy(data, peekPosition, target, offset, length)
            peekPosition += length
            return true
        }

        override fun peekFully(target: ByteArray, offset: Int, length: Int) {
            peekFully(target, offset, length, false)
        }

        override fun advancePeekPosition(length: Int, allowEndOfInput: Boolean): Boolean {
            if (peekPosition + length > data.size) {
                if (allowEndOfInput) return false
                throw EOFException()
            }
            peekPosition += length
            return true
        }

        override fun advancePeekPosition(length: Int) {
            advancePeekPosition(length, false)
        }

        override fun resetPeekPosition() {
            peekPosition = position
        }

        override fun getPeekPosition(): Long = peekPosition.toLong()

        override fun getPosition(): Long = position.toLong()

        override fun getLength(): Long = data.size.toLong()

        override fun <E : Throwable> setRetryPosition(position: Long, e: E) {
            throw e
        }
    }
}
