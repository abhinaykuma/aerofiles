package com.expressive.files.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.expressive.files.data.ColorTag
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.StorageVolumeKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HoldToDeleteButtonTest {

    private var clockMs: Long = 10_000L

    private fun testTrashItem(name: String, size: Long = 1024L, mod: Long = 100L) = FileItem(
        id = name,
        name = name,
        path = "/storage/emulated/0/.aerofiles_trash/$name",
        parentPath = "/storage/emulated/0/.aerofiles_trash",
        volumeKind = StorageVolumeKind.TRASH,
        isDirectory = false,
        category = FileCategory.DOCUMENTS,
        extension = "txt",
        mimeCategory = "document",
        sizeBytes = size,
        formattedSize = "1 KB",
        modifiedMillis = mod,
        formattedDate = "Today",
        mimeType = "text/plain"
    )

    private fun binScope(
        items: List<FileItem>,
        directoryItems: List<FileItem> = items,
        searchQuery: String = "",
        colorTag: ColorTag? = null,
        category: FileCategory = FileCategory.ALL,
        hasTrashAccess: Boolean = true,
        deleting: Boolean = false
    ) = resolveBinDeletionScope(
        isTrashVolume = true,
        searchQuery = searchQuery,
        activeColorTagFilter = colorTag,
        activeCategoryFilter = category,
        visibleItems = items,
        directoryItems = directoryItems,
        hasTrashAccess = hasTrashAccess,
        isDeletionInProgress = deleting
    )

    @Test
    fun simpleTap1000msAnd2999msHoldsDeleteNothing() {
        val items = listOf(testTrashItem("a.txt"), testTrashItem("b.txt"))
        val scope = binScope(items)
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })

        // Simple tap (0 ms -> release)
        assertTrue(coordinator.beginHold(scope))
        assertNull(coordinator.stepFrame(scope))
        coordinator.cancelHold()
        assertEquals(HoldToDeletePhase.IDLE, coordinator.phase)
        assertEquals(0f, coordinator.progress, 0.0001f)

        // 1,000 ms hold -> release
        clockMs = 20_000L
        assertTrue(coordinator.beginHold(scope))
        clockMs = 21_000L
        assertNull(coordinator.stepFrame(scope))
        assertEquals(1f / 3f, coordinator.progress, 0.01f)
        assertEquals(2, coordinator.remainingSeconds)
        coordinator.cancelHold()
        assertEquals(HoldToDeletePhase.IDLE, coordinator.phase)
        assertEquals(0f, coordinator.progress, 0.0001f)

        // 2,999 ms hold -> release (1 ms shy of commit!)
        clockMs = 30_000L
        assertTrue(coordinator.beginHold(scope))
        clockMs = 32_999L
        assertNull(coordinator.stepFrame(scope))
        assertEquals(HoldToDeletePhase.HOLDING, coordinator.phase)
        assertEquals(1, coordinator.remainingSeconds)
        coordinator.cancelHold()
        assertEquals(HoldToDeletePhase.IDLE, coordinator.phase)
        assertEquals(0f, coordinator.progress, 0.0001f)
    }

    @Test
    fun uninterrupted3000msHoldCommitsFrozenTargetsExactlyOnce() {
        val items = listOf(testTrashItem("doc1.pdf"), testTrashItem("doc2.pdf"))
        val scope = binScope(items)
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })

        clockMs = 50_000L
        assertTrue(coordinator.beginHold(scope))
        clockMs = 53_000L
        val committed = coordinator.stepFrame(scope)

        assertNotNull(committed)
        assertEquals(items.map { it.path }, committed)
        assertEquals(HoldToDeletePhase.DELETING, coordinator.phase)
        assertEquals(1f, coordinator.progress, 0.0001f)

        // Rapid subsequent frame/tap attempts while deleting cannot duplicate deletion
        assertNull(coordinator.stepFrame(scope))
        assertFalse(coordinator.beginHold(scope))
    }

    @Test
    fun secondHoldAfterEarlyReleaseAlwaysStartsFromZero() {
        val scope = binScope(listOf(testTrashItem("a.txt")))
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })

        clockMs = 1_000L
        assertTrue(coordinator.beginHold(scope))
        clockMs = 3_400L // 2,400 ms elapsed (80%)
        assertNull(coordinator.stepFrame(scope))
        assertEquals(0.8f, coordinator.progress, 0.01f)

        coordinator.cancelHold()
        assertEquals(0f, coordinator.progress, 0.0001f)
        assertEquals(3, coordinator.remainingSeconds)

        // Immediately start second hold; at +1,000 ms progress must be ~33%, NOT resumed at >100%
        clockMs = 3_500L
        assertTrue(coordinator.beginHold(scope))
        assertEquals(0f, coordinator.progress, 0.0001f)
        clockMs = 4_500L
        val res = coordinator.stepFrame(scope)
        assertNull(res)
        assertEquals(1f / 3f, coordinator.progress, 0.01f)
    }

    @Test
    fun pointerLeavingBoundsMultiTouchBackgroundAndRotationCancelCleanly() {
        val scope = binScope(listOf(testTrashItem("a.txt")))
        val buttonSize = Size(width = 300f, height = 56f)

        assertTrue(isPointerWithinButtonBounds(Offset(150f, 28f), buttonSize))
        assertFalse(isPointerWithinButtonBounds(Offset(-1f, 28f), buttonSize))
        assertFalse(isPointerWithinButtonBounds(Offset(301f, 28f), buttonSize))
        assertFalse(isPointerWithinButtonBounds(Offset(150f, -2f), buttonSize))
        assertFalse(isPointerWithinButtonBounds(Offset(150f, 57f), buttonSize))

        // Leaving bounds / multi-touch / backgrounding / rotation cancel coordinator cleanly
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })
        clockMs = 100L
        assertTrue(coordinator.beginHold(scope))
        clockMs = 2_000L
        assertNull(coordinator.stepFrame(scope))
        coordinator.cancelHold() // simulates pointer exit / multi-touch / ON_PAUSE / dispose on rotation
        assertEquals(HoldToDeletePhase.IDLE, coordinator.phase)
        assertEquals(0f, coordinator.progress, 0.0001f)
        clockMs = 5_000L
        assertNull(coordinator.stepFrame(scope))
    }

    @Test
    fun binContentsChangingDuringHoldCancelsAndProtectsNewFiles() {
        val initialItems = listOf(testTrashItem("old1.txt"), testTrashItem("old2.txt"))
        val initialScope = binScope(initialItems)
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })

        clockMs = 10_000L
        assertTrue(coordinator.beginHold(initialScope))
        clockMs = 11_800L
        assertNull(coordinator.stepFrame(initialScope))

        // New file arrives in Bin mid-hold -> signature changes -> cancel immediately, commit null
        val updatedItems = initialItems + testTrashItem("new_arrival.txt")
        val changedScope = binScope(updatedItems)
        clockMs = 13_200L
        assertNull(coordinator.stepFrame(changedScope))
        assertEquals(HoldToDeletePhase.IDLE, coordinator.phase)
        assertEquals(0f, coordinator.progress, 0.0001f)
    }

    @Test
    fun emptyOrFilteredBinCannotTriggerDeletionAndFailedDeleteRestoresButton() {
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })

        // Empty Bin cannot start hold or accessible confirm
        val emptyScope = binScope(emptyList())
        assertFalse(emptyScope.isEnabled)
        assertTrue(emptyScope.isEmpty)
        assertFalse(coordinator.beginHold(emptyScope))
        assertNull(coordinator.startAccessibleConfirmedDelete(emptyScope))

        // Filtered search / color tag / mismatch between visible and directory items blocks deletion
        val fullItems = listOf(testTrashItem("invoice.pdf"), testTrashItem("photo.jpg"))
        val searchFilteredScope = binScope(items = listOf(fullItems.first()), directoryItems = fullItems, searchQuery = "invoice")
        assertTrue(searchFilteredScope.isFilteredOrAmbiguous)
        assertFalse(searchFilteredScope.isEnabled)
        assertFalse(coordinator.beginHold(searchFilteredScope))
        assertNull(coordinator.startAccessibleConfirmedDelete(searchFilteredScope))

        val colorFilteredScope = binScope(items = fullItems, directoryItems = fullItems, colorTag = ColorTag.RED)
        assertTrue(colorFilteredScope.isFilteredOrAmbiguous)
        assertFalse(colorFilteredScope.isEnabled)

        // Failed deletion restores usable button cleanly
        val validScope = binScope(fullItems)
        clockMs = 100L
        assertTrue(coordinator.beginHold(validScope))
        clockMs = 3_100L
        val committed = coordinator.stepFrame(validScope)
        assertEquals(2, committed?.size)
        assertEquals(HoldToDeletePhase.DELETING, coordinator.phase)

        // Deletion fails -> VM notifies completion -> button returns to IDLE and can be held again
        coordinator.onDeletionFinished()
        assertEquals(HoldToDeletePhase.IDLE, coordinator.phase)
        assertEquals(0f, coordinator.progress, 0.0001f)
        assertTrue(coordinator.beginHold(validScope))
    }

    @Test
    fun accessibleConfirmRequiresExplicitTriggerAndSupportsRtlFillDirection() {
        val items = listOf(testTrashItem("x.bin"))
        val scope = binScope(items)
        val coordinator = HoldToDeleteCoordinator(clockMillis = { clockMs })

        val confirmed = coordinator.startAccessibleConfirmedDelete(scope)
        assertEquals(items.map { it.path }, confirmed)
        assertEquals(HoldToDeletePhase.DELETING, coordinator.phase)

        val ltrBounds = computeProgressFillBounds(width = 400f, progress = 0.25f, isRtl = false)
        assertEquals(0f, ltrBounds.first, 0.01f)
        assertEquals(100f, ltrBounds.second, 0.01f)

        val rtlBounds = computeProgressFillBounds(width = 400f, progress = 0.25f, isRtl = true)
        assertEquals(300f, rtlBounds.first, 0.01f)
        assertEquals(400f, rtlBounds.second, 0.01f)
    }
}
