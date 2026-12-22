package com.github.mytv.music.data

import androidx.datastore.preferences.core.mutablePreferencesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TvDockPrefsCodecTest {
    private fun read(raw: String?): TvDockPrefs {
        val values = mutablePreferencesOf()
        if (raw != null) values[TvDockPrefsCodec.hidden] = raw
        return TvDockPrefsCodec.read(values)
    }

    @Test
    fun `missing key shows every action by default`() {
        val prefs = read(null)

        assertEquals(TvDockPrefs(), prefs)
        assertTrue(TvDockAction.entries.all(prefs::isVisible))
    }

    @Test
    fun `empty and blank strings hide nothing`() {
        assertEquals(TvDockPrefs(), read(""))
        assertEquals(TvDockPrefs(), read("   "))
    }

    @Test
    fun `unknown and blank ids are ignored without losing known ids`() {
        assertEquals(
            TvDockPrefs(hidden = setOf(TvDockAction.Timer, TvDockAction.Queue)),
            read("unknown,timer,,not_an_action,queue"),
        )
    }

    @Test
    fun `duplicate ids collapse and surrounding spaces are accepted`() {
        assertEquals(
            TvDockPrefs(hidden = setOf(TvDockAction.Favorite, TvDockAction.Animation)),
            read(" favorite ,animation,favorite,animation "),
        )
    }

    @Test
    fun `written prefs read back the same including all hidden`() {
        val samples = listOf(
            TvDockPrefs(),
            TvDockPrefs(hidden = setOf(TvDockAction.Speed, TvDockAction.LyricOffset)),
            TvDockPrefs(hidden = TvDockAction.entries.toSet()),
        )

        samples.forEach { prefs ->
            val values = mutablePreferencesOf()
            TvDockPrefsCodec.write(values, prefs)
            assertEquals(prefs, TvDockPrefsCodec.read(values))
        }
    }

    @Test
    fun `writing uses stable action order`() {
        val values = mutablePreferencesOf()
        TvDockPrefsCodec.write(
            values,
            TvDockPrefs(hidden = linkedSetOf(TvDockAction.Animation, TvDockAction.Queue, TvDockAction.Timer)),
        )

        assertEquals("timer,queue,animation", values[TvDockPrefsCodec.hidden])
    }

    @Test
    fun `moving an action reorders and survives a round trip`() {
        val moved = TvDockPrefs().move(TvDockAction.Queue, -4).move(TvDockAction.Animation, -100)
        assertEquals(TvDockAction.Animation, moved.arranged.first())
        assertEquals(TvDockAction.Queue, moved.arranged[1])
        assertEquals(TvDockAction.entries.size, moved.arranged.size)
        assertTrue(moved.customized)

        val values = mutablePreferencesOf()
        TvDockPrefsCodec.write(values, moved.copy(transport = TvTransportAlign.Center))
        val read = TvDockPrefsCodec.read(values)
        assertEquals(moved.arranged, read.arranged)
        assertEquals(TvTransportAlign.Center, read.transport)
        assertEquals("center", values[TvDockPrefsCodec.transport])
    }

    @Test
    fun `moving past either end is a no-op`() {
        val prefs = TvDockPrefs()
        assertEquals(prefs, prefs.move(TvDockAction.Timer, -1))
        assertEquals(prefs, prefs.move(TvDockAction.entries.last(), 1))
    }

    @Test
    fun `default order writes empty and partial or unknown order keeps the rest in declared order`() {
        val values = mutablePreferencesOf()
        TvDockPrefsCodec.write(values, TvDockPrefs())
        assertEquals("", values[TvDockPrefsCodec.order])
        assertEquals(TvDockPrefs(), TvDockPrefsCodec.read(values))

        values[TvDockPrefsCodec.order] = "artist,nope,artist,timer"
        val read = TvDockPrefsCodec.read(values)
        assertEquals(
            listOf(TvDockAction.Artist, TvDockAction.Timer) + TvDockAction.entries.filter {
                it != TvDockAction.Artist && it != TvDockAction.Timer
            },
            read.arranged,
        )
        // 排出来和默认一样就当没排过
        values[TvDockPrefsCodec.order] = TvDockAction.entries.joinToString(",") { it.id }
        assertEquals(TvDockPrefs(), TvDockPrefsCodec.read(values))
    }

    @Test
    fun `unknown transport falls back to start`() {
        val values = mutablePreferencesOf()
        values[TvDockPrefsCodec.transport] = "middle"
        assertEquals(TvTransportAlign.Start, TvDockPrefsCodec.read(values).transport)
        assertEquals(listOf("start", "center", "end"), TvTransportAlign.entries.map { it.id })
    }

    @Test
    fun `action ids remain stable`() {
        assertEquals(
            listOf(
                "timer", "speed", "favorite", "add_to_playlist", "queue", "poster_wall",
                "source", "karaoke", "quality", "lyric_offset", "artist", "animation", "harness",
            ),
            TvDockAction.entries.map { it.id },
        )
    }
}
