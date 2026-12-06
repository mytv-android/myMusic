package com.github.mytv.music.data.update

import android.app.Application
import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23, 31], manifest = Config.NONE, application = Application::class)
class InstallStatusReceiverTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()

    @Test
    fun resultPendingIntentTargetsExplicitReceiver() {
        val pending = InstallStatusReceiver.resultPendingIntent(context, 42)
        val saved = shadowOf(pending).savedIntent

        assertEquals(InstallStatusReceiver::class.java.name, saved.component?.className)
        assertEquals(InstallStatusReceiver.ACTION_INSTALL_STATUS, saved.action)
    }

    @Test
    @Config(sdk = [31])
    fun resultPendingIntentIsMutableOnAndroid12() {
        val pending = InstallStatusReceiver.resultPendingIntent(context, 43)
        assertFalse("Android 12+ 必须允许系统写入安装状态", shadowOf(pending).isImmutable)
    }
}
