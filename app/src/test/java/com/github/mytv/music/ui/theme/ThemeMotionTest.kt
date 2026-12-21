package com.github.mytv.music.ui.theme

import android.app.ActivityManager
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ThemeMotionTest {
    @Test
    fun `low ram keeps the user's motion preference`() {
        var preference by mutableStateOf(Appearance(reduceMotion = false))
        var provided: Appearance? = null
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup()
        try {
            val activity = controller.get()
            shadowOf(activity.getSystemService(ActivityManager::class.java)).setIsLowRamDevice(true)
            activity.setContent {
                MyMusicTheme(preference, coverSeed = null) {
                    provided = LocalAppearance.current
                }
            }
            shadowOf(Looper.getMainLooper()).idle()
            assertNotNull(provided)
            assertFalse(provided!!.reduceMotion)

            preference = Appearance(reduceMotion = true)
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(provided.reduceMotion)
        } finally {
            controller.pause().stop().destroy()
        }
    }
}
