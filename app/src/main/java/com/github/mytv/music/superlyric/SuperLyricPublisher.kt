package com.github.mytv.music.superlyric

import android.os.Build
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import com.github.mytv.music.AppLog
import com.hchen.superlyricapi.Publisher
import com.hchen.superlyricapi.SuperLyric
import com.hchen.superlyricapi.model.Lyric
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** 发布后端隔离，单测用假实现验证清场与失败路径。 */
internal interface SuperLyricBackend {
    fun publish(lyric: Lyric): Publisher.PublishResult
    fun clear()
}

@RequiresApi(Build.VERSION_CODES.O)
internal object SuperLyricApiBackend : SuperLyricBackend {
    override fun publish(lyric: Lyric): Publisher.PublishResult = SuperLyric.publisher().publish(lyric)
    override fun clear() = SuperLyric.publisher().clear()
}

/** SuperLyricApi 4.0 发布端；只在切歌、歌词或显示偏好变化时发布全量文档。 */
@Keep
@RequiresApi(Build.VERSION_CODES.O)
internal class SuperLyricPublisher(
    private val backend: SuperLyricBackend = SuperLyricApiBackend,
) : SuperLyricSink {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private var destroyed = false
    private var enabled = false
    private var hasPublished = false

    override suspend fun update(input: SuperLyricTrackInput) {
        withContext(Dispatchers.IO) {
            if (destroyed) return@withContext
            if (!input.enabled) {
                lock.withLock {
                    if (destroyed) return@withLock
                    if (enabled || hasPublished) runCatching { backend.clear() }
                    enabled = false
                    hasPublished = false
                }
                return@withContext
            }
            val lyric = withContext(Dispatchers.Default) { SuperLyricMapper.prepare(input) }
            lock.withLock {
                if (destroyed) return@withLock
                enabled = true
                if (!input.enabled || lyric == null) {
                    clearIfPublished()
                    return@withLock
                }
                val result = runCatching { backend.publish(lyric) }.getOrNull()
                if (result == Publisher.PublishResult.OK) {
                    hasPublished = true
                } else {
                    // 发布失败时先清掉上一首，避免状态栏继续显示过期歌词。
                    clearIfPublished()
                    AppLog.w("SuperLyric", "发布失败：${result ?: "异常"}，song=${lyric.id}")
                }
            }
        }
    }

    override fun destroy() {
        if (destroyed) return
        destroyed = true
        scope.launch {
            lock.withLock {
                if (enabled || hasPublished) runCatching { backend.clear() }
                enabled = false
                hasPublished = false
            }
        }.invokeOnCompletion { scope.cancel() }
    }

    private suspend fun clearIfPublished() {
        if (!hasPublished) return
        runCatching { backend.clear() }
        hasPublished = false
    }
}
