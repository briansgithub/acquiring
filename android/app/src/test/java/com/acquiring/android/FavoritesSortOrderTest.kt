package com.acquiring.android

import org.junit.Assert.assertEquals
import org.junit.Test

class FavoritesSortOrderTest {
    @Test
    fun alphabeticalOrderSortsByTitleArtistAndSlugCaseInsensitively() {
        val newestFirst = listOf(
            SongBrowseRow("z-song", "Zed", "Zebra"),
            SongBrowseRow("a-song-b", "Beta", "alpha"),
            SongBrowseRow("a-song-a", "Alpha", "Alpha"),
            SongBrowseRow("m-song", "Mid", "Middle")
        )

        assertEquals(
            listOf("a-song-a", "a-song-b", "m-song", "z-song"),
            newestFirst.inFavoritesOrder(FavoritesSortOrder.ALPHABETICAL).map { it.slug }
        )
    }

    @Test
    fun recentOrderPreservesNewestFavoritedFirstOrder() {
        val newestFirst = listOf(
            SongBrowseRow("z-song", "Zed", "Zebra"),
            SongBrowseRow("m-song", "Mid", "Middle"),
            SongBrowseRow("a-song", "Alpha", "Alpha")
        )

        assertEquals(
            listOf("z-song", "m-song", "a-song"),
            newestFirst.inFavoritesOrder(FavoritesSortOrder.RECENT).map { it.slug }
        )
    }

    @Test
    fun queueOrderMatchesSelectedFavoritesSortOrder() {
        val newestFirst = listOf(
            QueuedSong("z-song", "Zebra", "Zed", "", "First section"),
            QueuedSong("m-song", "Middle", "Mid", "", "First section"),
            QueuedSong("a-song", "Alpha", "Alpha", "", "First section")
        )

        assertEquals(
            listOf("a-song", "m-song", "z-song"),
            newestFirst.inFavoritesQueueOrder(FavoritesSortOrder.ALPHABETICAL).map { it.slug }
        )
        assertEquals(
            listOf("z-song", "m-song", "a-song"),
            newestFirst.inFavoritesQueueOrder(FavoritesSortOrder.RECENT).map { it.slug }
        )
    }

    @Test
    fun storedPreferenceParsingFallsBackToAlphabetical() {
        assertEquals(FavoritesSortOrder.ALPHABETICAL, FavoritesSortOrder.fromStored("ALPHABETICAL"))
        assertEquals(FavoritesSortOrder.RECENT, FavoritesSortOrder.fromStored("RECENT"))
        assertEquals(FavoritesSortOrder.ALPHABETICAL, FavoritesSortOrder.fromStored(null))
        assertEquals(FavoritesSortOrder.ALPHABETICAL, FavoritesSortOrder.fromStored("UNKNOWN"))
    }
}
