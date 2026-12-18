package com.github.mytv.music.playback.karaoke

import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.playlist.PlaylistSongHit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

/** 手动选伴奏：放宽的对齐窗口、重采样、立体声伴奏版轨、结果排序。 */
class InstrumentalPickTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `manual window aligns an instrumental whose intro was trimmed`() {
        val rate = 16_000
        val n = rate * 40
        val random = Random(11)
        // 伴奏：每半秒一个随机响度的噪声，包络只在真实偏移处对得上
        val levels = FloatArray(n / (rate / 2) + 1) { 0.2f + random.nextFloat() }
        val instrumental = FloatArray(n) { (random.nextFloat() - 0.5f) * 0.4f * levels[it / (rate / 2)] }
        // 原曲比伴奏版多 9 秒前奏
        val offset = rate * 9
        val vocal = FloatArray(n) { (0.08 * sin(2 * PI * 440.0 * it / rate)).toFloat() }
        val original = FloatArray(n) { i ->
            val j = i - offset
            (if (j in 0 until n) 0.8f * instrumental[j] else (random.nextFloat() - 0.5f) * 0.2f) + vocal[i]
        }
        PcmFile(write(original), rate).use { a ->
            PcmFile(write(instrumental), rate).use { b ->
                // 自动查找的 2 秒窗口找不到
                assertEquals(null, InstrumentalAlign.align(a, b))
                val result = InstrumentalAlign.align(a, b, InstrumentalAlign.MANUAL_OFFSET_SECONDS)
                assertNotNull(result)
                assertEquals(offset.toDouble(), result!!.offset, 1.0)
                assertEquals(0.8f, result.gain, 0.05f)
            }
        }
    }

    @Test
    fun `resampling keeps the timing`() {
        val from = 48_000
        val to = 44_100
        val n = from * 2
        val tone = FloatArray(n) { (0.5 * sin(2 * PI * 250.0 * it / from)).toFloat() }
        val target = temp.newFile()
        PcmFile(write(tone), from).use { it.resampleTo(to, target) }
        PcmFile(target, to).use { out ->
            assertEquals((n.toLong() * to / from).toDouble(), out.frames.toDouble(), 2.0)
            val left = FloatArray(1000)
            val right = FloatArray(1000)
            out.readStereo((to / 2).toLong(), 1000, left, right)
            for (i in 0 until 1000) {
                val expected = (0.5 * sin(2 * PI * 250.0 * (to / 2 + i) / to)).toFloat()
                assertEquals(expected, left[i], 2e-3f)
                assertEquals(expected, right[i], 2e-3f)
            }
        }
    }

    @Test
    fun `stereo accompaniment track keeps both channels and survives the file round trip`() {
        val file = temp.newFile()
        val frames = 100
        RandomAccessFile(file, "rw").use { raf ->
            StemTrack.writeHeader(raf, 10, frames, channels = 2)
            raf.seek(StemTrack.HEADER_BYTES.toLong())
            val pcm = ByteBuffer.allocate(frames * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (i in 0 until frames) {
                pcm.putShort((i * 100).toShort())
                pcm.putShort((-i * 100).toShort())
            }
            raf.write(pcm.array())
        }
        val track = StemTrack.open("m", file)
        assertNotNull(track)
        track!!
        assertEquals(2, track.channels)
        assertEquals(frames, track.frames)
        assertEquals(1000f / 32768f, track.sampleAt(1.0, 0), 1e-5f)
        assertEquals(-1000f / 32768f, track.sampleAt(1.0, 1), 1e-5f)
        // 帧中间线性插值
        assertEquals(1050f / 32768f, track.sampleAt(1.05, 0), 1e-5f)
        track.close()
        // 单声道照旧
        val mono = StemTrack.ofSamples("m", 10, shortArrayOf(0, 16384, 32767))
        assertEquals(1, mono.channels)
        assertEquals(3, mono.frames)
    }

    @Test
    fun `net results drop the group the playing song belongs to`() {
        val song = Song(id = "1", name = "晴天 (Live)", artist = "周杰伦", duration = 249, source = "kuwo")
        fun group(id: String, title: String, vararg songs: Song) = CanonicalTrack(
            id = id,
            title = title,
            artists = listOf("周杰伦"),
            album = "",
            durationSec = 249,
            version = VersionKind.Unknown,
            cover = "",
            sources = songs.map { TrackSource(it.source, it.source, it) },
        )
        val self = group("self", "晴天 (Live)", song, song.copy(id = "2", source = "netease"))
        val ktv = Song(id = "3", name = "晴天 (KTV版伴奏)", artist = "周杰伦", duration = 270, source = "kugou")
        val rows = KaraokeSources.netRows(song, listOf(self, group("ktv", ktv.name, ktv)))
        // 同一录音在别的平台的那几份也是原唱，不能当伴奏
        assertEquals(listOf("n:ktv"), rows.map { it.key })
        assertTrue(rows.single().accompaniment)
    }

    @Test
    fun `results put recognised instrumentals first then sort by duration gap`() {
        val song = Song(id = "1", name = "晚风信笺", artist = "林间", duration = 228, source = "qq")
        val live = Song(id = "2", name = "晚风信笺 (Live)", artist = "林间", duration = 245, source = "qq")
        val piano = Song(id = "3", name = "晚风信笺 (钢琴伴奏版)", artist = "白键", duration = 200, source = "netease")
        val unknown = Song(id = "4", name = "晚风信笺 伴奏", artist = "伴奏小站", duration = 0, source = "kuwo")
        val close = Song(id = "5", name = "晚风信笺 (KTV 版)", artist = "K 歌之王", duration = 226, source = "kuwo")
        val auto = Song(id = "6", name = "晚风信笺 (伴奏)", artist = "林间", duration = 229, source = "kugou")
        val other = Song(id = "7", name = "又见晚风信笺 (伴奏)", artist = "路人", duration = 228, source = "netease")
        val rows = KaraokeSources.mineRows(song, listOf(live, piano, other, unknown, close, auto).map { PlaylistSongHit(it, listOf("K 歌")) })
        val ranked = KaraokeSources.rank(song, rows)
        // 伴奏版：同名同歌手的在前，再是同名的按时长差（时长未知的最后），别的歌最后；钢琴伴奏版是改编，归其它版本
        assertEquals(listOf(auto, close, unknown, other).map { it.key }, ranked.filter { it.accompaniment }.map { it.candidates.single().key })
        assertEquals(listOf(live, piano).map { it.key }, ranked.filterNot { it.accompaniment }.map { it.candidates.single().key })
        assertEquals(listOf("K 歌"), ranked.first().lists)
    }

    @Test
    fun `accompaniment titles exclude arrangements`() {
        listOf(
            "晴天 (伴奏)", "晴天 打分伴奏", "晴天(和声伴奏)", "晴天 KTV版伴奏", "Sunny Day (Instrumental)",
            "Sunny Day (Inst.)", "Sunny Day - Off Vocal", "晴天 (Karaoke Version)", "晴天 KTV 版",
        ).forEach { assertTrue(it, KaraokeSources.isAccompanimentTitle(it)) }
        listOf(
            "晴天", "晴天 (钢琴伴奏)", "晴天 (Live 伴奏)", "晴天 纯音乐", "晴天 (DJ 伴奏)", "晴天 女声版伴奏",
            "Institute", "晴天 (Remix)",
        ).forEach { assertFalse(it, KaraokeSources.isAccompanimentTitle(it)) }
    }

    @Test
    fun `my playlists skip the song itself`() {
        val song = Song(id = "1", name = "晴天", artist = "周杰伦", duration = 269, source = "kugou")
        val rows = KaraokeSources.mineRows(song, listOf(PlaylistSongHit(song, listOf("我的收藏"))))
        assertTrue(rows.isEmpty())
    }

    private fun write(mono: FloatArray): File {
        val file = temp.newFile()
        val buffer = ByteBuffer.allocate(mono.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (v in mono) {
            val s = (v * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            buffer.putShort(s)
            buffer.putShort(s)
        }
        file.writeBytes(buffer.array())
        return file
    }
}
