package com.github.mytv.music.harness

import android.os.Build
import android.os.Process
import com.github.mytv.music.AppLog
import com.github.mytv.music.CrashReportText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

internal data class HarnessLogFilter(
    val limit: Int = 40,
    val level: String? = null,
    val tag: String? = null,
    val contains: String? = null,
    val withinMinutes: Int? = null,
    val includeHeader: Boolean = true,
)

internal data class HarnessLogEntry(
    val timestampMs: Long,
    val time: String,
    val level: String,
    val tag: String,
    val message: String,
    val pid: Int? = null,
    val tid: Int? = null,
)

internal data class HarnessLogcatResult(
    val entries: List<HarnessLogEntry> = emptyList(),
    val truncated: Boolean = false,
    val error: String? = null,
)

/** 日志解析与筛选不依赖 Android 运行时，便于单测覆盖。 */
internal object HarnessLogs {
    private const val MAX_MESSAGE_CHARS = 2_000

    private val LEVEL_ORDER = mapOf("V" to 0, "D" to 1, "I" to 2, "W" to 3, "E" to 4, "F" to 5)
    private val THREADTIME = Regex(
        """^(\d{2}-\d{2}) (\d{2}:\d{2}:\d{2}\.\d{3})\s+(\d+)\s+(\d+)\s+([VDIWEF])\s+([^:]+):\s?(.*)$"""
    )
    private val THREADTIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT)

    fun appEntries(filter: HarnessLogFilter): List<HarnessLogEntry> {
        val cutoff = filter.withinMinutes?.let { System.currentTimeMillis() - it * 60_000L }
        return AppLog.snapshot().asSequence()
            .filter { cutoff == null || it.at >= cutoff }
            .filter { passesLevel(it.level, filter.level) }
            .filter { passesTag(it.tag, filter.tag) }
            .filter { passesContains(it.message, filter.contains) }
            .toList().takeLast(filter.limit)
            .map { entry ->
                HarnessLogEntry(
                    timestampMs = entry.at,
                    time = AppLog.timeOf(entry),
                    level = entry.level,
                    tag = entry.tag,
                    message = CrashReportText.sanitize(entry.message).take(MAX_MESSAGE_CHARS),
                )
            }
            .toList()
    }

    fun parseLogcat(raw: String, filter: HarnessLogFilter, ownPid: Int): List<HarnessLogEntry> {
        val now = LocalDateTime.now()
        val cutoff = filter.withinMinutes?.let { System.currentTimeMillis() - it * 60_000L }
        return raw.lineSequence().mapNotNull { line ->
            val match = THREADTIME.matchEntire(line) ?: return@mapNotNull null
            val pid = match.groupValues[3].toIntOrNull() ?: return@mapNotNull null
            if (pid != ownPid) return@mapNotNull null
            val tid = match.groupValues[4].toIntOrNull()
            val level = match.groupValues[5]
            val tag = match.groupValues[6].trim()
            val message = CrashReportText.sanitize(match.groupValues[7]).take(MAX_MESSAGE_CHARS)
            val timestamp = parseTimestamp(match.groupValues[1], match.groupValues[2], now)
            HarnessLogEntry(
                timestampMs = timestamp,
                time = "${match.groupValues[1]} ${match.groupValues[2]}",
                level = level,
                tag = tag,
                message = message,
                pid = pid,
                tid = tid,
            )
        }
            .filter { cutoff == null || it.timestampMs >= cutoff }
            .filter { passesLevel(it.level, filter.level) }
            .filter { passesTag(it.tag, filter.tag) }
            .filter { passesContains(it.message, filter.contains) }
            .toList().takeLast(filter.limit)
    }

    private fun passesLevel(level: String, minimum: String?): Boolean =
        minimum == null || (LEVEL_ORDER[level] ?: 0) >= (LEVEL_ORDER[minimum] ?: 0)

    private fun passesTag(tag: String, expected: String?): Boolean =
        expected.isNullOrBlank() || tag.equals(expected, ignoreCase = true)

    private fun passesContains(message: String, expected: String?): Boolean =
        expected.isNullOrBlank() || message.contains(expected, ignoreCase = true)

    private fun parseTimestamp(date: String, time: String, now: LocalDateTime): Long {
        val parsed = runCatching { LocalDateTime.parse("${now.year}-$date $time", THREADTIME_FORMAT) }.getOrNull()
            ?: return 0L
        val adjusted = if (parsed.isAfter(now.plusDays(1))) parsed.minusYears(1) else parsed
        return adjusted.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
}

/** 普通应用只能读取自己的 logcat；命令参数全部由程序生成，不把模型输入交给 Shell。 */
internal object HarnessLogcatReader {
    private const val MAX_RAW_CHARS = 512 * 1024

    suspend fun read(filter: HarnessLogFilter): HarnessLogcatResult = withContext(Dispatchers.IO) {
        val ownPid = Process.myPid()
        val fetchCount = (filter.limit * 8).coerceIn(200, 2_000)
        val process = runCatching {
            ProcessBuilder(
                logcatArguments(ownPid, Build.VERSION.SDK_INT, fetchCount, filter.level ?: "V")
            ).redirectErrorStream(true).start()
        }.getOrElse {
            return@withContext HarnessLogcatResult(error = "无法启动 logcat")
        }
        try {
            val task = FutureTask {
                process.inputStream.use(::readBounded)
            }
            Thread(task, "myHarness-logcat").apply {
                isDaemon = true
                start()
            }
            val waiter = Thread({ process.waitFor() }, "myHarness-logcat-wait").apply {
                isDaemon = true
                start()
            }
            waiter.join(4_000)
            if (waiter.isAlive) {
                process.destroy()
                task.cancel(true)
                return@withContext HarnessLogcatResult(error = "读取 logcat 超时")
            }
            val (raw, outputTruncated) = runCatching { task.get(1, TimeUnit.SECONDS) }.getOrElse {
                return@withContext HarnessLogcatResult(error = "读取 logcat 输出失败")
            }
            if (process.exitValue() != 0) {
                return@withContext HarnessLogcatResult(error = "系统未允许读取 logcat")
            }
            val entries = HarnessLogs.parseLogcat(raw, filter, ownPid)
            HarnessLogcatResult(
                entries = entries,
                truncated = outputTruncated || raw.lineSequence().count() >= fetchCount,
            )
        } catch (cancel: InterruptedException) {
            Thread.currentThread().interrupt()
            HarnessLogcatResult(error = "读取 logcat 已取消")
        } catch (error: Exception) {
            HarnessLogcatResult(error = "无法读取 logcat：${error.javaClass.simpleName}")
        } finally {
            process.destroy()
        }
    }

    private fun readBounded(input: InputStream): Pair<String, Boolean> {
        val output = StringBuilder()
        var truncated = false
        input.bufferedReader().use { reader ->
            while (true) {
                val line = reader.readLine() ?: break
                if (output.length + line.length + 1 > MAX_RAW_CHARS) {
                    truncated = true
                    break
                }
                output.append(line).append('\n')
            }
        }
        return output.toString() to truncated
    }
}

internal fun logcatArguments(pid: Int, sdkInt: Int, fetchCount: Int, level: String): List<String> = buildList {
    add("logcat")
    add("-d")
    add("-v")
    add("threadtime")
    if (sdkInt >= 24) add("--pid=$pid")
    add("-t")
    add(fetchCount.toString())
    add("*:$level")
}
