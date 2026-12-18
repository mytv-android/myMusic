package com.github.mytv.music

import com.github.mytv.music.aggregate.AggregateFeedMetadata
import com.github.mytv.music.aggregate.AggregateFeedMixer
import com.github.mytv.music.aggregate.AggregateLane
import com.github.mytv.music.aggregate.TrackMatcher
import com.github.mytv.music.aggregate.aggregateSourceBatches
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import com.github.mytv.music.data.ListeningMode
import com.github.mytv.music.data.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
            linkedMapOf("netease" to listOf("fm:DEFAULT"), "soda" to listOf("pref:first")),
            AggregateFeedMixer.defaultSelection(modes),
        )
        assertEquals(
            linkedMapOf(
                "netease" to listOf("fm:DEFAULT", "fm:HEARTBEAT"),
                "soda" to listOf("pref:first"),
                "qq" to listOf("radio:1"),
                "migu" to listOf("daily"),
            ),
            AggregateFeedMixer.cleanSelection(
                mapOf(
                    "migu" to listOf("daily"),
                    "qq" to listOf("radio:1"),
                    "soda" to listOf("pref:first", "pref:first"),
                    "netease" to listOf("fm:DEFAULT", "fm:HEARTBEAT"),
                ),
            ),
        )
        assertEquals(
            emptyMap<String, List<String>>(),
            AggregateFeedMixer.cleanSelection(mapOf("netease" to listOf(""), "soda" to listOf(" "), "qq" to emptyList())),
        )
        assertEquals(emptyMap<String, List<String>>(), AggregateFeedMixer.defaultSelection(mapOf("netease" to modes.getValue("netease").take(1), "soda" to listOf(modes.getValue("soda").first()))))
        assertEquals(emptyMap<String, List<String>>(), AggregateFeedMixer.defaultSelection(mapOf("migu" to modes.getValue("migu"))))
        // 旧版一个平台只存一个模式：读进来当作只勾了那一个，空值不算。
        assertEquals(
            linkedMapOf("netease" to listOf("fm:DEFAULT"), "soda" to listOf("pref:1")),
            AggregateFeedMixer.fromSingleModes(linkedMapOf("soda" to "pref:1", "netease" to "fm:DEFAULT", "qq" to "")),
        )
        // 一个平台选多个模式时，平台内按目录顺序混排；目录里没有的旧选择排在后面。
        assertEquals(
            listOf(
                AggregateLane("netease", "fm:HEARTBEAT").key,
                AggregateLane("netease", "fm:DEFAULT").key,
                AggregateLane("soda", "pref:first").key,
                AggregateLane("soda", "pref:second").key,
            ),
            AggregateFeedMixer.lanes(
                mapOf(
                    "soda" to listOf("pref:second", "pref:first"),
                    "netease" to listOf("fm:DEFAULT", "fm:HEARTBEAT"),
                ),
                mapOf("netease" to listOf("fm:HEARTBEAT", "fm:DEFAULT"), "soda" to listOf("pref:first")),
            ).map { it.key },
        )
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
    fun defaultsIncludeQqOnlyWhenItsDirectoryHasSuixinTing() {
        val withShuixin = mapOf(
            "netease" to listOf(ListeningMode(id = "fm:DEFAULT", group = "私人漫游")),
            "soda" to listOf(ListeningMode(id = "pref:1", group = "推荐")),
            "qq" to listOf(
                ListeningMode(id = "radio:hot", name = "热歌", group = "热门"),
                ListeningMode(id = "radio:suixin", name = "随心听", group = "主题"),
            ),
        )
        assertEquals(
            linkedMapOf("netease" to listOf("fm:DEFAULT"), "soda" to listOf("pref:1"), "qq" to listOf("radio:suixin")),
            AggregateFeedMixer.defaultSelection(withShuixin),
        )
        // QQ 目录没有「随心听」时保持两源默认，不阻塞其他平台。
        val withoutShuixin = withShuixin + ("qq" to listOf(ListeningMode(id = "radio:hot", name = "热歌")))
        assertEquals(
            linkedMapOf("netease" to listOf("fm:DEFAULT"), "soda" to listOf("pref:1")),
            AggregateFeedMixer.defaultSelection(withoutShuixin),
        )
    }

    @Test
    fun weightsExpandQuotaPerRoundAndAreSanitized() {
        val a1 = song("1", "A")
        val a2 = song("2", "B")
        val a3 = song("3", "C")
        val b1 = song("1", "D", source = "soda")
        val b2 = song("2", "E", source = "soda")
        // 权重 2 表示这一轮连续取两首，再轮到汽水。
        assertEquals(
            listOf(a1, a2, b1, a3, b2),
            AggregateFeedMixer.interleave(
                listOf(listOf(a1, a2, a3), listOf(b1, b2)),
                weights = listOf(2, 1),
            ),
        )
        // 去重跳过的候选不占配额，来源耗尽时按实际可用的歌收尾。
        assertEquals(
            listOf(a1, b1),
            AggregateFeedMixer.interleave(
                listOf(listOf(a1, a1), listOf(b1)),
                weights = listOf(2, 1),
            ),
        )
        val neteaseLane = AggregateLane("netease", "fm:DEFAULT")
        val heartLane = AggregateLane("netease", "fm:HEARTBEAT")
        val sodaLane = AggregateLane("soda", "pref:1")
        // 旧配置只有平台键，搬到该平台的每条轨道；轨道自己的值优先，并限制在 1–3 档。
        assertEquals(
            mapOf(neteaseLane.key to 3, sodaLane.key to 1),
            AggregateFeedMixer.cleanWeights(mapOf("netease" to 5, "soda" to 0, "qq" to 2), listOf(neteaseLane, sodaLane)),
        )
        assertEquals(
            mapOf(neteaseLane.key to 3, sodaLane.key to 2),
            AggregateFeedMixer.cleanWeights(mapOf("netease" to 2, neteaseLane.key to 3, sodaLane.key to 2), listOf(neteaseLane, sodaLane)),
        )
        assertEquals(
            listOf(2, 1, 1),
            AggregateFeedMixer.weightList(listOf(neteaseLane, heartLane, sodaLane), mapOf(neteaseLane.key to 2)),
        )
        // 同一平台的两条轨道各按自己的频率取歌，再轮到下一个平台。
        val s1 = song("s1", "S", source = "soda")
        assertEquals(
            listOf(a1, a2, b1, s1, a3),
            AggregateFeedMixer.interleave(
                listOf(listOf(a1, a2, a3), listOf(b1), listOf(s1)),
                weights = AggregateFeedMixer.weightList(listOf(neteaseLane, heartLane, sodaLane), mapOf(neteaseLane.key to 2)),
            ),
        )
    }

    @Test
    fun sourceErrorOnlyWhenEveryLaneOfThePlatformFailed() {
        val selection = mapOf("netease" to listOf("fm:DEFAULT", "heartbeat"), "soda" to listOf("pref:1"))
        val sodaError = AggregateLane("soda", "pref:1").key
        val errors = mapOf(
            AggregateLane("netease", "heartbeat").key to "心动模式暂时没有推荐歌曲",
            sodaError to "登录已过期",
        )
        // 网易云还有一条轨道能给歌：只有整条失败的汽水进总错误块。
        assertEquals(mapOf("soda" to "登录已过期"), AggregateFeedMixer.failedSourceErrors(selection, errors))
        assertEquals(emptyMap<String, String>(), AggregateFeedMixer.failedSourceErrors(selection, errors - sodaError))
    }

    @Test
    fun findsAggregateFeedIdForRestore() {
        val plain = song("plain")
        val aggregate = song("agg", extra = mapOf(AggregateFeedMetadata.SESSION to "feed-9"))
        assertEquals("feed-9", AggregateFeedMixer.feedIdIn(listOf(plain, aggregate)))
        // 恢复队列里混着手动入队的歌时，只认带会话标记的那首。
        assertNull(AggregateFeedMixer.feedIdIn(listOf(plain)))
        assertNull(AggregateFeedMixer.feedIdIn(emptyList()))
    }

    @Test
    fun firstReadySourceArrivesBeforeTimeoutAndOtherSourceFailure() = runTest {
        val lanes = listOf(
            AggregateLane("netease", "fm:DEFAULT"),
            AggregateLane("soda", "pref:1"),
            AggregateLane("migu", "model:1"),
        )
        val ready = song("ready", source = "soda")
        val batches = aggregateSourceBatches(lanes, timeoutMs = 100) { lane ->
            when (lane.providerId) {
                "netease" -> { delay(200); listOf(song("late")) }
                "migu" -> { delay(50); error("账号过期") }
                else -> { delay(10); listOf(ready) }
            }
        }.toList()
        assertEquals(listOf("soda", "migu", "netease"), batches.map { it.lane.providerId })
        assertEquals(listOf(ready), batches.first().songs)
        assertEquals(listOf("账号过期", "请求超时"), batches.drop(1).map { it.error })
    }

    @Test
    fun cancellingSourceCollectionDropsLateResponseEvenIfProviderFinishes() = runTest {
        val batches = mutableListOf<String>()
        val old = launch {
            aggregateSourceBatches(listOf(AggregateLane("netease", "fm:DEFAULT"))) { _ ->
                withContext(NonCancellable) { delay(100); listOf(song("old")) }
            }.collect { batches += it.songs.single().id }
        }
        delay(10)
        old.cancel()
        aggregateSourceBatches(listOf(AggregateLane("soda", "pref:1"))) { _ -> listOf(song("new")) }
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
