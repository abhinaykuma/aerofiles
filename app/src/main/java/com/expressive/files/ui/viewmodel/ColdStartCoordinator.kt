package com.expressive.files.ui.viewmodel

import com.expressive.files.data.CleanerLoadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

data class StartupAccess(
    val allAccess: Boolean,
    val mediaAccess: Boolean
) {
    val hasAnyReadable: Boolean get() = allAccess || mediaAccess
}

data class StartupSnapshotResult<A, C>(
    val access: StartupAccess,
    val appearance: A?,
    val cached: C?,
    val cacheAllowed: Boolean
)

/**
 * Concurrently executes required startup reads while bounding cache read latency
 * and swallowing non-cancellation cache/appearance failures so the first frame is
 * never blocked indefinitely.
 */
suspend fun <A, C> loadStartupReadsConcurrently(
    cacheTimeoutMillis: Long,
    loadEnv: suspend () -> StartupAccess,
    loadAppearance: suspend () -> A?,
    loadCache: suspend () -> C?,
    cacheAllowed: (StartupAccess) -> Boolean
): StartupSnapshotResult<A, C> = coroutineScope {
    val envDeferred = async { loadEnv() }
    val appearanceDeferred = async {
        try {
            loadAppearance()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Throwable) {
            null
        }
    }
    val cacheDeferred = async {
        withTimeoutOrNull(cacheTimeoutMillis) {
            try {
                loadCache()
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Throwable) {
                null
            }
        }
    }
    val access = envDeferred.await()
    val appearance = appearanceDeferred.await()
    val allowed = cacheAllowed(access)
    val cached = if (allowed) {
        cacheDeferred.await()
    } else {
        cacheDeferred.cancel()
        null
    }
    StartupSnapshotResult(
        access = access,
        appearance = appearance,
        cached = cached,
        cacheAllowed = allowed
    )
}

/**
 * Pure coordination state machine for cold-start sequencing, resume coalescing,
 * permission-revocation guards, and stale-completion rejection.
 * When [enabled] is false (FOSS/Play), preserves legacy refresh behavior.
 */
class ColdStartCoordinator(
    val enabled: Boolean,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val resumeCooldownMillis: Long = 3_000L,
    private val initialResumeCoalesceMillis: Long = 10_000L
) {
    @Volatile
    private var startupPending: Boolean = false

    @Volatile
    var initialRefreshInFlight: Boolean = false
        private set

    @Volatile
    private var initialRefreshCompleted: Boolean = false

    @Volatile
    private var initialRefreshCompletedAtMillis: Long = 0L

    @Volatile
    var lastRefreshAtMillis: Long = 0L
        private set

    @Volatile
    var lastObservedAccess: StartupAccess? = null
        private set

    @Volatile
    var refreshGeneration: Long = 0L
        private set

    fun beginStartup() {
        if (!enabled) return
        startupPending = true
    }

    fun completeStartup(access: StartupAccess) {
        lastObservedAccess = access
        startupPending = false
    }

    fun shouldAcceptCachedSnapshot(access: StartupAccess): Boolean =
        !enabled || access.hasAnyReadable

    fun shouldRunHeavyBackgroundOnRefresh(force: Boolean): Boolean =
        !enabled

    fun shouldReloadDirectoryOnRefresh(
        isBrowseActive: Boolean,
        isDualPane: Boolean,
        hasSearchQuery: Boolean
    ): Boolean = !enabled || isBrowseActive || isDualPane || hasSearchQuery

    fun didPermissionRevoke(previous: StartupAccess?, current: StartupAccess): Boolean {
        if (previous == null) return false
        return (previous.allAccess && !current.allAccess) ||
            (previous.hasAnyReadable && !current.hasAnyReadable)
    }

    fun didPermissionExpand(previous: StartupAccess?, current: StartupAccess): Boolean {
        if (previous == null) return false
        return (!previous.allAccess && current.allAccess) ||
            (!previous.hasAnyReadable && current.hasAnyReadable)
    }

    fun shouldBlockResumeBeforeStartup(): Boolean = enabled && startupPending

    fun shouldStartRefresh(force: Boolean, access: StartupAccess): Boolean {
        val now = clockMillis()
        if (!enabled) {
            return force || lastRefreshAtMillis == 0L || (now - lastRefreshAtMillis) >= resumeCooldownMillis
        }
        if (force) return true

        val previous = lastObservedAccess
        if (startupPending) return false
        if (didPermissionRevoke(previous, access) || didPermissionExpand(previous, access)) {
            return true
        }
        if (initialRefreshInFlight) return false
        if (lastRefreshAtMillis <= 0L) return true

        val elapsedSinceLast = now - lastRefreshAtMillis
        if (initialRefreshCompleted && (now - initialRefreshCompletedAtMillis) < initialResumeCoalesceMillis) {
            return false
        }
        return if (!initialRefreshCompleted) {
            elapsedSinceLast >= initialResumeCoalesceMillis
        } else {
            elapsedSinceLast >= resumeCooldownMillis
        }
    }

    fun beginRefresh(access: StartupAccess, isInitial: Boolean): Long {
        val nextGen = ++refreshGeneration
        lastObservedAccess = access
        lastRefreshAtMillis = clockMillis()
        if (enabled && isInitial) {
            initialRefreshInFlight = true
            initialRefreshCompleted = false
        }
        return nextGen
    }

    fun isRefreshCurrent(generation: Long, access: StartupAccess): Boolean {
        if (!enabled) return true
        if (generation != refreshGeneration) return false
        val observed = lastObservedAccess
        if (observed != null && didPermissionRevoke(observed, access)) return false
        return true
    }

    fun recordAccess(access: StartupAccess) {
        lastObservedAccess = access
    }

    fun onRefreshFinished(generation: Long, completed: Boolean) {
        if (generation != refreshGeneration) return
        if (initialRefreshInFlight) {
            initialRefreshInFlight = false
            if (completed) {
                initialRefreshCompleted = true
                val now = clockMillis()
                initialRefreshCompletedAtMillis = now
                lastRefreshAtMillis = now
            }
        }
    }
}

/**
 * Structured, cancellable, on-demand cleaner scan coordinator.
 * Prevents duplicate concurrent scans, preserves loaded user selections across reopens,
 * surfaces errors for retry, and resets cleanly on cancellation or permission loss.
 */
class LazyCleanerLoader<T>(
    private val scope: CoroutineScope,
    private val onState: (status: CleanerLoadStatus, items: List<T>, error: String?) -> Unit,
    private val scan: suspend () -> List<T>
) {
    private var scanJob: Job? = null
    private var status: CleanerLoadStatus = CleanerLoadStatus.IDLE
    private var items: List<T> = emptyList()
    private var error: String? = null
    private var generation: Long = 0L

    fun ensureLoaded(hasAccess: Boolean, force: Boolean = false) {
        if (!hasAccess) {
            onPermissionChanged(hasAccess = false)
            return
        }
        if (!force && (status == CleanerLoadStatus.SCANNING || status == CleanerLoadStatus.LOADED)) {
            return
        }
        scanJob?.cancel()
        val requestGen = ++generation
        status = CleanerLoadStatus.SCANNING
        error = null
        onState(status, items, null)

        scanJob = scope.launch {
            try {
                val scanned = scan()
                if (requestGen != generation) return@launch
                items = scanned
                status = CleanerLoadStatus.LOADED
                error = null
                onState(status, items, null)
            } catch (cancel: CancellationException) {
                if (requestGen == generation) {
                    status = if (items.isNotEmpty()) CleanerLoadStatus.LOADED else CleanerLoadStatus.IDLE
                    error = null
                    onState(status, items, null)
                }
                throw cancel
            } catch (t: Throwable) {
                if (requestGen != generation) return@launch
                status = CleanerLoadStatus.ERROR
                error = t.localizedMessage?.takeIf { it.isNotBlank() } ?: "Scan failed"
                onState(status, items, error)
            }
        }
    }

    fun onPermissionChanged(hasAccess: Boolean) {
        if (!hasAccess) {
            generation++
            scanJob?.cancel()
            scanJob = null
            status = CleanerLoadStatus.IDLE
            items = emptyList()
            error = null
            onState(status, items, null)
        }
    }

    fun replaceItems(transform: (List<T>) -> List<T>) {
        items = transform(items)
        onState(status, items, error)
    }

    fun cancel() {
        generation++
        scanJob?.cancel()
        scanJob = null
        if (status == CleanerLoadStatus.SCANNING) {
            status = if (items.isNotEmpty()) CleanerLoadStatus.LOADED else CleanerLoadStatus.IDLE
            error = null
            onState(status, items, null)
        }
    }
}
