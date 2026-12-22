package com.github.mytv.music.data.local

import com.github.mytv.music.ui.LyricsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.Charset

class LocalEmbeddedTest {
    private val enhancedLrc =
        "[00:12.30]<00:12.30>故事<00:12.50>的<00:12.70>小黄花\n[00:15.80]<00:15.80>从出生那年就飘着\n"

    @Test
    fun readsId3v23UsltUtf8AndFeedsExistingParser() {
        val frame = usltFrame(encoding = 3, text = enhancedLrc.toByteArray(Charsets.UTF_8))
        val tag = id3Tag(version = 3, frames = listOf(frame), title = "晴天")
        val text = LocalEmbedded.read(ByteArrayInputStream(tag))
        assertEquals(enhancedLrc.trim(), text)
        val parsed = LyricsParser.parse(text!!)
        assertTrue(parsed.synced)
        assertEquals(listOf(12_300L, 15_800L), parsed.lines.map { it.timeMs })
        assertEquals(listOf("故事", "的", "小黄花"), parsed.lines.first().words.map { it.text })
    }

    @Test
    fun readsUsltWithInlinePerWordTimestamps() {
        val inline = "[00:24.670]徘[00:24.980]徊[00:25.320]过[00:25.700]\n[00:25.750]多[00:26.030]少[00:26.500]"
        val frame = usltFrame(encoding = 3, text = inline.toByteArray(Charsets.UTF_8))
        val tag = id3Tag(version = 3, frames = listOf(frame))
        val text = LocalEmbedded.read(ByteArrayInputStream(tag))
        assertEquals(inline, text)
        val parsed = LyricsParser.parse(text!!)
        assertEquals(listOf(24_670L, 25_750L), parsed.lines.map { it.timeMs })
        assertEquals(listOf("徘", "徊", "过"), parsed.lines.first().words.map { it.text })
        assertEquals(25_700L, parsed.lines.first().words.last().endMs)
    }

    @Test
    fun decodesUtf16AndLegacyGbkUslt() {
        val utf16 = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + enhancedLrc.toByteArray(Charsets.UTF_16LE)
        val utf16Tag = id3Tag(version = 4, frames = listOf(usltFrame(encoding = 1, text = utf16, version = 4)))
        assertEquals(enhancedLrc.trim(), LocalEmbedded.read(ByteArrayInputStream(utf16Tag)))

        val gbkText = "[00:12.30]故事的小黄花\n"
        val gbk = gbkText.toByteArray(Charset.forName("GBK"))
        val gbkTag = id3Tag(version = 3, frames = listOf(usltFrame(encoding = 0, text = gbk)))
        assertEquals(gbkText.trim(), LocalEmbedded.read(ByteArrayInputStream(gbkTag)))
    }

    @Test
    fun readsTxxxLyricsButNotLyricist() {
        val lyrics = "[00:01.00]第一句\n"
        val tag = id3Tag(
            version = 3,
            frames = listOf(
                txxxFrame("LYRICIST", "周杰伦"),
                txxxFrame("LYRICS", lyrics),
            ),
        )
        assertEquals(lyrics.trim(), LocalEmbedded.read(ByteArrayInputStream(tag)))
        val onlyLyricist = id3Tag(version = 3, frames = listOf(txxxFrame("LYRICIST", "周杰伦")))
        assertNull(LocalEmbedded.read(ByteArrayInputStream(onlyLyricist)))
    }

    @Test
    fun convertsWordTimedSyltToEnhancedLrc() {
        val sylt = syltFrame(
            timeFormat = 2,
            entries = listOf(
                12_300L to "故",
                12_500L to "事",
                12_700L to "的",
                14_800L to "小黄花",
            ),
            version = 4,
        )
        val tag = id3Tag(version = 4, frames = listOf(sylt))
        val text = LocalEmbedded.read(ByteArrayInputStream(tag))
        assertEquals("[00:12.30]<00:12.30>故<00:12.50>事<00:12.70>的\n[00:14.80]小黄花", text)
        val parsed = LyricsParser.parse(text!!)
        assertEquals(listOf(12_300L, 14_800L), parsed.lines.map { it.timeMs })
        assertEquals("故事的", parsed.lines.first().text)
        assertEquals(listOf(12_300L, 12_500L, 12_700L), parsed.lines.first().words.map { it.startMs })
        assertEquals(14_800L, parsed.lines.first().words.last().endMs)
    }

    @Test
    fun readsFlacVorbisComment() {
        val flac = flacFile(
            4 to listOf("ARTIST=周杰伦" to true, "LYRICS=$enhancedLrc" to true),
        )
        val text = LocalEmbedded.read(ByteArrayInputStream(flac), sampleRate = 44_100)
        assertEquals(enhancedLrc.trim(), text)
        assertTrue(LyricsParser.parse(text!!).lines.first().words.isNotEmpty())
    }

    @Test
    fun readsOggOpusTags() {
        val opusTags = "OpusTags".toByteArray(Charsets.ISO_8859_1) + vorbisComment(listOf("LYRICS=$enhancedLrc"))
        val head = "OpusHead".toByteArray(Charsets.ISO_8859_1) + ByteArray(11)
        val ogg = oggFile(listOf(head, opusTags))
        assertEquals(enhancedLrc.trim(), LocalEmbedded.read(ByteArrayInputStream(ogg)))
    }

    @Test
    fun readsMp4LyricsAtomAfterMdat() {
        val ilst = atom("©lyr", mp4Data(enhancedLrc))
        val meta = AtomBuilder().raw(ByteArray(4)).add(atom("ilst", ilst)).build()
        val moov = atom("moov", atom("udta", atom("meta", meta)))
        val file = atom("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(8)) +
            atom("mdat", ByteArray(64 * 1024)) + moov
        assertEquals(enhancedLrc.trim(), LocalEmbedded.read(ByteArrayInputStream(file)))
    }

    @Test
    fun readsMp4FreeformLyrics() {
        val freeform = atom(
            "----",
            atom("mean", ByteArray(4) + "com.apple.iTunes".toByteArray(Charsets.UTF_8)) +
                atom("name", ByteArray(4) + "LYRICS".toByteArray(Charsets.UTF_8)) +
                mp4Data(enhancedLrc),
        )
        val meta = atom("meta", ByteArray(4) + atom("ilst", freeform))
        val file = atom("ftyp", "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(8)) +
            atom("moov", atom("udta", meta))
        assertEquals(enhancedLrc.trim(), LocalEmbedded.read(ByteArrayInputStream(file)))
    }

    @Test
    fun returnsNullWhenNoLyrics() {
        val tag = id3Tag(version = 3, frames = emptyList(), title = "晴天")
        assertNull(LocalEmbedded.read(ByteArrayInputStream(tag)))
        val flac = flacFile(4 to listOf("ARTIST=周杰伦" to false, "TITLE=晴天" to false))
        assertNull(LocalEmbedded.read(ByteArrayInputStream(flac)))
        assertNull(LocalEmbedded.read(ByteArrayInputStream(ByteArray(16))))
    }

    // ---- 测试用容器/标签构造 ----

    private fun syncsafe(value: Int): ByteArray = byteArrayOf(
        ((value shr 21) and 0x7F).toByte(),
        ((value shr 14) and 0x7F).toByte(),
        ((value shr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte(),
    )

    private fun id3Frame(id: String, data: ByteArray, version: Int = 3): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(id.toByteArray(Charsets.ISO_8859_1))
        if (version == 4) {
            out.write(syncsafe(data.size))
        } else {
            out.write(byteArrayOf((data.size ushr 24).toByte(), (data.size ushr 16).toByte(), (data.size ushr 8).toByte(), data.size.toByte()))
        }
        out.write(byteArrayOf(0, 0))
        out.write(data)
        return out.toByteArray()
    }

    private fun id3Tag(version: Int, frames: List<ByteArray>, title: String? = null): ByteArray {
        val body = ByteArrayOutputStream()
        if (title != null) body.write(id3Frame("TIT2", byteArrayOf(3) + title.toByteArray(Charsets.UTF_8), version))
        frames.forEach(body::write)
        val content = body.toByteArray()
        return "ID3".toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(version.toByte(), 0, 0) + syncsafe(content.size) + content
    }

    private fun usltFrame(encoding: Int, text: ByteArray, version: Int = 3): ByteArray {
        val data = ByteArrayOutputStream()
        data.write(byteArrayOf(encoding.toByte(), 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte()))
        if (encoding == 1 || encoding == 2) data.write(byteArrayOf(0, 0)) else data.write(0)
        data.write(text)
        return id3Frame("USLT", data.toByteArray(), version)
    }

    private fun txxxFrame(description: String, value: String, version: Int = 3): ByteArray {
        val data = ByteArrayOutputStream()
        data.write(3)
        data.write(description.toByteArray(Charsets.UTF_8))
        data.write(0)
        data.write(value.toByteArray(Charsets.UTF_8))
        return id3Frame("TXXX", data.toByteArray(), version)
    }

    private fun syltFrame(timeFormat: Int, entries: List<Pair<Long, String>>, version: Int = 3): ByteArray {
        val data = ByteArrayOutputStream()
        data.write(3)
        data.write("eng".toByteArray(Charsets.ISO_8859_1))
        data.write(byteArrayOf(timeFormat.toByte(), 1, 0))
        for ((ms, text) in entries) {
            data.write(text.toByteArray(Charsets.UTF_8))
            data.write(0)
            data.write(byteArrayOf((ms ushr 24).toByte(), (ms ushr 16).toByte(), (ms ushr 8).toByte(), ms.toByte()))
        }
        return id3Frame("SYLT", data.toByteArray(), version)
    }

    private fun u32le(value: Int): ByteArray = byteArrayOf(value.toByte(), (value ushr 8).toByte(), (value ushr 16).toByte(), (value ushr 24).toByte())

    private fun vorbisComment(entries: List<String>, vendor: String = "myMusic"): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(u32le(vendor.length))
        out.write(vendor.toByteArray(Charsets.UTF_8))
        out.write(u32le(entries.size))
        for (entry in entries) {
            val bytes = entry.toByteArray(Charsets.UTF_8)
            out.write(u32le(bytes.size))
            out.write(bytes)
        }
        return out.toByteArray()
    }

    private fun flacFile(vararg blocks: Pair<Int, List<Pair<String, Boolean>>>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("fLaC".toByteArray(Charsets.ISO_8859_1))
        // 0：占位的 STREAMINFO；4：Vorbis Comment（值为 文本 -> 是否算作注释条目）
        out.write(byteArrayOf(0, 0, 0, 34))
        out.write(ByteArray(34))
        for ((type, entries) in blocks) {
            if (type != 4) continue
            val comment = vorbisComment(entries.map { it.first })
            out.write(byteArrayOf((type or 0x80).toByte(), (comment.size ushr 16).toByte(), (comment.size ushr 8).toByte(), comment.size.toByte()))
            out.write(comment)
        }
        return out.toByteArray()
    }

    private fun oggPage(packet: ByteArray, headerType: Int, sequence: Int): ByteArray {
        val lacing = ByteArrayOutputStream()
        var left = packet.size
        while (left >= 255) {
            lacing.write(255)
            left -= 255
        }
        lacing.write(left)
        val table = lacing.toByteArray()
        val out = ByteArrayOutputStream()
        out.write("OggS".toByteArray(Charsets.ISO_8859_1))
        out.write(0)
        out.write(headerType)
        out.write(ByteArray(8))
        out.write(u32le(1))
        out.write(u32le(sequence))
        out.write(ByteArray(4))
        out.write(table.size)
        out.write(table)
        out.write(packet)
        return out.toByteArray()
    }

    private fun oggFile(packets: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        packets.forEachIndexed { index, packet ->
            val headerType = if (index == 0) 0x02 else if (index == packets.lastIndex) 0x04 else 0
            out.write(oggPage(packet, headerType, index))
        }
        return out.toByteArray()
    }

    private fun u32be(value: Int): ByteArray = byteArrayOf((value ushr 24).toByte(), (value ushr 16).toByte(), (value ushr 8).toByte(), value.toByte())

    private fun atom(type: String, content: ByteArray): ByteArray =
        u32be(8 + content.size) + type.toByteArray(Charsets.ISO_8859_1) + content

    private fun mp4Data(text: String, kind: Int = 1): ByteArray =
        atom("data", u32be(kind) + u32be(0) + text.toByteArray(Charsets.UTF_8))

    private class AtomBuilder {
        private val out = ByteArrayOutputStream()
        fun raw(bytes: ByteArray): AtomBuilder = apply { out.write(bytes) }
        fun add(atom: ByteArray): AtomBuilder = apply { out.write(atom) }
        fun build(): ByteArray = out.toByteArray()
    }
}
