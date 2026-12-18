package com.github.mytv.music.ui

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LaunchResumePolicyTest {
    @Test
    fun `launch resume retries serially until success`() = runTest {
        val events = mutableListOf<String>()
        var calls = 0
        val result = runLaunchResumeAttempts(
            shouldContinue = { true },
            resume = {
                calls++
                events += "resume$calls"
                calls == 3
            },
            retryDelayMs = 3_000L,
            delayRetry = { events += "delay$it" },
        )

        assertTrue(result)
        assertEquals(3, calls)
        assertEquals(listOf("resume1", "delay3000", "resume2", "delay3000", "resume3"), events)
    }

    @Test
    fun `failures stop after the configured attempts`() = runTest {
        var calls = 0
        var delays = 0
        val result = runLaunchResumeAttempts(
            shouldContinue = { true },
            resume = { calls++; false },
            maxAttempts = 3,
            delayRetry = { delays++ },
        )

        assertFalse(result)
        assertEquals(3, calls)
        assertEquals(2, delays)
    }

    @Test
    fun `first success does not delay or retry`() = runTest {
        var calls = 0
        var delays = 0
        val result = runLaunchResumeAttempts(
            shouldContinue = { true },
            resume = { calls++; true },
            delayRetry = { delays++ },
        )

        assertTrue(result)
        assertEquals(1, calls)
        assertEquals(0, delays)
    }

    @Test
    fun `losing the launch request stops before another attempt`() = runTest {
        var requested = true
        var calls = 0
        var delays = 0
        val result = runLaunchResumeAttempts(
            shouldContinue = { requested },
            resume = {
                calls++
                requested = false
                false
            },
            delayRetry = { delays++ },
        )

        assertFalse(result)
        assertEquals(1, calls)
        assertEquals(0, delays)
    }

    @Test
    fun `zero attempts never invokes playback`() = runTest {
        var called = false
        assertFalse(runLaunchResumeAttempts(shouldContinue = { true }, resume = { called = true; true }, maxAttempts = 0))
        assertFalse(called)
    }

    @Test
    fun `leaving before the delayed background callback still defers launch`() {
        assertFalse(tvLaunchIsBackgrounded(reportedBackground = false, hasForegrounded = false, hasForegroundActivity = false))
        assertFalse(tvLaunchIsBackgrounded(reportedBackground = false, hasForegrounded = true, hasForegroundActivity = true))
        assertTrue(tvLaunchIsBackgrounded(reportedBackground = false, hasForegrounded = true, hasForegroundActivity = false))
        assertTrue(tvLaunchIsBackgrounded(reportedBackground = true, hasForegrounded = true, hasForegroundActivity = true))
    }

    @Test
    fun `only disallowed TV background launch is deferred`() {
        assertTrue(shouldDeferTvBackgroundPlay(isTv = true, tvInBackground = true, backgroundPlayEnabled = false, backgroundExitAllowed = false))
        assertFalse(shouldDeferTvBackgroundPlay(isTv = true, tvInBackground = true, backgroundPlayEnabled = true, backgroundExitAllowed = false))
        assertFalse(shouldDeferTvBackgroundPlay(isTv = true, tvInBackground = true, backgroundPlayEnabled = false, backgroundExitAllowed = true))
        assertFalse(shouldDeferTvBackgroundPlay(isTv = true, tvInBackground = false, backgroundPlayEnabled = false, backgroundExitAllowed = false))
        assertFalse(shouldDeferTvBackgroundPlay(isTv = false, tvInBackground = true, backgroundPlayEnabled = false, backgroundExitAllowed = false))
    }
}
