package com.expressive.files.ui.reactive

import androidx.compose.ui.geometry.Offset
import com.expressive.files.ui.motion.edgeScrollDistance
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReactivePhysicsTest {

    private class RecordingHaptic : HapticFeedback {
        val events = mutableListOf<HapticFeedbackType>()
        override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
            events += hapticFeedbackType
        }
    }

    @Test
    fun gestureState_tracksNormalizedProgressAndFiresSingleHapticAtThreshold() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val haptic = RecordingHaptic()
        val state = ReactiveGestureState(
            scope = scope,
            hapticFeedback = haptic,
            maxDragPx = 200f,
            triggerThresholdFraction = 0.5f
        )

        state.startDrag()
        state.onDragDelta(deltaPx = 50f, uptimeMillis = 10L, positionX = 50f, positionY = 0f)
        assertFalse(state.isThresholdCrossed)
        assertEquals(0.25f, state.normalizedProgress, 0.01f)
        assertEquals(0, haptic.events.size)

        // Cross 50% threshold (100px+)
        state.onDragDelta(deltaPx = 70f, uptimeMillis = 24L, positionX = 120f, positionY = 0f)
        assertTrue(state.isThresholdCrossed)
        assertEquals(1, haptic.events.size)
        assertEquals(HapticFeedbackType.TextHandleMove, haptic.events.first())

        // Drag further without re-firing duplicate haptic on same side
        state.onDragDelta(deltaPx = 40f, uptimeMillis = 40L, positionX = 160f, positionY = 0f)
        assertEquals(1, haptic.events.size)

        scope.cancel()
    }

    @Test
    fun scrollController_tracksOffsetDirectionAndCollapseFraction() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val controller = ReactiveScrollController(scope = scope, maxCollapsePx = 100f)

        controller.onPreScroll(Offset(0f, -60f), NestedScrollSource.UserInput)
        assertTrue(controller.isScrollingDown)
        assertEquals(60f, controller.scrollOffset, 0.01f)
        assertEquals(0.6f, controller.collapseFraction, 0.01f)
        assertTrue(controller.tiltDegrees in -3f..3f)

        controller.onPreScroll(Offset(0f, 30f), NestedScrollSource.UserInput)
        assertFalse(controller.isScrollingDown)
        assertEquals(30f, controller.scrollOffset, 0.01f)
        assertEquals(0.3f, controller.collapseFraction, 0.01f)

        scope.cancel()
    }

    @Test fun singleScrollStepIsCountedOnceAtEveryRefreshRate() {
        for (hz in listOf(60, 90, 120)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val controller = ReactiveScrollController(scope, maxCollapsePx = 1200f)
                val delta = Offset(0f, -900f / hz)
                repeat(hz) {
                    controller.onPreScroll(delta, NestedScrollSource.UserInput)
                    controller.onPostScroll(delta, Offset.Zero, NestedScrollSource.UserInput)
                }
                assertEquals("offset at $hz Hz", 900f, controller.scrollOffset, 0.1f)
                assertEquals(0.75f, controller.collapseFraction, 0.001f)
            } finally { scope.cancel() }
        }
    }

    @Test fun pressSpringLimitsReboundToTenPercent() {
        val spec = com.expressive.files.ui.motion.MotionSpecs.snappyBouncySpring<Float>()
        val damping = spec.dampingRatio.toDouble()
        val overshoot = kotlin.math.exp(-Math.PI * damping / kotlin.math.sqrt(1.0 - damping * damping))
        assertTrue("overshoot was $overshoot", overshoot <= 0.10)
    }

    @Test fun equalTimeProducesEqualTravelAndTilt() {
        for (hz in listOf(60, 90, 120)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                var now = 0L
                val controller = ReactiveScrollController(scope, clockNanos = { now })
                var distance = 0f
                repeat(hz) { i ->
                    val next = (i + 1L) * 1_000_000_000L / hz
                    distance += edgeScrollDistance(1200f, next - now)
                    now = next
                    controller.onPreScroll(Offset(0f, -1200f / hz), NestedScrollSource.UserInput)
                }
                assertEquals(1200f, distance, 0.01f)
                assertEquals(1200f, controller.scrollVelocity, 0.1f)
                assertEquals(0.75f, controller.tiltDegrees, 0.001f)
            } finally { scope.cancel() }
        }
    }

    @Test fun stalledFrameCannotJumpAcrossSeveralRows() {
        assertEquals(0f, edgeScrollDistance(1200f, -1L), 0f)
        assertEquals(-40f, edgeScrollDistance(-1000f, 500_000_000L), 0.001f)
    }
}
