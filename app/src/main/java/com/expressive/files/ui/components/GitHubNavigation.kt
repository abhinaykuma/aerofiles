package com.expressive.files.ui.components

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import com.expressive.files.data.ActiveSheet
import com.expressive.files.data.ActiveViewer
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.StorageVolumeKind

internal fun canReverseCategory(state: FileManagerUiState, target: AppDestination?): Boolean =
    target == AppDestination.HOME && state.currentDestination == AppDestination.BROWSE &&
        state.currentVolumeKind == StorageVolumeKind.INTERNAL && state.activeCategoryFilter != FileCategory.ALL &&
        !state.isVaultUnlocked && !state.showVaultUnlock && !state.showVaultReset &&
        !state.isSelectionMode && !state.showGlobalSearch && !state.showSettings &&
        !state.showAutomationOverlay && !state.showSupport && !state.audioState.isNowPlayingExpanded &&
        state.activeViewer is ActiveViewer.None && state.activeSheet is ActiveSheet.None

internal fun rootPrefetch(configured: Int, standalone: Boolean, transitioning: Boolean): Int =
    if (standalone && transitioning) 0 else configured

// The analyzer and category grid can both link to the same category. Resolve
// against visible tiles in the restored layout, never an offscreen old position.
internal class ReturnTile(private val request: CategoryRevealRequest) {
    var center: Offset? = null
        private set

    fun report(category: FileCategory, point: Offset) {
        if (category != request.category) return
        val origin = request.originInRoot ?: return
        val previous = center
        if (previous == null || (point - origin).getDistanceSquared() < (previous - origin).getDistanceSquared()) {
            center = point
        }
    }
}

internal val LocalReturnTile = staticCompositionLocalOf<ReturnTile?> { null }

internal fun FolderScrollPositionStore.restoreWhenReady(key: FolderScrollKey, count: Int): SavedScrollPosition? {
    if (count <= 0) return null
    val saved = get(key) ?: return SavedScrollPosition()
    return if (saved.index >= count) SavedScrollPosition(count - 1, 0) else saved
}
