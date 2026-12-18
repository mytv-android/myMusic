package com.github.mytv.music.ui

import kotlinx.coroutines.delay

internal const val LAUNCH_RESUME_ATTEMPTS = 3
internal const val LAUNCH_RESUME_RETRY_DELAY_MS = 3_000L

/** 启动恢复串行尝试；系统媒体键的续播仍走原来的单次短超时。 */
internal suspend fun runLaunchResumeAttempts(
    shouldContinue: () -> Boolean,
    resume: suspend () -> Boolean,
    maxAttempts: Int = LAUNCH_RESUME_ATTEMPTS,
    retryDelayMs: Long = LAUNCH_RESUME_RETRY_DELAY_MS,
    delayRetry: suspend (Long) -> Unit = { delay(it) },
): Boolean {
    if (maxAttempts <= 0) return false
    for (attempt in 0 until maxAttempts) {
        if (!shouldContinue()) return false
        if (resume()) return true
        if (attempt + 1 < maxAttempts && shouldContinue()) delayRetry(retryDelayMs.coerceAtLeast(0L))
    }
    return false
}

internal fun tvLaunchIsBackgrounded(
    reportedBackground: Boolean,
    hasForegrounded: Boolean,
    hasForegroundActivity: Boolean,
): Boolean = reportedBackground || (hasForegrounded && !hasForegroundActivity)

internal fun shouldDeferTvBackgroundPlay(
    isTv: Boolean,
    tvInBackground: Boolean,
    backgroundPlayEnabled: Boolean,
    backgroundExitAllowed: Boolean,
): Boolean = isTv && tvInBackground && !backgroundPlayEnabled && !backgroundExitAllowed
