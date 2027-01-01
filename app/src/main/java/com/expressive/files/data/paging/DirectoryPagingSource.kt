package com.expressive.files.data.paging

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.PagingSource
import androidx.paging.PagingState
import com.expressive.files.data.DirectoryListing
import com.expressive.files.data.FileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

/**
 * Custom [PagingSource] for directory and category listings containing 5,000+ media or document files.
 *
 * How [PagingSource] works:
 * 1. **Keyed Page Requests ([load]):** Paging 3 invokes [load] with [PagingSource.LoadParams] carrying
 *    the page offset key (`null` on initial load, `0`-based item offset afterward) and `loadSize`.
 * 2. **Background Slicing on [Dispatchers.IO]:** On the first page request, [snapshotProvider] resolves
 *    and sorts the listing (applying current sort order, hidden-file toggle, and active browser tab path)
 *    once on `Dispatchers.IO`, caches it for that generation of the [PagingSource], and slices only
 *    the requested window (`pageSize = 60`) for immediate UI composition.
 * 3. **Bidirectional Keys ([LoadResult.Page]):** Returns `prevKey` (`null` at index 0) and `nextKey`
 *    (`null` once the end of the snapshot is reached) so `LazyColumn`/`LazyVerticalGrid` can prefetch
 *    smoothly ahead of 120Hz flings.
 * 4. **Scroll Anchor Preservation ([getRefreshKey]):** Computes the nearest page boundary around
 *    [PagingState.anchorPosition] when the list is invalidated (e.g., after rename, delete, or sort change).
 */
class DirectoryPagingSource(
    private val pageSize: Int = DEFAULT_PAGE_SIZE,
    private val snapshotProvider: suspend () -> List<FileItem>
) : PagingSource<Int, FileItem>() {

    @Volatile
    private var cachedSnapshot: List<FileItem>? = null

    override fun getRefreshKey(state: PagingState<Int, FileItem>): Int? {
        val anchor = state.anchorPosition ?: return null
        val page = state.closestPageToPosition(anchor) ?: return null
        return page.prevKey?.plus(pageSize) ?: page.nextKey?.minus(pageSize)?.coerceAtLeast(0)
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, FileItem> = withContext(Dispatchers.IO) {
        try {
            val allItems = cachedSnapshot ?: snapshotProvider().let { rows ->
                if (rows is DirectoryListing) rows else rows.distinctBy { it.path }
            }.also { cachedSnapshot = it }
            if (allItems.isEmpty()) {
                return@withContext LoadResult.Page(
                    data = emptyList(),
                    prevKey = null,
                    nextKey = null
                )
            }

            val startIndex = (params.key ?: 0).coerceIn(0, allItems.size)
            val sliceCount = params.loadSize.coerceAtLeast(pageSize)
            val endIndex = (startIndex + sliceCount).coerceAtMost(allItems.size)
            val slice = if (startIndex < endIndex) allItems.subList(startIndex, endIndex).toList() else emptyList()

            val prevKey = if (startIndex > 0) (startIndex - pageSize).coerceAtLeast(0) else null
            val nextKey = if (endIndex < allItems.size) endIndex else null

            LoadResult.Page(
                data = slice,
                prevKey = prevKey,
                nextKey = nextKey
            )
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (t: Throwable) {
            LoadResult.Error(t)
        }
    }

    companion object {
        const val DEFAULT_PAGE_SIZE = 60

        fun createDirectoryPager(
            pageSize: Int = DEFAULT_PAGE_SIZE,
            snapshotProvider: suspend () -> List<FileItem>
        ): Flow<PagingData<FileItem>> {
            return Pager(
                config = PagingConfig(
                    pageSize = pageSize,
                    initialLoadSize = pageSize,
                    prefetchDistance = 20,
                    enablePlaceholders = false
                ),
                pagingSourceFactory = {
                    DirectoryPagingSource(
                        pageSize = pageSize,
                        snapshotProvider = snapshotProvider
                    )
                }
            ).flow
        }
    }
}
