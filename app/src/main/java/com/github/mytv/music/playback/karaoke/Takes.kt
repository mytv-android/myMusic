package com.github.mytv.music.playback.karaoke

import android.content.Context
import com.github.mytv.music.AppLog
import com.github.mytv.music.data.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID
import java.util.concurrent.Executors

/**
 * 一条 K 歌录音：干声（话筒原始信号，48kHz 单声道 AAC）在 `files/karaoke/takes/<id>.m4a`，
 * 这份参数在旁边的 `.json`。伴奏不录，合成时按这些参数从原曲重新做（见 [TakeMixer]）。
 */
@Serializable
data class Take(
    val id: String,
    val song: Song,
    val createdAt: Long,
    val durationMs: Long,
    /** 干声第一个样本对应的歌曲时间（已扣掉录的时候的人声对齐）。 */
    val songStartMs: Long,
    val vocalPercent: Int,
    val keyShift: Int,
    val alignMs: Int,
    val accompaniment: AccompanimentSource? = null,
    val total: Int? = null,
    val grade: String? = null,
    /** 对唱时对方的句子（歌曲时间）：合成时这几段伴奏留原唱。 */
    val keepStarts: List<Long> = emptyList(),
    val keepEnds: List<Long> = emptyList(),
    // 「调好再保存」改的几项
    val voiceGain: Float = 1f,
    val musicGain: Float = 1f,
    val nudgeMs: Int = 0,
    val reverb: ReverbPreset = ReverbPreset.Ktv,
    /** 已经保存到音乐的文件名；没存过是空串。 */
    val exported: String = "",
)

object TakeStore {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = true }
    private val mutable = MutableStateFlow<List<Take>>(emptyList())

    /** 所有录音，新的在前。 */
    val takes: StateFlow<List<Take>> = mutable.asStateFlow()

    fun dir(context: Context): File = File(context.filesDir, "karaoke/takes").apply { mkdirs() }

    fun audio(context: Context, id: String): File = File(dir(context), "$id.m4a")

    suspend fun refresh(context: Context) = withContext(Dispatchers.IO) {
        mutable.value = dir(context).listFiles { file -> file.name.endsWith(".json") }
            .orEmpty()
            .mapNotNull { file -> runCatching { json.decodeFromString<Take>(file.readText()) }.getOrNull() }
            .filter { audio(context, it.id).isFile }
            .sortedByDescending { it.createdAt }
    }

    suspend fun save(context: Context, take: Take) = withContext(Dispatchers.IO) {
        File(dir(context), "${take.id}.json").writeText(json.encodeToString(Take.serializer(), take))
        mutable.value = (listOf(take) + mutable.value.filterNot { it.id == take.id }).sortedByDescending { it.createdAt }
    }

    suspend fun delete(context: Context, take: Take) = withContext(Dispatchers.IO) {
        File(dir(context), "${take.id}.json").delete()
        audio(context, take.id).delete()
        mutable.value = mutable.value.filterNot { it.id == take.id }
    }
}

/**
 * 录干声：话筒线程把样本交给 [onSamples]，这里拷一份交给单独的编码线程，不卡话筒。
 * 只在播放中录（暂停时丢掉样本，录音和歌曲时间保持对齐）；第一段样本的歌曲时间记成 [songStartMs]。
 */
class TakeRecorder(private val context: Context) {
    private val encoder = Executors.newSingleThreadExecutor { Thread(it, "karaoke-take") }
    private var writer: AacWriter? = null
    private var file: File? = null

    /** 录到的第一个样本的歌曲时间；还没录到是 -1。 */
    @Volatile
    var songStartMs = -1L
        private set

    @Volatile
    var recording = false
        private set

    @Volatile
    private var recordedFrames = 0L

    val recordedMs: Long get() = recordedFrames * 1000 / MicEngine.SAMPLE_RATE

    val id: String = UUID.randomUUID().toString()

    fun start(): Boolean {
        if (recording) return true
        val target = TakeStore.audio(context, id)
        val created = runCatching { AacWriter(target, MicEngine.SAMPLE_RATE, 1, BITRATE) }
            .onFailure { AppLog.w("Karaoke", "录音编码器打不开：${it.message}") }
            .getOrNull() ?: return false
        writer = created
        file = target
        recordedFrames = 0
        songStartMs = -1
        recording = true
        return true
    }

    /** 话筒线程：[songMs] 是这段第一个样本的歌曲时间；不在播放时传 null（丢掉）。 */
    fun onSamples(samples: ShortArray, count: Int, songMs: Long?) {
        if (!recording || songMs == null) return
        if (songStartMs < 0) songStartMs = songMs
        recordedFrames += count
        val copy = samples.copyOf(count)
        val target = writer ?: return
        encoder.execute { runCatching { target.write(copy, copy.size) } }
    }

    /** 停下并写完文件；录得太短（不到 5 秒）或没录到返回 false 并删掉。 */
    suspend fun finish(): Boolean {
        if (!recording) return false
        recording = false
        val target = writer ?: return false
        writer = null
        val ok = withContext(Dispatchers.IO) {
            runCatching { encoder.submit { target.finish() }.get() }.isSuccess
        }
        if (!ok || recordedMs < MIN_MS || songStartMs < 0) {
            file?.delete()
            return false
        }
        return true
    }

    fun discard() {
        recording = false
        val target = writer
        writer = null
        val path = file
        encoder.execute {
            runCatching { target?.abort() }
            path?.delete()
        }
    }

    fun release() {
        if (recording) discard()
        encoder.shutdown()
    }

    private companion object {
        const val BITRATE = 192_000
        const val MIN_MS = 5_000L
    }
}
