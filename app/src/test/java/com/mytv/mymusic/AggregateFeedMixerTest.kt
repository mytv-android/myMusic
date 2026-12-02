package com.mytv.mymusic

import com.mytv.mymusic.aggregate.AggregateFeedMetadata
import com.mytv.mymusic.aggregate.AggregateFeedMixer
import com.mytv.mymusic.aggregate.TrackMatcher
import com.mytv.mymusic.aggregate.aggregateSourceBatches
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import com.mytv.mymusic.data.ListeningMode
import com.mytv.mymusic.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AggregateFeedMixerTest {
    private fun song(
        id: String,
        name: String = id,
        artist: String = "Artist",
        duration: Int = 200,
        source: String = "netease",
        extra: Map<String, String> = emptyMap(),
    ) = Song(id = id, name = name, artist = artist, duration = duration, source = source, extra = extra)

    @Test
    fun interleavesUnevenAndEmptySourcesAndDeduplicatesKeysWithinBatch() {
        val a1 = song("1", "A")
        val a2 = song("2", "B")
        val a3 = song("3", "C")
        val b1 = song("1", "D", source = "soda")
        val b2 = song("2", "E", source = "soda")
        val b3 = song("3", "F", source = "soda")
        assertEquals(
            listOf(a1, b1, a2, b2, a3, b3),
            AggregateFeedMixer.interleave(listOf(listOf(a1, a2, a3), listOf(b1, b2, b3))),
        )
        assertEquals(listOf(a1, b1, a2), AggregateFeedMixer.interleave(listOf(listOf(a1, a2, a1), listOf(b1))))
        assertEquals(listOf(a1), AggregateFeedMixer.interleave(listOf(emptyList(), listOf(a1))))
        assertEquals(emptyList<Song>(), AggregateFeedMixer.interleave(emptyList()))
        assertEquals(emptyList<Song>(), AggregateFeedMixer.interleave(listOf(emptyList(), emptyList())))
        assertEquals(listOf(a1, a2), AggregateFeedMixer.interleave(listOf(listOf(a1, a2))))
    }

    @Test
    fun removesKnownByKeyAndConservativelyConfirmedRecording() {
        val known = song("1", "Song")
        val same = song("2", "Song", source = "soda")
        val sameKey = song("1", "Different", source = "netease")
        val fresh = song("3", "Fresh", source = "soda")
        assertEquals(listOf(fresh), AggregateFeedMixer.interleave(listOf(listOf(sameKey, same, fresh)), listOf(known)))
    }

    @Test
    fun sameRecordingRequiresMatchingTitleAllArtistsAndReliableCloseDurations() {
        val baseline = song("1", "Song", artist = "Artist A / Artist B")
        assertTrue(TrackMatcher.sameRecording(baseline, song("2", "Song", artist = "Artist B、Artist A", source = "soda")))
        assertTrue(TrackMatcher.sameRecording(baseline, song("3", "Song", artist = "Artist B/Artist A", duration = 205, source = "migu")))
        assertFalse(TrackMatcher.sameRecording(baseline, song("4", "Song", artist = "Artist A", source = "soda")))
        assertFalse(TrackMatcher.sameRecording(baseline, song("5", "Song", artist = "Artist A/Artist B", duration = 206, source = "soda")))
        assertFalse(TrackMatcher.sameRecording(baseline, song("6", "Song", artist = "", source = "soda")))
        assertFalse(TrackMatcher.sameRecording(baseline, song("7", "Song", artist = "Artist A/Artist B", duration = 0, source = "soda")))
        assertFalse(TrackMatcher.sameRecording(baseline, song("8", "Song (Live)", artist = "Artist A/Artist B", source = "soda")))
        assertFalse(TrackMatcher.sameRecording(baseline.copy(extra = mapOf("live" to "1")), baseline.copy(id = "9", source = "soda")))
        assertFalse(TrackMatcher.sameRecording(baseline, song("10", "Song (Acoustic)", artist = "Artist A/Artist B", source = "soda")))
    }

    @Test
    fun defaultAndCleanSelectionsUseSupportedModesAndStableOrder() {
        val modes = mapOf(
            "netease" to listOf(
                ListeningMode(id = "fm:HEARTBEAT", group = "心动模式"),
                ListeningMode(id = "fm:DEFAULT", group = "私人漫游"),
            ),
            "soda" to listOf(
                ListeningMode(id = "scene:1", group = "场景音乐"),
                ListeningMode(id = "pref:first", group = "推荐"),
                ListeningMode(id = "pref:second", group = "推荐"),
            ),
            "migu" to listOf(ListeningMode(id = "daily", group = "推荐")),
        )
        assertEquals(
            linkedMapOf("netease" to "fm:DEFAULT", "soda" to "pref:first"),
            AggregateFeedMixer.defaultSelection(modes),
        )
        assertEquals(
            linkedMapOf("netease" to "fm:DEFAULT", "soda" to "pref:first", "migu" to "daily"),
            AggregateFeedMixer.cleanSelection(mapOf("migu" to "daily", "qq" to "ignored", "soda" to "pref:first", "netease" to "fm:DEFAULT")),
        )
        assertEquals(emptyMap<String, String>(), AggregateFeedMixer.cleanSelection(mapOf("netease" to "", "soda" to " ", "qq" to "mode")))
        assertEquals(emptyMap<String, String>(), AggregateFeedMixer.defaultSelection(mapOf("netease" to modes.getValue("netease").take(1), "soda" to listOf(modes.getValue("soda").first()))))
        assertEquals(emptyMap<String, String>(), AggregateFeedMixer.defaultSelection(mapOf("migu" to modes.getValue("migu"))))
    }

    @Test
    fun tailRemovalProtectsCurrentHistoryManualSongsAndShuffle() {
        val current = song("current", extra = mapOf(AggregateFeedMetadata.SESSION to "feed-1"))
        val played = song("played", extra = mapOf(AggregateFeedMetadata.SESSION to "feed-1"))
        val feedTail = song("tail", extra = mapOf(AggregateFeedMetadata.SESSION to "feed-1"))
        val manual = song("manual")
        val otherFeed = song("other", extra = mapOf(AggregateFeedMetadata.SESSION to "feed-2"))
        val queue = listOf(current, played, manual, feedTail, otherFeed)
        assertEquals(listOf(3), AggregateFeedMixer.tailRemovalIndices(queue, 0, replace = true, shuffled = false, playedKeys = setOf(played.key), feedId = "feed-1"))
        assertTrue(AggregateFeedMixer.tailRemovalIndices(queue, 0, replace = false, shuffled = false, playedKeys = emptySet(), feedId = "feed-1").isEmpty())
        assertTrue(AggregateFeedMixer.tailRemovalIndices(queue, 0, replace = true, shuffled = true, playedKeys = emptySet(), feedId = "feed-1").isEmpty())
        assertTrue(AggregateFeedMixer.tailRemovalIndices(queue, -1, replace = true, shuffled = false, playedKeys = emptySet(), feedId = "feed-1").isEmpty())
        assertTrue(AggregateFeedMixer.tailRemovalIndices(queue, queue.lastIndex, replace = true, shuffled = false, playedKeys = emptySet(), feedId = "feed-1").isEmpty())
    }

    @Test
    fun firstReadySourceArrivesBeforeTimeoutAndOtherSourceFailure() = runTest {
        val selection = mapOf("netease" to "fm:DEFAULT", "soda" to "pref:1", "migu" to "model:1")
        val ready = song("ready", source = "soda")
        val batches = aggregateSourceBatches(selection, timeoutMs = 100) { provider, _ ->
            when (provider) {
                "netease" -> { delay(200); listOf(song("late")) }
                "migu" -> { delay(50); error("账号过期") }
                else -> { delay(10); listOf(ready) }
            }
        }.toList()
        assertEquals(listOf("soda", "migu", "netease"), batches.map { it.providerId })
        assertEquals(listOf(ready), batches.first().songs)
        assertEquals(listOf("账号过期", "请求超时"), batches.drop(1).map { it.error })
    }

    @Test
    fun cancellingSourceCollectionDropsLateResponseEvenIfProviderFinishes() = runTest {
        val batches = mutableListOf<String>()
        val old = launch {
            aggregateSourceBatches(mapOf("netease" to "fm:DEFAULT")) { _, _ ->
                withContext(NonCancellable) { delay(100); listOf(song("old")) }
            }.collect { batches += it.songs.single().id }
        }
        delay(10)
        old.cancel()
        aggregateSourceBatches(mapOf("soda" to "pref:1")) { _, _ -> listOf(song("new")) }
            .collect { batches += it.songs.single().id }
        old.join()
        assertEquals(listOf("new"), batches)
    }

    @Test
    fun sourceSwitchPreservesOnlyRecommendationMetadata() {
        val original = song(
            "old",
            extra = mapOf(
                AggregateFeedMetadata.SESSION to "feed-1",
                AggregateFeedMetadata.PROVIDER to "netease",
                AggregateFeedMetadata.MODE to "fm:DEFAULT",
                AggregateFeedMetadata.NAME to "漫游",
                "listening_mode" to "fm:DEFAULT",
                "cookie" to "secret",
                "url" to "https://old.invalid",
            ),
        )
        val resolved = song("new", source = "soda", extra = mapOf("quality" to "high", AggregateFeedMetadata.PROVIDER to "old-provider"))
        val preserved = AggregateFeedMetadata.preserve(original, resolved)
        assertEquals("new", preserved.id)
        assertEquals("soda", preserved.source)
        assertEquals("feed-1", preserved.extra[AggregateFeedMetadata.SESSION])
        assertEquals("netease", preserved.extra[AggregateFeedMetadata.PROVIDER])
        assertEquals("fm:DEFAULT", preserved.extra[AggregateFeedMetadata.MODE])
        assertEquals("漫游", preserved.extra[AggregateFeedMetadata.NAME])
        assertEquals("fm:DEFAULT", preserved.extra["listening_mode"])
        assertEquals("high", preserved.extra["quality"])
        assertFalse("secret" in preserved.extra.values)
        assertFalse("https://old.invalid" in preserved.extra.values)
    }
}
