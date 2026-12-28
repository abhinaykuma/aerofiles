package com.expressive.files.ui.viewmodel

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class SearchDebounceTest {

    private data class TestReq(
        val query: String,
        val folder: String = "/storage/emulated/0/Download",
        val tabId: String = "tab_1"
    )

    @Test
    fun rapidTyping_executesOnlyOneFinalSearchAfterDebounceWindow() = runTest {
        val executions = mutableListOf<String>()
        val results = mutableListOf<String>()
        val clearedCount = AtomicInteger(0)

        val debouncer = SearchDebouncer<TestReq, String>(
            scope = backgroundScope,
            debounceMillis = 250L,
            isBlank = { it.query.isBlank() },
            requestIdentity = { it.copy(query = it.query.trim()) },
            onStart = {},
            onCleared = { clearedCount.incrementAndGet() },
            execute = { req ->
                executions += req.query
                "result:${req.query}"
            },
            onResult = { _, res -> results += res }
        )

        "quarterly".indices.forEach { end ->
            debouncer.update(TestReq("quarterly".substring(0, end + 1)))
            advanceTimeBy(45L)
            runCurrent()
        }

        // Before 250ms quiet window completes, zero expensive searches ran
        assertEquals(emptyList<String>(), executions)

        advanceTimeBy(260L)
        runCurrent()

        assertEquals(listOf("quarterly"), executions)
        assertEquals(listOf("result:quarterly"), results)
        debouncer.close()
    }

    @Test
    fun immediateSubmit_runsImmediatelyAndDuplicateQueryIsSkipped() = runTest {
        val executions = mutableListOf<String>()
        val debouncer = SearchDebouncer<TestReq, String>(
            scope = backgroundScope,
            debounceMillis = 350L,
            isBlank = { it.query.isBlank() },
            requestIdentity = { it.copy(query = it.query.trim()) },
            onStart = {},
            onCleared = {},
            execute = { req ->
                executions += req.query
                req.query
            },
            onResult = { _, _ -> }
        )

        debouncer.submitNow(TestReq("invoice"))
        runCurrent()
        assertEquals(listOf("invoice"), executions)

        // Identical active query with trailing whitespace should not restart work
        debouncer.update(TestReq("invoice "))
        advanceTimeBy(400L)
        runCurrent()
        assertEquals(listOf("invoice"), executions)

        // Clearing search cancels and restores immediately at 0ms
        var cleared = false
        val clearAware = SearchDebouncer<TestReq, String>(
            scope = backgroundScope,
            debounceMillis = 250L,
            isBlank = { it.query.isBlank() },
            requestIdentity = { it },
            onStart = {},
            onCleared = { cleared = true },
            execute = { req -> req.query },
            onResult = { _, _ -> }
        )
        clearAware.update(TestReq("abc"))
        advanceTimeBy(50L)
        clearAware.update(TestReq(""))
        assertTrue(cleared)

        debouncer.close()
        clearAware.close()
    }

    @Test
    fun tabOrFolderChange_cancelsStaleInFlightSearchAndPreventsStaleOverwrite() = runTest {
        val delivered = mutableListOf<Pair<String, String>>()
        val cancelledFlags = mutableListOf<Boolean>()

        val debouncer = SearchDebouncer<TestReq, String>(
            scope = backgroundScope,
            debounceMillis = 250L,
            isBlank = { it.query.isBlank() },
            requestIdentity = { it },
            onStart = {},
            onCleared = {},
            execute = { req ->
                try {
                    delay(200L)
                    "${req.tabId}:${req.folder}:${req.query}"
                } catch (ce: CancellationException) {
                    cancelledFlags += true
                    throw ce
                }
            },
            onResult = { req, res -> delivered += req.tabId to res }
        )

        debouncer.submitNow(TestReq("budget", folder = "/Docs", tabId = "tab_1"))
        runCurrent()
        advanceTimeBy(100L)
        runCurrent()

        // User switches tab/folder before first search completes
        debouncer.submitNow(TestReq("budget", folder = "/Photos", tabId = "tab_2"))
        runCurrent()
        advanceTimeBy(250L)
        runCurrent()

        assertTrue(cancelledFlags.isNotEmpty())
        assertEquals(listOf("tab_2" to "tab_2:/Photos:budget"), delivered)
        debouncer.close()
    }
}
