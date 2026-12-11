package com.github.mytv.music.data.native

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class SodaDecryptTest {
    // 由 spade 算法反推出来的 play_auth，解出的密钥为下面的 key
    private val playAuth = "nL8T+Vu+EvdZvhL1X7kR90G6DvVfpSbcXaUm3luiJdyloA=="
    private val key = "00112233445566778899aabbccddeeff".chunked(2)
        .map { it.toInt(16).toByte() }
        .toByteArray()
    private val ivs = listOf(ByteArray(8) { it.toByte() }, ByteArray(8) { (it + 8).toByte() })
    private val plain = listOf(ByteArray(32) { it.toByte() }, ByteArray(24) { (it * 3).toByte() })

    @Test
    fun decryptsSencSamples() {
        val encrypted = plain.mapIndexed { index, sample -> ctr(ivs[index]) { it.update(sample) } }
        val decrypted = SodaDecrypt.decryptAudio(mp4(encrypted), playAuth)
        val payload = mdatPayload(decrypted)
        val expected = plain.fold(ByteArray(0)) { acc, item -> acc + item }
        assertArrayEquals(expected, payload)
    }

    @Test
    fun streamVariantMatchesWholeFileVariant() {
        val encrypted = plain.mapIndexed { index, sample -> ctr(ivs[index]) { it.update(sample) } }
        val input = mp4(encrypted)
        val whole = SodaDecrypt.decryptAudio(input, playAuth)
        val streamed = java.io.ByteArrayOutputStream(input.size).also { out ->
            SodaDecrypt.decryptAudioTo(input, playAuth, out)
        }.toByteArray()
        // 流式入口是给整曲下载用的：输出必须和纯函数版逐字节一致，否则缓存里就是坏文件
        assertArrayEquals(whole, streamed)
    }

    @Test
    fun parsesStreamingHeaderWithoutWholeFile() {
        val encrypted = plain.mapIndexed { index, sample -> ctr(ivs[index]) { it.update(sample) } }
        val input = mp4(encrypted)
        val header = SodaDecrypt.parseCencHeader(topLevelBox(input, "moov"), playAuth)
        assertArrayEquals(key, header.key)
        assertArrayEquals(intArrayOf(32, 24), header.sampleSizes)
        assertEquals(2, header.sencSamples.size)
        // 边下边解只拿 moov 就能逐样本解密，mdat 位置由调用方另外定位
        assertArrayEquals(
            plain[0],
            SodaDecrypt.decryptCencSample(header.key, encrypted[0], header.sencSamples[0]),
        )
        assertArrayEquals(
            plain[1],
            SodaDecrypt.decryptCencSample(header.key, encrypted[1], header.sencSamples[1]),
        )
    }

    @Test
    fun streamingWriterMatchesWholeFile() {
        val encrypted = plain.mapIndexed { index, sample -> ctr(ivs[index]) { it.update(sample) } }
        val input = mp4(encrypted)
        val header = SodaDecrypt.parseCencHeader(topLevelBox(input, "moov"), playAuth)
        val mdatOffset = topLevelBoxOffset(input, "mdat")
        val temp = java.io.File.createTempFile("soda-stream-test", ".m4a")
        try {
            java.io.RandomAccessFile(temp, "rw").use { out ->
                val writer = SodaStreaming.Writer(
                    out = out,
                    header = header,
                    payloadStart = mdatOffset + 8L,
                    payloadEnd = input.size.toLong(),
                    expectedSize = input.size.toLong(),
                    patchOffset = null,
                    patchBytes = null,
                    onProgress = {},
                )
                // 故意用非样本边界的小块喂，覆盖跨样本、跨盒的切分
                var index = 0
                while (index < input.size) {
                    val step = minOf(index + 7, input.size) - index
                    writer.write(input, index, step)
                    index += step
                }
                writer.finish()
            }
            assertArrayEquals(SodaDecrypt.decryptAudio(input, playAuth), temp.readBytes())
        } finally {
            temp.delete()
        }
    }

    @Test
    fun handlesFlacSampleEntry() {
        val encrypted = plain.mapIndexed { index, sample -> ctr(ivs[index]) { it.update(sample) } }
        val input = mp4(encrypted, originalFormat = "fLaC")
        val header = SodaDecrypt.parseCencHeader(topLevelBox(input, "moov"), playAuth)
        assertEquals("cenc", header.scheme)
        val patch = header.stsdPatch ?: error("missing stsd patch")
        assertArrayEquals("fLaC".toByteArray(Charsets.ISO_8859_1), patch.second)
        // 输出与整文件解密一致：enca 被换成 frma 声明的 fLaC，样本仍按 CENC 解密
        val decrypted = SodaDecrypt.decryptAudio(input, playAuth)
        val stsd = topLevelBox(decrypted, "moov")
        assertTrue(String(stsd, Charsets.ISO_8859_1).contains("fLaC"))
        assertArrayEquals(
            plain.fold(ByteArray(0)) { acc, item -> acc + item },
            mdatPayload(decrypted),
        )
    }

    @Test
    fun readsStreamCacheSizeFromName() {
        assertEquals(7080616L, SodaStreaming.expectedSizeFromName("soda-stream-123-7080616-257476.m4a"))
        assertEquals(1234L, SodaStreaming.expectedSizeFromName("soda-stream-123-preview-1234-128.m4a"))
        assertEquals(4096L, SodaStreaming.expectedSizeFromName("soda-123-4096-128.m4a"))
    }

    private fun mp4(samples: List<ByteArray>, originalFormat: String? = null): ByteArray {
        val sizes = samples.map { it.size }
        val stsz = ByteArray(4) + u32(0) + u32(sizes.size) + sizes.map(::u32).fold(ByteArray(0)) { a, b -> a + b }
        val tenc = ByteArray(8).also { it[7] = 8 }
        val senc = ByteArray(4) + u32(ivs.size) + ivs.fold(ByteArray(0)) { acc, iv -> acc + iv }
        val stsd = originalFormat?.let { format ->
            val sinf = box(
                "sinf",
                box("frma", format.toByteArray(Charsets.ISO_8859_1)) +
                    box("schm", ByteArray(4) + "cenc".toByteArray(Charsets.ISO_8859_1) + u32(0x00010000)),
            )
            box("stsd", ByteArray(4) + u32(1) + box("enca", ByteArray(28) + sinf))
        } ?: ByteArray(0)
        val stbl = box("stbl", box("stsz", stsz) + box("tenc", tenc) + box("senc", senc) + stsd)
        val moov = box("moov", box("trak", box("mdia", box("minf", stbl))))
        val mdat = box("mdat", samples.fold(ByteArray(0)) { acc, item -> acc + item })
        return moov + mdat
    }

    private fun ctr(iv: ByteArray, block: (Cipher) -> ByteArray): ByteArray {
        val padded = ByteArray(16).also { iv.copyInto(it) }
        val cipher = Cipher.getInstance("AES/CTR/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(padded))
        return block(cipher)
    }

    private fun topLevelBox(data: ByteArray, type: String): ByteArray {
        val offset = topLevelBoxOffset(data, type)
        return data.copyOfRange(offset, offset + readU32(data, offset).toInt())
    }

    private fun topLevelBoxOffset(data: ByteArray, type: String): Int {
        var position = 0
        while (position + 8 <= data.size) {
            val size = readU32(data, position)
            if (String(data, position + 4, 4, Charsets.ISO_8859_1) == type) return position
            position += size
        }
        error("$type not found")
    }

    private fun mdatPayload(data: ByteArray): ByteArray {
        var position = 0
        while (position + 8 <= data.size) {
            val size = readU32(data, position)
            val type = String(data, position + 4, 4, Charsets.ISO_8859_1)
            if (type == "mdat") return data.copyOfRange(position + 8, position + size)
            position += size
        }
        error("mdat not found")
    }

    private fun readU32(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xff) shl 24) or
            ((data[offset + 1].toInt() and 0xff) shl 16) or
            ((data[offset + 2].toInt() and 0xff) shl 8) or
            (data[offset + 3].toInt() and 0xff)

    private fun u32(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(),
        (value ushr 16).toByte(),
        (value ushr 8).toByte(),
        value.toByte(),
    )

    private fun box(type: String, payload: ByteArray): ByteArray =
        u32(payload.size + 8) + type.toByteArray(Charsets.ISO_8859_1) + payload
}
