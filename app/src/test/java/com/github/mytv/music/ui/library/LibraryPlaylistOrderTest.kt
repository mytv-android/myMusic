package com.github.mytv.music.ui.library

import com.github.mytv.music.data.LibraryPlaylistSort
import com.github.mytv.music.ui.LocalPlaylistSummary
import org.junit.Assert.assertEquals
import org.junit.Test

class LibraryPlaylistOrderTest {
    private fun playlist(id: String, name: String, createdAt: Long) = LocalPlaylistSummary(
        id = id,
        name = name,
        trackCount = 0,
        updatedAt = 0L,
        dirty = false,
        createdAt = createdAt,
    )

    private val playlists = listOf(
        playlist("old", "Zulu", createdAt = 100L),
        playlist("new", "alpha", createdAt = 300L),
        playlist("middle", "Bravo", createdAt = 200L),
    )

    @Test
    fun `added puts newest playlist first`() {
        val sorted = sortLibraryPlaylists(playlists, LibraryPlaylistOrder())

        assertEquals(listOf("new", "middle", "old"), sorted.map { it.id })
    }

    @Test
    fun `name sorts from A to Z without case changing the order`() {
        val sorted = sortLibraryPlaylists(
            playlists,
            LibraryPlaylistOrder(sort = LibraryPlaylistSort.Name),
        )

        assertEquals(listOf("new", "middle", "old"), sorted.map { it.id })
    }

    @Test
    fun `recently played puts played playlists first and never played last`() {
        val sorted = sortLibraryPlaylists(
            playlists,
            LibraryPlaylistOrder(
                sort = LibraryPlaylistSort.RecentlyPlayed,
                lastPlayedAt = mapOf("old" to 500L, "middle" to 900L),
            ),
        )

        assertEquals(listOf("middle", "old", "new"), sorted.map { it.id })
    }

    @Test
    fun `reverse is exact reverse of every sort mode`() {
        LibraryPlaylistSort.entries.forEach { sort ->
            val order = LibraryPlaylistOrder(
                sort = sort,
                lastPlayedAt = mapOf("old" to 500L, "middle" to 900L),
            )
            val normal = sortLibraryPlaylists(playlists, order)
            val reversed = sortLibraryPlaylists(playlists, order.copy(reversed = true))

            assertEquals(sort.name, normal.asReversed(), reversed)
        }
    }

    @Test
    fun `stored sort name falls back to added when unknown`() {
        LibraryPlaylistSort.entries.forEach { sort ->
            assertEquals(sort, LibraryPlaylistSort.fromName(sort.name))
        }
        assertEquals(LibraryPlaylistSort.Added, LibraryPlaylistSort.fromName("removed-mode"))
        assertEquals(LibraryPlaylistSort.Added, LibraryPlaylistSort.fromName(null))
    }
}
