package com.github.mytv.music.ui

import com.github.mytv.music.aggregate.AggregationSettings
import com.github.mytv.music.aggregate.CanonicalTrack
import com.github.mytv.music.aggregate.PlaybackMode
import com.github.mytv.music.aggregate.TrackSource
import com.github.mytv.music.aggregate.VersionKind
import com.github.mytv.music.data.Song
import com.github.mytv.music.data.lx.LxPlatform
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 选择音源面板的列表：「按音质」「按顺序」只列已启用的平台，未启用的来源平台不再出现。 */
class SourcePickerProvidersTest {
    private fun source(providerId: String) = TrackSource(
        providerId = providerId,
        providerName = providerId,
        song = Song(id = "$providerId-1", name = "歌", source = providerId),
    )

    private fun track(sources: List<String>, alternatives: List<String> = emptyList()) = CanonicalTrack(
        id = "track-1",
        title = "歌",
        artists = listOf("歌手"),
        album = "专辑",
        durationSec = 200,
        version = VersionKind.Studio,
        cover = "",
        sources = sources.map(::source),
        alternatives = alternatives.map(::source),
    )

    private val lxOnly = AggregationSettings(
        enabledProviders = listOf(LxPlatform.PROVIDER_ID),
        playbackMode = PlaybackMode.Auto,
    )

    @Test
    fun autoModeOnlyListsEnabledPlatforms() {
        val providers = sourcePickerProviders(lxOnly, track(listOf("netease"), alternatives = listOf("qq")), lxAvailable = true)
        assertEquals(listOf(LxPlatform.PROVIDER_ID), providers)
        assertFalse("netease" in providers)
    }

    @Test
    fun priorityModeOnlyListsEnabledPlatforms() {
        val settings = lxOnly.copy(playbackMode = PlaybackMode.Priority)
        val providers = sourcePickerProviders(settings, track(listOf("netease", "qq")), lxAvailable = true)
        assertEquals(listOf(LxPlatform.PROVIDER_ID), providers)
    }

    @Test
    fun enabledOrderIsKept() {
        val settings = AggregationSettings(
            enabledProviders = listOf("qq", LxPlatform.PROVIDER_ID),
            playbackMode = PlaybackMode.Priority,
        )
        val providers = sourcePickerProviders(settings, track(listOf("netease")), lxAvailable = true)
        assertEquals(listOf("qq", LxPlatform.PROVIDER_ID), providers)
    }

    @Test
    fun pinnedModeStillListsTrackPlatformsAndPinnedProvider() {
        val settings = AggregationSettings(
            enabledProviders = listOf(LxPlatform.PROVIDER_ID),
            playbackMode = PlaybackMode.Pinned,
            pinnedProvider = "netease",
        )
        val providers = sourcePickerProviders(
            settings,
            track(listOf("netease"), alternatives = listOf("qq")),
            lxAvailable = true,
        )
        assertTrue("netease" in providers)
        assertTrue("qq" in providers)
        assertTrue(LxPlatform.PROVIDER_ID in providers)
    }

    @Test
    fun lxHiddenWhenNoEnabledScripts() {
        val settings = AggregationSettings(
            enabledProviders = listOf("qq", LxPlatform.PROVIDER_ID),
            playbackMode = PlaybackMode.Auto,
        )
        val providers = sourcePickerProviders(settings, track(listOf("netease")), lxAvailable = false)
        assertEquals(listOf("qq"), providers)
    }
}
