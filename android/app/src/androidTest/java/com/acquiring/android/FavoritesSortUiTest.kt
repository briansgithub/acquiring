package com.acquiring.android

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

class FavoritesSortUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var userDb: UserDataDatabase

    @Before
    fun setUp() = runBlocking {
        context = ApplicationProvider.getApplicationContext()
        FavoritesSortPrefs.save(context, FavoritesSortOrder.ALPHABETICAL)
        AppAudioOutput.initialize(context)
        AppInstrumentSession.initialize(context)
        PlaybackController.initialize(context)
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        userDb = Room.inMemoryDatabaseBuilder(context, UserDataDatabase::class.java).build()

        val sections = """{"verse":{"sectionName":"Verse","chords":[{"root":1,"beat":1,"duration":4}],"metadata":{"keys":[{"tonic":"C","scale":"major"}]}}}""".toByteArray()
        db.songDao().insertSong(Song("alpha", "artist-a", "Alpha Song", "https://example.test/alpha", "enriched", sections))
        db.songDao().insertSong(Song("middle", "artist-m", "Middle Song", "https://example.test/middle", "enriched", sections))
        db.songDao().insertSong(Song("zebra", "artist-z", "Zebra Song", "https://example.test/zebra", "enriched", sections))

        val playlistDao = userDb.playlistDao()
        playlistDao.ensureBuiltInPlaylist(PlaylistIds.FAVORITES, PlaylistIds.FAVORITES_NAME, 1L)
        playlistDao.addEntry(PlaylistEntry(PlaylistIds.FAVORITES, "alpha", addedAt = 100L))
        playlistDao.addEntry(PlaylistEntry(PlaylistIds.FAVORITES, "middle", addedAt = 200L))
        playlistDao.addEntry(PlaylistEntry(PlaylistIds.FAVORITES, "zebra", addedAt = 300L))
    }

    @After
    fun tearDown() {
        FavoritesSortPrefs.save(context, FavoritesSortOrder.ALPHABETICAL)
        db.close()
        userDb.close()
    }

    @Test
    fun homeFavoritesCanBeSortedAlphabeticallyAndByRecency() {
        val session = SongOctaveOffsetViewModel()
        composeRule.setContent {
            MaterialTheme { MainScreen(db, userDb, session) }
        }

        composeRule.waitUntil(5_000) {
            composeRule.onAllNodesWithText("Alpha Song").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag(FAVORITES_SORT_ALPHABETICAL_TEST_TAG)
            .assertIsDisplayed()
            .assertIsSelected()
        assertVerticalOrder("Alpha Song", "Middle Song", "Zebra Song")

        composeRule.onNodeWithTag(FAVORITES_SORT_RECENT_TEST_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(FAVORITES_SORT_RECENT_TEST_TAG).assertIsSelected()
        assertEquals(FavoritesSortOrder.RECENT, FavoritesSortPrefs.load(context))
        assertVerticalOrder("Zebra Song", "Middle Song", "Alpha Song")

        composeRule.onNodeWithTag(FAVORITES_SORT_ALPHABETICAL_TEST_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(FAVORITES_SORT_ALPHABETICAL_TEST_TAG).assertIsSelected()
        assertEquals(FavoritesSortOrder.ALPHABETICAL, FavoritesSortPrefs.load(context))
        assertVerticalOrder("Alpha Song", "Middle Song", "Zebra Song")
    }

    private fun assertVerticalOrder(first: String, second: String, third: String) {
        val firstTop = composeRule.onNodeWithText(first).getBoundsInRoot().top
        val secondTop = composeRule.onNodeWithText(second).getBoundsInRoot().top
        val thirdTop = composeRule.onNodeWithText(third).getBoundsInRoot().top
        assertTrue("Expected $first above $second ($firstTop < $secondTop)", firstTop < secondTop)
        assertTrue("Expected $second above $third ($secondTop < $thirdTop)", secondTop < thirdTop)
    }
}
