package com.github.mytv.music.ui.karaoke

import android.content.Context
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.github.mytv.music.data.Song
import com.github.mytv.music.playback.karaoke.MicEngine
import com.github.mytv.music.playback.karaoke.ReverbPreset
import com.github.mytv.music.playback.karaoke.Scorer
import com.github.mytv.music.playback.karaoke.Take
import com.github.mytv.music.playback.karaoke.TakeRecorder
import com.github.mytv.music.playback.karaoke.TakeStore
import com.github.mytv.music.playback.karaoke.VoiceMonitor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** 耳返开不了 / 被关掉时弹的对话框。 */
internal enum class MonitorNotice { Bluetooth, Speaker, Unsupported, TooSlow }

/**
 * K 歌页的话筒分路：同一份 48kHz 样本给耳返和录音。录音开关跨歌保留，每首歌一个 [TakeRecorder]。
 * 话筒线程读 [recorder]、[alignMs]，界面线程改。
 */
@Stable
internal class StageAudio(private val context: Context, private val clock: SongClock) {
    val monitor = VoiceMonitor()

    /** 录音开关：开着时每首歌都录。 */
    var recordOn by mutableStateOf(false)
    var monitorLatency by mutableIntStateOf(0)
    var measuring by mutableStateOf(false)
    var notice by mutableStateOf<MonitorNotice?>(null)

    /** 耳返因为延迟太高被关掉时的实测值。 */
    var noticeLatency = 0

    @Volatile
    private var recorder: TakeRecorder? = null

    /** 人声对齐（毫秒）：录音按它把干声往前挪。 */
    @Volatile
    var alignMs = 0

    val listener = MicEngine.Listener { samples, count, atNanos ->
        monitor.onSamples(samples, count)
        val target = recorder ?: return@Listener
        // atNanos 是这一段最后一个样本读出来的时刻
        val firstNanos = atNanos - count * 1_000_000_000L / MicEngine.SAMPLE_RATE
        val songMs = if (clock.playing) clock.at(firstNanos) - alignMs else null
        target.onSamples(samples, count, songMs)
    }

    /** 给这首歌开一个录音；已经开着就不动。 */
    fun startRecorder(): Boolean {
        if (recorder != null) return true
        val created = TakeRecorder(context)
        if (!created.start()) {
            created.release()
            return false
        }
        recorder = created
        return true
    }

    /** 取走这首的录音（之后不再收样本），交给 [saveTake] 或 [TakeRecorder.release]。 */
    fun detach(): TakeRecorder? = recorder.also { recorder = null }

    val recordedMs: Long get() = recorder?.recordedMs ?: 0
}

/** 存一条录音要的这首歌的信息（换歌前从会话里取好）。 */
internal class TakeInfo(
    val song: Song,
    val keyShift: Int,
    val alignMs: Int,
    val session: KaraokeSession,
    val reverb: ReverbPreset,
)

internal fun KaraokeSession.takeInfo(song: Song, alignMs: Int, reverb: ReverbPreset) =
    TakeInfo(song, keyShift, alignMs, this, reverb)

/**
 * 写完录音、存一条 [Take]：伴奏按伴奏重做（人声比例 0），对唱时对方的句子留原唱。太短（不到 5 秒）返回 null。
 */
internal suspend fun saveTake(context: Context, recorder: TakeRecorder, info: TakeInfo): Take? {
    val ok = recorder.finish()
    recorder.release()
    if (!ok) return null
    val session = info.session
    val partner = session.lines.filter { !it.own }
    val take = Take(
        id = recorder.id,
        song = info.song,
        createdAt = System.currentTimeMillis(),
        durationMs = recorder.recordedMs,
        songStartMs = recorder.songStartMs,
        vocalPercent = 0,
        keyShift = info.keyShift,
        alignMs = info.alignMs,
        accompaniment = session.accompaniment,
        total = session.total,
        grade = session.total?.let(Scorer::grade),
        keepStarts = partner.map { it.startMs },
        keepEnds = partner.map { it.endMs },
        reverb = info.reverb,
    )
    TakeStore.save(context, take)
    return take
}

/** 离开页面以后还要做完的保存。 */
internal val TakeSaver = CoroutineScope(SupervisorJob() + Dispatchers.Default)

/** 结算页要的东西：分数、每句分、唱得最好的一句、录音。 */
internal class StageResult(
    val song: Song,
    val total: Int?,
    val summary: ScoreSummary?,
    val lineScores: List<Int>,
    val bestLine: String?,
    val bestScore: Int,
    val take: Take?,
    /** 换歌时出的结算：下一首已经切过去、暂停着。 */
    val next: Song?,
) {
    val grade: String? get() = total?.let(Scorer::grade)

    companion object {
        fun of(song: Song, session: KaraokeSession, take: Take?, next: Song?): StageResult? {
            val scores = session.scores
            if (scores.isEmpty() && take == null) return null
            // 一句都没唱上分时不点名「唱得最好的一句」
            val best = scores.filter { it.score > 0 }.maxByOrNull { it.score }
            val bestLine = best?.let { session.lines.getOrNull(it.line)?.text }
            return StageResult(
                song = song,
                total = session.total,
                summary = session.summary,
                lineScores = scores.map { it.score },
                bestLine = bestLine,
                bestScore = best?.score ?: 0,
                take = take,
                next = next,
            )
        }
    }
}
