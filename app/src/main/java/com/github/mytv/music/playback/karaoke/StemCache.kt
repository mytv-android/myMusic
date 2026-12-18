package com.github.mytv.music.playback.karaoke

import android.content.Context
import com.github.mytv.music.data.Song
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/**
 * 伴奏缓存：`files/karaoke/stems/<哈希>.<来源>.acc.vox` 是立体声伴奏轨，`.voc.vox` 是单声道干净人声
 * （提参考音高用，直接放的伴奏版没有），`<哈希>.<来源>.txt` 记歌名、歌手和手动选的那一版（设置页列表用）。
 * 都已经换算到原曲的时间线上。来源：`inst` 对上了的平台伴奏版，`dir` 对不上、直接放的伴奏版，`sep` 本机分离。
 * 按最近使用淘汰，总量不超过设置里的上限。
 */
object StemCache {
    data class Entry(val file: File, val title: String, val artist: String, val kind: AccompanimentSource, val bytes: Long)

    private const val INSTRUMENTAL = "inst"
    private const val DIRECT = "dir"
    private const val SEPARATED = "sep"
    private const val ACCOMPANIMENT = ".acc.vox"
    private const val VOCAL = ".voc.vox"

    @Volatile
    private var migrated = false

    private fun dir(context: Context): File {
        val dir = File(context.filesDir, "karaoke/stems").apply { mkdirs() }
        if (!migrated) migrate(dir)
        return dir
    }

    /**
     * 老缓存：`.inst.vox` / `.sep.vox` 是单声道人声轨（原曲减它的老做法），没法当伴奏放，删掉重做；
     * `.dir.vox` 本来就是立体声伴奏版，改名留下。
     */
    @Synchronized
    private fun migrate(dir: File) {
        if (migrated) return
        dir.listFiles()?.forEach { file ->
            val name = file.name
            val parts = name.split('.')
            if (parts.size != 3 || parts[2] != "vox") return@forEach
            when (parts[1]) {
                DIRECT -> file.renameTo(File(dir, "${parts[0]}.$DIRECT$ACCOMPANIMENT"))
                INSTRUMENTAL, SEPARATED -> {
                    file.delete()
                    File(dir, "${parts[0]}.${parts[1]}.txt").delete()
                }
            }
        }
        migrated = true
    }

    private fun key(mediaId: String): String =
        MessageDigest.getInstance("SHA-1").digest(mediaId.toByteArray()).joinToString("") { "%02x".format(it) }.take(24)

    private fun base(context: Context, mediaId: String, kind: String) = File(dir(context), "${key(mediaId)}.$kind")

    private fun accFile(base: File) = File(base.path + ACCOMPANIMENT)

    private fun vocalFile(base: File) = File(base.path + VOCAL)

    private fun metaFile(base: File) = File(base.path + ".txt")

    /** 一个伴奏轨文件对应的基础名（去掉 `.acc.vox`）。 */
    private fun baseOf(acc: File) = File(acc.path.removeSuffix(ACCOMPANIMENT))

    private fun kindOf(name: String) = name.substringAfter('.').substringBefore('.')

    /**
     * 先直接放的伴奏版（只跟得上时间线的、手动选了直接放的），再对上了的平台伴奏版，最后本机分离。
     * 直接放的没有自己的人声轨：本机分离过就借分离出的人声当参考音高。
     */
    fun open(context: Context, mediaId: String): Pair<Accompaniment, AccompanimentSource>? {
        for ((name, kind) in listOf(
            DIRECT to AccompanimentSource.Instrumental,
            INSTRUMENTAL to AccompanimentSource.Instrumental,
            SEPARATED to AccompanimentSource.Stem,
        )) {
            val base = base(context, mediaId, name)
            val acc = accFile(base)
            if (!acc.exists()) continue
            val now = System.currentTimeMillis()
            acc.setLastModified(now)
            vocalFile(base).takeIf { it.exists() }?.setLastModified(now)
            val track = StemTrack.open(mediaId, acc) ?: continue
            val vocalBase = if (name == DIRECT) base(context, mediaId, SEPARATED) else base
            val vocal = vocalFile(vocalBase).takeIf { it.exists() }?.let { StemTrack.open(mediaId, it) }
            return Accompaniment(track, vocal, aligned = name != DIRECT) to kind
        }
        return null
    }

    fun has(context: Context, mediaId: String): Boolean =
        listOf(INSTRUMENTAL, SEPARATED, DIRECT).any { accFile(base(context, mediaId, it)).exists() }

    fun hasSeparated(context: Context, mediaId: String): Boolean = accFile(base(context, mediaId, SEPARATED)).exists()

    /** 有逐样本对上的平台伴奏版（带自己的人声轨）。 */
    fun hasAligned(context: Context, mediaId: String): Boolean = accFile(base(context, mediaId, INSTRUMENTAL)).exists()

    /** 这首手动选过的伴奏版（[Song.key]），没手动选过是 null。 */
    fun pickedKey(context: Context, mediaId: String): String? = listOf(DIRECT, INSTRUMENTAL).firstNotNullOfOrNull { name ->
        val base = base(context, mediaId, name)
        if (!accFile(base).exists()) return@firstNotNullOfOrNull null
        metaFile(base).takeIf { it.exists() }?.readLines()?.getOrNull(2)?.removePrefix("pick:")?.takeIf { it.isNotBlank() }
    }

    /** 清掉这首的平台伴奏版（自动找的、手动选的、直接放的都算），本机分离的留着。 */
    fun deleteInstrumental(context: Context, mediaId: String) {
        deleteBase(base(context, mediaId, INSTRUMENTAL))
        deleteBase(base(context, mediaId, DIRECT))
    }

    fun deleteDirect(context: Context, mediaId: String) {
        deleteBase(base(context, mediaId, DIRECT))
    }

    private fun deleteBase(base: File) {
        accFile(base).delete()
        vocalFile(base).delete()
        // 人声轨提好的参考音高（PitchReference 的缓存）跟着人声轨走
        File(base.path + ".voc.notes").delete()
        metaFile(base).delete()
    }

    /**
     * [pick] 是手动选的那一版，记进 `.txt` 第三行。[withVocal] 为 false 时只写伴奏轨。
     * [direct]：只跟得上时间线的平台伴奏版，存成直接放的那份（没有人声轨），写完替掉这首对上了的那份。
     */
    fun writer(
        context: Context,
        mediaId: String,
        kind: AccompanimentSource,
        song: Song?,
        pick: String? = null,
        withVocal: Boolean = true,
        direct: Boolean = false,
    ): Writer {
        val name = when {
            kind == AccompanimentSource.Stem -> SEPARATED
            direct -> DIRECT
            else -> INSTRUMENTAL
        }
        return Writer(context, mediaId, base(context, mediaId, name), song, pick, withVocal && !direct, aligned = !direct)
    }

    /**
     * 直接放的伴奏版：把解好的 16 位立体声 PCM 原样包上文件头存进缓存（替掉这首的 `inst`），
     * 返回能直接挂上的伴奏。
     */
    fun writeDirect(context: Context, mediaId: String, pcm: File, sampleRate: Int, song: Song?, pick: String): Accompaniment? {
        val base = base(context, mediaId, DIRECT)
        val target = accFile(base)
        val temp = File(target.path + ".part")
        val frames = (pcm.length() / 4).toInt()
        RandomAccessFile(temp, "rw").use { raf ->
            raf.setLength(0)
            StemTrack.writeHeader(raf, sampleRate, frames, channels = 2)
            raf.seek(StemTrack.HEADER_BYTES.toLong())
            pcm.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    raf.write(buffer, 0, n)
                }
            }
        }
        target.delete()
        if (!temp.renameTo(target)) {
            temp.delete()
            return null
        }
        writeMeta(base, song, pick)
        deleteBase(base(context, mediaId, INSTRUMENTAL))
        evict(context, target)
        val track = StemTrack.open(mediaId, target) ?: return null
        val vocal = vocalFile(base(context, mediaId, SEPARATED)).takeIf { it.exists() }?.let { StemTrack.open(mediaId, it) }
        return Accompaniment(track, vocal, aligned = false)
    }

    private fun writeMeta(base: File, song: Song?, pick: String?) {
        val meta = metaFile(base)
        meta.delete()
        if (song == null && pick == null) return
        val lines = listOf(song?.name.orEmpty(), song?.artist.orEmpty()) + listOfNotNull(pick?.let { "pick:$it" })
        meta.writeText(lines.joinToString("\n"))
    }

    fun totalBytes(context: Context): Long = dir(context).listFiles()?.sumOf { it.length() } ?: 0L

    fun clear(context: Context) {
        dir(context).listFiles()?.forEach { it.delete() }
    }

    fun delete(entry: Entry) {
        deleteBase(baseOf(entry.file))
    }

    fun entries(context: Context): List<Entry> = dir(context).listFiles { file -> file.name.endsWith(ACCOMPANIMENT) }
        ?.sortedByDescending { it.lastModified() }
        ?.map { file ->
            val base = baseOf(file)
            val meta = metaFile(base).takeIf { it.exists() }?.readLines().orEmpty()
            Entry(
                file = file,
                title = meta.getOrNull(0).orEmpty().ifBlank { "未知歌曲" },
                artist = meta.getOrNull(1).orEmpty(),
                kind = if (kindOf(file.name) == SEPARATED) AccompanimentSource.Stem else AccompanimentSource.Instrumental,
                bytes = file.length() + vocalFile(base).length(),
            )
        }
        .orEmpty()

    private fun evict(context: Context, keep: File) {
        val limit = KaraokePrefs.state.value.stemCacheMb * 1024L * 1024L
        val dir = dir(context)
        val files = dir.listFiles { file -> file.name.endsWith(ACCOMPANIMENT) }?.sortedBy { it.lastModified() } ?: return
        var total = dir.listFiles()?.sumOf { it.length() } ?: 0L
        for (file in files) {
            if (total <= limit) break
            if (file == keep) continue
            val base = baseOf(file)
            total -= file.length() + vocalFile(base).length()
            deleteBase(base)
        }
    }

    /** 一边写立体声伴奏轨、一边写单声道人声（可选），写完一起换上。 */
    class Writer internal constructor(
        private val context: Context,
        private val mediaId: String,
        private val base: File,
        private val song: Song?,
        private val pick: String?,
        withVocal: Boolean,
        private val aligned: Boolean,
    ) {
        private val accTemp = File(accFile(base).path + ".part")
        private val vocalTemp = if (withVocal) File(vocalFile(base).path + ".part") else null
        private val acc = open(accTemp)
        private val vocal = vocalTemp?.let { open(it) }
        private var bytes = ByteArray(0)
        private var frames = 0

        private fun open(file: File) = RandomAccessFile(file, "rw").apply {
            setLength(0)
            seek(StemTrack.HEADER_BYTES.toLong())
        }

        /** [vocal] 为 null 时人声那条写静音（只在建 writer 时要了人声才写）。 */
        fun write(left: FloatArray, right: FloatArray, vocalSamples: FloatArray?, count: Int) {
            if (bytes.size < count * 4) bytes = ByteArray(count * 4)
            for (i in 0 until count) {
                put(i * 4, left[i])
                put(i * 4 + 2, right[i])
            }
            acc.write(bytes, 0, count * 4)
            if (vocal != null) {
                for (i in 0 until count) put(i * 2, vocalSamples?.get(i) ?: 0f)
                vocal.write(bytes, 0, count * 2)
            }
            frames += count
        }

        private fun put(at: Int, sample: Float) {
            val v = (sample * 32767f).toInt().coerceIn(-32768, 32767)
            bytes[at] = v.toByte()
            bytes[at + 1] = (v shr 8).toByte()
        }

        fun finish(sampleRate: Int): Accompaniment? {
            StemTrack.writeHeader(acc, sampleRate, frames, channels = 2)
            acc.close()
            vocal?.let {
                StemTrack.writeHeader(it, sampleRate, frames, channels = 1)
                it.close()
            }
            val accTarget = accFile(base)
            val vocalTarget = vocalFile(base)
            accTarget.delete()
            vocalTarget.delete()
            if (!accTemp.renameTo(accTarget) || (vocalTemp != null && !vocalTemp.renameTo(vocalTarget))) {
                abort()
                deleteBase(base)
                return null
            }
            writeMeta(base, song, pick)
            // 平台伴奏版只留一份：对上了的和直接放的互相替掉
            when (kindOf(base.name)) {
                DIRECT -> deleteBase(base(context, mediaId, INSTRUMENTAL))
                INSTRUMENTAL -> deleteBase(base(context, mediaId, DIRECT))
            }
            evict(context, accTarget)
            val track = StemTrack.open(mediaId, accTarget) ?: return null
            val voice = vocalTemp?.let { StemTrack.open(mediaId, vocalTarget) }
                ?: if (!aligned) vocalFile(base(context, mediaId, SEPARATED)).takeIf { it.exists() }?.let { StemTrack.open(mediaId, it) } else null
            return Accompaniment(track, voice, aligned)
        }

        fun abort() {
            runCatching { acc.close() }
            runCatching { vocal?.close() }
            accTemp.delete()
            vocalTemp?.delete()
        }
    }
}
