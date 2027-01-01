package com.expressive.files.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import kotlin.math.abs

enum class PagerTransitionPlan {
    ALREADY_SETTLED,
    ANIMATE_ADJACENT,
    DIRECT_JUMP_SKIP_MIDDLE
}

/**
 * Decides how [DestinationPager] moves between top-level destinations.
 * Non-adjacent jumps (`Overview <-> Tools`) can snap directly past the intermediate `Files` page
 * when [skipMiddleJump] is enabled so Paging/directory composables aren't transiently created mid-slide.
 */
fun planDestinationTransition(
    currentPage: Int,
    currentOffsetFraction: Float,
    targetPage: Int,
    skipMiddleJump: Boolean
): PagerTransitionPlan {
    if (currentPage == targetPage && currentOffsetFraction == 0f) {
        return PagerTransitionPlan.ALREADY_SETTLED
    }
    if (skipMiddleJump && abs(currentPage - targetPage) > 1) {
        return PagerTransitionPlan.DIRECT_JUMP_SKIP_MIDDLE
    }
    return PagerTransitionPlan.ANIMATE_ADJACENT
}

/**
 * Tracks programmatic destination jumps with monotonically increasing tokens so rapid taps
 * or interrupted animations cancel older settles without fighting the settled-page collector.
 */
@Stable
class ProgrammaticNavTracker {
    var inFlight: Boolean = false
        private set

    var target: AppDestination? = null
        private set

    private var activeToken: Long = 0L

    fun beginTransition(destination: AppDestination): Long {
        val token = ++activeToken
        inFlight = true
        target = destination
        return token
    }

    fun isActive(token: Long): Boolean = inFlight && token == activeToken

    fun finishTransition(token: Long) {
        if (token == activeToken) {
            inFlight = false
        }
    }
}

/**
 * Keeps adjacent destinations uncomposed during cold start (and preserves FOSS/Play behavior
 * when [enableOpt] is false), then allows 1 adjacent page once initial startup work settles.
 */
fun resolveBeyondViewportPageCount(
    enableOpt: Boolean,
    startupSettled: Boolean
): Int = if (enableOpt && startupSettled) 1 else 0

data class FolderScrollKey(
    val tabId: String,
    val volumeKind: StorageVolumeKind,
    val path: String,
    val category: FileCategory
)

data class SavedScrollPosition(
    val index: Int = 0,
    val offset: Int = 0
)

/**
 * Bounded LRU store retaining per-tab, per-folder scroll indices across destination switches
 * (`Overview <-> Files <-> Tools`), tab toggles, and folder navigation.
 */
class FolderScrollPositionStore(
    private val maxEntries: Int = 120
) {
    private val entries = object : LinkedHashMap<FolderScrollKey, SavedScrollPosition>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<FolderScrollKey, SavedScrollPosition>?): Boolean =
            size > maxEntries
    }

    @Synchronized
    fun save(key: FolderScrollKey, index: Int, offset: Int) {
        entries[key] = SavedScrollPosition(index.coerceAtLeast(0), offset.coerceAtLeast(0))
    }

    @Synchronized
    fun get(key: FolderScrollKey): SavedScrollPosition? = entries[key]

    @Synchronized
    fun clearTab(tabId: String) {
        val iter = entries.keys.iterator()
        while (iter.hasNext()) {
            if (iter.next().tabId == tabId) {
                iter.remove()
            }
        }
    }

    val size: Int
        @Synchronized get() = entries.size
}

fun shouldSkipDestinationBrowseReload(
    enableOpt: Boolean,
    leavingVault: Boolean,
    hasMatchingLoadedContext: Boolean,
    searchQueryBlank: Boolean,
    hasLoadedItemsOrIdle: Boolean
): Boolean = enableOpt &&
    !leavingVault &&
    hasMatchingLoadedContext &&
    searchQueryBlank &&
    hasLoadedItemsOrIdle

fun shouldServeCategoryFromFreshCache(
    enableOpt: Boolean,
    hasCachedItems: Boolean,
    cacheAgeMillis: Long,
    freshnessTtlMillis: Long,
    isRecents: Boolean
): Boolean = enableOpt &&
    hasCachedItems &&
    !isRecents &&
    cacheAgeMillis in 0L until freshnessTtlMillis

fun isCategoryResultCurrent(
    requestGen: Long,
    activeGen: Long,
    requestCategory: FileCategory,
    currentCategory: FileCategory
): Boolean = requestGen == activeGen && requestCategory == currentCategory

fun areFileListsVisuallyEquivalent(
    old: List<FileItem>,
    new: List<FileItem>
): Boolean {
    if (old.size != new.size) return false
    for (i in old.indices) {
        val a = old[i]
        val b = new[i]
        if (a.path != b.path ||
            a.name != b.name ||
            a.sizeBytes != b.sizeBytes ||
            a.modifiedMillis != b.modifiedMillis ||
            a.colorTag != b.colorTag ||
            a.isBookmarked != b.isBookmarked ||
            a.isEncrypted != b.isEncrypted
        ) {
            return false
        }
    }
    return true
}

@Composable
fun BindFolderScrollPosition(
    store: FolderScrollPositionStore?,
    tabId: String,
    volumeKind: StorageVolumeKind,
    path: String,
    category: FileCategory,
    isGridView: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    gridState: androidx.compose.foundation.lazy.grid.LazyGridState,
    itemCount: Int
) {
    if (store == null) return
    val key = remember(tabId, volumeKind, path, category) {
        FolderScrollKey(tabId = tabId, volumeKind = volumeKind, path = path, category = category)
    }

    if (com.expressive.files.BuildConfig.ENABLE_COLD_START_OPT) {
        // Restore before observing. In particular a temporary empty list must not
        // publish (0, 0) over a remembered position while a category is loading.
        androidx.compose.runtime.LaunchedEffect(key, isGridView, listState, gridState, itemCount > 0) {
            val saved = store.restoreWhenReady(key, itemCount) ?: return@LaunchedEffect
            if (store.get(key) != null) {
                if (isGridView) {
                    if (gridState.firstVisibleItemIndex != saved.index || gridState.firstVisibleItemScrollOffset != saved.offset) {
                        gridState.scrollToItem(saved.index, saved.offset)
                    }
                } else if (listState.firstVisibleItemIndex != saved.index || listState.firstVisibleItemScrollOffset != saved.offset) {
                    listState.scrollToItem(saved.index, saved.offset)
                }
            }
            androidx.compose.runtime.snapshotFlow {
                if (isGridView) {
                    gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
                } else {
                    listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
                }
            }.collect { (index, offset) -> store.save(key, index, offset) }
        }
        return
    }

    androidx.compose.runtime.LaunchedEffect(key, isGridView, itemCount > 0) {
        if (itemCount <= 0) return@LaunchedEffect
        val saved = store.get(key) ?: return@LaunchedEffect
        if (saved.index == 0 && saved.offset == 0) return@LaunchedEffect
        val clampedIndex = saved.index.coerceIn(0, (itemCount - 1).coerceAtLeast(0))
        if (isGridView) {
            if (gridState.firstVisibleItemIndex != clampedIndex || gridState.firstVisibleItemScrollOffset != saved.offset) {
                gridState.scrollToItem(clampedIndex, saved.offset)
            }
        } else {
            if (listState.firstVisibleItemIndex != clampedIndex || listState.firstVisibleItemScrollOffset != saved.offset) {
                listState.scrollToItem(clampedIndex, saved.offset)
            }
        }
    }

    androidx.compose.runtime.LaunchedEffect(key, isGridView, listState, gridState) {
        androidx.compose.runtime.snapshotFlow {
            if (isGridView) {
                gridState.firstVisibleItemIndex to gridState.firstVisibleItemScrollOffset
            } else {
                listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
            }
        }.collect { (index, offset) ->
            store.save(key, index = index, offset = offset)
        }
    }
}

