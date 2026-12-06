package com.github.mytv.music

import android.content.Intent
import androidx.media3.session.CustomCommandPendingIntentBuilder
import com.github.mytv.music.playback.MediaCardNotificationActions
import com.github.mytv.music.playback.PlaybackService
import com.github.mytv.music.playback.mediaCardButtons
import com.github.mytv.music.playback.mediaCardFavoriteCommand
import com.github.mytv.music.playback.mediaCardLyricsCommand
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [23, 34], manifest = Config.NONE)
class MediaCardNotificationActionsTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Test
    fun unsignedOrWrongServiceInstanceCannotForwardNotificationCommands() {
        val actions = MediaCardNotificationActions(context)
        val unsigned = CustomCommandPendingIntentBuilder.createCustomCommandIntent(
            context, mediaCardLyricsCommand, "", PlaybackService::class.java,
        )
        assertFalse(actions.accepts(unsigned))
        val signed = shadowOf(actions.pendingIntent("", mediaCardLyricsCommand)).savedIntent
        assertTrue(actions.accepts(signed))
        assertFalse(MediaCardNotificationActions(context).accepts(signed))
        // 媒体按键仍交给 Media3，不能为保护附加操作而破坏标准控制。
        assertTrue(actions.accepts(Intent(Intent.ACTION_MEDIA_BUTTON)))
        assertTrue(actions.accepts(null))
    }

    @Test
    fun refreshingTheSongDoesNotOverwriteAnOlderButtonsIdentity() {
        val actions = MediaCardNotificationActions(context)
        val a = requireNotNull(mediaCardFavoriteCommand("netease:a"))
        val b = requireNotNull(mediaCardFavoriteCommand("qq:b"))
        val old = actions.pendingIntent("session", a)
        val fresh = actions.pendingIntent("session", b)
        assertFalse(old == fresh)
        assertEquals(old, actions.pendingIntent("session", a))
        val oldIntent = shadowOf(old).savedIntent
        assertTrue(oldIntent.categories.contains(a.customAction))
        assertTrue(actions.accepts(oldIntent))
        assertTrue(shadowOf(old).isImmutable)
    }

    @Test
    fun televisionHasNoDesktopLyricsButton() {
        val command = requireNotNull(mediaCardFavoriteCommand("a"))
        val buttons = mediaCardButtons(command, favorite = false, floatingLyrics = false, includeLyrics = false)
        assertEquals(1, buttons.size)
        assertEquals(command, buttons.single().sessionCommand)
    }
}
