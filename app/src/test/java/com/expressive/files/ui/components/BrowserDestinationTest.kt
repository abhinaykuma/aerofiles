package com.expressive.files.ui.components

import com.expressive.files.data.AppDestination
import com.expressive.files.data.FileCategory
import org.junit.Assert.*
import org.junit.Test

class BrowserDestinationTest {
    @Test fun githubSwipesGoDirectlyBetweenOverviewAndTools() {
        val tabs = navigationTabs(true)
        assertEquals(listOf(AppDestination.HOME, AppDestination.TOOLS), tabs)
        assertEquals(AppDestination.TOOLS, tabs[swipeTarget(0, tabs.size, -80f, 36f, false)])
        assertEquals(AppDestination.HOME, tabs[swipeTarget(1, tabs.size, 80f, 36f, false)])
    }

    @Test fun launchingInFilesOpensTheBrowserOutsideThePager() {
        val tabs = navigationTabs(true)
        assertFalse(tabs.contains(AppDestination.BROWSE))
        assertEquals(0, rootPage(AppDestination.BROWSE, tabs))
        assertEquals(1, rootPage(AppDestination.TOOLS, tabs))
        assertEquals(1, rootPage(AppDestination.BROWSE, navigationTabs(false)))
        assertEquals(AppDestination.entries.toList(), navigationTabs(false))
    }

    @Test fun onlyTheTappedCategoryCanStartAReveal() {
        val reveal = CategoryRevealCoordinator()
        val first = reveal.requestReveal(FileCategory.IMAGES, null)
        val second = reveal.requestReveal(FileCategory.VIDEOS, null)
        assertNull(reveal.requestFor(AppDestination.BROWSE, FileCategory.IMAGES))
        assertNull(reveal.requestFor(AppDestination.HOME, FileCategory.VIDEOS))
        reveal.finishIfMatch(first.token)
        assertEquals(second, reveal.requestFor(AppDestination.BROWSE, FileCategory.VIDEOS))
        reveal.finishIfMatch(second.token)
        assertNull(reveal.requestFor(AppDestination.BROWSE, FileCategory.VIDEOS))
    }
}
