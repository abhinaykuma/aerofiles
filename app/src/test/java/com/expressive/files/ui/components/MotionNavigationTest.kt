package com.expressive.files.ui.components

import com.expressive.files.data.AppDestination
import org.junit.Assert.*
import org.junit.Test

class MotionNavigationTest {
    @Test fun swipesRespectThresholdBoundsAndLayoutDirection() {
        assertEquals(1, swipeTarget(1, 3, -25f, 36f, false))
        assertEquals(2, swipeTarget(1, 3, -65f, 36f, false))
        assertEquals(0, swipeTarget(1, 3, -65f, 36f, true))
        assertEquals(0, swipeTarget(0, 3, 85f, 36f, false))
        assertEquals(2, swipeTarget(2, 3, -250f, 36f, false))
        assertEquals(0, swipeTarget(0, 1, -50f, 36f, false))
    }

    @Test fun revealReachesEveryCornerEvenNearAnEdge() {
        assertEquals(500f, revealRadius(300f,400f,0f,0f),0.01f)
        assertEquals(250f, revealRadius(300f,400f,150f,200f),0.01f)
        assertEquals(500f, revealRadius(320f,440f,300f,40f),0.01f)
    }

    @Test fun pullIsLimitedToActiveStoragePages() {
        assertTrue(canPull(AppDestination.HOME, AppDestination.HOME, true))
        assertTrue(canPull(AppDestination.BROWSE, AppDestination.BROWSE, true))
        assertFalse(canPull(AppDestination.TOOLS, AppDestination.TOOLS, true))
        assertFalse(canPull(AppDestination.HOME, AppDestination.BROWSE, true))
        assertFalse(canPull(AppDestination.BROWSE, AppDestination.BROWSE, false))
    }
}
