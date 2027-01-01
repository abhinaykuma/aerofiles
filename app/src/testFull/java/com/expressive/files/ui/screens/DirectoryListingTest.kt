package com.expressive.files.ui.screens

import androidx.paging.PagingSource
import com.expressive.files.BuildConfig
import com.expressive.files.data.ColorTag
import com.expressive.files.data.DirectoryListing
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.paging.DirectoryPagingSource
import com.expressive.files.data.pathView
import com.expressive.files.data.inventoryBuckets
import com.expressive.files.data.recentWindow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class DirectoryListingTest {
    private fun track(n: Int, folder: String = "/music") = FileItem(
        id = "$n", name = "song.mp3", path = "$folder/$n.mp3", parentPath = folder,
        volumeKind = StorageVolumeKind.INTERNAL, isDirectory = false,
        category = FileCategory.AUDIO, extension = "mp3", mimeCategory = "audio",
        sizeBytes = 42, formattedSize = "42 B", modifiedMillis = 2,
        formattedDate = "Today", mimeType = "audio/mpeg"
    )

    @Test fun overviewCountsDocumentSubtypesOnceAndKeepsSpecialBucketsIndependent() {
        val pdf = track(1).copy(category = FileCategory.PDFS, sizeBytes = 5_000_000_000L)
        val doc = track(2).copy(category = FileCategory.DOCUMENTS, sizeBytes = 23L)
        val audio = track(3)
        val rows = listOf(pdf, doc, audio)
        val categories = listOf(FileCategory.AUDIO, FileCategory.DOCUMENTS, FileCategory.PDFS,
            FileCategory.WORD, FileCategory.RECENTS, FileCategory.DOWNLOADS, FileCategory.BOOKMARKS)
        val buckets = inventoryBuckets(categories, setOf(FileCategory.PDFS, FileCategory.DOCUMENTS, FileCategory.WORD),
            rows, listOf(doc), listOf(audio, pdf), listOf(pdf))
        assertEquals(categories, buckets.map { it.category })
        assertEquals(listOf(1, 2, 1, 0, 2, 1, 1), buckets.map { it.itemCount })
        assertEquals(listOf(42L, 5_000_000_023L, 5_000_000_000L, 0L, 5_000_000_042L, 23L,
            5_000_000_000L), buckets.map { it.totalBytes })
    }

    @Test fun boundedRecentsMatchStableSortWithTiesDuplicatesAndPreferredToolOutputs() {
        val indexed = List(10_000) { track(it).copy(modifiedMillis = (it * 677L) % 83) }
        val outputs = listOf(indexed[9].copy(name = "new", modifiedMillis = Long.MAX_VALUE),
            indexed[13].copy(modifiedMillis = 82L), indexed[9])
        for (sample in listOf(indexed, indexed.reversed(), indexed.sortedBy { it.modifiedMillis },
            indexed.take(7), emptyList())) {
            val expected = (outputs + sample).distinctBy { it.path }.sortedByDescending { it.modifiedMillis }.take(30)
            assertEquals(expected, recentWindow(outputs, sample))
        }
    }

    @Test fun fullUsesPreparedListingsAndKeepsDistinctPathsWithTheSameFilename() {
        assertTrue(BuildConfig.OPTIMIZE_FILE_LISTINGS)
        val a = track(1).copy(colorTag = ColorTag.RED)
        val b = track(1, "/other")
        val c = track(2).copy(colorTag = ColorTag.RED)
        val listing = DirectoryListing.fromUnique(listOf(c, b, a), indexTags = true)
        assertSame(listing, listing.forTag(null))
        assertEquals(listOf(c, b, a), listing)
        assertEquals(listOf(c, a), listing.forTag(ColorTag.RED))
        assertSame(listing.forTag(ColorTag.RED), listing.forTag(ColorTag.RED))
        assertTrue(listing.forTag(ColorTag.GREEN).isEmpty())
        assertEquals(listOf(c.path, b.path, a.path), listing.pathView())
    }

    @Test fun pagingAndSelectionReadOnlyTheRequestedWindowOfTenThousandRows() = runBlocking {
        var reads = 0
        val rows = object : AbstractList<FileItem>() {
            override val size = 10_000
            override fun get(index: Int): FileItem {
                reads++
                return track(index)
            }
        }
        val listing = DirectoryListing.fromUnique(rows)
        val paths = listing.pathView()
        assertEquals(0, reads)
        assertEquals("/music/9999.mp3", paths.last())
        assertEquals(1, reads)
        var calls = 0
        val source = DirectoryPagingSource { calls++; listing }
        val page = source.load(PagingSource.LoadParams.Refresh(null, 60, false)) as PagingSource.LoadResult.Page
        assertEquals(60, page.data.size)
        assertTrue("Reading a page scanned $reads rows", reads <= 61)
        val next = source.load(PagingSource.LoadParams.Append(60, 60, false)) as PagingSource.LoadResult.Page
        assertEquals(track(60), next.data.first())
        assertEquals(1, calls)
        assertTrue(reads <= 121)
    }

    @Test fun songsSkipGroupingAndGroupWorkRunsOffTheCallingThread() = runBlocking {
        val caller = Thread.currentThread()
        val rows = object : AbstractList<FileItem>() {
            override val size = 10
            override fun get(index: Int): FileItem {
                assertNotSame(caller, Thread.currentThread())
                return track(index)
            }
        }
        assertTrue(prepareAudioGroups(rows, AudioGroupTab.SONGS).isEmpty())
        assertEquals(10, prepareAudioGroups(rows, AudioGroupTab.ARTISTS).single().tracks.size)
    }

    @Test fun albumsPreservePlaybackOrderFallbacksAndFirstArtist() = runBlocking {
        val first = track(2).copy(album = "apple", artist = "Ada")
        val last = track(1).copy(album = "apple", artist = "Zed")
        val songs = listOf(first, track(4).copy(album = "Zoo"), track(8).copy(album = " "), last)
        val albums = prepareAudioGroups(songs, AudioGroupTab.ALBUMS)
        assertEquals(listOf("apple", "Single / Unknown Album", "Zoo"), albums.map { it.title })
        assertEquals("Ada • 2 track(s)", albums.first().subtitle)
        assertEquals(listOf(first, last), albums.first().tracks)
        assertEquals(listOf("artist:Ada", "artist:Unknown Artist", "artist:Zed"),
            prepareAudioGroups(songs, AudioGroupTab.ARTISTS).map { it.key })
    }

    @Test fun foldersWithMatchingNamesStaySeparateAndMissingGroupsDoNotExposeOtherTracks() = runBlocking {
        val a = track(1, "/one/Rock")
        val b = track(1, "/two/Rock")
        val rows = listOf(a, b, track(2, ""))
        val groups = prepareAudioGroups(rows, AudioGroupTab.FOLDERS)
        assertEquals(listOf("Device Audio", "Rock", "Rock"), groups.map { it.title })
        assertEquals(listOf(b), groups.tracksFor("folder:/two/Rock"))
        assertTrue(groups.tracksFor("folder:/missing").isEmpty())
        assertTrue(prepareAudioGroups(emptyList(), AudioGroupTab.ALBUMS).isEmpty())
    }
}
