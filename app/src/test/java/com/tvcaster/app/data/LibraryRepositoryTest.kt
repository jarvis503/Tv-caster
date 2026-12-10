package com.tvcaster.app.data

import androidx.test.core.app.ApplicationProvider
import com.tvcaster.app.detect.Source
import com.tvcaster.app.detect.SourceHeaders
import com.tvcaster.app.detect.SourceType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class LibraryRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: LibraryRepository

    @Before
    fun setup() {
        database = AppDatabase.createInMemory(ApplicationProvider.getApplicationContext())
        repository = LibraryRepository(database)
    }

    @After
    fun teardown() {
        database.close()
    }

    @Test
    fun bookmarksToggleRenameAndDelete() = runTest {
        val added = repository.toggleBookmark("Archive", "https://archive.org")
        assertTrue(added)

        val list = repository.bookmarks.first()
        assertEquals(1, list.size)
        repository.updateBookmarkTitle(list[0], "Internet Archive")
        assertEquals("Internet Archive", repository.bookmarks.first()[0].title)

        val removed = repository.toggleBookmark("Archive", "https://archive.org")
        assertFalse(removed)
        assertTrue(repository.bookmarks.first().isEmpty())
    }

    @Test
    fun historyCountsVisitsSearchesAndClearsRange() = runTest {
        repository.recordVisit("https://example.com/v1", "Video One", isVideo = true)
        repository.recordVisit("https://example.com/v1", "Video One", isVideo = true)
        repository.recordVisit("https://example.com/news", "News", isVideo = false)

        val mostVisited = repository.mostVisited.first()
        assertEquals("https://example.com/v1", mostVisited[0].url)
        assertEquals(2, mostVisited[0].visitCount)

        val videoOnly = repository.recentVideos.first()
        assertEquals(1, videoOnly.size)

        val searchRes = repository.searchHistory("News").first()
        assertEquals(1, searchRes.size)

        repository.clearAllHistory()
        assertTrue(repository.history.first().isEmpty())
    }

    @Test
    fun queueAndPlaylistReorderWork() = runTest {
        val s1 = Source(url = "https://cdn.example.com/1.mp4", type = SourceType.MP4, title = "First", headers = SourceHeaders(referer = "https://site.test"))
        val s2 = Source(url = "https://cdn.example.com/2.mp4", type = SourceType.MP4, title = "Second")

        repository.addToQueue(s1)
        repository.addToQueue(s2)

        val queue = repository.ensureQueuePlaylist()
        val initial = repository.getPlaylistItemsOnce(queue.id)
        assertEquals(listOf("First", "Second"), initial.map { it.title })

        repository.movePlaylistItem(queue.id, 0, 1)
        val reordered = repository.getPlaylistItemsOnce(queue.id)
        assertEquals(listOf("Second", "First"), reordered.map { it.title })
        assertEquals("https://site.test", repository.toSource(reordered[1]).headers.referer)
    }
}
