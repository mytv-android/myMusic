package com.github.mytv.music

import com.github.mytv.music.aggregate.CurrentQualityResolver
import com.github.mytv.music.aggregate.QualityPickerState
import com.github.mytv.music.aggregate.TrackMatcher
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.data.MusicRepository
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.native.AudioQuality
import com.github.mytv.music.data.native.AudioQualityOption
import com.github.mytv.music.data.native.MeasuredStream
import com.github.mytv.music.data.native.PlayableStream
import com.github.mytv.music.data.native.StreamMeter
import com.github.mytv.music.playback.ActualAudioFormat
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CurrentQualityResolverTest {
    private class FakeRepository(
        private val options: List<AudioQualityOption>,
        private val streams: Map<AudioQuality, PlayableStream>,
        private val delays: Map<AudioQuality, Long> = emptyMap(),
    ) : MusicRepository() {
        val probed = mutableListOf<AudioQuality>()
        val prepared = mutableListOf<AudioQuality>()

        override suspend fun availableQualityOptions(provider: String, cookie: String): List<AudioQualityOption> {
            assertEquals("netease", provider)
            return options
        }

        override suspend fun probeStream(
            song: Song,
            cookie: String,
            workDir: File,
            quality: AudioQuality,
        ): PlayableStream {
            assertEquals("netease", song.source)
            probed += quality
            delays[quality]?.let { delay(it) }
            return streams[quality] ?: throw IllegalStateException("unavailable")
        }

        override suspend fun playableStream(
            song: Song,
            cookie: String,
            workDir: File,
            quality: AudioQuality,
        ): PlayableStream {
            assertEquals("netease", song.source)
            assertEquals("", song.url)
            prepared += quality
            val stream = streams[quality] ?: throw IllegalStateException("unavailable")
            return stream.copy(url = "prepared-${quality.id}")
        }
    }

    private fun song(bitrate: Int = 320, ext: String = "mp3", url: String = "default-url") = Song(
        id = "song-1",
        name = "测试歌曲",
        artist = "测试歌手",
        source = "netease",
        bitrate = bitrate,
        ext = ext,
        url = url,
    )

    private fun source(song: Song = song()) = TrackSource("netease", "网易云音乐", song)

    private fun track(source: TrackSource) = TrackMatcher.singleSource(source.song, source.providerName, source.providerId)

    private class FakeMeter(private val measured: MeasuredStream?) : StreamMeter {
        override suspend fun measure(url: String, durationSeconds: Int): MeasuredStream? = measured
    }

    private fun resolver(
        repository: MusicRepository,
        timeoutMs: Long = 1_000L,
        meter: StreamMeter? = null,
    ) = CurrentQualityResolver(
        repository = repository,
        cookies = { emptyMap() },
        workDir = { File(".") },
        timeoutMs = timeoutMs,
        clock = { 1_000L },
        meter = meter,
    )

    @Test
    fun onlySuccessfulStreamsAreListedAndProbingDoesNotPrepareAudio() = runBlocking {
        val repository = FakeRepository(
            options = listOf(
                AudioQualityOption(AudioQuality.Master, "超清母带"),
                AudioQualityOption(AudioQuality.Lossless, "无损音质"),
                AudioQualityOption(AudioQuality.High, "高品质 320k"),
                AudioQualityOption(AudioQuality.Standard, "标准音质"),
            ),
            streams = mapOf(
                AudioQuality.Lossless to PlayableStream("lossless-url", ext = "flac", bitrate = 900, level = "lossless"),
                AudioQuality.High to PlayableStream("high-url", ext = "mp3", bitrate = 320, level = "high"),
                AudioQuality.Standard to PlayableStream(""),
            ),
        )
        val source = source()
        val default = resolver(repository).defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val options = resolver(repository).resolve(track(source), source, default, allowPreview = false)

        assertEquals(listOf(AudioQuality.Lossless, AudioQuality.High), options.map { it.actual })
        assertEquals(setOf(AudioQuality.Master, AudioQuality.Lossless, AudioQuality.High, AudioQuality.Standard), repository.probed.toSet())
        assertTrue(repository.prepared.isEmpty())
        assertEquals("default-url", options.single { it.isDefault }.stream.url)
    }

    @Test
    fun actualLevelWinsOverFlacBitrateGuess() {
        val source = source(song(bitrate = 1411, ext = "flac")).copy(actualQuality = "lossless")
        val default = resolver(FakeRepository(emptyList(), emptyMap()))
            .defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        assertEquals(AudioQuality.Lossless, default.actual)
        assertEquals("无损音质", default.label)
    }

    @Test
    fun decodedFormatWinsOverSongMetadata() {
        // 洛雪源的歌曲元数据常标成 flac/高码率，真正在放的却是 128k MP3：
        // 面板的“默认/当前”必须按播放器解出来的格式算，不能按元数据猜成 Hi-Res。
        val source = source(song(bitrate = 1411, ext = "flac"))
        val decoded = ActualAudioFormat("netease:song-1", "MP3", 128, 44_100, 2)
        val default = resolver(FakeRepository(emptyList(), emptyMap()))
            .defaultOption(source, source.song, AudioQuality.Auto, preview = false, decoded)
        assertEquals(AudioQuality.Standard, default.actual)
        assertEquals("标准音质", default.label)
        assertEquals("mp3", default.stream.ext)
        assertEquals(128, default.stream.bitrate)
    }

    @Test
    fun defaultStreamMergesWithTheSameActualQuality() = runBlocking {
        val repository = FakeRepository(
            options = listOf(AudioQualityOption(AudioQuality.Lossless, "无损音质")),
            streams = mapOf(
                AudioQuality.Lossless to PlayableStream("another-lossless-url", ext = "flac", bitrate = 950, level = "lossless"),
            ),
        )
        val source = source(song(bitrate = 900, ext = "flac"))
        val default = resolver(repository).defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val options = resolver(repository).resolve(track(source), source, default, allowPreview = false)

        assertEquals(1, options.size)
        assertTrue(options[0].isDefault)
        assertEquals("default-url", options[0].stream.url)
        assertEquals("无损音质", options[0].label)
        assertEquals(AudioQuality.Lossless, options[0].requested)
    }

    @Test
    fun silentlyDowngradedCandidateIsOmitted() = runBlocking {
        val repository = FakeRepository(
            options = listOf(AudioQualityOption(AudioQuality.Lossless, "无损音质")),
            streams = mapOf(
                AudioQuality.Lossless to PlayableStream("actually-high", ext = "mp3", bitrate = 320, level = "high"),
            ),
        )
        val source = source()
        val default = resolver(repository).defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val options = resolver(repository).resolve(track(source), source, default, allowPreview = false)

        assertEquals(listOf(default), options)
    }

    @Test
    fun previewCandidateRequiresPreviewPermission() = runBlocking {
        val repository = FakeRepository(
            options = listOf(AudioQualityOption(AudioQuality.Preview, "试听片段")),
            streams = mapOf(AudioQuality.Preview to PlayableStream("preview", level = "preview", preview = true)),
        )
        val source = source()
        val default = resolver(repository).defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val hidden = resolver(repository).resolve(track(source), source, default, allowPreview = false)
        val shown = resolver(repository).resolve(track(source), source, default, allowPreview = true)

        assertEquals(listOf(default), hidden)
        assertTrue(shown.any { it.actual == AudioQuality.Preview })
    }

    @Test
    fun timeoutKeepsAlreadyResolvedStreams() = runBlocking {
        val repository = FakeRepository(
            options = listOf(
                AudioQualityOption(AudioQuality.Lossless, "无损音质"),
                AudioQualityOption(AudioQuality.High, "高品质"),
            ),
            streams = mapOf(
                AudioQuality.Lossless to PlayableStream("slow", ext = "flac", level = "lossless"),
                AudioQuality.High to PlayableStream("fast", ext = "mp3", level = "high"),
            ),
            delays = mapOf(AudioQuality.Lossless to 5_000L),
        )
        val source = source(song(bitrate = 128))
        val resolver = resolver(repository, timeoutMs = 60L)
        val default = resolver.defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val options = resolver.resolve(track(source), source, default, allowPreview = false)

        assertTrue(options.any { !it.isDefault && it.actual == AudioQuality.High })
        assertFalse(options.any { !it.isDefault && it.actual == AudioQuality.Lossless })
    }

    @Test
    fun prepareUsesTheSameSourceAndRequestedQuality() = runBlocking {
        val repository = FakeRepository(
            options = listOf(AudioQualityOption(AudioQuality.High, "高品质")),
            streams = mapOf(AudioQuality.High to PlayableStream("probe", ext = "mp3", bitrate = 320, level = "high")),
        )
        val source = source(song(bitrate = 128))
        val resolver = resolver(repository)
        val default = resolver.defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val option = resolver.resolve(track(source), source, default, allowPreview = false).single { !it.isDefault }
        val prepared = resolver.prepare(track(source), source, option)

        assertEquals(listOf(AudioQuality.High), repository.prepared)
        assertEquals("prepared-high", prepared.stream.url)
        assertEquals(AudioQuality.High, prepared.actual)
    }

    @Test
    fun measuredFormatReplacesClaimedFormatAndBitrate() = runBlocking {
        val repository = FakeRepository(
            options = listOf(AudioQualityOption(AudioQuality.High, "高品质")),
            streams = mapOf(
                AudioQuality.High to PlayableStream("mp3-url", ext = "mp3", bitrate = 320, level = "high"),
            ),
        )
        val source = source(song(bitrate = 128))
        val default = resolver(repository).defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val options = resolver(repository, meter = FakeMeter(MeasuredStream("m4a", 312)))

        val row = options.resolve(track(source), source, default, allowPreview = false)
            .single { !it.isDefault }

        assertEquals(AudioQuality.High, row.actual)
        assertEquals("m4a", row.stream.ext)
        assertEquals(312, row.stream.bitrate)
        assertEquals("高品质", row.label)
    }

    @Test
    fun measuredLossyFileIsNotListedAsLossless() = runBlocking {
        // 洛雪脚本对无损请求回了 256k m4a：实测出来是有损，这一行必须消失，不能继续冒充无损
        val repository = FakeRepository(
            options = listOf(AudioQualityOption(AudioQuality.Lossless, "无损音质")),
            streams = mapOf(
                AudioQuality.Lossless to PlayableStream("fake-lossless", ext = "flac", bitrate = 1411, level = "lossless"),
            ),
        )
        val source = source()
        val default = resolver(repository).defaultOption(source, source.song, AudioQuality.Auto, preview = false)
        val options = resolver(repository, meter = FakeMeter(MeasuredStream("m4a", 256)))

        assertEquals(listOf(default), options.resolve(track(source), source, default, allowPreview = false))
    }

    @Test
    fun pickerStateRejectsAnotherPlaybackSnapshot() {
        val picker = QualityPickerState(queueId = 3, mediaId = "song-a", sourceKey = "netease:a")
        assertTrue(picker.matches(3, "song-a", "netease:a"))
        assertFalse(picker.matches(4, "song-a", "netease:a"))
        assertFalse(picker.matches(3, "song-b", "netease:a"))
        assertFalse(picker.matches(3, "song-a", "netease:b"))
    }
}
