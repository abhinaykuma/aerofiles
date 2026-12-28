package com.expressive.files.ui.viewmodel

import com.expressive.files.BuildConfig
import com.expressive.files.data.AppDestination
import com.expressive.files.data.AppearanceSettings
import com.expressive.files.data.CleanerLoadStatus
import com.expressive.files.data.initialDestination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
class ColdStartCoordinatorTest {

    @Test
    fun fullFlavor_enablesDedicatedColdStartFlag_withoutUsingUpdaterFlag() {
        assertTrue(BuildConfig.ENABLE_COLD_START_OPT)
    }

    @Test
    fun loadStartupReadsConcurrently_runsInParallel_andRespectsTimeoutAndCachePolicy() = runTest {
        var timelineMs = 0L
        val fastResult = loadStartupReadsConcurrently(
            cacheTimeoutMillis = 200L,
            loadEnv = {
                delay(40L)
                timelineMs = testScheduler.currentTime
                StartupAccess(allAccess = true, mediaAccess = true)
            },
            loadAppearance = {
                delay(40L)
                AppearanceSettings(startInFiles = false)
            },
            loadCache = {
                delay(40L)
                "cached_ok"
            },
            cacheAllowed = { it.hasAnyReadable }
        )
        assertTrue("Expected concurrent execution (< 100ms), got ${timelineMs}ms", timelineMs < 100L)
        assertEquals(StartupAccess(true, true), fastResult.access)
        assertEquals(AppearanceSettings(startInFiles = false), fastResult.appearance)
        assertEquals("cached_ok", fastResult.cached)
        assertTrue(fastResult.cacheAllowed)

        // Timed-out slow cache must NOT delay initial startup indefinitely
        val timedOut = loadStartupReadsConcurrently(
            cacheTimeoutMillis = 50L,
            loadEnv = { StartupAccess(allAccess = true, mediaAccess = true) },
            loadAppearance = { AppearanceSettings(startInFiles = true) },
            loadCache = {
                delay(500L)
                "too_slow"
            },
            cacheAllowed = { it.hasAnyReadable }
        )
        assertNull(timedOut.cached)
        assertEquals(true, timedOut.appearance?.startInFiles)
    }

    @Test
    fun loadStartupReadsConcurrently_corruptCacheOrPermissionDenied_neverExposesStaleCache() = runTest {
        val corrupt = loadStartupReadsConcurrently(
            cacheTimeoutMillis = 200L,
            loadEnv = { StartupAccess(allAccess = true, mediaAccess = true) },
            loadAppearance = { throw IllegalStateException("Corrupt prefs") },
            loadCache = { throw IllegalStateException("Corrupt snapshot JSON") },
            cacheAllowed = { it.hasAnyReadable }
        )
        assertNull(corrupt.appearance)
        assertNull(corrupt.cached)
        assertTrue(corrupt.cacheAllowed)

        val coord = ColdStartCoordinator(enabled = true)
        val deniedGate = CompletableDeferred<String>()
        var cacheLoadCancelled = false
        val denied = loadStartupReadsConcurrently(
            cacheTimeoutMillis = 200L,
            loadEnv = { StartupAccess(allAccess = false, mediaAccess = false) },
            loadAppearance = { AppearanceSettings() },
            loadCache = {
                try {
                    deniedGate.await()
                } catch (ce: CancellationException) {
                    cacheLoadCancelled = true
                    throw ce
                }
            },
            cacheAllowed = { coord.shouldAcceptCachedSnapshot(it) }
        )
        assertFalse(denied.cacheAllowed)
        assertNull(denied.cached)
        assertTrue(cacheLoadCancelled)
    }

    @Test
    fun allAccessToMediaOnlyDowngrade_clearsCleanerStateWhileAllowingMediaRefresh() = runTest {
        val coord = ColdStartCoordinator(enabled = true)
        val fullAccess = StartupAccess(allAccess = true, mediaAccess = true)
        val mediaOnly = StartupAccess(allAccess = false, mediaAccess = true)
        val cleanerStates = mutableListOf<CleanerLoadStatus>()
        val cleanerLoader = LazyCleanerLoader<String>(
            scope = backgroundScope,
            onState = { status, _, _ -> cleanerStates += status },
            scan = { listOf("junk") }
        )

        coord.completeStartup(fullAccess)
        cleanerLoader.ensureLoaded(hasAccess = true)
        runCurrent()
        assertEquals(CleanerLoadStatus.LOADED, cleanerStates.last())

        // Revoking All Files Access while keeping Media Access revokes cleaners cleanly
        // yet keeps the current refresh generation valid for mediaOnly when recorded.
        assertTrue(coord.didPermissionRevoke(fullAccess, mediaOnly))
        assertTrue(mediaOnly.hasAnyReadable)
        val downgradeGen = coord.beginRefresh(mediaOnly, isInitial = false)
        cleanerLoader.onPermissionChanged(hasAccess = mediaOnly.allAccess)
        assertEquals(CleanerLoadStatus.IDLE, cleanerStates.last())
        assertTrue(coord.isRefreshCurrent(downgradeGen, mediaOnly))
    }

    @Test
    fun coldStartPlusImmediateResume_coalescesBeforeAndDuringAndInsideCooldownWindow() {
        var now = 1_000L
        val coord = ColdStartCoordinator(
            enabled = true,
            clockMillis = { now },
            resumeCooldownMillis = 3_000L,
            initialResumeCoalesceMillis = 10_000L
        )
        val granted = StartupAccess(allAccess = true, mediaAccess = true)

        // Startup reads pending: resume must be blocked
        coord.beginStartup()
        assertTrue(coord.shouldBlockResumeBeforeStartup())
        assertFalse(coord.shouldStartRefresh(force = false, access = StartupAccess(false, false)))

        // Startup completes -> begins initial refresh (generation 1)
        coord.completeStartup(granted)
        assertFalse(coord.shouldBlockResumeBeforeStartup())
        val gen1 = coord.beginRefresh(granted, isInitial = true)
        assertTrue(coord.initialRefreshInFlight)

        // Resume while initial refresh in flight -> coalesced (rejected)
        now += 50L
        assertFalse(coord.shouldStartRefresh(force = false, access = granted))

        // Initial refresh completes -> resume inside 10s initial window coalesced
        now += 150L
        coord.onRefreshFinished(gen1, completed = true)
        now += 2_500L
        assertFalse(coord.shouldStartRefresh(force = false, access = granted))

        // Warm resume after initial 10s coalesce window -> triggers legitimate refresh
        now += 10_000L
        assertTrue(coord.shouldStartRefresh(force = false, access = granted))

        // Rapid second resume inside 3s cooldown -> skipped
        val gen2 = coord.beginRefresh(granted, isInitial = false)
        coord.onRefreshFinished(gen2, completed = true)
        now += 1_000L
        assertFalse(coord.shouldStartRefresh(force = false, access = granted))

        // Warm resume after 3s cooldown -> allowed
        now += 3_100L
        assertTrue(coord.shouldStartRefresh(force = false, access = granted))
    }

    @Test
    fun permissionRevocationAndExpansion_detectedAcrossStartupAndResume() {
        var now = 1_000L
        val coord = ColdStartCoordinator(enabled = true, clockMillis = { now }, initialResumeCoalesceMillis = 10_000L)
        val all = StartupAccess(allAccess = true, mediaAccess = true)
        val mediaOnly = StartupAccess(allAccess = false, mediaAccess = true)
        val none = StartupAccess(allAccess = false, mediaAccess = false)

        coord.completeStartup(all)
        val gen1 = coord.beginRefresh(all, isInitial = true)
        coord.onRefreshFinished(gen1, completed = true)

        // Even inside 10s cooldown, revoking allAccess or all readable access triggers immediate handling
        now += 100L
        assertTrue(coord.didPermissionRevoke(all, mediaOnly))
        assertTrue(coord.didPermissionRevoke(all, none))
        assertFalse(coord.isRefreshCurrent(gen1, none))
        assertFalse(coord.isRefreshCurrent(gen1, mediaOnly))
        assertTrue(coord.shouldStartRefresh(force = false, access = none))
        assertTrue(coord.shouldStartRefresh(force = false, access = mediaOnly))

        // Expanding permission from denied -> mediaOnly/all inside cooldown must immediately refresh
        coord.recordAccess(none)
        now += 100L
        assertTrue(coord.didPermissionExpand(none, mediaOnly))
        assertTrue(coord.didPermissionExpand(mediaOnly, all))
        assertTrue(coord.shouldStartRefresh(force = false, access = mediaOnly))
    }

    @Test
    fun initialDestinationAndFolderReloadPolicy_prioritizesStartInFilesAndRestoredRoutes() {
        assertEquals(AppDestination.HOME, initialDestination(startInFiles = false, restored = null))
        assertEquals(AppDestination.BROWSE, initialDestination(startInFiles = true, restored = null))
        assertEquals(AppDestination.HOME, initialDestination(startInFiles = true, restored = AppDestination.HOME))
        assertEquals(AppDestination.TOOLS, initialDestination(startInFiles = false, restored = AppDestination.TOOLS))

        val coord = ColdStartCoordinator(enabled = true)
        // Overview cold start does not trigger directory listing or heavy cleaners
        assertFalse(coord.shouldReloadDirectoryOnRefresh(isBrowseActive = false, isDualPane = false, hasSearchQuery = false))
        assertFalse(coord.shouldRunHeavyBackgroundOnRefresh(force = true))
        // Start in Files / active Browse / Dual-pane / Search DOES trigger visible directory reload
        assertTrue(coord.shouldReloadDirectoryOnRefresh(isBrowseActive = true, isDualPane = false, hasSearchQuery = false))
        assertTrue(coord.shouldReloadDirectoryOnRefresh(isBrowseActive = false, isDualPane = true, hasSearchQuery = false))
        assertTrue(coord.shouldReloadDirectoryOnRefresh(isBrowseActive = false, isDualPane = false, hasSearchQuery = true))
    }

    @Test
    fun manualRefresh_andEarlyNavigation_supersedeStaleRefreshGenerations() {
        var now = 1_000L
        val coord = ColdStartCoordinator(enabled = true, clockMillis = { now }, initialResumeCoalesceMillis = 10_000L)
        val granted = StartupAccess(allAccess = true, mediaAccess = true)

        coord.completeStartup(granted)
        val gen1 = coord.beginRefresh(granted, isInitial = true)

        // Manual pull refresh even inside cooldown must supersede gen1 cleanly
        now += 50L
        assertTrue(coord.shouldStartRefresh(force = true, access = granted))
        val gen2 = coord.beginRefresh(granted, isInitial = false)
        assertFalse(coord.isRefreshCurrent(gen1, granted))
        assertTrue(coord.isRefreshCurrent(gen2, granted))

        // Late gen1 completion must NOT clear or overwrite gen2
        coord.onRefreshFinished(gen1, completed = true)
        assertTrue(coord.initialRefreshInFlight)
    }

    @Test
    fun lazyCleanerLoader_coalescesRapidOpens_preservesSelections_andHandlesErrorRetryCancelRevoke() = runTest {
        val scanCalls = AtomicInteger(0)
        var failScan = true
        val states = mutableListOf<Triple<CleanerLoadStatus, List<String>, String?>>()

        val loader = LazyCleanerLoader<String>(
            scope = backgroundScope,
            onState = { status, items, error -> states += Triple(status, items, error) },
            scan = {
                val n = scanCalls.incrementAndGet()
                delay(50L)
                if (failScan && n == 1) throw IllegalStateException("Storage busy")
                listOf("bucket_a", "bucket_b")
            }
        )

        // Initially IDLE — zero cleaner work at startup
        assertEquals(0, scanCalls.get())

        // Rapid duplicate opens while SCANNING must trigger only 1 scan
        loader.ensureLoaded(hasAccess = true)
        loader.ensureLoaded(hasAccess = true)
        advanceTimeBy(10L)
        assertEquals(CleanerLoadStatus.SCANNING, states.last().first)

        advanceTimeBy(50L)
        runCurrent()
        assertEquals(1, scanCalls.get())
        assertEquals(CleanerLoadStatus.ERROR, states.last().first)
        assertEquals("Storage busy", states.last().third)

        // Retry with force=true succeeds
        failScan = false
        loader.ensureLoaded(hasAccess = true, force = true)
        advanceTimeBy(60L)
        runCurrent()
        assertEquals(2, scanCalls.get())
        assertEquals(CleanerLoadStatus.LOADED, states.last().first)
        assertEquals(listOf("bucket_a", "bucket_b"), states.last().second)

        // Further non-forced opens while LOADED are no-ops & preserve user selection edits
        loader.replaceItems { list -> list.filter { it == "bucket_b" } }
        loader.ensureLoaded(hasAccess = true, force = false)
        runCurrent()
        assertEquals(2, scanCalls.get())
        assertEquals(listOf("bucket_b"), states.last().second)

        // Cancellation never leaves spinner stuck in SCANNING
        val slowLoader = LazyCleanerLoader<String>(
            scope = backgroundScope,
            onState = { status, items, error -> states += Triple(status, items, error) },
            scan = {
                try {
                    delay(500L)
                    listOf("late")
                } catch (ce: CancellationException) {
                    throw ce
                }
            }
        )
        slowLoader.ensureLoaded(hasAccess = true)
        runCurrent()
        assertEquals(CleanerLoadStatus.SCANNING, states.last().first)
        slowLoader.cancel()
        runCurrent()
        assertEquals(CleanerLoadStatus.IDLE, states.last().first)

        // Permission revocation clears loaded items and resets to IDLE
        loader.onPermissionChanged(hasAccess = false)
        assertEquals(CleanerLoadStatus.IDLE, states.last().first)
        assertTrue(states.last().second.isEmpty())
        assertNull(states.last().third)
    }

    @Test
    fun disabledPolicy_preservesLegacyFossAndPlayStartupBehavior() {
        val now = 1_000L
        val legacy = ColdStartCoordinator(enabled = false, clockMillis = { now }, resumeCooldownMillis = 3_000L)
        val granted = StartupAccess(allAccess = true, mediaAccess = true)

        legacy.beginStartup()
        assertFalse(legacy.shouldBlockResumeBeforeStartup())
        assertTrue(legacy.shouldRunHeavyBackgroundOnRefresh(force = true))
        assertTrue(legacy.shouldRunHeavyBackgroundOnRefresh(force = false))
        assertTrue(legacy.shouldReloadDirectoryOnRefresh(isBrowseActive = false, isDualPane = false, hasSearchQuery = false))
        assertTrue(legacy.shouldAcceptCachedSnapshot(StartupAccess(allAccess = false, mediaAccess = false)))
        assertTrue(legacy.isRefreshCurrent(999L, StartupAccess(false, false)))

        legacy.beginRefresh(granted, isInitial = true)
        assertFalse(legacy.initialRefreshInFlight)
    }
}
