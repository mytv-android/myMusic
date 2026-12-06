package com.github.mytv.music.data

import com.github.mytv.music.data.native.AudioQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 音质偏好按网络分开：移动网络没单独设置时跟随 Wi-Fi，其他网络一律用 Wi-Fi 偏好。 */
class AudioQualityPreferenceTest {

    @Test
    fun `wifi network uses wifi preference`() {
        assertEquals(
            AudioQuality.Lossless,
            resolveAudioQualityPreference("lossless", "high", AudioQualityNetwork.Wifi),
        )
    }

    @Test
    fun `blank mobile preference follows wifi`() {
        assertEquals(
            AudioQuality.Lossless,
            resolveAudioQualityPreference("lossless", "", AudioQualityNetwork.Mobile),
        )
    }

    @Test
    fun `explicit mobile preference wins on cellular`() {
        assertEquals(
            AudioQuality.High,
            resolveAudioQualityPreference("lossless", "high", AudioQualityNetwork.Mobile),
        )
    }

    @Test
    fun `explicit auto mobile is not the same as following wifi`() {
        assertEquals(
            AudioQuality.Auto,
            resolveAudioQualityPreference("lossless", "auto", AudioQualityNetwork.Mobile),
        )
    }

    @Test
    fun `unknown mobile value falls back to wifi`() {
        assertEquals(
            AudioQuality.Lossless,
            resolveAudioQualityPreference("lossless", "not-a-quality", AudioQualityNetwork.Mobile),
        )
    }

    @Test
    fun `unknown wifi value falls back to auto`() {
        assertEquals(
            AudioQuality.Auto,
            resolveAudioQualityPreference("not-a-quality", "", AudioQualityNetwork.Mobile),
        )
    }

    @Test
    fun `unsupported preference still detects lower actual quality`() {
        // 来源只给到标准档、偏好是无损时，偏好不在平台能力表里；也要能判断出实际低于偏好
        assertEquals(true, isAudioQualityDowngrade(AudioQuality.Standard, AudioQuality.Lossless))
    }

    @Test
    fun `equal or better actual quality is not a downgrade`() {
        assertEquals(false, isAudioQualityDowngrade(AudioQuality.Lossless, AudioQuality.Lossless))
        assertEquals(false, isAudioQualityDowngrade(AudioQuality.HiRes, AudioQuality.Lossless))
    }

    @Test
    fun `quality without a definite tier cannot be compared`() {
        assertNull(isAudioQualityDowngrade(null, AudioQuality.Lossless))
        assertNull(isAudioQualityDowngrade(AudioQuality.Standard, AudioQuality.Auto))
        assertNull(isAudioQualityDowngrade(AudioQuality.Preview, AudioQuality.Lossless))
        assertNull(isAudioQualityDowngrade(AudioQuality.Standard, AudioQuality.Preview))
    }

    @Test
    fun `tracker syncs baseline after settings load so first network switch is detected`() {
        // 启动默认自动 → 设置加载为 Wi-Fi 无损 → 切到移动网络（自动），必须识别为变化
        val tracker = EffectiveQualityTracker { AudioQuality.Auto }
        assertTrue(tracker.changed())
        tracker.sync(AudioQuality.Lossless)
        assertTrue(tracker.changed(AudioQuality.Auto))
    }

    @Test
    fun `tracker only reports a real effective change`() {
        val tracker = EffectiveQualityTracker { AudioQuality.Lossless }
        tracker.sync()
        assertFalse(tracker.changed())
        assertTrue(tracker.changed(AudioQuality.Auto))
        assertFalse(tracker.changed(AudioQuality.Auto))
    }
}
