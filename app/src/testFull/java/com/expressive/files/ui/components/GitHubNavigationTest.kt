package com.expressive.files.ui.components

import androidx.compose.ui.geometry.Offset
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeKind
import org.junit.Assert.*
import org.junit.Test

class GitHubNavigationTest {
    private val images = FileManagerUiState(
        currentDestination = AppDestination.BROWSE,
        activeCategoryFilter = FileCategory.IMAGES
    )

    @Test fun onlyAnUnobstructedReturnToOverviewMayReverse() {
        val home = AppDestination.HOME
        assertTrue(canReverseCategory(images, home))
        assertFalse(canReverseCategory(images, AppDestination.TOOLS))
        assertFalse(canReverseCategory(images, AppDestination.BROWSE))
        assertFalse(canReverseCategory(images.copy(activeCategoryFilter = FileCategory.ALL), home))
        assertFalse(canReverseCategory(images.copy(selectedPaths = setOf("a")), home))
        assertFalse(canReverseCategory(images.copy(showSettings = true), home))
        assertFalse(canReverseCategory(images.copy(currentVolumeKind = StorageVolumeKind.VAULT), home))
        assertFalse(canReverseCategory(images.copy(isVaultUnlocked = true), home))
        assertFalse(canReverseCategory(images.copy(showVaultUnlock = true), home))
        assertFalse(canReverseCategory(images.copy(currentDestination = home), home))
    }

    @Test fun returningCommitsOnceAndNeverUsesAnotherCategory() {
        val state = CategoryRevealCoordinator()
        val open = state.requestReveal(FileCategory.IMAGES, Offset(20f, 300f))
        state.opened(open.token)
        assertNull(state.activeRequest)
        var commits = 0
        assertFalse(state.beginReturn(FileCategory.VIDEOS) { commits++ })
        assertTrue(state.beginReturn(FileCategory.IMAGES) { commits++ })
        assertTrue(state.returning)
        assertTrue(state.beginReturn(FileCategory.IMAGES) { commits += 100 })
        state.commitReturn(open.token)
        state.commitReturn(open.token)
        assertEquals(1, commits)
        state.onDestinationChanged(AppDestination.HOME)
        assertFalse(state.returning)
        assertFalse(state.beginReturn(FileCategory.IMAGES) { commits++ })
    }

    @Test fun backCanInterruptOpeningAndSupersededCloseCannotNavigate() {
        val state = CategoryRevealCoordinator()
        val first = state.requestReveal(FileCategory.IMAGES, Offset(50f, 400f))
        var commits = 0
        assertTrue(state.beginReturn(FileCategory.IMAGES) { commits++ })
        state.opened(first.token)
        assertTrue(state.returning)
        val second = state.requestReveal(FileCategory.AUDIO, Offset(30f, 75f))
        state.commitReturn(first.token)
        assertEquals(0, commits)
        assertTrue(state.isCurrent(second.token))
        state.opened(second.token)
        state.cancelAll()
        assertFalse(state.beginReturn(FileCategory.AUDIO) { commits++ })
    }

    @Test fun unavailableOriginsFallBackAndNearestVisibleMatchingTileWins() {
        val state = CategoryRevealCoordinator()
        state.opened(state.requestReveal(FileCategory.IMAGES, null).token)
        assertFalse(state.beginReturn(FileCategory.IMAGES) {})
        val request = state.requestReveal(FileCategory.IMAGES, Offset(70f, 200f))
        val tiles = ReturnTile(request)
        tiles.report(FileCategory.VIDEOS, Offset(70f, 200f))
        assertNull(tiles.center)
        tiles.report(FileCategory.IMAGES, Offset(200f, 310f))
        tiles.report(FileCategory.IMAGES, Offset(72f, 198f))
        tiles.report(FileCategory.IMAGES, Offset(450f, 802f))
        assertEquals(Offset(72f, 198f), tiles.center)
    }

    @Test fun emptyLoadingPassDoesNotOverwriteSavedPositionAndSmallerListsClamp() {
        val key = FolderScrollKey("tab", StorageVolumeKind.INTERNAL, "/", FileCategory.IMAGES)
        val store = FolderScrollPositionStore()
        store.save(key, 55, 19)
        assertNull(store.restoreWhenReady(key, 0))
        assertEquals(SavedScrollPosition(55, 19), store.restoreWhenReady(key, 80))
        assertEquals(SavedScrollPosition(3, 0), store.restoreWhenReady(key, 4))
        assertEquals(SavedScrollPosition(), store.restoreWhenReady(key.copy(category = FileCategory.VIDEOS), 35))
    }

    @Test fun onlyCategoryTransitionsPauseAdjacentPageWarmup() {
        assertEquals(0, rootPrefetch(1, true, true))
        assertEquals(1, rootPrefetch(1, true, false))
        assertEquals(0, rootPrefetch(0, true, false))
        assertEquals(1, rootPrefetch(1, false, true))
    }
}
