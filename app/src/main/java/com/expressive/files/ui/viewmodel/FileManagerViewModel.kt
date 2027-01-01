package com.expressive.files.ui.viewmodel

import com.expressive.files.perf.traceWork

import androidx.core.content.edit
import kotlinx.coroutines.isActive
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.sync.withLock
import com.expressive.files.data.canPasteHere
import android.app.Activity
import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.expressive.files.AeroFilesApplication
import com.expressive.files.BuildConfig
import com.expressive.files.data.ActiveSheet
import com.expressive.files.data.ActiveViewer
import com.expressive.files.data.AccentPreset
import com.expressive.files.data.AppearanceSettings
import com.expressive.files.data.RemovalRequest
import com.expressive.files.data.initialDestination
import com.expressive.files.data.AppDestination
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.BreadcrumbItem
import com.expressive.files.data.BrowserTabState
import com.expressive.files.data.CategoryBucket
import com.expressive.files.data.CategoryUiState
import com.expressive.files.data.CleanerLoadStatus
import com.expressive.files.data.CleanupSuggestion
import com.expressive.files.data.ClipboardMode
import com.expressive.files.data.ColorTag
import com.expressive.files.data.DateFormatUtils
import com.expressive.files.data.DirectoryListing
import com.expressive.files.data.DocsProcessor
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileClipboard
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.FileOpener
import com.expressive.files.data.HomeSection
import com.expressive.files.data.InstalledAppInfo
import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorLogEntry
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.MessagingCleanerRepository
import com.expressive.files.data.MessagingClutterGroup
import com.expressive.files.data.MotionFeel
import com.expressive.files.data.PdfToolsProcessor
import com.expressive.files.data.PreferencesDataStore
import com.expressive.files.data.RealFileRepository
import com.expressive.files.data.SortOrder
import com.expressive.files.data.StorageCacheRepository
import com.expressive.files.data.StoragePermissionHelper
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.TransferConflictAction
import com.expressive.files.data.UiDensity
import com.expressive.files.data.UpdateVerificationOutcome
import com.expressive.files.data.VaultAuthType
import com.expressive.files.data.VaultCryptoDelegate
import com.expressive.files.data.security.VaultUnlockAttemptResult
import com.expressive.files.data.formatFileSize
import com.expressive.files.data.paging.DirectoryPagingSource
import com.expressive.files.domain.transfer.TransferQueueManager
import com.expressive.files.domain.transfer.TransferTask
import com.expressive.files.domain.transfer.TransferTaskType
import com.expressive.files.platform.DistributionPackages
import com.expressive.files.platform.DistributionUpdater
import com.expressive.files.service.AudioPlaybackManager
import com.expressive.files.service.AudioTrackDetails
import com.expressive.files.service.FileTransferService
import com.expressive.files.service.JanitorScheduler
import com.expressive.files.service.TransferQueueService
import com.expressive.files.service.WifiTransferServer
import com.expressive.files.ui.theme.ThemeMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

class FileManagerViewModel(application: Application, private val savedState: androidx.lifecycle.SavedStateHandle) : AndroidViewModel(application) {

    private val dataStore = PreferencesDataStore(application)
    private val storageCache = StorageCacheRepository(application)
    private val repository = RealFileRepository(application, dataStore)
    private val messagingCleaner = MessagingCleanerRepository()
    private val coldStart = ColdStartCoordinator(enabled = BuildConfig.ENABLE_COLD_START_OPT)
    private val cleanupLoader = LazyCleanerLoader<CleanupSuggestion>(
        scope = viewModelScope,
        onState = { status, items, error ->
            _uiState.update {
                it.copy(
                    cleanupScanStatus = status,
                    cleanupSuggestions = items,
                    cleanupScanError = error
                )
            }
        },
        scan = { repository.scanCleanupSuggestions() }
    )
    private val messagingLoader = LazyCleanerLoader<MessagingClutterGroup>(
        scope = viewModelScope,
        onState = { status, items, error ->
            _uiState.update {
                it.copy(
                    messagingScanStatus = status,
                    messagingClutter = items,
                    messagingScanError = error
                )
            }
        },
        scan = { messagingCleaner.scanMessagingClutter() }
    )
    private data class CategoryCacheKey(
        val category: FileCategory,
        val sortOrder: SortOrder
    )
    private val categoryLruCache = object : LruCache<CategoryCacheKey, List<FileItem>>(8_000) {
        override fun sizeOf(key: CategoryCacheKey, value: List<FileItem>): Int =
            value.size.coerceAtLeast(1)
    }
    private val categoryLoadedAtMillis = java.util.concurrent.ConcurrentHashMap<CategoryCacheKey, Long>()
    @Volatile
    private var activeCategoryGeneration = 0L

    private fun invalidateCategoryCaches() {
        categoryLruCache.evictAll()
        categoryLoadedAtMillis.clear()
        activeCategoryGeneration++
    }

    private val audioPlayer = AudioPlaybackManager(application, viewModelScope)

    private val restored = savedState.get<android.os.Bundle>("browser")?.getString("tabs")?.let {
        runCatching { kotlinx.serialization.json.Json.decodeFromString(BrowserSession.serializer(), it) }.getOrNull()
    }
    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<FileManagerUiState> = _uiState.asStateFlow()
    private val _idleWarmupReady = MutableStateFlow(false)
    val idleWarmupReady: StateFlow<Boolean> = _idleWarmupReady.asStateFlow()
    private val _isBinDeleteInFlight = MutableStateFlow(false)
    val isBinDeleteInFlight: StateFlow<Boolean> = _isBinDeleteInFlight.asStateFlow()
    val audioTrackDetails: StateFlow<AudioTrackDetails?> = audioPlayer.trackDetails
    val audioPositionMs: StateFlow<Long> = audioPlayer.positionMs
    val transferQueueTasks: StateFlow<List<TransferTask>> = TransferQueueManager.tasks

    private data class DirectoryContextKey(
        val path: String,
        val volumeKind: StorageVolumeKind,
        val category: FileCategory,
        val colorTag: ColorTag?,
        val sortOrder: SortOrder,
        val showHiddenFiles: Boolean
    )

    private data class PagingKey(
        val path: String,
        val volumeKind: StorageVolumeKind,
        val category: FileCategory,
        val colorTag: ColorTag?,
        val sortOrder: SortOrder,
        val showHiddenFiles: Boolean,
        val generation: Long
    )

    private fun FileManagerUiState.toContextKey() = DirectoryContextKey(
        path = currentPath,
        volumeKind = currentVolumeKind,
        category = activeCategoryFilter,
        colorTag = activeColorTagFilter,
        sortOrder = sortOrder,
        showHiddenFiles = showHiddenFiles
    )

    private val pagingGeneration = MutableStateFlow(0L)

    @Volatile
    private var inFlightDirectoryLoad: Pair<DirectoryContextKey, Deferred<List<FileItem>>>? = null

    @Volatile
    private var loadedContextKey: DirectoryContextKey? = null

    @Volatile
    private var cachedInternalRoot: String = ""

    @Volatile
    private var cachedDownloadsPath: String = ""

    private data class LocalSearchRequest(
        val query: String,
        val path: String,
        val volumeKind: StorageVolumeKind,
        val category: FileCategory,
        val colorTag: ColorTag?,
        val sortOrder: SortOrder,
        val showHiddenFiles: Boolean,
        val searchInsidePdfContent: Boolean,
        val generation: Long
    )

    private data class GlobalSearchRequest(
        val query: String,
        val bookmarks: Set<String>,
        val colorTags: Map<String, ColorTag>,
        val generation: Long
    )

    private var localSearchGeneration = 0L
    private var globalSearchGeneration = 0L

    private fun resolveInternalRootFallback(): String {
        if (cachedInternalRoot.isNotBlank()) return cachedInternalRoot
        return _uiState.value.volumes.firstOrNull { it.kind == StorageVolumeKind.INTERNAL }?.rootPath
            ?: "/storage/emulated/0"
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    private fun legacyDirectoryPages(): Flow<PagingData<FileItem>> = combine(
        _uiState.map {
            PagingKey(
                path = it.currentPath,
                volumeKind = it.currentVolumeKind,
                category = it.activeCategoryFilter,
                colorTag = it.activeColorTagFilter,
                sortOrder = it.sortOrder,
                showHiddenFiles = it.showHiddenFiles,
                generation = 0L
            )
        }.distinctUntilChanged(),
        pagingGeneration
    ) { key, gen -> key.copy(generation = gen) }
        .flatMapLatest { key ->
            DirectoryPagingSource.createDirectoryPager(pageSize = DirectoryPagingSource.DEFAULT_PAGE_SIZE) {
                val current = _uiState.value
                val contextKey = DirectoryContextKey(
                    path = key.path,
                    volumeKind = key.volumeKind,
                    category = key.category,
                    colorTag = key.colorTag,
                    sortOrder = key.sortOrder,
                    showHiddenFiles = key.showHiddenFiles
                )
                val sameActiveContext = loadedContextKey == contextKey &&
                    current.toContextKey() == contextKey &&
                    !current.isLoading &&
                    current.searchQuery.isBlank()
                val inFlight = inFlightDirectoryLoad
                val items = if (sameActiveContext) {
                    current.directoryItems
                } else if (key.volumeKind == StorageVolumeKind.VAULT && !current.isVaultUnlocked) {
                    emptyList()
                } else if (key.path.isBlank()) {
                    emptyList()
                } else if (BuildConfig.ENABLE_COLD_START_OPT &&
                    inFlight != null &&
                    inFlight.first == contextKey &&
                    current.searchQuery.isBlank()
                ) {
                    val awaited = try {
                        inFlight.second.await()
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (_: Throwable) {
                        emptyList()
                    }
                    if (key.colorTag != null) awaited.filter { it.colorTag == key.colorTag } else awaited
                } else if (key.category != FileCategory.ALL && key.volumeKind == StorageVolumeKind.INTERNAL) {
                    val queried = repository.queryCategory(
                        category = key.category,
                        sortOrder = key.sortOrder,
                        bookmarks = current.bookmarks,
                        colorTags = current.colorTags
                    )
                    if (key.colorTag != null) queried.filter { it.colorTag == key.colorTag } else queried
                } else {
                    val listed = repository.listDirectory(
                        dirPath = key.path,
                        volumeKind = key.volumeKind,
                        sortOrder = key.sortOrder,
                        bookmarks = current.bookmarks,
                        colorTags = current.colorTags,
                        showHiddenFiles = key.showHiddenFiles
                    )
                    if (key.colorTag != null) listed.filter { it.colorTag == key.colorTag } else listed
                }
                items.distinctBy { it.path }
            }
        }
        .cachedIn(viewModelScope)

    // Only the other distributions run a separate repository-backed pager.
    val pagedDirectoryItems by lazy { legacyDirectoryPages() }

    private suspend fun prepareListing(rows: List<FileItem>, tag: ColorTag?): List<FileItem> {
        if (!BuildConfig.OPTIMIZE_FILE_LISTINGS) {
            val filtered = if (tag == null) rows else rows.filter { it.colorTag == tag }
            return filtered.distinctBy { it.path }
        }
        val listing = rows as? DirectoryListing ?: DirectoryListing.fromUnique(rows)
        return if (tag == null) listing else withContext(Dispatchers.Default) { listing.forTag(tag) }
    }

    private var listJob: Job? = null
    private var refreshJob: Job? = null
    private var globalSearchJob: Job? = null
    private var mediaObserverJob: Job? = null
    private var lastFullRefreshAtMillis: Long = 0L
    private var lastHeavyBackgroundScanAtMillis: Long = 0L
    private var lastLightHomeRefreshAtMillis: Long = 0L
    @Volatile
    private var suppressMediaObserverUntilMillis: Long = 0L
    @Volatile private var wifiServer: WifiTransferServer? = null
    private var unregisterMediaObserver: (() -> Unit)? = null
    private var unregisterMemoryTrim: (() -> Unit)? = null

    private val localSearchDebouncer = SearchDebouncer<LocalSearchRequest, List<FileItem>>(
        scope = viewModelScope,
        debounceMillis = 250L,
        isBlank = { it.query.isBlank() },
        requestIdentity = { it.copy(query = it.query.trim()) },
        onStart = { req ->
            _uiState.update { cur ->
                if (cur.searchQuery.trim() == req.query.trim()) {
                    cur.copy(isLoading = true, isSearchingPdfContent = req.searchInsidePdfContent)
                } else cur
            }
        },
        onCleared = {
            if (_uiState.value.searchQuery.isBlank()) {
                reloadCurrentList()
            }
        },
        execute = { req ->
            if (req.volumeKind == StorageVolumeKind.VAULT && !_uiState.value.isVaultUnlocked) {
                emptyList()
            } else {
                val state = _uiState.value
                val searched = repository.universalSearch(
                    query = req.query,
                    volumeKind = req.volumeKind,
                    currentPath = req.path,
                    searchInsidePdfAndText = req.searchInsidePdfContent,
                    sortOrder = req.sortOrder,
                    bookmarks = state.bookmarks,
                    colorTags = state.colorTags
                )
                prepareListing(searched, req.colorTag)
            }
        },
        onResult = { req, items ->
            _uiState.update { current ->
                val matchesActive = current.searchQuery.trim() == req.query.trim() &&
                    current.currentPath == req.path &&
                    current.currentVolumeKind == req.volumeKind &&
                    current.activeCategoryFilter == req.category &&
                    current.activeColorTagFilter == req.colorTag &&
                    current.sortOrder == req.sortOrder &&
                    current.showHiddenFiles == req.showHiddenFiles &&
                    current.searchInsidePdfContent == req.searchInsidePdfContent &&
                    !(req.volumeKind == StorageVolumeKind.VAULT && !current.isVaultUnlocked)
                if (matchesActive) {
                    current.copy(
                        directoryItems = items,
                        isLoading = false,
                        isSearchingPdfContent = false
                    ).syncActiveTab(itemsOverride = items)
                } else {
                    current
                }
            }
        },
        onError = { _, _ ->
            _uiState.update { it.copy(isLoading = false, isSearchingPdfContent = false) }
        }
    )

    private val globalSearchDebouncer = SearchDebouncer<GlobalSearchRequest, List<FileItem>>(
        scope = viewModelScope,
        debounceMillis = 350L,
        isBlank = { it.query.isBlank() },
        requestIdentity = { it.query.trim() to it.generation },
        onStart = {
            _uiState.update { it.copy(isGlobalSearching = true) }
        },
        onCleared = {
            _uiState.update { it.copy(globalSearchResults = emptyList(), isGlobalSearching = false) }
        },
        execute = { req ->
            repository.deepGlobalSearchStreaming(
                query = req.query,
                bookmarks = req.bookmarks,
                colorTags = req.colorTags,
                onPartialResults = { partial ->
                    _uiState.update { cur ->
                        if (req.generation == globalSearchGeneration && cur.showGlobalSearch && cur.globalSearchQuery.trim() == req.query.trim()) {
                            cur.copy(globalSearchResults = partial)
                        } else cur
                    }
                }
            )
        },
        onResult = { req, results ->
            _uiState.update { cur ->
                if (req.generation == globalSearchGeneration && cur.showGlobalSearch && cur.globalSearchQuery.trim() == req.query.trim()) {
                    cur.copy(globalSearchResults = results, isGlobalSearching = false)
                } else cur
            }
        },
        onError = { _, _ ->
            _uiState.update { it.copy(isGlobalSearching = false) }
        }
    )
    private var pendingVaultSetupAfterUnlock: Boolean = false
    private val tabHistory = restored?.history.orEmpty().mapValues { ArrayDeque(it.value) }.toMutableMap()
    private val navBackStack: ArrayDeque<NavSnapshot> get() {
        val state = _uiState.value
        val id = state.browserTabs[state.activeBrowserTabIndex].id
        return tabHistory.getOrPut(id) { ArrayDeque() }
    }
    private val safeHandler = CoroutineExceptionHandler { _, throwable ->
        val msg = throwable.localizedMessage?.takeIf { it.isNotBlank() } ?: "Handled background error safely"
        _uiState.update { it.copy(statusBanner = msg, isLoading = false, isGlobalSearching = false) }
    }

    private fun markSelfMediaWrite(durationMs: Long = 3500L) {
        suppressMediaObserverUntilMillis = System.currentTimeMillis() + durationMs
        invalidateCategoryCaches()
    }

    @kotlinx.serialization.Serializable
    private data class NavSnapshot(
        val destination: AppDestination,
        val volumeId: String,
        val volumeKind: StorageVolumeKind,
        val currentPath: String,
        val pathBreadcrumbs: List<BreadcrumbItem>,
        val activeCategoryFilter: FileCategory,
        val activeColorTagFilter: ColorTag?,
        val searchQuery: String
    )

    @kotlinx.serialization.Serializable
    private data class BrowserSession(
        val tabs: List<BrowserTabState>,
        val index: Int,
        val clipboard: FileClipboard?,
        val history: Map<String, List<NavSnapshot>>,
        val destination: AppDestination? = null
    )

    init {
        viewModelScope.launch(safeHandler) {
            com.expressive.files.data.ToolOutputs.changes.collect { revision ->
                if (revision > 0) {
                    val state = _uiState.value
                    val recent = repository.mergeRecentOutputs(state.recentFiles, state.bookmarks, state.colorTags)
                    invalidateCategoryCaches()
                    _uiState.update { it.copy(recentFiles = recent) }
                    if (state.currentDestination == AppDestination.BROWSE) refreshActiveListingLight()
                }
            }
        }
        savedState.setSavedStateProvider("browser") {
            val state = _uiState.value.syncActiveTab()
            val tabs = state.browserTabs.map {
                if (it.currentVolumeKind == StorageVolumeKind.VAULT) BrowserTabState(it.id)
                else it.copy(directoryItems = emptyList())
            }
            val clip = state.clipboard?.takeIf { it.items.size <= 100 && it.items.none { item -> item.isEncrypted } }
            val history = tabHistory.mapValues { entry -> entry.value.filter { it.volumeKind != StorageVolumeKind.VAULT } }
            val snapshot = BrowserSession(tabs, state.activeBrowserTabIndex, clip, history, state.currentDestination)
            val json = kotlinx.serialization.json.Json.encodeToString(BrowserSession.serializer(), snapshot)
            android.os.Bundle().apply { if (json.length <= 100_000) putString("tabs", json) }
        }
        observePreferences()
        observeTransferService()
        observeAudioPlayer()
        runCatching {
            unregisterMediaObserver = storageCache.observeMediaStoreChanges {
                if (System.currentTimeMillis() < suppressMediaObserverUntilMillis) {
                    return@observeMediaStoreChanges
                }
                mediaObserverJob?.cancel()
                mediaObserverJob = viewModelScope.launch(safeHandler) {
                    delay(1500L)
                    if (System.currentTimeMillis() < suppressMediaObserverUntilMillis) {
                        return@launch
                    }
                    repository.invalidateAllCaches()
                    invalidateCategoryCaches()
                    refreshActiveListingLight()
                }
            }
        }
        unregisterMemoryTrim = AeroFilesApplication.registerMemoryTrimListener { level ->
            onAppTrimMemory(level)
        }
        coldStart.beginStartup()
        loadCachedSnapshotThenRefresh()
        schedulePostFirstFrameUpdateCheck()
    }

    private fun schedulePostFirstFrameUpdateCheck() {
        viewModelScope.launch(safeHandler) {
            withContext(Dispatchers.IO) {
                runCatching { DistributionUpdater.scheduleOrCancelBackgroundChecks(getApplication()) }
            }
            if (!BuildConfig.ENABLE_SELF_UPDATER) return@launch
            delay(1600L)
            checkForUpdates(userInitiated = false)
        }
    }

    private data class InitialEnvSnapshot(
        val internalRoot: String,
        val downloadsPath: String,
        val allAccess: Boolean,
        val mediaAccess: Boolean
    )

    private data class AccessStatusSnapshot(
        val allAccess: Boolean,
        val mediaAccess: Boolean
    )

    private data class StartupPrefsSnapshot(
        val appearance: AppearanceSettings,
        val categoryOrder: List<FileCategory>,
        val homeSectionOrder: List<HomeSection>
    )

    private fun loadCachedSnapshotThenRefresh() {
        if (!BuildConfig.ENABLE_COLD_START_OPT) {
            loadCachedSnapshotThenRefreshLegacy()
            return
        }
        viewModelScope.launch(safeHandler) {
            val envDeferred = async(Dispatchers.IO) {
                InitialEnvSnapshot(
                    internalRoot = Environment.getExternalStorageDirectory().absolutePath,
                    downloadsPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
                    allAccess = repository.hasAllFilesAccess(),
                    mediaAccess = repository.hasAnyReadableAccess()
                )
            }
            val reads = loadStartupReadsConcurrently(
                cacheTimeoutMillis = 500L,
                loadEnv = {
                    val env = envDeferred.await()
                    StartupAccess(allAccess = env.allAccess, mediaAccess = env.mediaAccess)
                },
                loadAppearance = {
                    coroutineScope {
                        val appearanceDeferred = async {
                            runCatching { dataStore.appearanceFlow.first() }.getOrNull()
                        }
                        val categoryOrderDeferred = async {
                            runCatching { dataStore.categoryOrderFlow.first() }.getOrNull().orEmpty()
                        }
                        val homeOrderDeferred = async {
                            runCatching { dataStore.homeSectionOrderFlow.first() }.getOrNull()
                                ?: HomeSection.entries
                        }
                        val appearance = appearanceDeferred.await()
                        if (appearance == null) null else StartupPrefsSnapshot(
                            appearance = appearance,
                            categoryOrder = categoryOrderDeferred.await(),
                            homeSectionOrder = homeOrderDeferred.await()
                        )
                    }
                },
                loadCache = { traceWork("Aero.cache") { storageCache.loadCachedSnapshot() } },
                cacheAllowed = { access -> coldStart.shouldAcceptCachedSnapshot(access) }
            )
            val env = envDeferred.await()
            val rootPath = env.internalRoot
            val dlPath = env.downloadsPath
            cachedInternalRoot = rootPath
            cachedDownloadsPath = dlPath
            val initialCrumbs = buildBreadcrumbs(rootPath, rootPath)
            val resolvedPrefs = reads.appearance
            val resolvedAppearance = resolvedPrefs?.appearance
            val start = initialDestination(resolvedAppearance?.startInFiles ?: false, restored?.destination)
            val cached = reads.cached

            coldStart.completeStartup(reads.access)

            _uiState.update { state ->
                val needsInitialPaths = state.currentPath.isBlank()
                val updatedTabs = if (needsInitialPaths && state.browserTabs.isNotEmpty()) {
                    val first = state.browserTabs[state.activeBrowserTabIndex].copy(
                        currentPath = rootPath,
                        pathBreadcrumbs = initialCrumbs
                    )
                    state.browserTabs.toMutableList().apply { set(state.activeBrowserTabIndex, first) }
                } else {
                    state.browserTabs
                }
                val resolvedCategoryOrder = resolvedPrefs?.categoryOrder ?: state.categoryOrder
                val resolvedHomeOrder = resolvedPrefs?.homeSectionOrder ?: state.homeSectionOrder
                val allowCache = reads.cacheAllowed && cached != null
                state.copy(
                    launchReady = true,
                    currentDestination = if (state.currentDestination == AppDestination.HOME &&
                        (needsInitialPaths || restored != null)) start else state.currentDestination,
                    appearance = resolvedAppearance ?: state.appearance,
                    showHiddenFiles = resolvedAppearance?.showHiddenFiles ?: state.showHiddenFiles,
                    categoryOrder = resolvedCategoryOrder,
                    homeSectionOrder = resolvedHomeOrder,
                    hasAllFilesAccess = env.allAccess,
                    hasMediaAccess = env.mediaAccess,
                    currentPath = if (needsInitialPaths) rootPath else state.currentPath,
                    pathBreadcrumbs = if (needsInitialPaths) initialCrumbs else state.pathBreadcrumbs,
                    browserTabs = updatedTabs,
                    volumes = when {
                        !reads.cacheAllowed -> emptyList()
                        allowCache && state.volumes.isEmpty() && cached.volumes.isNotEmpty() -> cached.volumes
                        else -> state.volumes
                    },
                    categoryBuckets = when {
                        !reads.cacheAllowed -> emptyList()
                        allowCache && state.categoryBuckets.isEmpty() && cached.categoryBuckets.isNotEmpty() ->
                            applyCategoryOrder(cached.categoryBuckets, resolvedCategoryOrder)
                        else -> state.categoryBuckets
                    },
                    recentFiles = when {
                        !reads.cacheAllowed -> emptyList()
                        allowCache && state.recentFiles.isEmpty() && cached.recentFiles.isNotEmpty() -> cached.recentFiles
                        else -> state.recentFiles
                    }
                )
            }

            if (reads.access.hasAnyReadable) {
                refreshAll(force = true, fromPull = false, isInitial = true)
            } else {
                // Still load storage volume metadata (e.g., Vault/Bin/total capacity) without exposing stale files.
                val gen = coldStart.beginRefresh(reads.access, isInitial = true)
                coldStart.onRefreshFinished(gen, completed = true)
                if (BuildConfig.ENABLE_COLD_START_OPT) {
                    _idleWarmupReady.value = true
                }
                // Even without storage permissions, clear any stale cache state and keep volumes safe.
                _uiState.update { it.copy(volumes = emptyList(), categoryBuckets = emptyList(), recentFiles = emptyList()) }
            }
        }.invokeOnCompletion { error ->
            // A startup error must still let the user see the error banner.
            if (error != null && error !is kotlinx.coroutines.CancellationException) {
                coldStart.completeStartup(StartupAccess(allAccess = false, mediaAccess = false))
                if (BuildConfig.ENABLE_COLD_START_OPT) {
                    _idleWarmupReady.value = true
                }
                _uiState.update { it.copy(launchReady = true) }
            }
        }
    }

    private fun loadCachedSnapshotThenRefreshLegacy() {
        viewModelScope.launch(safeHandler) {
            val env = withContext(Dispatchers.IO) {
                InitialEnvSnapshot(
                    internalRoot = Environment.getExternalStorageDirectory().absolutePath,
                    downloadsPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath,
                    allAccess = repository.hasAllFilesAccess(),
                    mediaAccess = repository.hasAnyReadableAccess()
                )
            }
            val rootPath = env.internalRoot
            val dlPath = env.downloadsPath
            cachedInternalRoot = rootPath
            cachedDownloadsPath = dlPath
            val initialCrumbs = buildBreadcrumbs(rootPath, rootPath)
            val startInFiles = try {
                dataStore.appearanceFlow.first().startInFiles
            } catch (_: java.io.IOException) {
                false
            }
            val start = initialDestination(startInFiles, restored?.destination)
            _uiState.update { state ->
                val needsInitialPaths = state.currentPath.isBlank()
                val updatedTabs = if (needsInitialPaths && state.browserTabs.isNotEmpty()) {
                    val first = state.browserTabs[state.activeBrowserTabIndex].copy(
                        currentPath = rootPath,
                        pathBreadcrumbs = initialCrumbs
                    )
                    state.browserTabs.toMutableList().apply { set(state.activeBrowserTabIndex, first) }
                } else {
                    state.browserTabs
                }
                state.copy(
                    launchReady = true,
                    currentDestination = if (state.currentDestination == AppDestination.HOME &&
                        (needsInitialPaths || restored != null)) start else state.currentDestination,
                    hasAllFilesAccess = env.allAccess,
                    hasMediaAccess = env.mediaAccess,
                    currentPath = if (needsInitialPaths) rootPath else state.currentPath,
                    pathBreadcrumbs = if (needsInitialPaths) initialCrumbs else state.pathBreadcrumbs,
                    browserTabs = updatedTabs
                )
            }

            val cached = runCatching { storageCache.loadCachedSnapshot() }.getOrNull()
            _uiState.update { state ->
                state.copy(
                    volumes = if (cached != null && state.volumes.isEmpty() && cached.volumes.isNotEmpty()) {
                        cached.volumes
                    } else {
                        state.volumes
                    },
                    categoryBuckets = if (cached != null && state.categoryBuckets.isEmpty() && cached.categoryBuckets.isNotEmpty()) {
                        applyCategoryOrder(cached.categoryBuckets, state.categoryOrder)
                    } else {
                        state.categoryBuckets
                    },
                    recentFiles = if (cached != null && state.recentFiles.isEmpty() && cached.recentFiles.isNotEmpty()) {
                        cached.recentFiles
                    } else {
                        state.recentFiles
                    }
                )
            }
            refreshAll()
        }.invokeOnCompletion { error ->
            // A startup error must still let the user see the error banner.
            if (error != null && error !is kotlinx.coroutines.CancellationException) {
                _uiState.update { it.copy(launchReady = true) }
            }
        }
    }

    private fun createInitialState(): FileManagerUiState {
        restored?.let { saved ->
            val tab = saved.tabs.getOrNull(saved.index) ?: return@let
            return FileManagerUiState(
                browserTabs = saved.tabs, activeBrowserTabIndex = saved.index,
                currentVolumeKind = tab.currentVolumeKind, currentVolumeId = tab.currentVolumeId,
                currentPath = tab.currentPath, pathBreadcrumbs = tab.pathBreadcrumbs,
                activeCategoryFilter = tab.activeCategoryFilter, sortOrder = tab.sortOrder,
                searchQuery = tab.searchQuery, clipboard = saved.clipboard,
                hasBackHistory = !saved.history[tab.id].isNullOrEmpty()
            )
        }
        val firstTab = BrowserTabState(
            id = "tab_1",
            title = "Internal",
            currentVolumeId = "internal",
            currentVolumeKind = StorageVolumeKind.INTERNAL,
            currentPath = "",
            pathBreadcrumbs = emptyList()
        )
        return FileManagerUiState(
            browserTabs = listOf(firstTab),
            activeBrowserTabIndex = 0
        )
    }

    private fun <T> Flow<T>.dedupeIfColdStartOpt(): Flow<T> =
        if (BuildConfig.ENABLE_COLD_START_OPT) distinctUntilChanged() else this

    private var lastSyncedJanitorSignature: List<JanitorRule>? = null

    private fun observePreferences() {
        viewModelScope.launch {
            dataStore.appearanceFlow.dedupeIfColdStartOpt().collect { appearance ->
                val cur = _uiState.value
                val hiddenChanged = cur.showHiddenFiles != appearance.showHiddenFiles
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT &&
                        it.appearance == appearance &&
                        it.showHiddenFiles == appearance.showHiddenFiles
                    ) {
                        it
                    } else {
                        it.copy(
                            appearance = appearance,
                            showHiddenFiles = appearance.showHiddenFiles
                        )
                    }
                }
                val canReloadOnHiddenChange = if (BuildConfig.ENABLE_COLD_START_OPT) {
                    val after = _uiState.value
                    after.launchReady && (
                        after.currentDestination == AppDestination.BROWSE ||
                            after.isDualPane ||
                            after.searchQuery.isNotBlank()
                        )
                } else {
                    true
                }
                if (hiddenChanged && canReloadOnHiddenChange) {
                    if (_uiState.value.isDualPane) reloadSecondaryPane()
                    pagingGeneration.update { it + 1L }
                    reloadCurrentList()
                }
            }
        }
        viewModelScope.launch {
            dataStore.bookmarksFlow.dedupeIfColdStartOpt().collect { bookmarks ->
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT && it.bookmarks == bookmarks) it
                    else it.copy(bookmarks = bookmarks)
                }
                audioPlayer.syncBookmarkOnQueue(bookmarks)
            }
        }
        viewModelScope.launch {
            dataStore.colorTagsFlow.dedupeIfColdStartOpt().collect { tags ->
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT && it.colorTags == tags) it
                    else it.copy(colorTags = tags)
                }
            }
        }
        viewModelScope.launch {
            if (BuildConfig.ENABLE_COLD_START_OPT) {
                delay(1200L)
            }
            dataStore.ensureLatestDefaultRules()
        }
        viewModelScope.launch {
            dataStore.janitorRulesFlow.dedupeIfColdStartOpt().collect { rules ->
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT && it.janitorRules == rules) it
                    else it.copy(janitorRules = rules)
                }
                if (!BuildConfig.ENABLE_COLD_START_OPT) {
                    withContext(Dispatchers.IO) {
                        JanitorScheduler.syncSchedules(getApplication(), rules)
                    }
                } else if (lastSyncedJanitorRulesNeedSync(rules)) {
                    delay(900L)
                    withContext(Dispatchers.IO) {
                        JanitorScheduler.syncSchedules(getApplication(), rules)
                    }
                }
            }
        }
        viewModelScope.launch {
            dataStore.janitorLogsFlow.dedupeIfColdStartOpt().collect { logs ->
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT && it.janitorLogs == logs) it
                    else it.copy(janitorLogs = logs)
                }
            }
        }
        viewModelScope.launch {
            dataStore.categoryOrderFlow.dedupeIfColdStartOpt().collect { order ->
                _uiState.update { state ->
                    if (BuildConfig.ENABLE_COLD_START_OPT && state.categoryOrder == order) state
                    else state.copy(
                        categoryOrder = order,
                        categoryBuckets = applyCategoryOrder(state.categoryBuckets, order)
                    )
                }
            }
        }
        viewModelScope.launch {
            dataStore.homeSectionOrderFlow.dedupeIfColdStartOpt().collect { order ->
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT && it.homeSectionOrder == order) it
                    else it.copy(homeSectionOrder = order)
                }
            }
        }
        viewModelScope.launch(safeHandler) {
            dataStore.vaultSecurityFlow.retryWhen { error, _ ->
                if (error !is java.io.IOException) return@retryWhen false
                kotlinx.coroutines.delay(2000)
                true
            }.dedupeIfColdStartOpt().collect { vs ->
                _uiState.update {
                    if (BuildConfig.ENABLE_COLD_START_OPT && it.vaultSettings == vs) it
                    else it.copy(vaultSettings = vs)
                }
            }
        }
    }

    private fun lastSyncedJanitorRulesNeedSync(rules: List<JanitorRule>): Boolean {
        val prev = lastSyncedJanitorSignature
        if (prev == null && rules.none { it.isEnabled }) {
            lastSyncedJanitorSignature = rules
            return false
        }
        if (prev == rules) return false
        lastSyncedJanitorSignature = rules
        return true
    }

    private fun observeTransferService() {
        viewModelScope.launch(safeHandler) {
            TransferQueueManager.overlayState.collect { qState ->
                _uiState.update { it.copy(transferState = qState) }
            }
        }
        viewModelScope.launch(safeHandler) {
            TransferQueueManager.completionEvents.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    markSelfMediaWrite()
                    _uiState.update { it.copy(statusBanner = msg) }
                    loadedContextKey = null
                    pagingGeneration.update { it + 1L }
                    refreshAll()
                }
            }
        }
        viewModelScope.launch(safeHandler) {
            TransferQueueService.serviceStatusMessage.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _uiState.update { it.copy(statusBanner = msg) }
                }
            }
        }
        viewModelScope.launch(safeHandler) {
            FileTransferService.completionEvents.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    markSelfMediaWrite()
                    _uiState.update { it.copy(statusBanner = msg) }
                    FileTransferService.consumeCompletionEvent()
                    loadedContextKey = null
                    pagingGeneration.update { it + 1L }
                    refreshAll()
                }
            }
        }
    }

    private fun refreshActiveListingLight() {
        val state = _uiState.value
        when (state.currentDestination) {
            AppDestination.BROWSE -> {
                loadedContextKey = null
                reloadCurrentList(silent = true)
                if (state.isDualPane) reloadSecondaryPane()
            }
            AppDestination.HOME -> {
                if (BuildConfig.ENABLE_COLD_START_OPT && refreshJob?.isActive == true) return
                val now = System.currentTimeMillis()
                if (now - lastLightHomeRefreshAtMillis < 10_000L) return
                lastLightHomeRefreshAtMillis = now
                viewModelScope.launch(safeHandler) {
                    val accessBefore = coldStart.lastObservedAccess
                    val volumesDeferred = async { repository.loadStorageVolumes() }
                    val inventoryDeferred = async { repository.loadDeviceInventory(state.bookmarks, state.colorTags) }
                    val volumes = volumesDeferred.await()
                    val inventory = inventoryDeferred.await()
                    if (BuildConfig.ENABLE_COLD_START_OPT &&
                        coldStart.lastObservedAccess != accessBefore &&
                        coldStart.lastObservedAccess?.hasAnyReadable != true
                    ) {
                        return@launch
                    }
                    _uiState.update { s ->
                        s.copy(
                            volumes = volumes,
                            categoryBuckets = applyCategoryOrder(inventory.buckets, s.categoryOrder),
                            recentFiles = inventory.recentFiles
                        )
                    }
                    storageCache.saveSnapshot(
                        volumes = volumes,
                        categoryBuckets = inventory.buckets,
                        recentFiles = inventory.recentFiles
                    )
                }
            }
            AppDestination.TOOLS -> Unit
        }
    }

    fun refreshAll() = refreshAll(force = true)

    private val _pullRefreshing = MutableStateFlow(false)
    val pullRefreshing = _pullRefreshing.asStateFlow()

    fun refreshFromPull() {
        if (!_pullRefreshing.compareAndSet(false, true)) return
        repository.invalidateAllCaches()
        refreshAll(force = true, fromPull = true)
        val job = refreshJob
        if (job == null) {
            _pullRefreshing.value = false
        } else {
            job.invokeOnCompletion { _pullRefreshing.value = false }
        }
    }

    fun refreshAll(force: Boolean) = refreshAll(force, fromPull = false, isInitial = false)

    private fun refreshAll(force: Boolean, fromPull: Boolean, isInitial: Boolean = false) {
        if (!BuildConfig.ENABLE_COLD_START_OPT) {
            refreshAllLegacy(force = force, fromPull = fromPull)
            return
        }
        if (!force && coldStart.shouldBlockResumeBeforeStartup()) {
            return
        }
        if (!force) {
            viewModelScope.launch(safeHandler) {
                val checked = withContext(Dispatchers.IO) {
                    StartupAccess(
                        allAccess = repository.hasAllFilesAccess(),
                        mediaAccess = repository.hasAnyReadableAccess()
                    )
                }
                val previous = coldStart.lastObservedAccess
                val revoked = coldStart.didPermissionRevoke(previous, checked)
                if (revoked) {
                    handlePermissionRevocation(checked)
                    if (!checked.hasAnyReadable) {
                        return@launch
                    }
                    launchCoordinatedRefresh(checked, fromPull = false, isInitial = false, force = true)
                    return@launch
                }
                if (!checked.allAccess) {
                    cleanupLoader.onPermissionChanged(hasAccess = false)
                    messagingLoader.onPermissionChanged(hasAccess = false)
                }
                if (!coldStart.shouldStartRefresh(force = false, access = checked)) {
                    coldStart.recordAccess(checked)
                    _uiState.update {
                        if (it.hasAllFilesAccess == checked.allAccess && it.hasMediaAccess == checked.mediaAccess) {
                            it
                        } else {
                            it.copy(hasAllFilesAccess = checked.allAccess, hasMediaAccess = checked.mediaAccess)
                        }
                    }
                    return@launch
                }
                launchCoordinatedRefresh(checked, fromPull = false, isInitial = false, force = false)
            }
            return
        }
        val knownAccess = coldStart.lastObservedAccess
        launchCoordinatedRefresh(knownAccess, fromPull = fromPull, isInitial = isInitial, force = true)
    }

    private fun handlePermissionRevocation(current: StartupAccess, cancelRefreshJob: Boolean = true) {
        if (cancelRefreshJob) {
            refreshJob?.cancel()
        }
        listJob?.cancel()
        inFlightDirectoryLoad = null
        loadedContextKey = null
        invalidateCategoryCaches()
        repository.invalidateAllCaches()
        coldStart.recordAccess(current)
        if (!current.allAccess) {
            cleanupLoader.onPermissionChanged(hasAccess = false)
            messagingLoader.onPermissionChanged(hasAccess = false)
        }
        _uiState.update { state ->
            val clearDirectory = !current.hasAnyReadable && state.currentVolumeKind != StorageVolumeKind.VAULT
            state.copy(
                hasAllFilesAccess = current.allAccess,
                hasMediaAccess = current.mediaAccess,
                volumes = if (!current.hasAnyReadable) emptyList() else state.volumes,
                categoryBuckets = if (!current.hasAnyReadable) emptyList() else state.categoryBuckets,
                recentFiles = if (!current.hasAnyReadable) emptyList() else state.recentFiles,
                directoryItems = if (clearDirectory) emptyList() else state.directoryItems,
                isLoading = if (clearDirectory) false else state.isLoading
            )
        }
        if (!current.hasAnyReadable) {
            pagingGeneration.update { it + 1L }
        }
    }

    private fun launchCoordinatedRefresh(
        precheckedAccess: StartupAccess?,
        fromPull: Boolean,
        isInitial: Boolean,
        force: Boolean
    ) {
        lastFullRefreshAtMillis = System.currentTimeMillis()
        invalidateCategoryCaches()
        refreshJob?.cancel()

        val initialGen = coldStart.beginRefresh(
            access = precheckedAccess ?: StartupAccess(
                allAccess = _uiState.value.hasAllFilesAccess,
                mediaAccess = _uiState.value.hasMediaAccess
            ),
            isInitial = isInitial
        )
        refreshJob = viewModelScope.launch(safeHandler) {
            var completedSuccessfully = false
            try {
                val access = precheckedAccess ?: withContext(Dispatchers.IO) {
                    StartupAccess(
                        allAccess = repository.hasAllFilesAccess(),
                        mediaAccess = repository.hasAnyReadableAccess()
                    )
                }
                if (coldStart.refreshGeneration != initialGen) return@launch
                val previous = coldStart.lastObservedAccess
                val permissionDowngraded = coldStart.didPermissionRevoke(previous, access)
                if (permissionDowngraded) {
                    handlePermissionRevocation(access, cancelRefreshJob = false)
                    if (!access.hasAnyReadable) return@launch
                } else if (!coldStart.isRefreshCurrent(initialGen, access)) {
                    return@launch
                }
                coldStart.recordAccess(access)
                if (!access.allAccess) {
                    cleanupLoader.onPermissionChanged(hasAccess = false)
                    messagingLoader.onPermissionChanged(hasAccess = false)
                }
                _uiState.update {
                    if (it.hasAllFilesAccess == access.allAccess && it.hasMediaAccess == access.mediaAccess) {
                        it
                    } else {
                        it.copy(
                            hasAllFilesAccess = access.allAccess,
                            hasMediaAccess = access.mediaAccess
                        )
                    }
                }

                val state = _uiState.value
                val prioritizeVisibleFolder = fromPull || (
                    access.hasAnyReadable && coldStart.shouldReloadDirectoryOnRefresh(
                        isBrowseActive = state.currentDestination == AppDestination.BROWSE,
                        isDualPane = state.isDualPane,
                        hasSearchQuery = state.searchQuery.isNotBlank()
                    )
                    )
                // Start the visible folder listing immediately alongside volume/inventory queries
                // when opening in Files or dual-pane so directory rows appear without waiting.
                if (prioritizeVisibleFolder) {
                    loadedContextKey = null
                    reloadCurrentList(silent = fromPull && state.directoryItems.isNotEmpty())
                    if (state.isDualPane) reloadSecondaryPane()
                }

                val volumesDeferred = async { traceWork("Aero.volumes") { repository.loadStorageVolumes() } }
                val inventoryDeferred = async {
                    traceWork("Aero.inventory") { repository.loadDeviceInventory(state.bookmarks, state.colorTags) }
                }
                val volumes = volumesDeferred.await()
                val inventory = inventoryDeferred.await()

                if (!isActive || !coldStart.isRefreshCurrent(initialGen, access)) return@launch

                _uiState.update { s ->
                    s.copy(
                        volumes = if (access.hasAnyReadable) volumes else emptyList(),
                        categoryBuckets = if (access.hasAnyReadable) applyCategoryOrder(inventory.buckets, s.categoryOrder) else emptyList(),
                        recentFiles = if (access.hasAnyReadable) inventory.recentFiles else emptyList()
                    )
                }
                if (access.hasAnyReadable) {
                    storageCache.saveSnapshot(
                        volumes = volumes,
                        categoryBuckets = inventory.buckets,
                        recentFiles = inventory.recentFiles
                    )
                }

                if (prioritizeVisibleFolder && fromPull) {
                    listJob?.join()
                }
                completedSuccessfully = true

                // Cold-start policy skips forced cleaner walks and search index warming here.
                if (coldStart.shouldRunHeavyBackgroundOnRefresh(force)) {
                    val nowBg = System.currentTimeMillis()
                    lastHeavyBackgroundScanAtMillis = nowBg
                    val cleanupDeferred = async { repository.scanCleanupSuggestions() }
                    val clutterDeferred = async { if (access.allAccess) messagingCleaner.scanMessagingClutter() else emptyList() }
                    val cleanup = cleanupDeferred.await()
                    val clutter = clutterDeferred.await()
                    _uiState.update { s ->
                        s.copy(
                            cleanupSuggestions = cleanup,
                            messagingClutter = clutter
                        )
                    }
                    val latest = _uiState.value
                    repository.warmSearchIndex(latest.bookmarks, latest.colorTags)
                }
            } finally {
                coldStart.onRefreshFinished(initialGen, completed = completedSuccessfully)
                if (BuildConfig.ENABLE_COLD_START_OPT && (isInitial || completedSuccessfully)) {
                    _idleWarmupReady.value = true
                }
            }
        }
    }

    private fun refreshAllLegacy(force: Boolean, fromPull: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && lastFullRefreshAtMillis > 0L && (now - lastFullRefreshAtMillis) < 3000L) {
            return
        }
        lastFullRefreshAtMillis = now
        invalidateCategoryCaches()

        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(safeHandler) {
            val access = withContext(Dispatchers.IO) {
                AccessStatusSnapshot(
                    allAccess = repository.hasAllFilesAccess(),
                    mediaAccess = repository.hasAnyReadableAccess()
                )
            }
            val allAccess = access.allAccess
            _uiState.update {
                it.copy(
                    hasAllFilesAccess = access.allAccess,
                    hasMediaAccess = access.mediaAccess
                )
            }

            val state = _uiState.value
            val volumesDeferred = async { repository.loadStorageVolumes() }
            val inventoryDeferred = async { repository.loadDeviceInventory(state.bookmarks, state.colorTags) }
            val volumes = volumesDeferred.await()
            val inventory = inventoryDeferred.await()

            _uiState.update { s ->
                s.copy(
                    volumes = volumes,
                    categoryBuckets = applyCategoryOrder(inventory.buckets, s.categoryOrder),
                    recentFiles = inventory.recentFiles
                )
            }
            storageCache.saveSnapshot(
                volumes = volumes,
                categoryBuckets = inventory.buckets,
                recentFiles = inventory.recentFiles
            )
            loadedContextKey = null
            reloadCurrentList(silent = fromPull && _uiState.value.directoryItems.isNotEmpty())
            if (_uiState.value.isDualPane) reloadSecondaryPane()
            if (fromPull) {
                listJob?.join()
                return@launch
            }

            // Non-blocking secondary background scans (throttled to avoid re-walking thousands of files on every quick edit)
            val nowBg = System.currentTimeMillis()
            val shouldRunHeavyBg = force || lastHeavyBackgroundScanAtMillis == 0L || (nowBg - lastHeavyBackgroundScanAtMillis) >= 60_000L
            if (shouldRunHeavyBg) {
                lastHeavyBackgroundScanAtMillis = nowBg
                val cleanupDeferred = async { repository.scanCleanupSuggestions() }
                val clutterDeferred = async { if (allAccess) messagingCleaner.scanMessagingClutter() else emptyList() }
                val cleanup = cleanupDeferred.await()
                val clutter = clutterDeferred.await()
                _uiState.update { s ->
                    s.copy(
                        cleanupSuggestions = cleanup,
                        messagingClutter = clutter
                    )
                }
                val latest = _uiState.value
                repository.warmSearchIndex(latest.bookmarks, latest.colorTags)
            }
        }
    }

    private fun pushNavSnapshot(state: FileManagerUiState) {
        val snap = NavSnapshot(
            destination = state.currentDestination,
            volumeId = state.currentVolumeId,
            volumeKind = state.currentVolumeKind,
            currentPath = state.currentPath,
            pathBreadcrumbs = state.pathBreadcrumbs,
            activeCategoryFilter = state.activeCategoryFilter,
            activeColorTagFilter = state.activeColorTagFilter,
            searchQuery = state.searchQuery
        )
        if (navBackStack.lastOrNull() == snap) return
        if (navBackStack.size >= 25) navBackStack.removeFirst()
        navBackStack.addLast(snap)
    }

    fun canHandleBackNow(s: FileManagerUiState = _uiState.value): Boolean =
        s.audioState.isNowPlayingExpanded ||
            s.activeViewer !is ActiveViewer.None ||
            s.showVaultUnlock ||
            s.activeSheet !is ActiveSheet.None ||
            s.showAutomationOverlay ||
            s.showSupport ||
            s.showSettings ||
            s.showGlobalSearch ||
            s.isSelectionMode ||
            s.hasBackHistory ||
            navBackStack.isNotEmpty() ||
            s.currentDestination != AppDestination.HOME ||
            (s.currentDestination == AppDestination.BROWSE &&
                (s.activeCategoryFilter != FileCategory.ALL || s.pathBreadcrumbs.size > 1 || s.searchQuery.isNotBlank()))

    fun canReturnFromCategory(): Boolean =
        _uiState.value.currentDestination == AppDestination.BROWSE &&
            com.expressive.files.ui.components.canReverseCategory(_uiState.value, navBackStack.lastOrNull()?.destination)

    fun handleSystemBack(): Boolean {
        val s = _uiState.value
        if (s.audioState.isNowPlayingExpanded) {
            collapseAudioPlayer()
            return true
        }
        if (s.activeViewer !is ActiveViewer.None) {
            closeViewer()
            return true
        }
        if (s.showVaultUnlock) {
            closeVaultUnlock()
            return true
        }
        if (s.activeSheet !is ActiveSheet.None) {
            dismissSheet()
            return true
        }
        if (s.showAutomationOverlay) {
            closeAutomationOverlay()
            return true
        }
        if (s.showSupport) {
            closeSupport()
            return true
        }
        if (s.showSettings) {
            closeSettings()
            return true
        }
        if (s.showGlobalSearch) {
            closeGlobalSearch()
            return true
        }
        if (s.isSelectionMode) {
            clearSelection()
            return true
        }

        while (navBackStack.isNotEmpty()) {
            val prev = navBackStack.removeLast()
            if (prev.volumeKind == StorageVolumeKind.VAULT && !s.isVaultUnlocked) {
                continue
            }
            val leavingVault = s.isVaultUnlocked && prev.volumeKind != StorageVolumeKind.VAULT
            loadedContextKey = null
            _uiState.update { state ->
                state.copy(
                    currentDestination = prev.destination,
                    currentVolumeId = prev.volumeId,
                    currentVolumeKind = prev.volumeKind,
                    currentPath = prev.currentPath,
                    pathBreadcrumbs = prev.pathBreadcrumbs,
                    activeCategoryFilter = prev.activeCategoryFilter,
                    activeColorTagFilter = prev.activeColorTagFilter,
                    searchQuery = prev.searchQuery,
                    directoryItems = emptyList(),
                    isLoading = prev.destination == AppDestination.BROWSE,
                    selectedPaths = emptySet(),
                    isVaultUnlocked = if (leavingVault) false else state.isVaultUnlocked,
                    showVaultUnlock = false,
                    hasBackHistory = navBackStack.isNotEmpty()
                ).syncActiveTab()
            }
            if (leavingVault) cleanupVaultPreviewCache()
            pagingGeneration.update { it + 1L }
            if (prev.destination == AppDestination.BROWSE) reloadCurrentList(silent = true)
            return true
        }

        if (s.currentDestination == AppDestination.BROWSE) {
            if (s.searchQuery.isNotBlank()) {
                updateSearchQuery("")
                return true
            }
            if (s.activeCategoryFilter != FileCategory.ALL) {
                setCategoryFilter(FileCategory.ALL)
                return true
            }
            if (navigateUp()) return true
        }

        if (s.currentDestination != AppDestination.HOME) {
            selectDestination(AppDestination.HOME, pushToBackStack = false)
            return true
        }
        return false
    }

    fun selectDestination(destination: AppDestination, pushToBackStack: Boolean = true) {
        val current = _uiState.value
        if (pushToBackStack && destination != current.currentDestination) {
            pushNavSnapshot(current)
        }
        val leavingVault = destination != AppDestination.BROWSE &&
            (current.isVaultUnlocked || current.currentVolumeKind == StorageVolumeKind.VAULT)
        if (leavingVault) {
            loadedContextKey = null
            cleanupVaultPreviewCache()
        }
        _uiState.update { s ->
            val lockedState = if (leavingVault) {
                val fallbackRoot = resolveInternalRootFallback()
                s.copy(
                    isVaultUnlocked = false,
                    showVaultUnlock = false,
                    currentVolumeId = if (s.currentVolumeKind == StorageVolumeKind.VAULT) "internal" else s.currentVolumeId,
                    currentVolumeKind = if (s.currentVolumeKind == StorageVolumeKind.VAULT) StorageVolumeKind.INTERNAL else s.currentVolumeKind,
                    currentPath = if (s.currentVolumeKind == StorageVolumeKind.VAULT) fallbackRoot else s.currentPath,
                    pathBreadcrumbs = if (s.currentVolumeKind == StorageVolumeKind.VAULT) listOf(BreadcrumbItem("Internal Storage", fallbackRoot)) else s.pathBreadcrumbs,
                    directoryItems = if (s.currentVolumeKind == StorageVolumeKind.VAULT) emptyList() else s.directoryItems
                )
            } else {
                s
            }
            lockedState.copy(
                currentDestination = destination,
                selectedPaths = emptySet(),
                hasBackHistory = navBackStack.isNotEmpty()
            )
        }
        if (leavingVault) pagingGeneration.update { it + 1L }
        val skipBrowseReload = !leavingVault && com.expressive.files.ui.components.shouldSkipDestinationBrowseReload(
            enableOpt = BuildConfig.ENABLE_COLD_START_OPT,
            leavingVault = leavingVault,
            hasMatchingLoadedContext = loadedContextKey == current.toContextKey(),
            searchQueryBlank = current.searchQuery.isBlank(),
            hasLoadedItemsOrIdle = current.directoryItems.isNotEmpty() || !current.isLoading
        )
        if (destination == AppDestination.BROWSE && !skipBrowseReload) {
            reloadCurrentList(silent = current.directoryItems.isNotEmpty())
        }
    }

    fun openVolume(volume: StorageVolumeInfo, requireBiometricUnlock: () -> Unit) {
        if (volume.kind == StorageVolumeKind.VAULT && !_uiState.value.isVaultUnlocked) {
            requireBiometricUnlock()
            return
        }
        pushNavSnapshot(_uiState.value)
        val leavingVault = volume.kind != StorageVolumeKind.VAULT && _uiState.value.isVaultUnlocked
        loadedContextKey = null
        _uiState.update {
            it.copy(
                currentDestination = AppDestination.BROWSE,
                currentVolumeId = volume.id,
                currentVolumeKind = volume.kind,
                currentPath = volume.rootPath,
                pathBreadcrumbs = buildBreadcrumbs(volume.rootPath, volume.rootPath),
                activeCategoryFilter = FileCategory.ALL,
                activeColorTagFilter = null,
                searchQuery = "",
                directoryItems = emptyList(),
                isLoading = true,
                selectedPaths = emptySet(),
                isVaultUnlocked = if (leavingVault) false else it.isVaultUnlocked,
                showVaultUnlock = false,
                hasBackHistory = navBackStack.isNotEmpty()
            ).syncActiveTab()
        }
        if (leavingVault) cleanupVaultPreviewCache()
        pagingGeneration.update { it + 1L }
        reloadCurrentList()
    }

    fun openCategoryInBrowser(category: FileCategory) {
        switchToCategory(category = category, jumpToBrowser = true)
    }

    fun setCategoryFilter(category: FileCategory) {
        switchToCategory(category = category, jumpToBrowser = false)
    }

    private fun onAppTrimMemory(level: Int) {
        @Suppress("DEPRECATION")
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
                invalidateCategoryCaches()
            }
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                categoryLruCache.trimToSize(categoryLruCache.maxSize() / 2)
            }
        }
        repository.trimMemoryCaches(level)
        audioPlayer.trimMemoryCaches(level)
    }

    private fun switchToCategory(category: FileCategory, jumpToBrowser: Boolean) {
        val internalRoot = resolveInternalRootFallback()
        val currentState = _uiState.value
        ++activeCategoryGeneration
        val cacheKey = if (category != FileCategory.ALL) CategoryCacheKey(category, currentState.sortOrder) else null
        val cachedSorted = cacheKey?.let { categoryLruCache.get(it) }
        val cacheAgeMs = cacheKey?.let { key ->
            categoryLoadedAtMillis[key]?.let { ts -> (System.currentTimeMillis() - ts).coerceAtLeast(0L) }
        } ?: Long.MAX_VALUE
        if (jumpToBrowser || category != currentState.activeCategoryFilter) {
            pushNavSnapshot(currentState)
        }
        val tag = if (jumpToBrowser) null else currentState.activeColorTagFilter
        val filteredCached = if (cachedSorted != null) {
            when {
                tag == null -> cachedSorted
                cachedSorted is DirectoryListing && currentState.colorTags.isEmpty() -> emptyList()
                cachedSorted is DirectoryListing -> cachedSorted.forTag(tag)
                else -> cachedSorted.filter { it.colorTag == tag }
            }
        } else {
            emptyList()
        }
        val freshCacheHit = tag == null && com.expressive.files.ui.components.shouldServeCategoryFromFreshCache(
            enableOpt = BuildConfig.ENABLE_COLD_START_OPT,
            hasCachedItems = cachedSorted != null,
            cacheAgeMillis = cacheAgeMs,
            freshnessTtlMillis = 8_000L,
            isRecents = category == FileCategory.RECENTS
        )

        val leavingVault = jumpToBrowser && currentState.currentVolumeKind == StorageVolumeKind.VAULT
        if (leavingVault) cleanupVaultPreviewCache()
        localSearchDebouncer.invalidate()
        localSearchGeneration++
        loadedContextKey = null

        val targetPath = if (jumpToBrowser) internalRoot else currentState.currentPath
        val targetVolumeKind = if (jumpToBrowser) StorageVolumeKind.INTERNAL else currentState.currentVolumeKind
        val targetQuery = if (jumpToBrowser) "" else currentState.searchQuery
        val samePagingKey = currentState.currentPath == targetPath &&
            currentState.currentVolumeKind == targetVolumeKind &&
            currentState.activeCategoryFilter == category &&
            currentState.activeColorTagFilter == tag &&
            currentState.searchQuery == targetQuery

        _uiState.update { state ->
            val updatedCategoryStates = if (category == FileCategory.ALL) {
                state.categoryStates
            } else if (cachedSorted != null) {
                state.categoryStates + (category to CategoryUiState(isLoading = false, items = filteredCached))
            } else {
                state.categoryStates + (category to CategoryUiState(isLoading = true, items = emptyList()))
            }

            val nextItems = if (category != FileCategory.ALL) filteredCached else emptyList()
            val nextState = state.copy(
                currentDestination = if (jumpToBrowser) AppDestination.BROWSE else state.currentDestination,
                currentVolumeId = if (jumpToBrowser) "internal" else state.currentVolumeId,
                currentVolumeKind = targetVolumeKind,
                currentPath = targetPath,
                pathBreadcrumbs = if (jumpToBrowser) buildBreadcrumbs(internalRoot, internalRoot) else state.pathBreadcrumbs,
                activeCategoryFilter = category,
                activeColorTagFilter = tag,
                searchQuery = targetQuery,
                selectedPaths = emptySet(),
                categoryStates = updatedCategoryStates,
                directoryItems = nextItems,
                isLoading = if (category != FileCategory.ALL) cachedSorted == null else true,
                isVaultUnlocked = if (jumpToBrowser) {
                    false
                } else {
                    state.isVaultUnlocked && state.currentVolumeKind == StorageVolumeKind.VAULT
                },
                hasBackHistory = navBackStack.isNotEmpty()
            ).syncActiveTab(itemsOverride = nextItems)
            if (category != FileCategory.ALL && cachedSorted != null) {
                loadedContextKey = nextState.toContextKey()
            }
            nextState
        }
        if (!BuildConfig.ENABLE_COLD_START_OPT || samePagingKey || leavingVault) {
            pagingGeneration.update { it + 1L }
        }
        if (!freshCacheHit) {
            reloadCurrentList(silent = cachedSorted != null)
        }
    }

    fun addBrowserTab() {
        val internalRoot = resolveInternalRootFallback()
        val crumbs = buildBreadcrumbs(internalRoot, internalRoot)
        val leavingVault = _uiState.value.isVaultUnlocked
        loadedContextKey = null
        _uiState.update { state ->
            val synced = state.syncActiveTab()
            val newIndex = synced.browserTabs.size
            val newTab = BrowserTabState(
                id = "tab_${System.currentTimeMillis()}_${newIndex + 1}",
                title = "Internal",
                currentVolumeId = "internal",
                currentVolumeKind = StorageVolumeKind.INTERNAL,
                currentPath = internalRoot,
                pathBreadcrumbs = crumbs
            )
            synced.copy(
                browserTabs = synced.browserTabs + newTab,
                activeBrowserTabIndex = newIndex,
                hasBackHistory = false,
                currentVolumeId = newTab.currentVolumeId,
                currentVolumeKind = newTab.currentVolumeKind,
                currentPath = newTab.currentPath,
                pathBreadcrumbs = newTab.pathBreadcrumbs,
                activeCategoryFilter = newTab.activeCategoryFilter,
                sortOrder = newTab.sortOrder,
                searchQuery = "",
                activeColorTagFilter = null,
                selectedPaths = emptySet(),
                directoryItems = emptyList(),
                isLoading = true,
                isVaultUnlocked = false,
                showVaultUnlock = false
            )
        }
        if (leavingVault) cleanupVaultPreviewCache()
        pagingGeneration.update { it + 1L }
        reloadCurrentList()
    }

    fun selectBrowserTab(index: Int) {
        val current = _uiState.value
        if (index == current.activeBrowserTabIndex || index !in current.browserTabs.indices) return
        loadedContextKey = null
        var leftVault = false
        _uiState.update { state ->
            val synced = state.syncActiveTab()
            val target = synced.browserTabs[index]
            val leavingVault = synced.currentVolumeKind == StorageVolumeKind.VAULT &&
                target.currentVolumeKind != StorageVolumeKind.VAULT
            leftVault = leavingVault || (synced.isVaultUnlocked && target.currentVolumeKind == StorageVolumeKind.VAULT)
            val targetItems = if (target.currentVolumeKind == StorageVolumeKind.VAULT) {
                emptyList()
            } else {
                if (target.directoryItems is DirectoryListing) target.directoryItems
                else target.directoryItems.distinctBy { it.path }
            }
            val nextState = synced.copy(
                activeBrowserTabIndex = index,
                hasBackHistory = !tabHistory[target.id].isNullOrEmpty(),
                currentVolumeId = target.currentVolumeId,
                currentVolumeKind = target.currentVolumeKind,
                currentPath = target.currentPath,
                pathBreadcrumbs = target.pathBreadcrumbs,
                activeCategoryFilter = target.activeCategoryFilter,
                sortOrder = target.sortOrder,
                searchQuery = target.searchQuery,
                activeColorTagFilter = null,
                selectedPaths = emptySet(),
                directoryItems = targetItems,
                isLoading = targetItems.isEmpty(),
                isVaultUnlocked = if (leavingVault || target.currentVolumeKind == StorageVolumeKind.VAULT) {
                    false
                } else {
                    synced.isVaultUnlocked
                },
                showVaultUnlock = false
            )
            if (targetItems.isNotEmpty() && target.searchQuery.isBlank()) {
                loadedContextKey = nextState.toContextKey()
            }
            nextState
        }
        if (leftVault) cleanupVaultPreviewCache()
        pagingGeneration.update { it + 1L }
        reloadCurrentList(silent = true)
    }

    fun closeBrowserTab(index: Int) {
        val current = _uiState.value
        if (current.browserTabs.size <= 1 || index !in current.browserTabs.indices) return
        var needsReload = false
        var leftVault = false
        _uiState.update { state ->
            val synced = state.syncActiveTab()
            val updatedTabs = synced.browserTabs.toMutableList().apply { removeAt(index) }
            val nextIdx = when {
                index == synced.activeBrowserTabIndex -> {
                    needsReload = true
                    index.coerceAtMost(updatedTabs.lastIndex)
                }
                index < synced.activeBrowserTabIndex -> synced.activeBrowserTabIndex - 1
                else -> synced.activeBrowserTabIndex
            }.coerceIn(0, updatedTabs.lastIndex)

            tabHistory.remove(synced.browserTabs[index].id)
            val activeTab = updatedTabs[nextIdx]
            if (needsReload) {
                loadedContextKey = null
                leftVault = synced.isVaultUnlocked &&
                    (activeTab.currentVolumeKind != StorageVolumeKind.VAULT || state.currentVolumeKind == StorageVolumeKind.VAULT)
            }
            synced.copy(
                browserTabs = updatedTabs,
                activeBrowserTabIndex = nextIdx,
                hasBackHistory = !tabHistory[activeTab.id].isNullOrEmpty(),
                currentVolumeId = activeTab.currentVolumeId,
                currentVolumeKind = activeTab.currentVolumeKind,
                currentPath = activeTab.currentPath,
                pathBreadcrumbs = activeTab.pathBreadcrumbs,
                activeCategoryFilter = activeTab.activeCategoryFilter,
                sortOrder = activeTab.sortOrder,
                searchQuery = activeTab.searchQuery,
                selectedPaths = emptySet(),
                directoryItems = if (index == state.activeBrowserTabIndex) {
                    if (activeTab.currentVolumeKind == StorageVolumeKind.VAULT) emptyList() else activeTab.directoryItems
                } else {
                    state.directoryItems
                },
                isLoading = if (needsReload) activeTab.directoryItems.isEmpty() else state.isLoading,
                isVaultUnlocked = !needsReload && synced.isVaultUnlocked,
                showVaultUnlock = false
            )
        }
        if (leftVault) cleanupVaultPreviewCache()
        if (needsReload) {
            pagingGeneration.update { it + 1L }
            reloadCurrentList(silent = true)
        }
    }

    private fun FileManagerUiState.syncActiveTab(
        itemsOverride: List<FileItem>? = null
    ): FileManagerUiState {
        if (browserTabs.isEmpty() || activeBrowserTabIndex !in browserTabs.indices) return this
        val resolvedItems = itemsOverride ?: directoryItems
        val tabTitle = when {
            currentVolumeKind == StorageVolumeKind.VAULT -> "Vault"
            currentVolumeKind == StorageVolumeKind.TRASH -> "Bin"
            activeCategoryFilter != FileCategory.ALL -> activeCategoryFilter.label
            else -> pathBreadcrumbs.lastOrNull()?.label ?: currentPath.substringAfterLast('/').ifBlank { "Files" }
        }
        val safeItems = if (currentVolumeKind == StorageVolumeKind.VAULT && !isVaultUnlocked) {
            emptyList()
        } else {
            resolvedItems
        }
        val updatedTab = browserTabs[activeBrowserTabIndex].copy(
            title = tabTitle,
            currentVolumeId = currentVolumeId,
            currentVolumeKind = currentVolumeKind,
            currentPath = currentPath,
            pathBreadcrumbs = pathBreadcrumbs,
            activeCategoryFilter = activeCategoryFilter,
            directoryItems = safeItems,
            sortOrder = sortOrder,
            searchQuery = searchQuery
        )
        val newTabs = browserTabs.toMutableList().apply { set(activeBrowserTabIndex, updatedTab) }
        return copy(browserTabs = newTabs)
    }

    fun setColorTagFilter(tag: ColorTag?) {
        loadedContextKey = null
        _uiState.update {
            it.copy(
                activeColorTagFilter = tag,
                selectedPaths = emptySet(),
                directoryItems = emptyList(),
                isLoading = true
            )
        }
        pagingGeneration.update { it + 1L }
        reloadCurrentList()
    }

    fun openFileOrFolder(file: FileItem) {
        if (_uiState.value.isSelectionMode) {
            toggleFileSelection(file.path)
            return
        }
        if (file.isDirectory) {
            pushNavSnapshot(_uiState.value)
            val volRoot = _uiState.value.volumes.firstOrNull { it.id == _uiState.value.currentVolumeId }?.rootPath
                ?: resolveInternalRootFallback()
            loadedContextKey = null
            _uiState.update {
                it.copy(
                    currentPath = file.path,
                    pathBreadcrumbs = buildBreadcrumbs(file.path, volRoot),
                    activeCategoryFilter = FileCategory.ALL,
                    activeColorTagFilter = null,
                    searchQuery = "",
                    directoryItems = emptyList(),
                    isLoading = true,
                    selectedPaths = emptySet(),
                    hasBackHistory = navBackStack.isNotEmpty()
                ).syncActiveTab(itemsOverride = emptyList())
            }
            pagingGeneration.update { it + 1L }
            reloadCurrentList()
        } else {
            openFileViewer(file)
        }
    }

    fun openFileViewer(file: FileItem) {
        if (file.isEncrypted && file.volumeKind == StorageVolumeKind.VAULT) {
            if (!_uiState.value.isVaultUnlocked) return
            val ext = file.name.substringAfterLast('.', "").lowercase()
            if (ext in FileOpener.TEXT_EXTENSIONS) {
                viewModelScope.launch(safeHandler) {
                    repository.readVaultTextPreview(file.path)
                        .onSuccess { (content, truncated) ->
                            _uiState.update { if (file.isEncrypted && !it.isVaultUnlocked) it else it.copy(activeViewer = ActiveViewer.TextViewer(file, content, truncated)) }
                        }
                        .onFailure { showStatus("Vault decryption failed: ${it.message}") }
                }
                return
            }
            if (file.category == FileCategory.IMAGES && ext != "svg" && ext != "dng") {
                _uiState.update { it.copy(activeViewer = ActiveViewer.ImageViewer(file)) }
                return
            }
            viewModelScope.launch(safeHandler) {
                repository.decryptVaultFileToCache(file.path)
                    .onSuccess { decrypted ->
                        if (!_uiState.value.isVaultUnlocked) { decrypted.delete(); return@onSuccess }
                        val tempItem = file.copy(previewPath = decrypted.absolutePath, contentUri = null)
                        launchViewerForPlainFile(tempItem)
                    }
                    .onFailure { showStatus("Vault decryption failed: ${it.message}") }
            }
            return
        }
        launchViewerForPlainFile(file)
    }

    private fun launchViewerForPlainFile(rawFile: FileItem) {
        viewModelScope.launch(safeHandler) {
            val file = withContext(Dispatchers.IO) {
                val physical = if (!rawFile.path.startsWith("content://")) File(rawFile.path) else null
                if (physical != null && physical.exists()) {
                    val freshSize = physical.length()
                    val freshMod = physical.lastModified().takeIf { it > 0L } ?: rawFile.modifiedMillis
                    if (freshSize != rawFile.sizeBytes || freshMod != rawFile.modifiedMillis) {
                        rawFile.copy(
                            sizeBytes = freshSize,
                            formattedSize = formatFileSize(freshSize),
                            modifiedMillis = freshMod,
                            formattedDate = DateFormatUtils.formatMediumDate(freshMod)
                        )
                    } else rawFile
                } else rawFile
            }
            openResolvedPlainFile(file)
        }
    }

    private fun openResolvedPlainFile(file: FileItem) {
        if (file.isEncrypted && !_uiState.value.isVaultUnlocked) return
        val ext = file.name.substringAfterLast('.', "").lowercase()
        when {
            file.category == FileCategory.IMAGES && ext != "svg" && ext != "dng" -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.ImageViewer(file)) }
            }
            file.category == FileCategory.VIDEOS -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.VideoViewer(file)) }
            }
            file.category == FileCategory.AUDIO -> {
                if (file.isEncrypted) {
                    _uiState.update { it.copy(activeViewer = ActiveViewer.AudioViewer(file)) }
                    return
                }
                val state = _uiState.value
                if (state.audioState.currentTrack?.path == file.path) {
                    audioPlayer.expandNowPlaying()
                    return
                }
                val dirAudio = state.directoryItems.filter { it.category == FileCategory.AUDIO }
                val queue = when {
                    dirAudio.any { it.path == file.path } -> dirAudio
                    else -> {
                        val recAudio = state.recentFiles.filter { it.category == FileCategory.AUDIO }
                        if (recAudio.any { it.path == file.path }) recAudio else listOf(file)
                    }
                }
                val idx = queue.indexOfFirst { it.path == file.path }.coerceAtLeast(0)
                audioPlayer.playQueue(queue, idx, expandNowPlaying = false)
            }
            ext == "pdf" -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.PdfViewer(file)) }
            }
            ext in FileOpener.WORD_EXTENSIONS -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.WordViewer(file)) }
            }
            ext in FileOpener.PPT_EXTENSIONS -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.PptViewer(file)) }
            }
            ext in FileOpener.EXCEL_EXTENSIONS -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.ExcelViewer(file)) }
            }
            ext in FileOpener.FONT_EXTENSIONS -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.FontPreviewer(file)) }
            }
            ext in FileOpener.TEXT_EXTENSIONS -> {
                viewModelScope.launch {
                    val (content, truncated) = repository.readTextPreview(file.path)
                    _uiState.update { if (file.isEncrypted && !it.isVaultUnlocked) it else it.copy(activeViewer = ActiveViewer.TextViewer(file, content, truncated)) }
                }
            }
            ext in FileOpener.ARCHIVE_EXTENSIONS || file.name.lowercase().endsWith(".tar.gz") -> {
                viewModelScope.launch {
                    val entries = repository.listArchiveEntries(file.previewPath ?: file.path)
                    if (file.isEncrypted && !_uiState.value.isVaultUnlocked) return@launch
                    _uiState.update { it.copy(activeViewer = ActiveViewer.ArchiveViewer(file, entries)) }
                }
            }
            else -> {
                _uiState.update { it.copy(activeSheet = ActiveSheet.FileDetails(file)) }
            }
        }
    }

    fun closeViewer() {
        _uiState.update { it.copy(activeViewer = ActiveViewer.None) }
        cleanupVaultPreviewCache()
    }

    private fun cleanupVaultPreviewCache() {
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            VaultCryptoDelegate.wipePreviewCache(app)
        }
    }

    fun navigateToBreadcrumb(targetPath: String) {
        val volRoot = _uiState.value.volumes.firstOrNull { it.id == _uiState.value.currentVolumeId }?.rootPath
            ?: resolveInternalRootFallback()
        loadedContextKey = null
        _uiState.update {
            it.copy(
                currentPath = targetPath,
                pathBreadcrumbs = buildBreadcrumbs(targetPath, volRoot),
                activeCategoryFilter = FileCategory.ALL,
                directoryItems = emptyList(),
                isLoading = true,
                selectedPaths = emptySet()
            ).syncActiveTab(itemsOverride = emptyList())
        }
        pagingGeneration.update { it + 1L }
        reloadCurrentList()
    }

    fun navigateUp(): Boolean {
        val crumbs = _uiState.value.pathBreadcrumbs
        if (crumbs.size <= 1) return false
        navigateToBreadcrumb(crumbs[crumbs.size - 2].path)
        return true
    }

    fun updateSearchQuery(query: String) {
        val next = _uiState.updateAndGetCompat { it.copy(searchQuery = query).syncActiveTab() }
        if (query.isBlank()) {
            localSearchDebouncer.update(next.toLocalSearchRequest())
        } else {
            listJob?.cancel()
            localSearchDebouncer.update(next.toLocalSearchRequest())
        }
    }

    fun submitSearchQuery() {
        val state = _uiState.value
        if (state.searchQuery.isBlank()) {
            localSearchDebouncer.submitNow(state.toLocalSearchRequest())
        } else {
            listJob?.cancel()
            localSearchDebouncer.submitNow(state.toLocalSearchRequest())
        }
    }

    fun toggleSearchInsidePdf() {
        val next = _uiState.updateAndGetCompat { it.copy(searchInsidePdfContent = !it.searchInsidePdfContent) }
        if (next.searchQuery.isNotBlank()) {
            localSearchDebouncer.submitNow(next.toLocalSearchRequest())
        }
    }

    private inline fun <T> MutableStateFlow<T>.updateAndGetCompat(transform: (T) -> T): T {
        while (true) {
            val prev = value
            val next = transform(prev)
            if (compareAndSet(prev, next)) return next
        }
    }

    private fun FileManagerUiState.toLocalSearchRequest() = LocalSearchRequest(
        query = searchQuery,
        path = currentPath,
        volumeKind = currentVolumeKind,
        category = activeCategoryFilter,
        colorTag = activeColorTagFilter,
        sortOrder = sortOrder,
        showHiddenFiles = showHiddenFiles,
        searchInsidePdfContent = searchInsidePdfContent,
        generation = localSearchGeneration
    )

    fun setSortOrder(order: SortOrder) {
        loadedContextKey = null
        _uiState.update {
            it.copy(
                sortOrder = order,
                activeSheet = ActiveSheet.None,
                directoryItems = emptyList(),
                isLoading = true
            ).syncActiveTab(itemsOverride = emptyList())
        }
        pagingGeneration.update { it + 1L }
        reloadCurrentList()
        if (_uiState.value.isDualPane) reloadSecondaryPane()
    }

    fun toggleGridView() {
        _uiState.update { it.copy(isGridView = !it.isGridView) }
    }

    fun toggleDualPane() {
        val next = !_uiState.value.isDualPane
        _uiState.update {
            it.copy(
                isDualPane = next,
                statusBanner = if (next) "Dual-pane view enabled" else "Single-pane view"
            )
        }
        if (next) reloadSecondaryPane()
    }

    fun toggleStorageCardExpanded() {
        val expanding = !_uiState.value.isStorageCardExpanded
        _uiState.update { it.copy(isStorageCardExpanded = expanding) }
        if (BuildConfig.ENABLE_COLD_START_OPT && expanding && _uiState.value.hasAllFilesAccess) {
            cleanupLoader.ensureLoaded(hasAccess = true, force = false)
        }
    }

    fun setSelectionPaths(paths: Set<String>) {
        _uiState.update { it.copy(selectedPaths = paths) }
    }

    fun toggleFileSelection(path: String) {
        _uiState.update { state ->
            val next = if (path in state.selectedPaths) state.selectedPaths - path else state.selectedPaths + path
            state.copy(selectedPaths = next)
        }
    }

    fun selectAllVisible() {
        _uiState.update { state ->
            val visible = state.directoryItems.map { it.path }.toSet()
            val allSelected = visible.isNotEmpty() && visible.all { it in state.selectedPaths }
            state.copy(selectedPaths = if (allSelected) emptySet() else visible)
        }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedPaths = emptySet()) }
    }

    fun toggleBookmark(path: String) {
        viewModelScope.launch {
            dataStore.toggleBookmark(path)
            _uiState.update { state ->
                val sheet = when (val s = state.activeSheet) {
                    is ActiveSheet.FileDetails -> ActiveSheet.FileDetails(
                        s.file.copy(isBookmarked = !s.file.isBookmarked)
                    )
                    else -> s
                }
                state.copy(activeSheet = sheet)
            }
            reloadCurrentList()
        }
    }

    fun assignColorTags(paths: List<String>, tag: ColorTag?) {
        viewModelScope.launch {
            dataStore.setBatchColorTag(paths, tag)
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    selectedPaths = emptySet(),
                    statusBanner = if (tag == null) "Cleared color tag" else "Tagged as ${tag.label}"
                )
            }
            reloadCurrentList()
        }
    }

    fun createFolder(name: String) {
        val parentPath = _uiState.value.currentPath
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.createFolder(parentPath, name)
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    statusBanner = res.fold(
                        onSuccess = { f -> "Created \"${f.name}\"" },
                        onFailure = { e -> "Failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun renameFile(path: String, newName: String) {
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.renameFile(path, newName)
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    selectedPaths = emptySet(),
                    statusBanner = res.fold(
                        onSuccess = { f -> "Renamed to \"${f.name}\"" },
                        onFailure = { e -> "Rename failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun stageClipboard(mode: ClipboardMode) {
        _uiState.update { state ->
            val selected = state.selectedItems
            if (selected.isEmpty()) return@update state
            state.copy(
                clipboard = FileClipboard(mode, selected),
                selectedPaths = emptySet(),
                statusBanner = "${selected.size} item(s) ready to ${mode.name.lowercase()} — open destination and tap Paste"
            )
        }
    }

    fun stageSecondary(items: List<FileItem>, mode: ClipboardMode) {
        val state = _uiState.value
        if (!state.isDualPane || !state.canPasteHere || items.isEmpty() ||
            items.any { it !in state.secondaryPaneItems || it.isEncrypted }) return
        _uiState.update { it.copy(clipboard = FileClipboard(mode, items), selectedPaths = emptySet()) }
    }

    fun pasteClipboard(secondary: Boolean = false) {
        if (!_uiState.value.canPasteHere) return
        val clip = _uiState.value.clipboard ?: return
        val state = _uiState.value
        val destPath = if (secondary && state.isDualPane) state.secondaryPath else state.currentPath
        if (destPath.isBlank() || clip.items.any { it.isDirectory && File(destPath).startsWith(File(it.path)) }) {
            showStatus("Choose a folder outside the selected items")
            return
        }
        val isMove = clip.mode == ClipboardMode.MOVE
        TransferQueueManager.enqueueCopyOrMove(
            context = getApplication(),
            sourcePaths = clip.items.map { it.path },
            destDirPath = destPath,
            isMove = isMove
        )
        _uiState.update {
            it.copy(
                clipboard = null,
                statusBanner = "${if (isMove) "Moving" else "Copying"} ${clip.items.size} item(s) in foreground queue…"
            )
        }
    }

    fun toggleTransferPause() {
        TransferQueueManager.togglePauseActive()
    }

    fun cancelTransfer() {
        TransferQueueManager.cancelActive()
    }

    fun pauseTransferTask(taskId: String) = TransferQueueManager.pauseTask(taskId)
    fun resumeTransferTask(taskId: String) = TransferQueueManager.resumeTask(taskId)
    fun cancelTransferTask(taskId: String) = TransferQueueManager.cancelTask(taskId)
    fun clearCompletedTransferTasks() = TransferQueueManager.clearCompleted()

    fun resolveTransferConflict(action: TransferConflictAction, applyToAll: Boolean) {
        TransferQueueManager.resolveConflict(action, applyToAll)
    }

    fun batchRenameFiles(renames: List<Pair<String, String>>) {
        if (renames.isEmpty()) {
            dismissSheet()
            return
        }
        viewModelScope.launch {
            markSelfMediaWrite()
            var ok = 0
            renames.forEach { (oldPath, newName) ->
                if (repository.renameFile(oldPath, newName).isSuccess) ok++
            }
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    selectedPaths = emptySet(),
                    statusBanner = "Renamed $ok of ${renames.size} item(s)"
                )
            }
            refreshAll()
        }
    }

    fun compressSelectionToArchive(archiveName: String) {
        val state = _uiState.value
        val targets = when (val sheet = state.activeSheet) {
            is ActiveSheet.CompressArchive -> sheet.items
            else -> state.selectedItems
        }
        if (targets.isEmpty()) {
            dismissSheet()
            return
        }
        val destDirPath = state.currentPath
        val targetPaths = targets.map { it.path }
        val totalSize = targets.sumOf { it.sizeBytes }.coerceAtLeast(1L)
        _uiState.update {
            it.copy(
                selectedPaths = emptySet(),
                activeSheet = ActiveSheet.None,
                statusBanner = "Compressing into $archiveName in foreground queue…"
            )
        }
        TransferQueueManager.enqueueWorkTask(
            context = getApplication(),
            type = TransferTaskType.ARCHIVE_CREATE,
            title = "Zip: $archiveName",
            totalBytes = totalSize
        ) { onProgress, _, _ ->
            onProgress(archiveName, 0L, totalSize)
            val res = repository.compressToZip(
                sourcePaths = targetPaths,
                destDirPath = destDirPath,
                archiveName = archiveName
            )
            res.fold(
                onSuccess = { z ->
                    onProgress(z.name, totalSize, totalSize)
                    "Created ${z.name} (${formatFileSize(z.length())})"
                },
                onFailure = { e -> throw e }
            )
        }
    }

    fun extractArchive(archive: FileItem) {
        val destParent = File(archive.path).parent ?: _uiState.value.currentPath
        _uiState.update {
            it.copy(
                activeViewer = ActiveViewer.None,
                activeSheet = ActiveSheet.None,
                statusBanner = "Extracting ${archive.name} in foreground queue…"
            )
        }
        TransferQueueManager.enqueueWorkTask(
            context = getApplication(),
            type = TransferTaskType.ARCHIVE_EXTRACT,
            title = "Extract: ${archive.name}",
            totalBytes = archive.sizeBytes.coerceAtLeast(1L)
        ) { onProgress, _, _ ->
            onProgress(archive.name, 0L, archive.sizeBytes.coerceAtLeast(1L))
            val res = repository.extractArchive(archive.path, destParent)
            res.fold(
                onSuccess = { d ->
                    onProgress(d.name, archive.sizeBytes.coerceAtLeast(1L), archive.sizeBytes.coerceAtLeast(1L))
                    "Extracted into \"${d.name}\""
                },
                onFailure = { e -> throw e }
            )
        }
    }

    fun shredAllFromTrash() {
        val state = _uiState.value
        if (state.currentVolumeKind != StorageVolumeKind.TRASH) return
        val allPaths = state.directoryItems.map { it.path }
        if (allPaths.isEmpty()) return
        shredExactFromTrash(allPaths)
    }

    fun shredExactFromTrash(expectedPaths: List<String>) {
        val state = _uiState.value
        if (state.currentVolumeKind != StorageVolumeKind.TRASH) return
        if (state.searchQuery.isNotBlank() ||
            state.activeColorTagFilter != null ||
            state.activeCategoryFilter != FileCategory.ALL
        ) {
            return
        }
        val expectedSet = expectedPaths.toSet()
        if (expectedSet.isEmpty() || _isBinDeleteInFlight.value) return
        _isBinDeleteInFlight.value = true
        viewModelScope.launch(safeHandler) {
            try {
                markSelfMediaWrite()
                val currentTrashPaths = repository.listDirectory(
                    dirPath = state.currentPath,
                    volumeKind = StorageVolumeKind.TRASH,
                    sortOrder = state.sortOrder,
                    bookmarks = state.bookmarks,
                    colorTags = state.colorTags,
                    showHiddenFiles = state.showHiddenFiles
                ).mapTo(HashSet()) { it.path }

                val verifiedTargets = expectedPaths.filter { it in currentTrashPaths }
                if (verifiedTargets.isEmpty()) {
                    _uiState.update {
                        it.copy(statusBanner = "Bin items changed before deletion completed")
                    }
                    refreshAll()
                    return@launch
                }

                val res = repository.shredPermanently(verifiedTargets)
                _uiState.update {
                    it.copy(
                        selectedPaths = emptySet(),
                        statusBanner = res.fold(
                            onSuccess = { n ->
                                if (n == verifiedTargets.size) {
                                    "Permanently deleted $n item(s) from Bin"
                                } else {
                                    "Permanently deleted $n of ${verifiedTargets.size} item(s) from Bin"
                                }
                            },
                            onFailure = { e -> "Delete failed: ${e.message}" }
                        )
                    )
                }
                refreshAll()
            } finally {
                _isBinDeleteInFlight.value = false
            }
        }
    }

    fun requestSelectionRemoval() {
        val state = _uiState.value
        if (state.selectedPaths.isEmpty()) return
        val request = RemovalRequest(state.selectedPaths.toList(), state.currentVolumeKind)
        _uiState.update { it.copy(pendingRemoval = request) }
    }

    fun requestRemoval(file: FileItem) {
        val request = RemovalRequest(listOf(file.path), file.volumeKind, file.name)
        _uiState.update { it.copy(pendingRemoval = request, activeSheet = ActiveSheet.None) }
    }

    fun cancelRemoval() {
        _uiState.update { it.copy(pendingRemoval = null) }
    }

    fun confirmRemoval() {
        val request = _uiState.value.pendingRemoval ?: return
        cancelRemoval()
        if (request.kind == StorageVolumeKind.VAULT && !_uiState.value.isVaultUnlocked) return
        viewModelScope.launch(safeHandler) {
            markSelfMediaWrite()
            val result = if (request.permanent) repository.shredPermanently(request.paths)
                else repository.moveToTrash(request.paths)
            val message = result.fold(
                onSuccess = { count ->
                    val subject = if (count == request.paths.size) request.subject else "$count of ${request.paths.size} items"
                    when {
                        count == 0 -> "No items changed. Check file access."
                        request.permanent -> "Permanently deleted $subject"
                        else -> "Moved $subject to Bin"
                    }
                },
                onFailure = { "Could not finish. ${it.message.orEmpty()}" }
            )
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    statusBanner = message,
                    binNotice = message.takeIf { !request.permanent && (result.getOrNull() ?: 0) > 0 }
                )
            }
            refreshAll()
        }
    }

    fun viewBin() {
        val bin = _uiState.value.volumes.firstOrNull { it.kind == StorageVolumeKind.TRASH } ?: return
        dismissBanner()
        openVolume(bin) {}
    }

    fun restoreItem(file: FileItem) {
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = if (file.volumeKind == StorageVolumeKind.VAULT) {
                repository.restoreFromVault(file.path)
            } else {
                repository.restoreFromTrash(file.path)
            }
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    selectedPaths = it.selectedPaths - file.path,
                    statusBanner = res.fold(
                        onSuccess = { "Recovered \"${file.name}\"" },
                        onFailure = { e -> "Recover failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun restoreSelectedFromTrash(explicitPaths: List<String>? = null) {
        val state = _uiState.value
        val paths = explicitPaths ?: state.selectedPaths.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = if (state.currentVolumeKind == StorageVolumeKind.VAULT) {
                var count = 0
                paths.forEach { p -> if (repository.restoreFromVault(p).isSuccess) count++ }
                Result.success(count)
            } else {
                repository.restoreManyFromTrash(paths)
            }
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    statusBanner = res.fold(
                        onSuccess = { n -> "Recovered $n item(s)" },
                        onFailure = { e -> "Recover failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun encryptSelectionToVault() {
        if (!_uiState.value.vaultSettings.isConfigured) return openVaultSetup()
        val items = _uiState.value.selectedItems.filter { !it.isDirectory }
        if (items.isEmpty()) {
            showStatus("Select files (non-folders) to encrypt into Vault")
            return
        }
        viewModelScope.launch {
            markSelfMediaWrite()
            var ok = 0
            items.forEach { if (repository.encryptIntoVault(it.path).isSuccess) ok++ }
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    statusBanner = "Encrypted $ok file(s) into Private Vault (AES256-GCM)"
                )
            }
            refreshAll()
        }
    }

    fun encryptSingleToVault(file: FileItem) {
        if (!_uiState.value.vaultSettings.isConfigured) return openVaultSetup()
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.encryptIntoVault(file.path)
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    activeViewer = ActiveViewer.None,
                    statusBanner = res.fold(
                        onSuccess = { "Encrypted \"${file.name}\" into Vault" },
                        onFailure = { e -> "Encryption failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun dismissVaultReset() {
        _uiState.update { it.copy(showVaultReset = false) }
    }

    fun confirmVaultReset() {
        if (!_uiState.value.showVaultReset) return
        dismissVaultReset()
        viewModelScope.launch(safeHandler) {
            withContext(Dispatchers.IO) { dataStore.resetLostVault() }
            showStatus("Vault reset. Set up a new lock to continue.")
            refreshAll()
        }
    }

    fun openVaultSetup(isChanging: Boolean = false) {
        val settings = _uiState.value.vaultSettings
        if (!settings.ready) return showStatus("Vault settings are unavailable")
        if (settings.recoveryRequired) {
            _uiState.update { it.copy(showVaultReset = true) }
            return
        }
        if (settings.isConfigured && !_uiState.value.isVaultUnlocked) return openVaultUnlock()
        _uiState.update { it.copy(activeSheet = ActiveSheet.VaultSetup(isChanging)) }
    }

    fun openVaultLockEditor() {
        val state = _uiState.value
        if (!state.vaultSettings.isConfigured) {
            openVaultSetup(isChanging = false)
        } else if (state.isVaultUnlocked) {
            openVaultSetup(isChanging = true)
        } else {
            pendingVaultSetupAfterUnlock = true
            openVaultUnlock()
        }
    }

    fun openVaultUnlock() {
        _uiState.update { it.copy(showVaultUnlock = true, activeSheet = ActiveSheet.None) }
    }

    fun closeVaultUnlock() {
        pendingVaultSetupAfterUnlock = false
        _uiState.update { it.copy(showVaultUnlock = false) }
    }

    fun saveVaultConfiguration(
        lockType: VaultAuthType,
        newSecret: String?,
        useFingerprint: Boolean,
        useFaceLock: Boolean,
        unlockAfterSave: Boolean
    ) {
        val current = _uiState.value
        if (!current.vaultSettings.ready || current.vaultSettings.recoveryRequired ||
            (current.vaultSettings.isConfigured && !current.isVaultUnlocked)) return
        viewModelScope.launch(safeHandler) {
            dataStore.saveVaultSecurity(lockType, newSecret, useFingerprint, useFaceLock)
            if (unlockAfterSave) {
                finishVaultUnlock()
            } else {
                _uiState.update {
                    it.copy(
                        activeSheet = ActiveSheet.None,
                        statusBanner = "Vault lock updated (${lockType.label})"
                    )
                }
            }
        }
    }

    suspend fun verifyAndUnlockVault(candidate: String): VaultUnlockAttemptResult {
        val res = withContext(Dispatchers.IO) {
            dataStore.verifyAndRecordVaultAttempt(candidate)
        }
        if (res is VaultUnlockAttemptResult.Success) {
            finishVaultUnlock()
        }
        return res
    }

    fun onVaultBiometricSuccess() {
        val state = _uiState.value
        val settings = state.vaultSettings
        if (!state.showVaultUnlock || settings.isLockedOut || !(settings.useFingerprint || settings.useFaceLock)) return
        finishVaultUnlock()
    }

    private fun finishVaultUnlock() {
        viewModelScope.launch(safeHandler) {
            if (!withContext(Dispatchers.IO) { dataStore.resetVaultLockout() }) return@launch
            val vaultVol = _uiState.value.volumes.firstOrNull { it.kind == StorageVolumeKind.VAULT }
            val vaultPath = vaultVol?.rootPath ?: withContext(Dispatchers.IO) {
                repository.getVaultDirectory().absolutePath
            }
            if (!_uiState.value.showVaultUnlock && _uiState.value.activeSheet !is ActiveSheet.VaultSetup) return@launch
            val openEditorNow = pendingVaultSetupAfterUnlock
            pendingVaultSetupAfterUnlock = false
            loadedContextKey = null
            _uiState.update {
                it.copy(
                    isVaultUnlocked = true,
                    showVaultUnlock = false,
                    activeSheet = when {
                        openEditorNow -> ActiveSheet.VaultSetup(isChanging = true)
                        it.activeSheet is ActiveSheet.VaultSetup -> ActiveSheet.None
                        else -> it.activeSheet
                    },
                    currentDestination = AppDestination.BROWSE,
                    currentVolumeId = vaultVol?.id ?: "vault",
                    currentVolumeKind = StorageVolumeKind.VAULT,
                    currentPath = vaultPath,
                    pathBreadcrumbs = listOf(BreadcrumbItem(vaultPath, "Vault")),
                    activeCategoryFilter = FileCategory.ALL,
                    directoryItems = emptyList(),
                    isLoading = true,
                    statusBanner = if (openEditorNow) "Vault unlocked — update your lock" else "Vault unlocked"
                ).syncActiveTab(itemsOverride = emptyList())
            }
            pagingGeneration.update { it + 1L }
            reloadCurrentList()
        }
    }

    fun lockVault() = lockVault(silent = false)

    fun lockVault(silent: Boolean) {
        val wasUnlockedOrInVault = _uiState.value.isVaultUnlocked ||
            _uiState.value.showVaultUnlock ||
            _uiState.value.currentVolumeKind == StorageVolumeKind.VAULT
        cleanupVaultPreviewCache()
        if (!wasUnlockedOrInVault) return
        loadedContextKey = null
        _uiState.update { s ->
            val sanitizedTabs = s.browserTabs.map { tab ->
                if (tab.currentVolumeKind == StorageVolumeKind.VAULT) tab.copy(directoryItems = emptyList()) else tab
            }
            val shouldClearDir = s.currentVolumeKind == StorageVolumeKind.VAULT
            s.copy(
                isVaultUnlocked = false,
                showVaultUnlock = false,
                activeViewer = ActiveViewer.None,
                activeSheet = ActiveSheet.None,
                selectedPaths = emptySet(),
                pendingRemoval = null,
                directoryItems = if (shouldClearDir) emptyList() else s.directoryItems,
                browserTabs = sanitizedTabs,
                statusBanner = if (silent) s.statusBanner else "Vault locked"
            )
        }
        pagingGeneration.update { it + 1L }
    }

    fun runAutoOrganize(folderPath: String) {
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.autoOrganizeFolder(folderPath)
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    statusBanner = res.fold(
                        onSuccess = { n -> "Auto-organized $n file(s) into categorized subfolders" },
                        onFailure = { e -> "Auto-organize failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun openDuplicateFinder() {
        viewModelScope.launch {
            showStatus("Scanning SHA-256 checksums…")
            val state = _uiState.value
            val groups = repository.findExactDuplicates(state.bookmarks, state.colorTags)
            _uiState.update {
                it.copy(
                    duplicateGroups = groups,
                    activeSheet = ActiveSheet.DuplicateFinder,
                    statusBanner = null
                )
            }
        }
    }

    fun openPathInBrowser(targetPath: String) {
        viewModelScope.launch(safeHandler) {
            val vol = _uiState.value.volumes.firstOrNull { targetPath.startsWith(it.rootPath) }
            val volKind = vol?.kind ?: StorageVolumeKind.INTERNAL
            val volRoot = vol?.rootPath ?: resolveInternalRootFallback()
            val resolved = withContext(Dispatchers.IO) {
                val f = File(targetPath)
                if (f.isDirectory) targetPath else (f.parent ?: volRoot)
            }
            val leavingVault = volKind != StorageVolumeKind.VAULT && _uiState.value.isVaultUnlocked
            loadedContextKey = null
            _uiState.update {
                it.copy(
                    currentDestination = AppDestination.BROWSE,
                    currentVolumeId = vol?.id ?: "internal",
                    currentVolumeKind = volKind,
                    currentPath = resolved,
                    pathBreadcrumbs = buildBreadcrumbs(resolved, volRoot),
                    activeCategoryFilter = FileCategory.ALL,
                    directoryItems = emptyList(),
                    isLoading = true,
                    selectedPaths = emptySet(),
                    isVaultUnlocked = if (volKind != StorageVolumeKind.VAULT) false else it.isVaultUnlocked,
                    showVaultUnlock = false
                ).syncActiveTab(itemsOverride = emptyList())
            }
            if (leavingVault) cleanupVaultPreviewCache()
            pagingGeneration.update { it + 1L }
            reloadCurrentList()
        }
    }

    fun deleteDuplicateCopies(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch(safeHandler) {
            markSelfMediaWrite()
            val res = repository.moveToTrash(paths)
            val removedSet = if (res.isSuccess) paths.toSet() else emptySet()
            _uiState.update { current ->
                val updatedGroups = if (removedSet.isEmpty()) {
                    current.duplicateGroups
                } else {
                    current.duplicateGroups.mapNotNull { group ->
                        val remaining = group.files.filterNot { it.path in removedSet }
                        if (remaining.size >= 2) group.copy(files = remaining) else null
                    }
                }
                current.copy(
                    duplicateGroups = updatedGroups,
                    statusBanner = res.fold(
                        onSuccess = { n -> "Moved $n duplicate(s) to Bin" },
                        onFailure = { e -> "Failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun ensureCleanersLoaded(force: Boolean = false) {
        if (!BuildConfig.ENABLE_COLD_START_OPT) return
        val hasAccess = _uiState.value.hasAllFilesAccess
        cleanupLoader.ensureLoaded(hasAccess = hasAccess, force = force)
        messagingLoader.ensureLoaded(hasAccess = hasAccess, force = force)
    }

    fun retryCleanupScan() {
        if (!BuildConfig.ENABLE_COLD_START_OPT) return
        cleanupLoader.ensureLoaded(hasAccess = _uiState.value.hasAllFilesAccess, force = true)
    }

    fun retryMessagingScan() {
        if (!BuildConfig.ENABLE_COLD_START_OPT) return
        messagingLoader.ensureLoaded(hasAccess = _uiState.value.hasAllFilesAccess, force = true)
    }

    fun toggleCleanupSuggestion(id: String) {
        if (BuildConfig.ENABLE_COLD_START_OPT) {
            cleanupLoader.replaceItems { list ->
                list.map { s -> if (s.id == id) s.copy(selected = !s.selected) else s }
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                cleanupSuggestions = state.cleanupSuggestions.map { s ->
                    if (s.id == id) s.copy(selected = !s.selected) else s
                }
            )
        }
    }

    fun runSelectedCleanup() {
        val selected = _uiState.value.cleanupSuggestions.filter { it.selected }
        if (selected.isEmpty()) return
        val paths = selected.flatMap { it.filePaths }
        val bytes = selected.sumOf { it.sizeBytes }
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.moveToTrash(paths)
            _uiState.update {
                it.copy(
                    statusBanner = res.fold(
                        onSuccess = { n -> "Moved $n clutter items (${formatFileSize(bytes)}) to Bin" },
                        onFailure = { e -> "Cleanup failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
            if (BuildConfig.ENABLE_COLD_START_OPT && _uiState.value.hasAllFilesAccess) {
                cleanupLoader.ensureLoaded(hasAccess = true, force = true)
            }
        }
    }

    fun toggleMessagingGroup(id: String) {
        if (_uiState.value.messagingCleaning) return
        if (BuildConfig.ENABLE_COLD_START_OPT) {
            _uiState.update { it.copy(messagingStatus = null) }
            messagingLoader.replaceItems { list ->
                list.map { g -> if (g.id == id) g.copy(selected = !g.selected) else g }
            }
            return
        }
        _uiState.update { state ->
            state.copy(
                messagingStatus = null,
                messagingClutter = state.messagingClutter.map { g ->
                    if (g.id == id) g.copy(selected = !g.selected) else g
                }
            )
        }
    }

    fun cleanSelectedMessagingClutter() {
        val state = _uiState.value
        if (state.messagingCleaning) return
        val selected = state.messagingClutter.filter { it.selected }
        if (selected.isEmpty()) return
        _uiState.update { it.copy(messagingCleaning = true,
            messagingStatus = "Preparing ${selected.sumOf { group -> group.itemCount }} files for the Bin…") }
        viewModelScope.launch(safeHandler) {
            var message = "Cleaning interrupted. Check the Bin before retrying."
            try {
                markSelfMediaWrite()
                val paths = withContext(Dispatchers.IO) { selected.flatMap { it.scannedPaths }.distinct() }
                var lastUpdate = 0L
                val result = repository.moveToTrash(paths, filesOnly = true) { processed, moved ->
                    val now = android.os.SystemClock.elapsedRealtime()
                    if (processed == paths.size || now - lastUpdate >= 100) {
                        lastUpdate = now
                        _uiState.update { it.copy(messagingStatus = "Checked $processed of ${paths.size} • $moved moved to Bin") }
                    }
                }
                message = result.fold(
                    onSuccess = { moved ->
                        "Moved $moved files to Bin" + if (moved < paths.size) " • ${paths.size - moved} skipped" else ""
                    },
                    onFailure = { "Cleaning stopped. ${it.message.orEmpty()}" }
                )
                if (result.getOrNull() == paths.size) {
                    if (BuildConfig.ENABLE_COLD_START_OPT) {
                        messagingLoader.replaceItems { list ->
                            list.filterNot { group -> selected.any { it.id == group.id } }
                        }
                    } else {
                        _uiState.update { s -> s.copy(messagingClutter = s.messagingClutter.filterNot { group ->
                            selected.any { it.id == group.id }
                        }) }
                    }
                }
            } finally {
                _uiState.update { it.copy(messagingCleaning = false, messagingStatus = message, statusBanner = message) }
                refreshAll()
                if (BuildConfig.ENABLE_COLD_START_OPT && _uiState.value.hasAllFilesAccess) {
                    messagingLoader.ensureLoaded(hasAccess = true, force = true)
                }
            }
        }
    }

    fun toggleJanitorRule(ruleId: String) {
        viewModelScope.launch(safeHandler) {
            val updated = _uiState.value.janitorRules.map { r ->
                if (r.id == ruleId) r.copy(isEnabled = !r.isEnabled) else r
            }
            dataStore.saveJanitorRules(updated)
        }
    }

    fun saveJanitorRule(rule: JanitorRule) {
        viewModelScope.launch(safeHandler) {
            val current = _uiState.value.janitorRules.toMutableList()
            val idx = current.indexOfFirst { it.id == rule.id }
            if (idx >= 0) current[idx] = rule else current += rule
            dataStore.saveJanitorRules(current)
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    statusBanner = "Saved automation rule \"${rule.name}\""
                )
            }
        }
    }

    fun deleteJanitorRule(ruleId: String) {
        viewModelScope.launch(safeHandler) {
            val updated = _uiState.value.janitorRules.filterNot { it.id == ruleId }
            dataStore.saveJanitorRules(updated)
            showStatus("Deleted automation rule")
        }
    }

    fun runJanitorNow(singleRuleId: String? = null) {
        showStatus(if (singleRuleId != null) "Running selected rule…" else "Automation rules running…")
        viewModelScope.launch(safeHandler) {
            markSelfMediaWrite()
            val workId = withContext(Dispatchers.IO) {
                JanitorScheduler.runNow(getApplication(), singleRuleId)
            }
            val finalInfo = kotlinx.coroutines.withTimeoutOrNull(120_000L) {
                WorkManager.getInstance(getApplication())
                    .getWorkInfoByIdFlow(workId)
                    .first { it != null && it.state.isFinished }
            }
            when (finalInfo?.state) {
                WorkInfo.State.SUCCEEDED -> {
                    showStatus("Automation rules finished")
                    refreshAll()
                }
                WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                    showStatus("Automation run failed — check permissions")
                }
                else -> Unit
            }
        }
    }

    fun undoAutomationLog(entry: JanitorLogEntry) {
        if (entry.undone || entry.actionRecords.isEmpty()) return
        viewModelScope.launch(safeHandler) {
            markSelfMediaWrite()
            var reverted = 0
            withContext(Dispatchers.IO) {
                for (rec in entry.actionRecords) {
                    when (rec.actionType) {
                        JanitorActionType.MOVE_TO_FOLDER -> {
                            val movedFile = File(rec.destinationPath)
                            val origFile = File(rec.sourcePath)
                            if (movedFile.exists()) {
                                val parentDir = origFile.parentFile
                                if (parentDir != null) {
                                    parentDir.mkdirs()
                                    val target = if (origFile.exists()) {
                                        repository.uniqueChild(parentDir, origFile.name)
                                    } else {
                                        origFile
                                    }
                                    val ok = movedFile.renameTo(target) || runCatching {
                                        movedFile.copyTo(target, overwrite = true)
                                        movedFile.delete()
                                    }.getOrDefault(false)
                                    if (ok) reverted++
                                }
                            }
                        }
                        JanitorActionType.COPY_TO_FOLDER, JanitorActionType.COMPRESS_WEBP -> {
                            val copiedFile = File(rec.destinationPath)
                            if (copiedFile.exists() && copiedFile.delete()) {
                                reverted++
                            }
                            if (rec.actionType == JanitorActionType.COMPRESS_WEBP) {
                                val origName = File(rec.sourcePath).name
                                val trashPath = repository.getTrashDirectory().listFiles().orEmpty()
                                    .firstOrNull { it.name == origName }?.absolutePath
                                if (trashPath != null) repository.restoreFromTrash(trashPath)
                            }
                        }
                        JanitorActionType.EXTRACT_ZIP -> {
                            val extractedDir = File(rec.destinationPath)
                            if (extractedDir.exists() && extractedDir.isDirectory) {
                                extractedDir.deleteRecursively()
                            }
                            val origName = File(rec.sourcePath).name
                            val trashPath = repository.getTrashDirectory().listFiles().orEmpty()
                                .firstOrNull { it.name == origName }?.absolutePath
                            if (trashPath != null && repository.restoreFromTrash(trashPath).isSuccess) {
                                reverted++
                            }
                        }
                        JanitorActionType.LOCK_IN_VAULT -> {
                            if (File(rec.destinationPath).exists() && repository.restoreFromVault(rec.destinationPath).isSuccess) {
                                reverted++
                            }
                        }
                        JanitorActionType.MOVE_TO_TRASH -> {
                            val origName = File(rec.sourcePath).name
                            val trashPath = if (File(rec.destinationPath).exists()) {
                                rec.destinationPath
                            } else {
                                repository.getTrashDirectory().listFiles().orEmpty()
                                    .firstOrNull { it.name == origName }?.absolutePath
                            }
                            if (trashPath != null && repository.restoreFromTrash(trashPath).isSuccess) {
                                reverted++
                            }
                        }
                    }
                }
            }
            dataStore.markLogUndone(entry.timestampMillis, entry.ruleName)
            showStatus(if (reverted > 0) "Reverted $reverted file action(s)" else "Marked action entry as undone")
            refreshAll()
        }
    }

    fun openApkInspector() {
        if (!DistributionPackages.supportsApkInspector) return
        viewModelScope.launch {
            val apps = DistributionPackages.loadInstalledApps(getApplication(), includeSystem = false)
            _uiState.update { it.copy(installedApps = apps, activeSheet = ActiveSheet.ApkInspector) }
        }
    }

    fun exportApk(app: InstalledAppInfo) {
        if (!DistributionPackages.supportsApkInspector) return
        viewModelScope.launch {
            DistributionPackages.exportApkToDownloads(getApplication(), app)
                .onSuccess { file -> showStatus("Exported ${file.name} to ${file.parent}") }
                .onFailure { err -> showStatus("Export failed: ${err.message}") }
        }
    }

    fun installApk(app: InstalledAppInfo) {
        if (!DistributionPackages.allowApkInstallIntents) return
        DistributionPackages.launchApkInstaller(getApplication(), File(app.apkPath))
            .onFailure { err -> showStatus("Installer error: ${err.message}") }
    }

    private val wifiMutex = kotlinx.coroutines.sync.Mutex()

    fun toggleWifiTransferServer(password: String?) {
        viewModelScope.launch(Dispatchers.IO + safeHandler) {
            wifiMutex.withLock {
                val server = wifiServer
                if (server != null) {
                    server.stop()
                    wifiServer = null
                    _uiState.update { it.copy(wifiServerRunning = false, wifiServerUrl = "", statusBanner = "Wi-Fi server stopped") }
                } else {
                    _uiState.update { it.copy(wifiServerError = null) }
                    val ip = WifiTransferServer.resolveDeviceIpAddress(getApplication())
                    if (ip == null) {
                        _uiState.update { it.copy(wifiServerError = "Connect to Wi-Fi with an IPv4 address and try again.") }
                        return@withLock
                    }
                    val root = File(resolveInternalRootFallback())
                    if (!root.canRead() || !_uiState.value.hasAllFilesAccess) {
                        _uiState.update { it.copy(wifiServerError = "Allow storage access before sharing files.") }
                        return@withLock
                    }
                    // Use an available port and only accept connections on the Wi-Fi interface.
                    val srv = WifiTransferServer(root, port = 0, password = password, bindAddress = ip)
                    try {
                        srv.start()
                        wifiServer = srv
                        if (!kotlinx.coroutines.currentCoroutineContext().isActive) {
                            srv.stop()
                            wifiServer = null
                            return@withLock
                        }
                        _uiState.update { it.copy(wifiServerRunning = true, wifiServerUrl = "http://$ip:${srv.listeningPort}/") }
                    } catch (error: Exception) {
                        srv.stop()
                        _uiState.update { it.copy(wifiServerError = "Could not start Wi-Fi transfer. ${error.message.orEmpty()}") }
                    }
                }
            }
        }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { dataStore.setThemeMode(mode) }
    }

    fun setAmoledBlack(enabled: Boolean) {
        viewModelScope.launch { dataStore.setAmoledBlack(enabled) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { dataStore.setDynamicColor(enabled) }
    }

    fun setCornerRadius(radiusDp: Float) {
        viewModelScope.launch { dataStore.setCornerRadius(radiusDp) }
    }

    fun setNavBarFloating(floating: Boolean) {
        viewModelScope.launch { dataStore.setNavBarFloating(floating) }
    }

    fun setAccentPreset(preset: AccentPreset) {
        viewModelScope.launch { dataStore.setAccentPreset(preset) }
    }

    fun setUiDensity(density: UiDensity) {
        viewModelScope.launch { dataStore.setUiDensity(density) }
    }

    fun setStartInFiles(enabled: Boolean) {
        viewModelScope.launch { dataStore.setStartInFiles(enabled) }
    }

    fun setMotionFeel(feel: MotionFeel) {
        viewModelScope.launch { dataStore.setMotionFeel(feel) }
    }

    fun setGridColumns(columns: Int) {
        viewModelScope.launch { dataStore.setGridColumns(columns) }
    }

    fun setShowNavBarLabels(show: Boolean) {
        viewModelScope.launch { dataStore.setShowNavBarLabels(show) }
    }

    fun setShowFileExtensions(show: Boolean) {
        viewModelScope.launch { dataStore.setShowFileExtensions(show) }
    }

    fun setShowHiddenFiles(show: Boolean) {
        viewModelScope.launch { dataStore.setShowHiddenFiles(show) }
    }

    fun openSheet(sheet: ActiveSheet) {
        _uiState.update { it.copy(activeSheet = sheet) }
    }

    fun dismissSheet() {
        _uiState.update { it.copy(activeSheet = ActiveSheet.None) }
    }

    fun showStatus(message: String) {
        _uiState.update { it.copy(statusBanner = message) }
    }

    fun dismissBanner() {
        _uiState.update { it.copy(statusBanner = null, binNotice = null) }
    }

    fun checkForUpdates(userInitiated: Boolean) {
        if (!BuildConfig.ENABLE_SELF_UPDATER) return
        if (_uiState.value.updateState.isChecking || _uiState.value.updateState.isDownloading) return
        _uiState.update {
            it.copy(
                updateState = it.updateState.copy(
                    isChecking = true,
                    errorMessage = null,
                    statusLabel = "Checking GitHub Releases…"
                )
            )
        }
        viewModelScope.launch {
            val res = DistributionUpdater.checkLatestRelease()
            res.onSuccess { info ->
                if (info != null) {
                    DistributionUpdater.showUpdateAvailableNotification(getApplication(), info)
                    _uiState.update { state ->
                        val sameVersion = state.updateState.availableUpdate?.versionTag == info.versionTag
                        state.copy(
                            updateState = state.updateState.copy(
                                isChecking = false,
                                availableUpdate = info,
                                downloadedApkPath = if (sameVersion) state.updateState.downloadedApkPath else null,
                                downloadProgress = if (sameVersion) state.updateState.downloadProgress else 0f,
                                statusLabel = "Update available: ${info.versionTag}",
                                errorMessage = null
                            ),
                            activeSheet = if (userInitiated || state.activeSheet is ActiveSheet.None) {
                                ActiveSheet.AppUpdate
                            } else {
                                state.activeSheet
                            }
                        )
                    }
                } else {
                    _uiState.update { state ->
                        state.copy(
                            updateState = state.updateState.copy(
                                isChecking = false,
                                availableUpdate = null,
                                statusLabel = "v${BuildConfig.VERSION_NAME} • Up to date",
                                errorMessage = null
                            ),
                            statusBanner = if (userInitiated) "AeroFiles v${BuildConfig.VERSION_NAME} is up to date" else state.statusBanner
                        )
                    }
                }
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        updateState = state.updateState.copy(
                            isChecking = false,
                            statusLabel = "v${BuildConfig.VERSION_NAME} • Check failed",
                            errorMessage = if (userInitiated) err.message ?: "Unable to reach GitHub" else null
                        ),
                        statusBanner = if (userInitiated) "Update check failed: ${err.message}" else state.statusBanner
                    )
                }
            }
        }
    }

    fun dismissUpdatePrompt() {
        _uiState.update {
            it.copy(
                activeSheet = if (it.activeSheet is ActiveSheet.AppUpdate) ActiveSheet.None else it.activeSheet
            )
        }
    }

    fun openSupport() {
        _uiState.update { it.copy(showSupport = true) }
    }

    fun closeSupport() {
        _uiState.update { it.copy(showSupport = false) }
    }

    fun openSettings() {
        _uiState.update { it.copy(showSettings = true) }
    }

    fun closeSettings() {
        _uiState.update { it.copy(showSettings = false, showAutomationOverlay = false) }
    }

    fun openAutomationOverlay() {
        _uiState.update { it.copy(showAutomationOverlay = true) }
    }

    fun closeAutomationOverlay() {
        _uiState.update { it.copy(showAutomationOverlay = false) }
    }

    fun openGlobalSearch() {
        _uiState.update { it.copy(showGlobalSearch = true) }
    }

    fun closeGlobalSearch() {
        globalSearchGeneration++
        globalSearchDebouncer.invalidate()
        globalSearchJob?.cancel()
        _uiState.update {
            it.copy(
                showGlobalSearch = false,
                isGlobalSearching = false
            )
        }
    }

    fun updateGlobalSearchQuery(query: String) {
        val next = _uiState.updateAndGetCompat { it.copy(globalSearchQuery = query) }
        globalSearchDebouncer.update(
            GlobalSearchRequest(
                query = query,
                bookmarks = next.bookmarks,
                colorTags = next.colorTags,
                generation = globalSearchGeneration
            )
        )
    }

    fun submitGlobalSearchQuery() {
        val cur = _uiState.value
        globalSearchDebouncer.submitNow(
            GlobalSearchRequest(
                query = cur.globalSearchQuery,
                bookmarks = cur.bookmarks,
                colorTags = cur.colorTags,
                generation = globalSearchGeneration
            )
        )
    }

    fun openAppUpdateFromNotification() {
        val available = _uiState.value.updateState.availableUpdate
        if (available != null) {
            _uiState.update { it.copy(activeSheet = ActiveSheet.AppUpdate) }
        } else {
            checkForUpdates(userInitiated = true)
        }
    }

    fun shuffleSmartCategories() {
        val current = _uiState.value.categoryBuckets
        if (current.size <= 1) return
        var shuffled = current.shuffled()
        if (shuffled.map { it.category } == current.map { it.category }) {
            shuffled = current.drop(1) + current.first()
        }
        val order = shuffled.map { it.category }
        _uiState.update { it.copy(categoryBuckets = shuffled, categoryOrder = order) }
        viewModelScope.launch { dataStore.saveCategoryOrder(order) }
    }

    fun moveHomeSection(section: HomeSection, delta: Int) {
        val current = _uiState.value.homeSectionOrder.toMutableList()
        val idx = current.indexOf(section)
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (idx == target) return
        val moved = current.removeAt(idx)
        current.add(target, moved)
        _uiState.update { it.copy(homeSectionOrder = current) }
        viewModelScope.launch { dataStore.saveHomeSectionOrder(current) }
    }

    fun resetHomeSectionOrder() {
        val defaults = HomeSection.entries
        _uiState.update { it.copy(homeSectionOrder = defaults) }
        viewModelScope.launch { dataStore.saveHomeSectionOrder(defaults) }
        showStatus("Overview layout reset")
    }

    private fun activeViewerPath(): String? = when (val viewer = _uiState.value.activeViewer) {
        is ActiveViewer.ImageViewer -> viewer.file.path
        is ActiveViewer.VideoViewer -> viewer.file.path
        is ActiveViewer.AudioViewer -> viewer.file.path
        is ActiveViewer.PdfViewer -> viewer.file.path
        is ActiveViewer.TextViewer -> viewer.file.path
        is ActiveViewer.WordViewer -> viewer.file.path
        is ActiveViewer.PptViewer -> viewer.file.path
        is ActiveViewer.ExcelViewer -> viewer.file.path
        is ActiveViewer.FontPreviewer -> viewer.file.path
        is ActiveViewer.ArchiveViewer -> viewer.file.path
        ActiveViewer.None -> null
    }

    private suspend fun resolveUriToFileItem(
        uri: Uri,
        forcePdfExtension: Boolean = false
    ): Result<FileItem> = ExternalIntentResolver.resolveUriToFileItem(
        context = getApplication(),
        uri = uri,
        activeViewerPath = activeViewerPath(),
        forcePdfExtension = forcePdfExtension
    )

    fun openExternalContentUri(uri: Uri) {
        viewModelScope.launch {
            resolveUriToFileItem(uri)
                .onSuccess { item ->
                    _uiState.update { it.copy(statusBanner = "Opened \"${item.name}\"") }
                    launchViewerForPlainFile(item)
                }
                .onFailure { err ->
                    showStatus("Could not open shared file: ${err.message}")
                }
        }
    }

    fun openPickedPdfForEditing(uri: Uri) {
        viewModelScope.launch(safeHandler) {
            resolveUriToFileItem(uri, forcePdfExtension = true)
                .onSuccess { item ->
                    _uiState.update {
                        it.copy(
                            activeSheet = ActiveSheet.None,
                            activeViewer = ActiveViewer.PdfViewer(item)
                        )
                    }
                }
                .onFailure { err ->
                    showStatus("Could not open PDF for editing: ${err.message}")
                }
        }
    }

    fun openPdfFileForEditing(file: FileItem) {
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.None,
                activeViewer = ActiveViewer.PdfViewer(file)
            )
        }
    }

    fun printPickedPdf(activity: Activity?, uri: Uri) {
        if (activity == null) {
            showStatus("Print requires an active window")
            return
        }
        viewModelScope.launch(safeHandler) {
            val jobName = withContext(Dispatchers.IO) {
                val cr = activity.contentResolver
                val queried = runCatching {
                    cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    }
                }.getOrNull()
                queried?.takeIf { it.isNotBlank() }
                    ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                    ?: "AeroFiles Document"
            }
            PdfToolsProcessor.printPdf(activity, uri, jobName)
                .onFailure { err ->
                    showStatus("Print failed: ${err.message}")
                }
        }
    }

    fun handleScannedDocumentResult(pageUris: List<Uri>, fallbackPdfUri: Uri?) {
        if (!com.expressive.files.BuildConfig.HAS_GMS_SCANNER) return
        if (pageUris.isEmpty() && fallbackPdfUri == null) {
            showStatus("Document scan cancelled")
            return
        }
        viewModelScope.launch {
            markSelfMediaWrite()
            showStatus("Building searchable PDF...")
            val result = DocsProcessor.saveScannedPdfWithOcr(getApplication(), pageUris, fallbackPdfUri)
            result.onSuccess { (pdfFile, ocrText) ->
                withContext(Dispatchers.IO) {
                    repository.scanMedia(listOf(pdfFile.absolutePath))
                }
                val size = pdfFile.length()
                val mod = pdfFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                val scannedItem = FileItem(
                    id = pdfFile.absolutePath,
                    name = pdfFile.name,
                    path = pdfFile.absolutePath,
                    parentPath = pdfFile.parent ?: "",
                    volumeKind = StorageVolumeKind.INTERNAL,
                    isDirectory = false,
                    category = FileCategory.PDFS,
                    extension = "pdf",
                    mimeCategory = "application/pdf",
                    sizeBytes = size,
                    formattedSize = formatFileSize(size),
                    modifiedMillis = mod,
                    formattedDate = DateFormatUtils.formatMediumDate(mod),
                    mimeType = "application/pdf"
                )
                _uiState.update {
                    it.copy(
                        activeSheet = ActiveSheet.OcrResult(
                            pdfFile = scannedItem,
                            extractedText = ocrText
                        ),
                        statusBanner = "Saved OCR PDF to ${pdfFile.absolutePath}"
                    )
                }
                refreshAll()
            }.onFailure { err ->
                showStatus("OCR scan failed: ${err.message}")
            }
        }
    }

    fun scanLyricsForCurrentTrack() {
        viewModelScope.launch {
            val res = audioPlayer.searchDeviceLyricsForCurrentTrack()
            res.onSuccess { count ->
                showStatus(if (count > 0) "Loaded $count synced lyric line(s) from device" else "No matching .lrc file found on device")
            }.onFailure { err ->
                showStatus("Lyric scan failed: ${err.message}")
            }
        }
    }

    fun importLyricsUriForCurrentTrack(uri: Uri) {
        viewModelScope.launch {
            val res = audioPlayer.importLyricsFromUri(uri)
            res.onSuccess { count ->
                showStatus("Imported $count lyric line(s)")
            }.onFailure { err ->
                showStatus("Could not load lyrics: ${err.message}")
            }
        }
    }

    fun swapSmartCategories(fromIndex: Int, toIndex: Int) {
        val current = _uiState.value.categoryBuckets.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val tmp = current[fromIndex]
        current[fromIndex] = current[toIndex]
        current[toIndex] = tmp
        val order = current.map { it.category }
        _uiState.update { it.copy(categoryBuckets = current, categoryOrder = order) }
        viewModelScope.launch { dataStore.saveCategoryOrder(order) }
    }

    fun moveSmartCategory(category: FileCategory, delta: Int) {
        val current = _uiState.value.categoryBuckets.toMutableList()
        val idx = current.indexOfFirst { it.category == category }
        if (idx < 0) return
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (idx == target) return
        val moved = current.removeAt(idx)
        current.add(target, moved)
        val order = current.map { it.category }
        _uiState.update { it.copy(categoryBuckets = current, categoryOrder = order) }
        viewModelScope.launch { dataStore.saveCategoryOrder(order) }
    }

    fun resetSmartCategoryOrder() {
        viewModelScope.launch {
            dataStore.saveCategoryOrder(emptyList())
            refreshAll()
        }
    }

    private fun applyCategoryOrder(buckets: List<CategoryBucket>, order: List<FileCategory>): List<CategoryBucket> {
        if (buckets.isEmpty() || order.isEmpty()) return buckets
        val rank = order.withIndex().associate { it.value to it.index }
        return buckets.sortedWith(compareBy<CategoryBucket> { rank[it.category] ?: Int.MAX_VALUE })
    }

    fun startUpdateDownloadAndInstall(
        onNeedInstallPermission: (Intent) -> Unit,
        onLaunchInstaller: (Intent) -> Unit
    ) {
        if (!BuildConfig.ENABLE_SELF_UPDATER) return
        val currentUpdate = _uiState.value.updateState
        val existingPath = currentUpdate.downloadedApkPath
        val info = currentUpdate.availableUpdate
        if (currentUpdate.isDownloading) return

        viewModelScope.launch(safeHandler) {
            val existingFile = if (existingPath != null) {
                withContext(Dispatchers.IO) {
                    File(existingPath).takeIf { it.exists() }
                }
            } else {
                null
            }
            if (existingFile != null) {
                triggerApkInstallOrRequestPermission(existingFile, onNeedInstallPermission, onLaunchInstaller)
                return@launch
            }
            val updateInfo = info ?: return@launch

            _uiState.update {
                it.copy(
                    updateState = it.updateState.copy(
                        isDownloading = true,
                        downloadProgress = 0f,
                        downloadedBytes = 0L,
                        totalDownloadBytes = updateInfo.assetSizeBytes,
                        errorMessage = null,
                        statusLabel = "Downloading ${updateInfo.versionTag}…"
                    )
                )
            }

            val res = DistributionUpdater.downloadUpdateApk(
                context = getApplication(),
                update = updateInfo
            ) { frac, downloaded, total ->
                _uiState.update { state ->
                    state.copy(
                        updateState = state.updateState.copy(
                            downloadProgress = frac,
                            downloadedBytes = downloaded,
                            totalDownloadBytes = total,
                            statusLabel = "Downloading ${(frac * 100).toInt()}%"
                        )
                    )
                }
            }

            res.onSuccess { apkFile ->
                _uiState.update { state ->
                    state.copy(
                        updateState = state.updateState.copy(
                            isDownloading = false,
                            downloadProgress = 1f,
                            downloadedApkPath = apkFile.absolutePath,
                            statusLabel = "Ready to install ${updateInfo.versionTag}"
                        )
                    )
                }
                triggerApkInstallOrRequestPermission(apkFile, onNeedInstallPermission, onLaunchInstaller)
            }.onFailure { err ->
                _uiState.update { state ->
                    state.copy(
                        updateState = state.updateState.copy(
                            isDownloading = false,
                            errorMessage = err.message ?: "Download failed",
                            statusLabel = "Download failed"
                        )
                    )
                }
            }
        }
    }

    private fun triggerApkInstallOrRequestPermission(
        apkFile: File,
        onNeedInstallPermission: (Intent) -> Unit,
        onLaunchInstaller: (Intent) -> Unit
    ) {
        val ctx = getApplication<Application>()
        viewModelScope.launch(safeHandler) {
            val expected = _uiState.value.updateState.availableUpdate
            val verification = DistributionUpdater.verifyDownloadedApk(
                context = ctx,
                apkFile = apkFile,
                expectedSizeBytes = expected?.assetSizeBytes ?: 0L,
                expectedSha256Hex = expected?.expectedSha256
            )
            if (verification is UpdateVerificationOutcome.Rejected) {
                _uiState.update {
                    it.copy(
                        updateState = it.updateState.copy(
                            downloadedApkPath = null,
                            downloadProgress = 0f,
                            errorMessage = verification.reason,
                            statusLabel = "Verification failed — tap Retry"
                        ),
                        statusBanner = verification.reason
                    )
                }
                return@launch
            }
            if (!DistributionUpdater.canRequestPackageInstalls(ctx)) {
                val permIntent = DistributionUpdater.buildInstallPermissionIntent(ctx)
                if (permIntent == null) return@launch
                _uiState.update {
                    it.copy(
                        updateState = it.updateState.copy(
                            awaitingInstallPermission = true,
                            statusLabel = "Allow install from unknown sources"
                        ),
                        statusBanner = "Enable 'Allow from this source' to finish installing the update"
                    )
                }
                onNeedInstallPermission(permIntent)
                return@launch
            }
            val installIntent = DistributionUpdater.buildPackageInstallerIntent(ctx, apkFile) ?: return@launch
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    updateState = it.updateState.copy(awaitingInstallPermission = false)
                )
            }
            onLaunchInstaller(installIntent)
        }
    }

    fun resumePendingUpdateInstall(onLaunchInstaller: (Intent) -> Unit) {
        if (!BuildConfig.ENABLE_SELF_UPDATER) return
        val state = _uiState.value.updateState
        if (!state.awaitingInstallPermission) return
        val path = state.downloadedApkPath ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(safeHandler) {
            val apkFile = File(path)
            val ready = withContext(Dispatchers.IO) {
                apkFile.exists() && DistributionUpdater.canRequestPackageInstalls(ctx)
            }
            if (ready) {
                val installIntent = DistributionUpdater.buildPackageInstallerIntent(ctx, apkFile) ?: return@launch
                _uiState.update {
                    it.copy(
                        activeSheet = ActiveSheet.None,
                        updateState = it.updateState.copy(
                            awaitingInstallPermission = false,
                            statusLabel = "Installing ${state.availableUpdate?.versionTag ?: "update"}…"
                        )
                    )
                }
                onLaunchInstaller(installIntent)
            }
        }
    }

    private fun reloadCurrentList(silent: Boolean = false) {
        listJob?.cancel()
        val stateSnapshot = _uiState.value
        if (stateSnapshot.searchQuery.isNotBlank()) {
            localSearchDebouncer.submitNow(stateSnapshot.toLocalSearchRequest())
            return
        }
        localSearchDebouncer.invalidate()
        val requestCategoryGen = activeCategoryGeneration
        listJob = viewModelScope.launch(safeHandler) {
            val state = _uiState.value
            val requestCategory = state.activeCategoryFilter
            val requestPath = state.currentPath
            val requestQuery = state.searchQuery
            val requestVolume = state.currentVolumeKind
            val requestColorTag = state.activeColorTagFilter
            val requestSortOrder = state.sortOrder
            val requestShowHidden = state.showHiddenFiles
            val requestContextKey = DirectoryContextKey(
                path = requestPath,
                volumeKind = requestVolume,
                category = requestCategory,
                colorTag = requestColorTag,
                sortOrder = requestSortOrder,
                showHiddenFiles = requestShowHidden
            )

            if (requestPath.isBlank() && requestVolume != StorageVolumeKind.VAULT && requestCategory == FileCategory.ALL) {
                return@launch
            }

            if (!silent) {
                _uiState.update { current ->
                    val nextCategoryStates = if (requestCategory != FileCategory.ALL) {
                        val existing = current.categoryStates[requestCategory] ?: CategoryUiState()
                        current.categoryStates + (requestCategory to existing.copy(isLoading = true))
                    } else current.categoryStates
                    current.copy(isLoading = true, isSearchingPdfContent = false, categoryStates = nextCategoryStates)
                }
            }

            val loaderDeferred = async {
                when {
                    requestVolume == StorageVolumeKind.VAULT && !state.isVaultUnlocked -> emptyList()
                    requestQuery.isNotBlank() -> {
                        repository.universalSearch(
                            query = requestQuery,
                            volumeKind = requestVolume,
                            currentPath = requestPath,
                            searchInsidePdfAndText = state.searchInsidePdfContent,
                            sortOrder = requestSortOrder,
                            bookmarks = state.bookmarks,
                            colorTags = state.colorTags
                        )
                    }
                    requestCategory != FileCategory.ALL && requestVolume == StorageVolumeKind.INTERNAL -> {
                        val cacheKey = CategoryCacheKey(requestCategory, requestSortOrder)
                        val raw = repository.queryCategory(
                            category = requestCategory,
                            sortOrder = requestSortOrder,
                            bookmarks = state.bookmarks,
                            colorTags = state.colorTags
                        )
                        val queried = if (BuildConfig.OPTIMIZE_FILE_LISTINGS) {
                            if (state.colorTags.isEmpty() || raw.size > categoryLruCache.maxSize()) {
                                DirectoryListing.fromUnique(raw)
                            } else withContext(Dispatchers.Default) {
                                DirectoryListing.fromUnique(raw, indexTags = true)
                            }
                        } else raw
                        if (com.expressive.files.ui.components.isCategoryResultCurrent(
                                requestGen = requestCategoryGen,
                                activeGen = activeCategoryGeneration,
                                requestCategory = requestCategory,
                                currentCategory = _uiState.value.activeCategoryFilter
                            )
                        ) {
                            categoryLruCache.put(cacheKey, queried)
                            categoryLoadedAtMillis[cacheKey] = System.currentTimeMillis()
                        }
                        queried
                    }
                    else -> {
                        repository.listDirectory(
                            dirPath = requestPath,
                            volumeKind = requestVolume,
                            sortOrder = requestSortOrder,
                            bookmarks = state.bookmarks,
                            colorTags = state.colorTags,
                            showHiddenFiles = requestShowHidden
                        )
                    }
                }
            }
            inFlightDirectoryLoad = requestContextKey to loaderDeferred
            val items = try {
                traceWork("Aero.listWait") { loaderDeferred.await() }
            } finally {
                val curFlight = inFlightDirectoryLoad
                if (curFlight?.second === loaderDeferred) {
                    inFlightDirectoryLoad = null
                }
            }
            val filteredByTag = prepareListing(items, requestColorTag)
            val previous = _uiState.value.directoryItems
            val unchanged = BuildConfig.OPTIMIZE_FILE_LISTINGS &&
                loadedContextKey == requestContextKey && requestQuery.isBlank() &&
                withContext(Dispatchers.Default) {
                    // Include metadata such as artist, album, URI and thumbnail in freshness checks.
                    previous == filteredByTag
                }

            var shouldBumpPaging = false
            _uiState.update { current ->
                if (requestVolume == StorageVolumeKind.VAULT && !current.isVaultUnlocked) return@update current
                val updatedCategoryStates = if (requestCategory != FileCategory.ALL) {
                    current.categoryStates + (
                        requestCategory to CategoryUiState(
                            isLoading = false,
                            items = if (unchanged && previous === current.directoryItems) previous else filteredByTag,
                            loadedAtMillis = System.currentTimeMillis()
                        )
                    )
                } else current.categoryStates

                val isStillActiveRequest = current.activeCategoryFilter == requestCategory &&
                    (requestCategory == FileCategory.ALL ||
                        com.expressive.files.ui.components.isCategoryResultCurrent(
                            requestGen = requestCategoryGen,
                            activeGen = activeCategoryGeneration,
                            requestCategory = requestCategory,
                            currentCategory = current.activeCategoryFilter
                        )) &&
                    current.currentPath == requestPath &&
                    current.searchQuery == requestQuery &&
                    current.currentVolumeKind == requestVolume &&
                    current.activeColorTagFilter == requestColorTag &&
                    current.sortOrder == requestSortOrder &&
                    current.showHiddenFiles == requestShowHidden

                if (isStillActiveRequest) {
                    val visuallyEquivalent = BuildConfig.ENABLE_COLD_START_OPT &&
                        loadedContextKey == requestContextKey &&
                        requestQuery.isBlank() &&
                        if (BuildConfig.OPTIMIZE_FILE_LISTINGS) {
                            previous === current.directoryItems && unchanged
                        } else {
                            com.expressive.files.ui.components.areFileListsVisuallyEquivalent(
                                current.directoryItems, filteredByTag
                            )
                        }
                    if (requestQuery.isBlank()) {
                        loadedContextKey = requestContextKey
                        if (!visuallyEquivalent) {
                            shouldBumpPaging = true
                        }
                    }
                    if (visuallyEquivalent) {
                        current.copy(
                            categoryStates = updatedCategoryStates,
                            isLoading = false,
                            isSearchingPdfContent = false
                        )
                    } else {
                        current.copy(
                            directoryItems = filteredByTag,
                            categoryStates = updatedCategoryStates,
                            isLoading = false,
                            isSearchingPdfContent = false
                        ).syncActiveTab(itemsOverride = filteredByTag)
                    }
                } else {
                    current.copy(categoryStates = updatedCategoryStates)
                }
            }
            if (shouldBumpPaging) {
                pagingGeneration.update { it + 1L }
            }
        }
    }

    private var secondaryJob: Job? = null

    fun openSecondary(path: String) {
        _uiState.update { it.copy(secondaryPath = path, secondaryPaneItems = emptyList()) }
        reloadSecondaryPane()
    }

    private fun reloadSecondaryPane() {
        secondaryJob?.cancel()
        secondaryJob = viewModelScope.launch(safeHandler) {
            val state = _uiState.value
            val prefs = getApplication<Application>().getSharedPreferences("browser_panes", 0)
            val (path, kind) = withContext(Dispatchers.IO) {
                val requested = state.secondaryPath.ifBlank { prefs.getString("right", null).orEmpty() }
                val dir = File(requested)
                val volume = state.volumes.firstOrNull {
                    (it.kind == StorageVolumeKind.INTERNAL || it.kind == StorageVolumeKind.REMOVABLE) &&
                        dir.canonicalFile.startsWith(File(it.rootPath).canonicalFile)
                }
                if (volume != null && dir.isDirectory && dir.canRead()) {
                    prefs.edit { putString("right", requested) }
                    requested to volume.kind
                } else resolveInternalRootFallback() to StorageVolumeKind.INTERNAL
            }
            val items = repository.listDirectory(path, kind, state.sortOrder, state.bookmarks,
                state.colorTags, state.showHiddenFiles)
            _uiState.update { it.copy(secondaryPath = path, secondaryPaneItems = items) }
        }
    }

    private fun buildBreadcrumbs(currentPath: String, rootPath: String): List<BreadcrumbItem> {
        if (currentPath.isBlank() || rootPath.isBlank()) return emptyList()
        val rootLabel = if (rootPath == resolveInternalRootFallback()) {
            "Internal"
        } else {
            rootPath.substringAfterLast('/').ifBlank { "Storage" }
        }
        if (currentPath == rootPath) return listOf(BreadcrumbItem(rootPath, rootLabel))
        if (!currentPath.startsWith(rootPath)) {
            return listOf(BreadcrumbItem(currentPath, currentPath.substringAfterLast('/').ifBlank { rootLabel }))
        }
        val relative = currentPath.removePrefix(rootPath).trim('/')
        if (relative.isEmpty()) return listOf(BreadcrumbItem(rootPath, rootLabel))
        val result = mutableListOf(BreadcrumbItem(rootPath, rootLabel))
        var acc = rootPath
        for (part in relative.split('/')) {
            if (part.isBlank()) continue
            acc = "$acc/$part"
            result += BreadcrumbItem(acc, part)
        }
        return result
    }

    private fun observeAudioPlayer() {
        viewModelScope.launch {
            audioPlayer.state.collect { aState ->
                _uiState.update { it.copy(audioState = aState) }
            }
        }
    }

    fun playAudioQueue(tracks: List<FileItem>, index: Int) {
        val target = tracks.getOrNull(index)
        if (target != null && _uiState.value.audioState.currentTrack?.path == target.path) {
            audioPlayer.expandNowPlaying()
            return
        }
        audioPlayer.playQueue(tracks, index, expandNowPlaying = false)
    }

    fun shuffleAudioQueue(tracks: List<FileItem>) {
        audioPlayer.shuffleAndPlay(tracks, expandNowPlaying = false)
    }

    fun toggleAudioPlayPause() = audioPlayer.togglePlayPause()
    fun skipAudioNext() = audioPlayer.skipNext()
    fun skipAudioPrevious() = audioPlayer.skipPrevious()
    fun seekAudioTo(ms: Long) = audioPlayer.seekTo(ms)
    fun toggleAudioShuffle() = audioPlayer.toggleShuffle()
    fun cycleAudioRepeat() = audioPlayer.cycleRepeatMode()
    fun expandAudioPlayer() = audioPlayer.expandNowPlaying()
    fun collapseAudioPlayer() = audioPlayer.collapseNowPlaying()
    fun stopAudioPlayback() = audioPlayer.stopPlayback()
    fun jumpAudioQueueIndex(index: Int) = audioPlayer.jumpToQueueIndex(index)
    fun removeAudioQueueIndex(index: Int) = audioPlayer.removeFromQueue(index)

    override fun onCleared() {
        localSearchDebouncer.close()
        globalSearchDebouncer.close()
        unregisterMemoryTrim?.invoke()
        unregisterMediaObserver?.invoke()
        mediaObserverJob?.cancel()
        audioPlayer.release()
        runCatching { wifiServer?.stop() }
        val app = getApplication<Application>()
        Thread { runCatching { VaultCryptoDelegate.wipePreviewCache(app) } }.start()
    }
}
