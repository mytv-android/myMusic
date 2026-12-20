package com.github.mytv.music.data.local

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Locale

/**
 * 音频文件里内嵌的歌词：ID3v2（USLT / SYLT / TXXX）、FLAC 与 Ogg 的 Vorbis Comment、MP4 的 ©lyr。
 * 拿到的文本和同名 .lrc 同格式，交给 LyricsParser；带时间轴的优先，没有才退回纯文本。
 */
object LocalEmbedded {
    private const val MAX_TAG_BYTES = 8 * 1024 * 1024
    private const val MAX_MP4_TEXT = 1024 * 1024
    private const val SYLT_LINE_GAP_MS = 1_200L

    fun read(stream: InputStream, sampleRate: Int = 0): String? {
        val input = if (stream is BufferedInputStream) stream else BufferedInputStream(stream)
        val out = mutableListOf<String>()
        runCatching { sniff(input, sampleRate, out) }
        return out.firstOrNull { LocalLrc.looksLikeLrc(it) } ?: out.firstOrNull { it.isNotBlank() }
    }

    // ---- 容器识别 ----

    private fun sniff(input: BufferedInputStream, sampleRate: Int, out: MutableList<String>) {
        input.mark(16)
        val head = ByteArray(12)
        val n = readUpTo(input, head, head.size)
        input.reset()
        if (n < 4) return
        if (n >= 10 && head[0] == 'I'.code.toByte() && head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte()) {
            parseId3Stream(input, sampleRate, out)
            // 少数 FLAC / Ogg 文件在标准标签前多塞了一个 ID3v2
            input.mark(4)
            val next = ByteArray(4)
            val m = readUpTo(input, next, 4)
            val magic = String(next, 0, m, Charsets.ISO_8859_1)
            when (magic) {
                "fLaC" -> readFlac(input, out)
                "OggS" -> {
                    input.reset()
                    readOgg(input, out)
                }
            }
            return
        }
        val magic = String(head, 0, 4, Charsets.ISO_8859_1)
        when {
            magic == "fLaC" -> {
                skipFully(input, 4)
                readFlac(input, out)
            }
            magic == "OggS" -> readOgg(input, out)
            n >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> readMp4(input, out)
            n >= 12 && magic == "RIFF" && String(head, 8, 4, Charsets.ISO_8859_1) == "WAVE" -> readRiff(input, out)
        }
    }

    // ---- ID3v2 ----

    private fun parseId3Stream(input: InputStream, sampleRate: Int, out: MutableList<String>) {
        val header = readN(input, 10) ?: return
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) return
        val version = header[3].toInt() and 0xFF
        if (version !in 2..4) return
        val flags = header[5].toInt() and 0xFF
        val size = syncsafe(header, 6).toLong()
        if (size <= 0) return
        val toRead = minOf(size, MAX_TAG_BYTES.toLong()).toInt()
        val tag = readN(input, toRead) ?: return
        parseId3Tag(tag, version, flags, sampleRate, out)
        if (size > toRead) skipFully(input, size - toRead)
    }

    private fun parseId3Tag(bytes: ByteArray, version: Int, flags: Int, sampleRate: Int, out: MutableList<String>) {
        if (version == 2 && (flags and 0x40) != 0) return
        val tagUnsync = (flags and 0x80) != 0
        var pos = 0
        if ((flags and 0x40) != 0) {
            val raw = u32be(bytes, 0) ?: return
            pos = when (version) {
                3 -> 4 + raw.toInt()
                4 -> maxOf(syncsafe(bytes, 0), 4)
                else -> 0
            }
        }
        while (pos + 6 <= bytes.size && bytes[pos].toInt() != 0) {
            val id: String
            val size: Int
            var formatFlags = 0
            val headerLen: Int
            if (version == 2) {
                id = String(bytes, pos, 3, Charsets.ISO_8859_1)
                if (!validFrameId(id)) break
                size = ((bytes[pos + 3].toInt() and 0xFF) shl 16) or
                    ((bytes[pos + 4].toInt() and 0xFF) shl 8) or
                    (bytes[pos + 5].toInt() and 0xFF)
                headerLen = 6
            } else {
                id = String(bytes, pos, 4, Charsets.ISO_8859_1)
                if (!validFrameId(id)) break
                if (pos + 10 > bytes.size) break
                val raw = u32be(bytes, pos + 4) ?: break
                val remaining = bytes.size - pos - 10
                val sync = syncsafe(bytes, pos + 4)
                size = if (version == 4 && sync > remaining && raw in 1..remaining.toLong()) raw.toInt() else sync
                formatFlags = bytes[pos + 9].toInt() and 0xFF
                headerLen = 10
            }
            if (size <= 0 || pos + headerLen + size > bytes.size) break
            var dataStart = pos + headerLen
            val dataEnd = dataStart + size
            var skipFrame = false
            var unsync = tagUnsync
            if (version == 3) {
                if ((formatFlags and 0x80) != 0 || (formatFlags and 0x40) != 0) skipFrame = true
                if ((formatFlags and 0x20) != 0) dataStart += 1
            } else if (version == 4) {
                if ((formatFlags and 0x08) != 0 || (formatFlags and 0x04) != 0) skipFrame = true
                if ((formatFlags and 0x40) != 0) dataStart += 1
                if ((formatFlags and 0x01) != 0) dataStart += 4
                if ((formatFlags and 0x02) != 0) unsync = true
            }
            if (!skipFrame && dataStart < dataEnd) {
                var data = bytes.copyOfRange(dataStart, dataEnd)
                if (unsync) data = deUnsync(data)
                handleId3Frame(id, data, sampleRate, out)
            }
            pos += headerLen + size
        }
    }

    private fun validFrameId(id: String): Boolean =
        id.all { it in 'A'..'Z' || it in '0'..'9' }

    private fun handleId3Frame(id: String, data: ByteArray, sampleRate: Int, out: MutableList<String>) {
        when (id) {
            "USLT", "ULT" -> parseUslt(data)?.let(out::add)
            "SYLT", "SLT" -> parseSylt(data, sampleRate)?.let(out::add)
            "TXXX", "TXX" -> parseTxxx(data)
                ?.takeIf { isLyricKey(it.first) }
                ?.second
                ?.takeIf { it.isNotBlank() }
                ?.let(out::add)
        }
    }

    private fun parseUslt(data: ByteArray): String? {
        if (data.size < 4) return null
        val encoding = data[0].toInt() and 0xFF
        val next = skipTerminated(data, 4, encoding)
        if (next > data.size) return null
        return decodeString(data, next, data.size - next, encoding).takeIf { it.isNotBlank() }
    }

    private fun parseTxxx(data: ByteArray): Pair<String, String>? {
        if (data.size < 1) return null
        val encoding = data[0].toInt() and 0xFF
        val descriptorEnd = findTerminator(data, 1, encoding)
        if (descriptorEnd < 0) return null
        val descriptor = decodeString(data, 1, descriptorEnd - 1, encoding)
        val valueStart = descriptorEnd + terminatorLength(encoding)
        if (valueStart > data.size) return null
        return descriptor to decodeString(data, valueStart, data.size - valueStart, encoding)
    }

    private fun parseSylt(data: ByteArray, sampleRate: Int): String? {
        if (data.size < 6) return null
        val encoding = data[0].toInt() and 0xFF
        val timeFormat = data[4].toInt() and 0xFF
        val pos = skipTerminated(data, 6, encoding)
        var at = pos
        val entries = mutableListOf<Pair<Long, String>>()
        while (at < data.size) {
            val end = findTerminator(data, at, encoding)
            if (end < 0) break
            val text = decodeString(data, at, end - at, encoding)
            val stampAt = end + terminatorLength(encoding)
            if (stampAt + 4 > data.size) break
            val raw = u32be(data, stampAt) ?: break
            val ms = if (timeFormat == 1) mpegFramesToMs(raw, sampleRate) else raw
            if (text.isNotBlank()) entries += ms to text
            at = stampAt + 4
        }
        if (entries.isEmpty()) return null
        return entriesToLrc(entries)
    }

    private fun mpegFramesToMs(frames: Long, sampleRate: Int): Long {
        val rate = if (sampleRate > 0) sampleRate else 44_100
        return frames * 1_152L * 1_000L / rate
    }

    /** SYLT 的条目可能是一整句，也可能是逐字：间隔超过阈值或带换行就另起一行，行内多个条目写成增强 LRC 的逐字标签。 */
    private fun entriesToLrc(entries: List<Pair<Long, String>>): String {
        val lines = mutableListOf<MutableList<Pair<Long, String>>>()
        var previousStart = Long.MIN_VALUE
        for ((rawMs, rawText) in entries) {
            val parts = rawText.replace("\r", "").split('\n').map { it.trim() }.filter { it.isNotEmpty() }
            parts.forEachIndexed { index, part ->
                val ms = rawMs + index
                val current = lines.lastOrNull()
                if (index > 0 || current == null || ms - previousStart >= SYLT_LINE_GAP_MS) {
                    lines += mutableListOf(ms to part)
                } else {
                    current.add(ms to part)
                }
                previousStart = rawMs
            }
        }
        val out = StringBuilder()
        for (line in lines) {
            if (line.isEmpty()) continue
            if (out.isNotEmpty()) out.append('\n')
            out.append('[').append(lrcTime(line.first().first)).append(']')
            if (line.size == 1) {
                out.append(line.first().second)
            } else {
                for ((ms, text) in line) out.append('<').append(lrcTime(ms)).append('>').append(text)
            }
        }
        return out.toString()
    }

    private fun lrcTime(ms: Long): String {
        val centis = ms.coerceAtLeast(0) / 10
        return String.format(Locale.ROOT, "%02d:%02d.%02d", centis / 6_000, (centis / 100) % 60, centis % 100)
    }

    private fun deUnsync(bytes: ByteArray): ByteArray {
        if (bytes.isEmpty()) return bytes
        val out = ByteArray(bytes.size)
        var size = 0
        var i = 0
        while (i < bytes.size) {
            out[size++] = bytes[i]
            if (bytes[i] == 0xFF.toByte() && i + 1 < bytes.size && bytes[i + 1] == 0.toByte()) i += 2 else i += 1
        }
        return if (size == bytes.size) bytes else out.copyOf(size)
    }

    // ---- FLAC / Ogg / MP4 / WAV ----

    private fun readFlac(input: InputStream, out: MutableList<String>) {
        var guard = 0
        while (guard++ < 128) {
            val header = readN(input, 4) ?: return
            val last = (header[0].toInt() and 0x80) != 0
            val type = header[0].toInt() and 0x7F
            val length = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            if (type == 4 && length <= MAX_TAG_BYTES) {
                val block = readN(input, length) ?: return
                parseVorbisComment(block, 0, out)
            } else if (!skipFully(input, length.toLong())) {
                return
            }
            if (last) return
        }
    }

    private fun readOgg(input: InputStream, out: MutableList<String>) {
        val packet = ByteArrayOutputStream()
        var packets = 0
        var pages = 0
        val header = ByteArray(27)
        while (pages++ < 64 && packets < 3) {
            if (!readFully(input, header, 27)) return
            if (String(header, 0, 4, Charsets.ISO_8859_1) != "OggS") return
            val segments = header[26].toInt() and 0xFF
            val table = readN(input, segments) ?: return
            var donePage = false
            for (i in 0 until segments) {
                val len = table[i].toInt() and 0xFF
                if (packet.size() + len > MAX_TAG_BYTES) return
                if (len > 0) {
                    val chunk = readN(input, len) ?: return
                    packet.write(chunk)
                }
                if (len < 255) {
                    val data = packet.toByteArray()
                    packet.reset()
                    packets++
                    if (data.size >= 7 && data[0] == 0x03.toByte() && String(data, 1, 6, Charsets.ISO_8859_1) == "vorbis") {
                        parseVorbisComment(data, 7, out)
                    } else if (data.size >= 8 && String(data, 0, 8, Charsets.ISO_8859_1) == "OpusTags") {
                        parseVorbisComment(data, 8, out)
                    }
                    if (packets >= 3) {
                        donePage = true
                        break
                    }
                }
            }
            if (donePage) return
        }
    }

    private fun parseVorbisComment(data: ByteArray, offset: Int, out: MutableList<String>) {
        var pos = offset
        val vendorLen = u32le(data, pos) ?: return
        pos += 4
        if (vendorLen < 0 || pos + vendorLen > data.size) return
        pos += vendorLen.toInt()
        val count = u32le(data, pos) ?: return
        pos += 4
        val limit = minOf(count, 4_096L).toInt()
        for (i in 0 until limit) {
            val len = u32le(data, pos) ?: return
            pos += 4
            if (len < 0 || pos + len > data.size) return
            val entry = String(data, pos, len.toInt(), Charsets.UTF_8)
            pos += len.toInt()
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).trim().uppercase(Locale.ROOT)
                if (isLyricKey(key)) entry.substring(eq + 1).trim().takeIf { it.isNotBlank() }?.let(out::add)
            }
        }
    }

    private data class Atom(val type: String, val headerSize: Int, val size: Long)

    private fun readAtomHeader(input: InputStream): Atom? {
        val head = readN(input, 8) ?: return null
        val size32 = u32be(head, 0) ?: return null
        val type = String(head, 4, 4, Charsets.ISO_8859_1)
        if (size32 == 1L) {
            val ext = readN(input, 8) ?: return null
            var size = 0L
            for (b in ext) size = (size shl 8) or (b.toLong() and 0xFF)
            return Atom(type, 16, if (size <= 0) -1 else size)
        }
        return Atom(type, 8, if (size32 == 0L) -1 else size32)
    }

    private fun readMp4(input: InputStream, out: MutableList<String>) {
        var guard = 0
        while (guard++ < 4_096) {
            val atom = readAtomHeader(input) ?: return
            if (atom.type == "moov") {
                val content = if (atom.size < 0) -1 else atom.size - atom.headerSize
                if (content < 0) return
                parseMp4Container(input, content, "moov", out, 0)
                return
            }
            if (atom.size < 0) return
            val content = atom.size - atom.headerSize
            if (content < 0 || !skipFully(input, content)) return
        }
    }

    private fun parseMp4Container(input: InputStream, remaining: Long, path: String, out: MutableList<String>, depth: Int) {
        if (depth > 8) return
        var left = remaining
        var guard = 0
        while ((left < 0 || left > 0) && guard++ < 4_096) {
            val atom = readAtomHeader(input) ?: return
            val content = if (atom.size < 0) (if (left < 0) -1 else left - atom.headerSize) else atom.size - atom.headerSize
            if (content < 0) return
            if (left >= 0 && content + atom.headerSize > left) return
            when (path) {
                "moov" -> if (atom.type == "udta") {
                    parseMp4Container(input, content, "udta", out, depth + 1)
                } else if (!skipFully(input, content)) {
                    return
                }
                "udta" -> if (atom.type == "meta" && content >= 4) {
                    if (!skipFully(input, 4)) return
                    parseMp4Container(input, content - 4, "meta", out, depth + 1)
                } else if (!skipFully(input, content)) {
                    return
                }
                "meta" -> if (atom.type == "ilst") {
                    parseMp4Container(input, content, "ilst", out, depth + 1)
                } else if (!skipFully(input, content)) {
                    return
                }
                "ilst" -> when (atom.type) {
                    "©lyr" -> {
                        val bytes = readBounded(input, content, MAX_MP4_TEXT) ?: return
                        parseIlstText(bytes, out)
                    }
                    "----" -> {
                        val bytes = readBounded(input, content, MAX_MP4_TEXT) ?: return
                        parseFreeform(bytes, out)
                    }
                    else -> if (!skipFully(input, content)) return
                }
            }
            if (left >= 0) left -= atom.headerSize + content
        }
    }

    private fun parseIlstText(content: ByteArray, out: MutableList<String>) {
        var pos = 0
        var sawData = false
        while (pos + 8 <= content.size) {
            val size = u32be(content, pos) ?: break
            if (size < 8) break
            val type = String(content, pos + 4, 4, Charsets.ISO_8859_1)
            val end = minOf(content.size.toLong(), pos + size).toInt()
            if (type == "data") {
                sawData = true
                decodeMp4Data(content, pos + 8, end)?.takeIf { it.isNotBlank() }?.let(out::add)
            }
            pos += size.toInt()
        }
        if (!sawData && content.isNotEmpty()) {
            decodeLegacy(content, 0, content.size).takeIf { it.isNotBlank() }?.let(out::add)
        }
    }

    private fun parseFreeform(content: ByteArray, out: MutableList<String>) {
        var pos = 0
        var name = ""
        val values = mutableListOf<String>()
        while (pos + 8 <= content.size) {
            val size = u32be(content, pos) ?: break
            if (size < 8) break
            val type = String(content, pos + 4, 4, Charsets.ISO_8859_1)
            val end = minOf(content.size.toLong(), pos + size).toInt()
            when (type) {
                "mean", "name" -> {
                    val text = decodeMp4FullBox(content, pos + 8, end)
                    if (type == "name") name = text
                }
                "data" -> decodeMp4Data(content, pos + 8, end)?.takeIf { it.isNotBlank() }?.let(values::add)
            }
            pos += size.toInt()
        }
        if (isLyricKey(name)) out += values
    }

    private fun decodeMp4FullBox(bytes: ByteArray, start: Int, end: Int): String {
        val payload = if (end - start >= 4) start + 4 else start
        return decodeLegacy(bytes, payload, (end - payload).coerceAtLeast(0)).trim()
    }

    private fun decodeMp4Data(bytes: ByteArray, start: Int, end: Int): String? {
        if (end - start < 8) return null
        val kind = u32be(bytes, start) ?: return null
        val payload = start + 8
        val length = end - payload
        if (length <= 0) return null
        return when (kind) {
            1L -> decodeLegacy(bytes, payload, length)
            2L -> String(bytes, payload, length and 1.inv(), Charsets.UTF_16BE)
            else -> decodeLegacy(bytes, payload, length)
        }.trim().takeIf { it.isNotBlank() }
    }

    /** 读指定长度的内容；超限就不读、只跳过并返回空。 */
    private fun readBounded(input: InputStream, size: Long, max: Int): ByteArray? {
        if (size < 0 || size > max) {
            if (size > 0) skipFully(input, size)
            return null
        }
        return readN(input, size.toInt())
    }

    private fun readRiff(input: InputStream, out: MutableList<String>) {
        if (!skipFully(input, 12)) return
        var guard = 0
        while (guard++ < 1_024) {
            val header = readN(input, 8) ?: return
            val id = String(header, 0, 4, Charsets.ISO_8859_1)
            val size = u32le(header, 4) ?: return
            if (id == "id3 " || id == "ID3 ") {
                if (size > MAX_TAG_BYTES) {
                    if (!skipFully(input, size + (size and 1))) return
                } else {
                    val chunk = readN(input, size.toInt()) ?: return
                    parseId3Chunk(chunk, out)
                    if (size and 1 == 1L && !skipFully(input, 1)) return
                }
            } else if (!skipFully(input, size + (size and 1))) {
                return
            }
        }
    }

    private fun parseId3Chunk(chunk: ByteArray, out: MutableList<String>) {
        if (chunk.size >= 10 && chunk[0] == 'I'.code.toByte() && chunk[1] == 'D'.code.toByte() && chunk[2] == '3'.code.toByte()) {
            val version = chunk[3].toInt() and 0xFF
            if (version !in 2..4) return
            val flags = chunk[5].toInt() and 0xFF
            val size = syncsafe(chunk, 6)
            val end = minOf(chunk.size, 10 + size)
            if (end <= 10) return
            parseId3Tag(chunk.copyOfRange(10, end), version, flags, 0, out)
        }
    }

    // ---- 文本编码 ----

    private fun isLyricKey(key: String): Boolean {
        val k = key.trim().uppercase(Locale.ROOT).replace("_", "").replace(" ", "")
        if (k.startsWith("LYRICIST")) return false
        return k == "LYRIC" || k == "LYRICS" || k == "UNSYNCEDLYRICS" || k == "SYNCEDLYRICS" || k == "SYNCLYRICS"
    }

    private fun terminatorLength(encoding: Int): Int = if (encoding == 1 || encoding == 2) 2 else 1

    /** 返回终止符开始的位置；找不到返回 -1。UTF-16 按两字节边界找 00 00。 */
    private fun findTerminator(bytes: ByteArray, start: Int, encoding: Int): Int {
        if (terminatorLength(encoding) == 2) {
            var i = start
            while (i + 1 < bytes.size) {
                if (bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0) return i
                i += 2
            }
            return -1
        }
        var i = start
        while (i < bytes.size) {
            if (bytes[i].toInt() == 0) return i
            i += 1
        }
        return -1
    }

    private fun skipTerminated(bytes: ByteArray, start: Int, encoding: Int): Int {
        val end = findTerminator(bytes, start, encoding)
        if (end < 0) return bytes.size + 1
        return end + terminatorLength(encoding)
    }

    private fun decodeString(bytes: ByteArray, offset: Int, length: Int, encoding: Int): String {
        val end = offset + length
        if (offset < 0 || length <= 0 || end > bytes.size) return ""
        val text = when (encoding) {
            1 -> decodeUtf16(bytes, offset, length, defaultBigEndian = false)
            2 -> String(bytes, offset, length and 1.inv(), Charsets.UTF_16BE)
            3 -> String(bytes, offset, length, Charsets.UTF_8)
            else -> decodeLegacy(bytes, offset, length)
        }
        return text.trim { it.code == 0 || it.code == 0xFEFF || it.code == 0xFFFD || it.code == 0x20 || it.code == 0x09 }
            .trim { it.code == 0x0A || it.code == 0x0D }
    }

    private fun decodeUtf16(bytes: ByteArray, offset: Int, length: Int, defaultBigEndian: Boolean): String {
        var start = offset
        var len = length
        var bigEndian = defaultBigEndian
        if (len >= 2) {
            val b0 = bytes[start].toInt() and 0xFF
            val b1 = bytes[start + 1].toInt() and 0xFF
            if (b0 == 0xFE && b1 == 0xFF) {
                bigEndian = true
                start += 2
                len -= 2
            } else if (b0 == 0xFF && b1 == 0xFE) {
                bigEndian = false
                start += 2
                len -= 2
            }
        }
        val even = len and 1.inv()
        if (even <= 0) return ""
        return String(bytes, start, even, if (bigEndian) Charsets.UTF_16BE else Charsets.UTF_16LE)
    }

    /** 标签写 ISO-8859-1 却塞 GBK 的老文件很多：先试 UTF-8，再 GB18030，都不行才按 Latin-1。 */
    private fun decodeLegacy(bytes: ByteArray, offset: Int, length: Int): String {
        if (length <= 0) return ""
        var ascii = true
        for (i in offset until offset + length) {
            if (bytes[i] < 0) {
                ascii = false
                break
            }
        }
        if (ascii) return String(bytes, offset, length, Charsets.ISO_8859_1)
        val utf8 = Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        try {
            return utf8.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
        } catch (_: CharacterCodingException) {
        }
        val gb = runCatching { Charset.forName("GB18030") }.getOrNull()
        if (gb != null) {
            val decoder = gb.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
            try {
                return decoder.decode(ByteBuffer.wrap(bytes, offset, length)).toString()
            } catch (_: CharacterCodingException) {
            }
        }
        return String(bytes, offset, length, Charsets.ISO_8859_1)
    }

    // ---- 字节读取 ----

    private fun syncsafe(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)

    private fun u32be(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        return ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)
    }

    private fun u32le(bytes: ByteArray, offset: Int): Long? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        return (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)
    }

    private fun readFully(input: InputStream, buf: ByteArray, length: Int): Boolean {
        var off = 0
        while (off < length) {
            val read = input.read(buf, off, length - off)
            if (read < 0) return false
            off += read
        }
        return true
    }

    private fun readN(input: InputStream, length: Int): ByteArray? {
        if (length < 0) return null
        val buf = ByteArray(length)
        return if (readFully(input, buf, length)) buf else null
    }

    private fun readUpTo(input: InputStream, buf: ByteArray, length: Int): Int {
        var off = 0
        while (off < length) {
            val read = input.read(buf, off, length - off)
            if (read < 0) break
            off += read
        }
        return off
    }

    private fun skipFully(input: InputStream, count: Long): Boolean {
        var left = count
        if (left <= 0) return true
        val buf = ByteArray(8_192)
        while (left > 0) {
            val skipped = input.skip(left)
            if (skipped > 0) {
                left -= skipped
                continue
            }
            val read = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (read < 0) return false
            left -= read
        }
        return true
    }
}
