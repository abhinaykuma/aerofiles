package com.expressive.files.data.paging

import androidx.paging.PagingSource
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DirectoryPagingSourceTest {

    private fun fakeItem(idx: Int, path: String = "/storage/emulated/0/Download/item_$idx.jpg"): FileItem =
        FileItem(
            id = "$path#$idx",
            name = "item_$idx.jpg",
            path = path,
            parentPath = "/storage/emulated/0/Download",
            volumeKind = StorageVolumeKind.INTERNAL,
            isDirectory = false,
            category = FileCategory.IMAGES,
            extension = "jpg",
            mimeCategory = "image",
            sizeBytes = 1024L,
            formattedSize = "1.0 KB",
            modifiedMillis = 1_700_000_000_000L + idx,
            formattedDate = "Today",
            mimeType = "image/jpeg"
        )

    @Test
    fun load_slicesPagesAndDeduplicatesDuplicatePaths() = runTest {
        val raw = (0 until 130).map { fakeItem(it) } + fakeItem(999, "/storage/emulated/0/Download/item_0.jpg")
        val pagingSource = DirectoryPagingSource(pageSize = 60) { raw }

        val firstPage = pagingSource.load(
            PagingSource.LoadParams.Refresh(key = null, loadSize = 60, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(60, firstPage.data.size)
        assertNull(firstPage.prevKey)
        assertEquals(60, firstPage.nextKey)

        val secondPage = pagingSource.load(
            PagingSource.LoadParams.Append(key = 60, loadSize = 60, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(60, secondPage.data.size)
        assertEquals(0, secondPage.prevKey)
        assertEquals(120, secondPage.nextKey)

        val finalPage = pagingSource.load(
            PagingSource.LoadParams.Append(key = 120, loadSize = 60, placeholdersEnabled = false)
        ) as PagingSource.LoadResult.Page
        assertEquals(10, finalPage.data.size)
        assertNull(finalPage.nextKey)

        val allLoadedPaths = (firstPage.data + secondPage.data + finalPage.data).map { it.path }
        assertEquals(130, allLoadedPaths.distinct().size)
        assertTrue(firstPage.data.first().name == "item_0.jpg")
    }
}
