package com.expressive.files.ui.components

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import com.expressive.files.data.MotionFeel
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class CategoryRevealTransitionTest {

    @Test
    fun originConversionHandlesHostInsetPortraitLandscapeAndRtl() {
        val portraitHost = Rect(left = 0f, top = 84f, right = 1080f, bottom = 2240f)
        val tileCenterRoot = Offset(900f, 1100f)
        val local = convertRootOriginToHost(tileCenterRoot, portraitHost)
        assertEquals(900f, local.x, 0.01f)
        assertEquals(1016f, local.y, 0.01f)

        val landscapeHost = Rect(left = 120f, top = 64f, right = 2280f, bottom = 1020f)
        val landscapeTile = Offset(420f, 500f)
        val localLandscape = convertRootOriginToHost(landscapeTile, landscapeHost)
        assertEquals(300f, localLandscape.x, 0.01f)
        assertEquals(436f, localLandscape.y, 0.01f)

        // Null origin or unattached host falls back to center of available area
        val fallback = convertRootOriginToHost(null, portraitHost)
        assertEquals(540f, fallback.x, 0.01f)
        assertEquals((2240f - 84f) / 2f, fallback.y, 0.01f)
    }

    @Test
    fun farthestCornerRadiusCoversScreenAcrossPortraitLandscapeAndScrolledTiles() {
        val portraitWidth = 1080f
        val portraitHeight = 2200f
        val topLeftTile = Offset(180f, 220f)
        val radiusPortrait = revealRadiusForHost(portraitWidth, portraitHeight, topLeftTile)
        assertEquals(hypot(1080f - 180f, 2200f - 220f), radiusPortrait, 0.05f)

        val landscapeWidth = 2200f
        val landscapeHeight = 1080f
        val bottomRightScrolled = Offset(1980f, 960f)
        val radiusLandscape = revealRadiusForHost(landscapeWidth, landscapeHeight, bottomRightScrolled)
        assertEquals(hypot(1980f, 960f), radiusLandscape, 0.05f)
    }

    @Test
    fun monotonicRevealProgressNeverShrinksDuringSpringSettle() {
        val tracker = MonotonicRevealProgress()
        assertEquals(0f, tracker.current, 0.0001f)

        assertEquals(0.45f, tracker.update(0.45f), 0.0001f)
        assertEquals(0.92f, tracker.update(0.92f), 0.0001f)
        // Simulate spring overshoot above 1.0 followed by settle back to 0.992 -> stays monotonic at 1.0!
        assertEquals(1.0f, tracker.update(1.04f), 0.0001f)
        assertEquals(1.0f, tracker.update(0.992f), 0.0001f)
        assertEquals(1.0f, tracker.update(0.985f), 0.0001f)

        tracker.reset()
        assertEquals(0f, tracker.current, 0.0001f)
    }

    @Test
    fun motionFeelProducesDistinctSpringPhysicsWithoutFixedDurationCurves() {
        val snappy = categoryRevealSpring(MotionFeel.SNAPPY)
        val expressive = categoryRevealSpring(MotionFeel.EXPRESSIVE)
        val gentle = categoryRevealSpring(MotionFeel.GENTLE)

        assertTrue(snappy.stiffness > expressive.stiffness)
        assertTrue(expressive.stiffness > gentle.stiffness)
    }

    @Test
    fun guardChecksPreventRevealOnFossPlayVaultOrZeroSizedHosts() {
        assertFalse(
            canStartCategoryReveal(
                enableOpt = false,
                isVaultVisible = false,
                hostWidth = 1080f,
                hostHeight = 2000f
            )
        )
        assertFalse(
            canStartCategoryReveal(
                enableOpt = true,
                isVaultVisible = true,
                hostWidth = 1080f,
                hostHeight = 2000f
            )
        )
        assertFalse(
            canStartCategoryReveal(
                enableOpt = true,
                isVaultVisible = false,
                hostWidth = 0f,
                hostHeight = 2000f
            )
        )
        assertTrue(
            canStartCategoryReveal(
                enableOpt = true,
                isVaultVisible = false,
                hostWidth = 1080f,
                hostHeight = 2000f
            )
        )
    }

    @Test
    fun coordinatorHandlesRapidTapsInterruptionsBackAndFallbackCleanly() {
        val coordinator = CategoryRevealCoordinator()

        val req1 = coordinator.requestReveal(FileCategory.IMAGES, Offset(200f, 300f))
        assertTrue(coordinator.shouldSuppressHorizontalSlide(AppDestination.BROWSE))

        // Rapid second category tap supersedes first token cleanly
        val req2 = coordinator.requestReveal(FileCategory.VIDEOS, Offset(600f, 300f))
        assertTrue(coordinator.isCurrent(req2.token))
        assertFalse(coordinator.isCurrent(req1.token))

        // Stale completion for req1 does not clear req2
        coordinator.finishIfMatch(req1.token)
        assertTrue(coordinator.isRevealingOrPending)

        // Back / navigation away from BROWSE clears reveal immediately
        coordinator.onDestinationChanged(AppDestination.HOME)
        assertFalse(coordinator.isRevealingOrPending)
        assertNull(coordinator.activeRequest)
        assertFalse(coordinator.shouldSuppressHorizontalSlide(AppDestination.BROWSE))

        // Capture failure fallback clears active reveal immediately without throwing
        val req3 = coordinator.requestReveal(FileCategory.PDFS, Offset(400f, 900f))
        coordinator.onCaptureFailed(req3.token)
        assertFalse(coordinator.isRevealingOrPending)

        // Cancellation / rotation reset clears all state cleanly
        val req4 = coordinator.requestReveal(FileCategory.AUDIO, Offset(800f, 300f))
        assertTrue(coordinator.isCurrent(req4.token))
        coordinator.cancelAll(CancellationException("rotated"))
        assertFalse(coordinator.isRevealingOrPending)
    }
}
