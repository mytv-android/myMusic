package com.github.mytv.music.data

import android.app.Application
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31], manifest = Config.NONE, application = Application::class)
class LibraryPlaylistSettingsTest {
    @Test
    fun sortReverseAndLastPlayedSurviveANewStore() = runTest {
        val context = RuntimeEnvironment.getApplication()
        val store = SettingsStore(context)

        store.libraryPlaylistSort(LibraryPlaylistSort.Name)
        store.toggleLibraryPlaylistReversed()
        store.libraryPlaylistPlayed("playlist-a", time = 500L)
        store.libraryPlaylistPlayed("playlist-a", time = 300L)
        store.libraryPlaylistPlayed("playlist-b", time = 800L)
        store.libraryPlaylistPlayed("", time = 900L)

        val restored = SettingsStore(context).state.first()
        assertEquals(LibraryPlaylistSort.Name, restored.libraryPlaylistSort)
        assertTrue(restored.libraryPlaylistReversed)
        assertEquals(mapOf("playlist-a" to 500L, "playlist-b" to 800L), restored.libraryPlaylistLastPlayed)
    }
}
