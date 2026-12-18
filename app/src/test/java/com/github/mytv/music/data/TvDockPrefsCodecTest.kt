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
    fun `action ids remain stable`() {
        assertEquals(
            listOf(
                "timer", "speed", "favorite", "add_to_playlist", "queue", "poster_wall",
                "source", "karaoke", "quality", "lyric_offset", "artist", "animation",
            ),
            TvDockAction.entries.map { it.id },
        )
    }
}
