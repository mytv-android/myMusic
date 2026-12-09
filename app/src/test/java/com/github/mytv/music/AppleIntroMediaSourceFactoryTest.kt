package com.github.mytv.music

import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ConcatenatingMediaSource2
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import com.github.mytv.music.playback.AppleIntroMediaSourceFactory
import com.github.mytv.music.playback.AppleWidevineDrmCallback
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * 最近播放存的是清空过地址的歌曲。Apple 整曲历史项还带着 DRM 三件套和开头段清单地址，
 * 但主地址是空串——Media3 会把它建成 Progressive 源，而 ConcatenatingMediaSource2
 * 不收没有占位时长的 Progressive 源。这个异常会把 ExoPlayer.setMediaItems 整份队列拒掉。
 */
@RunWith(RobolectricTestRunner::class)
class AppleIntroMediaSourceFactoryTest {

    private fun appleItem(mediaId: String, url: String, introUrl: String?): MediaItem {
        val extras = Bundle().apply {
            putLong("mymusic_duration_ms", 200_000L)
            putString(AppleWidevineDrmCallback.EXTRA_DRM_SCHEME, AppleWidevineDrmCallback.DRM_SCHEME_WIDEVINE)
            putString(AppleWidevineDrmCallback.EXTRA_DRM_PSSH, "data:text/plain;base64,AAAA")
            putString(AppleWidevineDrmCallback.EXTRA_DRM_ADAM_ID, "1668945213")
            if (introUrl != null) putString(AppleWidevineDrmCallback.EXTRA_DRM_INTRO_URL, introUrl)
        }
        val builder = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle("t").setExtras(extras).build())
            .setDrmConfiguration(
                MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                    .setLicenseUri(AppleWidevineDrmCallback.licenseUri("1668945213", "data:text/plain;base64,AAAA"))
                    .setMultiSession(true)
                    .build(),
            )
        return builder.build()
    }

    private fun plainItem(mediaId: String, url: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(mediaId).build())
            .build()

    private fun factory(context: android.content.Context): AppleIntroMediaSourceFactory =
        AppleIntroMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(context)))

    private val introUrl = "https://aod.itunes.apple.com/itunes-assets/HLSMusic221/x/intro.m3u8"

    @Test
    fun `unresolved apple full track no longer rejects the whole playlist`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val player = ExoPlayer.Builder(context)
            .setMediaSourceFactory(factory(context))
            .build()
        try {
            val items = listOf(
                plainItem("kuwo:1", "https://example.com/a.mp3"),
                appleItem("apple:1", "", introUrl),
                plainItem("kuwo:2", ""),
            )
            player.setMediaItems(items, 0, 0)
            assertEquals("整份队列都要装进去", items.size, player.mediaItemCount)
        } finally {
            player.release()
        }
    }

    @Test
    fun `resolved apple full track still gets the intro segment`() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val source = factory(context).createMediaSource(
            appleItem("apple:1", "file:///tmp/apple-1.m3u8", introUrl),
        )
        assertTrue("有开头段清单时应拼成两段", source is ConcatenatingMediaSource2)
    }
}
