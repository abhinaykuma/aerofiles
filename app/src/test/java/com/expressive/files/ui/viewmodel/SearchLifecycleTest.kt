package com.expressive.files.ui.viewmodel

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SearchLifecycleTest {
    @Test fun invalidationRetiresPendingRequestsAndClearFiresOnce() = runTest {
        val events = mutableListOf<String>()
        val search = SearchDebouncer<String, String>(
            backgroundScope, 250L, String::isBlank, { it }, {}, { events.add("clear") },
            { events.add(it); it }, { _, _ -> }
        )
        search.update("previous tab")
        runCurrent()
        search.invalidate()
        advanceTimeBy(300)
        search.update("")
        runCurrent()
        assertEquals(listOf("clear"), events)
    }

    @Test fun newInputCancelsRunningSearchBeforeNextDebounceExpires() = runTest {
        val events = mutableListOf<String>()
        val search = SearchDebouncer<String, String>(
            backgroundScope, 250L, String::isBlank, { it }, {}, {},
            { delay(100); it }, { _, value -> events.add(value) }
        )
        search.submitNow("old")
        runCurrent()
        search.update("new")
        advanceTimeBy(400)
        assertEquals(listOf("new"), events)
    }
}
