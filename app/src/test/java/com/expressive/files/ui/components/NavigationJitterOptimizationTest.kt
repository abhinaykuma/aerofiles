package com.expressive.files.ui.components

import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationJitterOptimizationTest {

    @Test
    fun directJumpBetweenOverviewAndToolsSkipsIntermediateFilesOnlyWhenEnabled() {
        assertEquals(
            PagerTransitionPlan.DIRECT_JUMP_SKIP_MIDDLE,
            planDestinationTransition(
                currentPage = AppDestination.HOME.ordinal,
                currentOffsetFraction = 0f,
                targetPage = AppDestination.TOOLS.ordinal,
                skipMiddleJump = true
            )
        )
        assertEquals(
            PagerTransitionPlan.DIRECT_JUMP_SKIP_MIDDLE,
            planDestinationTransition(
                currentPage = AppDestination.TOOLS.ordinal,
                currentOffsetFraction = 0f,
                targetPage = AppDestination.HOME.ordinal,
                skipMiddleJump = true
            )
        )
        // Preserve legacy pager transition for FOSS/Play when flag is false
        assertEquals(
            PagerTransitionPlan.ANIMATE_ADJACENT,
            planDestinationTransition(
                currentPage = AppDestination.HOME.ordinal,
                currentOffsetFraction = 0f,
                targetPage = AppDestination.TOOLS.ordinal,
                skipMiddleJump = false
            )
        )
    }

    @Test
    fun adjacentDestinationChangesAndSettledStateAreHandledCleanly() {
        assertEquals(
            PagerTransitionPlan.ALREADY_SETTLED,
            planDestinationTransition(
                currentPage = AppDestination.BROWSE.ordinal,
                currentOffsetFraction = 0f,
                targetPage = AppDestination.BROWSE.ordinal,
                skipMiddleJump = true
            )
        )
        // Non-zero fractional offset (interrupted swipe settling back to same page) still settles via spring
        assertEquals(
            PagerTransitionPlan.ANIMATE_ADJACENT,
            planDestinationTransition(
                currentPage = AppDestination.BROWSE.ordinal,
                currentOffsetFraction = 0.24f,
                targetPage = AppDestination.BROWSE.ordinal,
                skipMiddleJump = true
            )
        )
        assertEquals(
            PagerTransitionPlan.ANIMATE_ADJACENT,
            planDestinationTransition(
                currentPage = AppDestination.HOME.ordinal,
                currentOffsetFraction = 0f,
                targetPage = AppDestination.BROWSE.ordinal,
                skipMiddleJump = true
            )
        )
        assertEquals(
            PagerTransitionPlan.ANIMATE_ADJACENT,
            planDestinationTransition(
                currentPage = AppDestination.BROWSE.ordinal,
                currentOffsetFraction = 0f,
                targetPage = AppDestination.TOOLS.ordinal,
                skipMiddleJump = true
            )
        )
    }

    @Test
    fun rapidDestinationChangesTrackLatestTargetWithoutDesync() {
        val navTracker = ProgrammaticNavTracker()
        val token1 = navTracker.beginTransition(AppDestination.TOOLS)
        val token2 = navTracker.beginTransition(AppDestination.BROWSE)

        assertFalse("Superseded transition should not commit page settle", navTracker.isActive(token1))
        assertTrue(navTracker.isActive(token2))
        assertEquals(AppDestination.BROWSE, navTracker.target)

        navTracker.finishTransition(token1) // stale completion ignored
        assertTrue(navTracker.inFlight)
        navTracker.finishTransition(token2)
        assertFalse(navTracker.inFlight)
    }

    @Test
    fun adjacentPagePrecompositionWaitsUntilStartupSettlesAndRespectsFlavor() {
        assertEquals(0, resolveBeyondViewportPageCount(enableOpt = true, startupSettled = false))
        assertEquals(1, resolveBeyondViewportPageCount(enableOpt = true, startupSettled = true))
        assertEquals(0, resolveBeyondViewportPageCount(enableOpt = false, startupSettled = true))
    }

    @Test
    fun folderScrollPositionStorePreservesAndEvictsByTabAndContext() {
        val store = FolderScrollPositionStore(maxEntries = 3)
        val keyA = FolderScrollKey("tab1", StorageVolumeKind.INTERNAL, "/storage/emulated/0", FileCategory.ALL)
        val keyB = FolderScrollKey("tab1", StorageVolumeKind.INTERNAL, "/storage/emulated/0/Download", FileCategory.ALL)
        val keyC = FolderScrollKey("tab2", StorageVolumeKind.INTERNAL, "/storage/emulated/0", FileCategory.IMAGES)
        val keyD = FolderScrollKey("tab2", StorageVolumeKind.INTERNAL, "/storage/emulated/0/DCIM", FileCategory.ALL)

        store.save(keyA, index = 12, offset = 45)
        store.save(keyB, index = 4, offset = 18)
        store.save(keyC, index = 30, offset = 90)

        assertEquals(SavedScrollPosition(12, 45), store.get(keyA))
        assertEquals(SavedScrollPosition(4, 18), store.get(keyB))

        // Saving keyD evicts least recently accessed entry (keyC if keyA/B were touched)
        store.save(keyD, index = 7, offset = 0)
        assertEquals(3, store.size)
        assertEquals(null, store.get(keyC))

        store.clearTab("tab1")
        assertEquals(null, store.get(keyA))
        assertEquals(null, store.get(keyB))
        assertEquals(SavedScrollPosition(7, 0), store.get(keyD))
    }

    @Test
    fun destinationReloadAndCategoryDeduplicationPreventDuplicateWork() {
        assertTrue(
            shouldSkipDestinationBrowseReload(
                enableOpt = true,
                leavingVault = false,
                hasMatchingLoadedContext = true,
                searchQueryBlank = true,
                hasLoadedItemsOrIdle = true
            )
        )
        assertFalse(
            shouldSkipDestinationBrowseReload(
                enableOpt = true,
                leavingVault = true,
                hasMatchingLoadedContext = true,
                searchQueryBlank = true,
                hasLoadedItemsOrIdle = true
            )
        )
        assertFalse(
            shouldSkipDestinationBrowseReload(
                enableOpt = false,
                leavingVault = false,
                hasMatchingLoadedContext = true,
                searchQueryBlank = true,
                hasLoadedItemsOrIdle = true
            )
        )
    }

    @Test
    fun freshCategoryCacheAvoidsRedundantQueryAndRejectsStaleResults() {
        assertTrue(
            shouldServeCategoryFromFreshCache(
                enableOpt = true,
                hasCachedItems = true,
                cacheAgeMillis = 1_200L,
                freshnessTtlMillis = 8_000L,
                isRecents = false
            )
        )
        assertFalse(
            shouldServeCategoryFromFreshCache(
                enableOpt = true,
                hasCachedItems = true,
                cacheAgeMillis = 10_000L,
                freshnessTtlMillis = 8_000L,
                isRecents = false
            )
        )
        assertFalse(
            shouldServeCategoryFromFreshCache(
                enableOpt = true,
                hasCachedItems = true,
                cacheAgeMillis = 100L,
                freshnessTtlMillis = 8_000L,
                isRecents = true
            )
        )
        assertFalse(
            isCategoryResultCurrent(
                requestGen = 1L,
                activeGen = 2L,
                requestCategory = FileCategory.IMAGES,
                currentCategory = FileCategory.IMAGES
            )
        )
        assertFalse(
            isCategoryResultCurrent(
                requestGen = 2L,
                activeGen = 2L,
                requestCategory = FileCategory.IMAGES,
                currentCategory = FileCategory.VIDEOS
            )
        )
        assertTrue(
            isCategoryResultCurrent(
                requestGen = 2L,
                activeGen = 2L,
                requestCategory = FileCategory.VIDEOS,
                currentCategory = FileCategory.VIDEOS
            )
        )
    }

    @Test
    fun visuallyEquivalentFileListsAvoidUnnecessaryPagingInvalidation() {
        val f1 = FileItem(
            id = "1",
            name = "a.jpg",
            path = "/storage/emulated/0/a.jpg",
            parentPath = "/storage/emulated/0",
            volumeKind = StorageVolumeKind.INTERNAL,
            isDirectory = false,
            category = FileCategory.IMAGES,
            extension = "jpg",
            mimeCategory = "image",
            sizeBytes = 1024L,
            formattedSize = "1 KB",
            modifiedMillis = 100L,
            formattedDate = "Today",
            mimeType = "image/jpeg"
        )
        val f2 = f1.copy(path = "/storage/emulated/0/b.jpg", name = "b.jpg")
        assertTrue(areFileListsVisuallyEquivalent(listOf(f1, f2), listOf(f1.copy(), f2.copy())))
        assertFalse(areFileListsVisuallyEquivalent(listOf(f1, f2), listOf(f1, f2.copy(sizeBytes = 2048L))))
        assertFalse(areFileListsVisuallyEquivalent(listOf(f1, f2), listOf(f2, f1)))
    }
}
