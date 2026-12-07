package com.expressive.files.ui.viewmodel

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
import com.expressive.files.BuildConfig
import com.expressive.files.data.ActiveSheet
import com.expressive.files.data.ActiveViewer
import com.expressive.files.data.ApkToolsRepository
import com.expressive.files.data.AppDestination
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.BreadcrumbItem
import com.expressive.files.data.BrowserTabState
import com.expressive.files.data.BurstPhotoGroup
import com.expressive.files.data.CategoryBucket
import com.expressive.files.data.CategoryUiState
import com.expressive.files.data.ClipboardMode
import com.expressive.files.data.ColorTag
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
import com.expressive.files.data.PdfToolsProcessor
import com.expressive.files.data.PreferencesDataStore
import com.expressive.files.data.RealFileRepository
import com.expressive.files.data.SortOrder
import com.expressive.files.data.StorageCacheRepository
import com.expressive.files.data.StorageVolumeInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.TransferConflictAction
import com.expressive.files.data.UpdateChecker
import com.expressive.files.data.VaultAuthType
import com.expressive.files.data.formatFileSize
import com.expressive.files.data.paging.DirectoryPagingSource
import com.expressive.files.domain.transfer.TransferQueueManager
import com.expressive.files.domain.transfer.TransferTask
import com.expressive.files.domain.transfer.TransferTaskType
import com.expressive.files.domain.updater.ApkVerificationResult
import com.expressive.files.domain.updater.ApkVerifier
import com.expressive.files.service.AudioPlaybackManager
import com.expressive.files.service.AudioTrackDetails
import com.expressive.files.service.FileTransferService
import com.expressive.files.service.JanitorScheduler
import com.expressive.files.service.TransferQueueService
import com.expressive.files.service.WifiTransferServer
import com.expressive.files.shizuku.ShizukuBridge
import com.expressive.files.ui.theme.ThemeMode
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class FileManagerViewModel(application: Application) : AndroidViewModel(application) {

    private val dataStore = PreferencesDataStore(application)
    private val storageCache = StorageCacheRepository(application)
    private val repository = RealFileRepository(application, dataStore)
    private val messagingCleaner = MessagingCleanerRepository()
    private val apkTools = ApkToolsRepository(application)
    private val shizukuBridge = ShizukuBridge(application)
    private val categoryLruCache = LruCache<FileCategory, List<FileItem>>(16)
    private val audioPlayer = AudioPlaybackManager(application, viewModelScope)

    private val _uiState = MutableStateFlow(createInitialState())
    val uiState: StateFlow<FileManagerUiState> = _uiState.asStateFlow()
    val audioTrackDetails: StateFlow<AudioTrackDetails?> = audioPlayer.trackDetails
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
    private var loadedContextKey: DirectoryContextKey? = null

    @Volatile
    private var cachedInternalRoot: String = ""

    @Volatile
    private var cachedDownloadsPath: String = ""

    private fun resolveInternalRootFallback(): String {
        if (cachedInternalRoot.isNotBlank()) return cachedInternalRoot
        return _uiState.value.volumes.firstOrNull { it.kind == StorageVolumeKind.INTERNAL }?.rootPath
            ?: "/storage/emulated/0"
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val pagedDirectoryItems: Flow<PagingData<FileItem>> = combine(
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
                val items = if (sameActiveContext) {
                    current.directoryItems
                } else if (key.volumeKind == StorageVolumeKind.VAULT && !current.isVaultUnlocked) {
                    emptyList()
                } else if (key.path.isBlank()) {
                    emptyList()
                } else if (key.category != FileCategory.ALL && key.volumeKind == StorageVolumeKind.INTERNAL) {
                    val queried = repository.queryCategory(
                        category = key.category,
                        sortOrder = key.sortOrder,
                        bookmarks = current.bookmarks,
                        colorTags = current.colorTags
                    )
                    if (key.colorTag != null) queried.filter { it.colorTag == key.colorTag } else queried
                } else if (key.volumeKind == StorageVolumeKind.INTERNAL &&
                    shizukuBridge.isRestrictedAndroidDataPath(key.path) &&
                    shizukuBridge.hasShizukuPermission()
                ) {
                    val shizukuItems = shizukuBridge.listDirectory(
                        dirPath = key.path,
                        bookmarks = current.bookmarks,
                        colorTags = current.colorTags
                    )
                    val sorted = repository.sortItems(shizukuItems, key.sortOrder)
                    if (key.colorTag != null) sorted.filter { it.colorTag == key.colorTag } else sorted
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

    private var listJob: Job? = null
    private var refreshJob: Job? = null
    private var globalSearchJob: Job? = null
    private var mediaObserverJob: Job? = null
    private var lastFullRefreshAtMillis: Long = 0L
    private var lastHeavyBackgroundScanAtMillis: Long = 0L
    private var lastLightHomeRefreshAtMillis: Long = 0L
    @Volatile
    private var suppressMediaObserverUntilMillis: Long = 0L
    private var wifiServer: WifiTransferServer? = null
    private var unregisterMediaObserver: (() -> Unit)? = null
    private var pendingVaultSetupAfterUnlock: Boolean = false
    private val navBackStack = ArrayDeque<NavSnapshot>()
    private val safeHandler = CoroutineExceptionHandler { _, throwable ->
        val msg = throwable.localizedMessage?.takeIf { it.isNotBlank() } ?: "Handled background error safely"
        _uiState.update { it.copy(statusBanner = msg, isLoading = false, isGlobalSearching = false) }
    }

    private fun markSelfMediaWrite(durationMs: Long = 3500L) {
        suppressMediaObserverUntilMillis = System.currentTimeMillis() + durationMs
    }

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

    init {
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
                    categoryLruCache.evictAll()
                    refreshActiveListingLight()
                }
            }
        }
        loadCachedSnapshotThenRefresh()
        schedulePostFirstFrameUpdateCheck()
    }

    private fun schedulePostFirstFrameUpdateCheck() {
        viewModelScope.launch(safeHandler) {
            withContext(Dispatchers.IO) {
                runCatching { UpdateChecker.scheduleBackgroundUpdateChecks(getApplication()) }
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
        val mediaAccess: Boolean,
        val shizukuRunning: Boolean,
        val shizukuPerm: Boolean
    )

    private fun loadCachedSnapshotThenRefresh() {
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

            val cached = runCatching { storageCache.loadCachedSnapshot() }.getOrNull()
            _uiState.update { state ->
                val needsInitialPaths = state.currentPath.isBlank()
                val updatedTabs = if (needsInitialPaths && state.browserTabs.isNotEmpty()) {
                    val first = state.browserTabs.first().copy(
                        currentPath = rootPath,
                        pathBreadcrumbs = initialCrumbs
                    )
                    listOf(first) + state.browserTabs.drop(1)
                } else {
                    state.browserTabs
                }
                state.copy(
                    hasAllFilesAccess = env.allAccess,
                    hasMediaAccess = env.mediaAccess,
                    currentPath = if (needsInitialPaths) rootPath else state.currentPath,
                    pathBreadcrumbs = if (needsInitialPaths) initialCrumbs else state.pathBreadcrumbs,
                    secondaryPath = state.secondaryPath.ifBlank { dlPath },
                    browserTabs = updatedTabs,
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
        }
    }

    private fun createInitialState(): FileManagerUiState {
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

    private fun observePreferences() {
        viewModelScope.launch {
            dataStore.appearanceFlow.collect { appearance ->
                _uiState.update { it.copy(appearance = appearance) }
            }
        }
        viewModelScope.launch {
            dataStore.bookmarksFlow.collect { bookmarks ->
                _uiState.update { it.copy(bookmarks = bookmarks) }
                audioPlayer.syncBookmarkOnQueue(bookmarks)
            }
        }
        viewModelScope.launch {
            dataStore.colorTagsFlow.collect { tags ->
                _uiState.update { it.copy(colorTags = tags) }
            }
        }
        viewModelScope.launch {
            dataStore.ensureLatestDefaultRules()
        }
        viewModelScope.launch {
            dataStore.janitorRulesFlow.collect { rules ->
                _uiState.update { it.copy(janitorRules = rules) }
                withContext(Dispatchers.IO) {
                    JanitorScheduler.syncSchedules(getApplication(), rules)
                }
            }
        }
        viewModelScope.launch {
            dataStore.janitorLogsFlow.collect { logs ->
                _uiState.update { it.copy(janitorLogs = logs) }
            }
        }
        viewModelScope.launch {
            dataStore.categoryOrderFlow.collect { order ->
                _uiState.update { state ->
                    state.copy(
                        categoryOrder = order,
                        categoryBuckets = applyCategoryOrder(state.categoryBuckets, order)
                    )
                }
            }
        }
        viewModelScope.launch {
            dataStore.homeSectionOrderFlow.collect { order ->
                _uiState.update { it.copy(homeSectionOrder = order) }
            }
        }
        viewModelScope.launch {
            dataStore.vaultSecurityFlow.collect { vs ->
                _uiState.update { it.copy(vaultSettings = vs) }
            }
        }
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
                    TransferQueueManager.consumeCompletionEvent()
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
                val now = System.currentTimeMillis()
                if (now - lastLightHomeRefreshAtMillis < 10_000L) return
                lastLightHomeRefreshAtMillis = now
                viewModelScope.launch(safeHandler) {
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
                }
            }
            AppDestination.TOOLS -> Unit
        }
    }

    fun refreshAll() = refreshAll(force = true)

    fun refreshAll(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && lastFullRefreshAtMillis > 0L && (now - lastFullRefreshAtMillis) < 3000L) {
            return
        }
        lastFullRefreshAtMillis = now

        refreshJob?.cancel()
        refreshJob = viewModelScope.launch(safeHandler) {
            val access = withContext(Dispatchers.IO) {
                val all = repository.hasAllFilesAccess()
                val media = repository.hasAnyReadableAccess()
                val shizRun = shizukuBridge.isShizukuRunning()
                val shizPerm = if (shizRun) shizukuBridge.hasShizukuPermission() else false
                AccessStatusSnapshot(
                    allAccess = all,
                    mediaAccess = media,
                    shizukuRunning = shizRun,
                    shizukuPerm = shizPerm
                )
            }
            val allAccess = access.allAccess
            _uiState.update {
                it.copy(
                    hasAllFilesAccess = access.allAccess,
                    hasMediaAccess = access.mediaAccess,
                    shizukuAvailable = access.shizukuRunning,
                    shizukuGranted = access.shizukuPerm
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
            reloadCurrentList()
            if (_uiState.value.isDualPane) reloadSecondaryPane()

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
            s.showSettings ||
            s.showGlobalSearch ||
            s.isSelectionMode ||
            s.hasBackHistory ||
            navBackStack.isNotEmpty() ||
            s.currentDestination != AppDestination.HOME ||
            (s.currentDestination == AppDestination.BROWSE &&
                (s.activeCategoryFilter != FileCategory.ALL || s.pathBreadcrumbs.size > 1 || s.searchQuery.isNotBlank()))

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
        if (destination == AppDestination.BROWSE) reloadCurrentList()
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

    private fun switchToCategory(category: FileCategory, jumpToBrowser: Boolean) {
        val internalRoot = resolveInternalRootFallback()
        val cachedRaw = if (category != FileCategory.ALL) categoryLruCache.get(category) else null
        val currentState = _uiState.value
        if (jumpToBrowser || category != currentState.activeCategoryFilter) {
            pushNavSnapshot(currentState)
        }
        val cachedSorted = if (cachedRaw != null) {
            val tag = if (jumpToBrowser) null else currentState.activeColorTagFilter
            val sorted = repository.sortItems(cachedRaw, currentState.sortOrder).distinctBy { it.path }
            if (tag != null) sorted.filter { it.colorTag == tag } else sorted
        } else {
            emptyList()
        }

        val leavingVault = jumpToBrowser && currentState.currentVolumeKind == StorageVolumeKind.VAULT
        if (leavingVault) cleanupVaultPreviewCache()
        loadedContextKey = null

        _uiState.update { state ->
            val updatedCategoryStates = if (category == FileCategory.ALL) {
                state.categoryStates
            } else if (cachedRaw != null) {
                state.categoryStates + (category to CategoryUiState(isLoading = false, items = cachedSorted))
            } else {
                state.categoryStates + (category to CategoryUiState(isLoading = true, items = emptyList()))
            }

            val nextItems = if (category != FileCategory.ALL) cachedSorted else emptyList()
            val nextState = state.copy(
                currentDestination = if (jumpToBrowser) AppDestination.BROWSE else state.currentDestination,
                currentVolumeId = if (jumpToBrowser) "internal" else state.currentVolumeId,
                currentVolumeKind = if (jumpToBrowser) StorageVolumeKind.INTERNAL else state.currentVolumeKind,
                currentPath = if (jumpToBrowser) internalRoot else state.currentPath,
                pathBreadcrumbs = if (jumpToBrowser) buildBreadcrumbs(internalRoot, internalRoot) else state.pathBreadcrumbs,
                activeCategoryFilter = category,
                activeColorTagFilter = if (jumpToBrowser) null else state.activeColorTagFilter,
                searchQuery = if (jumpToBrowser) "" else state.searchQuery,
                selectedPaths = emptySet(),
                categoryStates = updatedCategoryStates,
                directoryItems = nextItems,
                isLoading = if (category != FileCategory.ALL) cachedRaw == null else true,
                isVaultUnlocked = if (jumpToBrowser) {
                    false
                } else {
                    state.isVaultUnlocked && state.currentVolumeKind == StorageVolumeKind.VAULT
                },
                hasBackHistory = navBackStack.isNotEmpty()
            ).syncActiveTab(itemsOverride = nextItems)
            if (category != FileCategory.ALL && cachedRaw != null) {
                loadedContextKey = nextState.toContextKey()
            }
            nextState
        }
        pagingGeneration.update { it + 1L }
        reloadCurrentList(silent = cachedRaw != null)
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
            val targetItems = if (target.currentVolumeKind == StorageVolumeKind.VAULT && !synced.isVaultUnlocked) {
                emptyList()
            } else {
                target.directoryItems.distinctBy { it.path }
            }
            val nextState = synced.copy(
                activeBrowserTabIndex = index,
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

            val activeTab = updatedTabs[nextIdx]
            if (needsReload) {
                loadedContextKey = null
                leftVault = synced.isVaultUnlocked &&
                    (activeTab.currentVolumeKind != StorageVolumeKind.VAULT || state.currentVolumeKind == StorageVolumeKind.VAULT)
            }
            synced.copy(
                browserTabs = updatedTabs,
                activeBrowserTabIndex = nextIdx,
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
                isVaultUnlocked = if (activeTab.currentVolumeKind == StorageVolumeKind.VAULT) {
                    false
                } else {
                    synced.isVaultUnlocked && state.currentVolumeKind == StorageVolumeKind.VAULT
                },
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
            viewModelScope.launch {
                repository.decryptVaultFileToCache(file.path)
                    .onSuccess { decrypted ->
                        val tempItem = file.copy(path = decrypted.absolutePath, isEncrypted = false)
                        launchViewerForPlainFile(tempItem)
                    }
                    .onFailure { showStatus("Vault decryption failed: ${it.message}") }
            }
            return
        }
        launchViewerForPlainFile(file)
    }

    private fun launchViewerForPlainFile(file: FileItem) {
        val ext = file.name.substringAfterLast('.', "").lowercase()
        when {
            file.category == FileCategory.IMAGES && ext != "svg" && ext != "dng" -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.ImageViewer(file)) }
            }
            file.category == FileCategory.VIDEOS -> {
                _uiState.update { it.copy(activeViewer = ActiveViewer.VideoViewer(file)) }
            }
            file.category == FileCategory.AUDIO -> {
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
                    _uiState.update { it.copy(activeViewer = ActiveViewer.TextViewer(file, content, truncated)) }
                }
            }
            ext in FileOpener.ARCHIVE_EXTENSIONS || file.name.lowercase().endsWith(".tar.gz") -> {
                viewModelScope.launch {
                    val entries = repository.listArchiveEntries(file.path)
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
        val previewDir = File(getApplication<Application>().cacheDir, "vault_preview")
        viewModelScope.launch(Dispatchers.IO) {
            if (previewDir.exists()) {
                previewDir.listFiles()?.forEach { file ->
                    runCatching { file.deleteRecursively() }
                }
            }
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
        _uiState.update { it.copy(searchQuery = query).syncActiveTab() }
        reloadCurrentList()
    }

    fun toggleSearchInsidePdf() {
        _uiState.update { it.copy(searchInsidePdfContent = !it.searchInsidePdfContent) }
        if (_uiState.value.searchQuery.isNotBlank()) reloadCurrentList()
    }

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
        _uiState.update { it.copy(isStorageCardExpanded = !it.isStorageCardExpanded) }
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

    fun pasteClipboard() {
        val clip = _uiState.value.clipboard ?: return
        val destPath = _uiState.value.currentPath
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
        viewModelScope.launch(safeHandler) {
            markSelfMediaWrite()
            val res = repository.shredPermanently(allPaths)
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    statusBanner = res.fold(
                        onSuccess = { n -> "Permanently deleted $n item(s) from Bin" },
                        onFailure = { e -> "Delete failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun moveSelectedToTrash() {
        val state = _uiState.value
        val paths = state.selectedPaths.toList()
        if (paths.isEmpty()) return
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = if (state.currentVolumeKind == StorageVolumeKind.TRASH ||
                state.currentVolumeKind == StorageVolumeKind.VAULT
            ) {
                repository.shredPermanently(paths)
            } else {
                repository.moveToTrash(paths)
            }
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    statusBanner = res.fold(
                        onSuccess = { n ->
                            if (state.currentVolumeKind == StorageVolumeKind.TRASH) "Shredded $n item(s)"
                            else "Moved $n item(s) to Bin"
                        },
                        onFailure = { e -> "Delete failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun moveSingleToTrash(file: FileItem) {
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.moveToTrash(listOf(file.path))
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    activeViewer = ActiveViewer.None,
                    statusBanner = res.fold(
                        onSuccess = { "Moved \"${file.name}\" to Bin" },
                        onFailure = { e -> "Trash failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun shredSingle(file: FileItem) {
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.shredPermanently(listOf(file.path))
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    activeViewer = ActiveViewer.None,
                    statusBanner = res.fold(
                        onSuccess = { "Shredded \"${file.name}\"" },
                        onFailure = { e -> "Shred failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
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

    fun openVaultSetup(isChanging: Boolean = false) {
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
        viewModelScope.launch {
            dataStore.saveVaultSecurity(lockType, newSecret, useFingerprint, useFaceLock)
            if (unlockAfterSave) {
                onVaultBiometricSuccess()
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

    fun verifyAndUnlockVault(candidate: String): Boolean {
        val ok = dataStore.verifyVaultSecret(_uiState.value.vaultSettings, candidate)
        if (ok) {
            onVaultBiometricSuccess()
        }
        return ok
    }

    fun onVaultBiometricSuccess() {
        viewModelScope.launch(safeHandler) {
            val vaultVol = _uiState.value.volumes.firstOrNull { it.kind == StorageVolumeKind.VAULT }
            val vaultPath = vaultVol?.rootPath ?: withContext(Dispatchers.IO) {
                repository.getVaultDirectory().absolutePath
            }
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

    fun openBurstCleaner() {
        viewModelScope.launch {
            showStatus("Analyzing burst photos with perceptual dHash…")
            val state = _uiState.value
            val groups = repository.scanBurstShotGroups(state.bookmarks, state.colorTags)
            _uiState.update {
                it.copy(
                    burstGroups = groups,
                    activeSheet = ActiveSheet.BurstCleaner,
                    statusBanner = null
                )
            }
        }
    }

    fun trashBurstRedundant(paths: List<String>) {
        if (paths.isEmpty()) return
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.moveToTrash(paths)
            val state = _uiState.value
            val updated = repository.scanBurstShotGroups(state.bookmarks, state.colorTags)
            _uiState.update {
                it.copy(
                    burstGroups = updated,
                    statusBanner = res.fold(
                        onSuccess = { n -> "Moved $n burst shot(s) to Bin" },
                        onFailure = { e -> "Burst cleanup failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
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

    fun requestShizukuPermission() {
        shizukuBridge.requestPermission()
    }

    fun onShizukuPermissionResult(granted: Boolean) {
        viewModelScope.launch(safeHandler) {
            val running = withContext(Dispatchers.IO) { shizukuBridge.isShizukuRunning() }
            _uiState.update {
                it.copy(
                    shizukuAvailable = running,
                    shizukuGranted = granted,
                    statusBanner = if (granted) "Shizuku Android/data access granted" else "Shizuku permission denied"
                )
            }
            if (granted) reloadCurrentList()
        }
    }

    fun deleteDuplicateCopies(paths: List<String>) {
        viewModelScope.launch {
            markSelfMediaWrite()
            val res = repository.moveToTrash(paths)
            val state = _uiState.value
            val updatedGroups = repository.findExactDuplicates(state.bookmarks, state.colorTags)
            _uiState.update {
                it.copy(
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

    fun toggleCleanupSuggestion(id: String) {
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
        }
    }

    fun toggleMessagingGroup(id: String) {
        _uiState.update { state ->
            state.copy(
                messagingClutter = state.messagingClutter.map { g ->
                    if (g.id == id) g.copy(selected = !g.selected) else g
                }
            )
        }
    }

    fun cleanSelectedMessagingClutter() {
        val selected = _uiState.value.messagingClutter.filter { it.selected }
        if (selected.isEmpty()) return
        val bytes = selected.sumOf { it.totalBytes }
        viewModelScope.launch(safeHandler) {
            markSelfMediaWrite()
            val allPaths = withContext(Dispatchers.IO) {
                selected.flatMap { grp ->
                    val dirs = grp.folderPaths.ifEmpty { listOf(grp.folderPath) }
                    val scanned = dirs.flatMap { path ->
                        val dir = File(path)
                        if (dir.exists()) {
                            dir.walkTopDown()
                                .filter { it.isFile && !it.name.equals(".nomedia", true) }
                                .map { it.absolutePath }
                                .toList()
                        } else emptyList()
                    }
                    scanned.ifEmpty { grp.items.map { it.path } }.distinct()
                }
            }
            val res = repository.moveToTrash(allPaths)
            _uiState.update {
                it.copy(
                    statusBanner = res.fold(
                        onSuccess = { n -> "Cleaned $n WhatsApp/Telegram files (${formatFileSize(bytes)})" },
                        onFailure = { e -> "Clean failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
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
                    statusBanner = "Saved Janitor rule \"${rule.name}\""
                )
            }
        }
    }

    fun deleteJanitorRule(ruleId: String) {
        viewModelScope.launch(safeHandler) {
            val updated = _uiState.value.janitorRules.filterNot { it.id == ruleId }
            dataStore.saveJanitorRules(updated)
            showStatus("Deleted Janitor rule")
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
        viewModelScope.launch {
            val apps = apkTools.loadInstalledApps(includeSystem = false)
            _uiState.update { it.copy(installedApps = apps, activeSheet = ActiveSheet.ApkInspector) }
        }
    }

    fun exportApk(app: InstalledAppInfo) {
        viewModelScope.launch {
            apkTools.exportApkToDownloads(app)
                .onSuccess { file -> showStatus("Exported ${file.name} to Downloads/ExportedAPKs") }
                .onFailure { err -> showStatus("Export failed: ${err.message}") }
        }
    }

    fun installApk(app: InstalledAppInfo) {
        apkTools.launchApkInstaller(File(app.apkPath))
            .onFailure { err -> showStatus("Installer error: ${err.message}") }
    }

    fun toggleWifiTransferServer() {
        val server = wifiServer
        if (server != null) {
            wifiServer = null
            viewModelScope.launch(Dispatchers.IO) {
                runCatching { server.stop() }
            }
            _uiState.update { it.copy(wifiServerRunning = false, wifiServerUrl = "", statusBanner = "Wi-Fi server stopped") }
        } else {
            viewModelScope.launch(safeHandler) {
                runCatching {
                    val (created, url) = withContext(Dispatchers.IO) {
                        val rootDir = File(resolveInternalRootFallback())
                        val srv = WifiTransferServer(rootDir, 8080)
                        srv.start()
                        val ip = WifiTransferServer.resolveDeviceIpAddress(getApplication())
                        srv to "http://$ip:8080"
                    }
                    wifiServer = created
                    _uiState.update {
                        it.copy(
                            wifiServerRunning = true,
                            wifiServerUrl = url,
                            statusBanner = "Wi-Fi server live at $url"
                        )
                    }
                }.onFailure { err ->
                    showStatus("Could not start Wi-Fi server: ${err.message}")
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
        _uiState.update { it.copy(statusBanner = null) }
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
            val res = UpdateChecker.checkLatestRelease()
            res.onSuccess { info ->
                if (info != null) {
                    UpdateChecker.showUpdateAvailableNotification(getApplication(), info)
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
        globalSearchJob?.cancel()
        _uiState.update {
            it.copy(
                showGlobalSearch = false,
                isGlobalSearching = false
            )
        }
    }

    fun updateGlobalSearchQuery(query: String) {
        _uiState.update { it.copy(globalSearchQuery = query) }
        globalSearchJob?.cancel()
        if (query.isBlank()) {
            _uiState.update { it.copy(globalSearchResults = emptyList(), isGlobalSearching = false) }
            return
        }
        globalSearchJob = viewModelScope.launch {
            delay(60L)
            _uiState.update { it.copy(isGlobalSearching = true) }
            val current = _uiState.value
            val results = repository.deepGlobalSearchStreaming(
                query = query,
                bookmarks = current.bookmarks,
                colorTags = current.colorTags,
                onPartialResults = { partial ->
                    if (_uiState.value.globalSearchQuery == query) {
                        _uiState.update { it.copy(globalSearchResults = partial) }
                    }
                }
            )
            if (_uiState.value.globalSearchQuery == query) {
                _uiState.update { it.copy(globalSearchResults = results, isGlobalSearching = false) }
            }
        }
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

    private fun cleanupOldExternalCache(cacheDir: File, activePath: String?) {
        val cutoffMillis = System.currentTimeMillis() - 6L * 60L * 60L * 1000L
        val files = cacheDir.listFiles()?.sortedByDescending { it.lastModified() }.orEmpty()
        files.forEachIndexed { idx, file ->
            if (file.absolutePath != activePath && (idx >= 12 || file.lastModified() < cutoffMillis)) {
                runCatching { file.delete() }
            }
        }
    }

    private suspend fun resolveUriToFileItem(
        uri: Uri,
        forcePdfExtension: Boolean = false
    ): Result<FileItem> = withContext(Dispatchers.IO) {
        runCatching {
            val ctx = getApplication<Application>()
            val cr = ctx.contentResolver
            val mime = cr.getType(uri).orEmpty()
            var displayName = cr.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            if (displayName.isNullOrBlank()) {
                val lastSeg = uri.lastPathSegment?.substringAfterLast('/')?.takeIf { '.' in it }
                displayName = lastSeg ?: run {
                    val extGuess = when {
                        forcePdfExtension -> "pdf"
                        mime.contains("pdf") -> "pdf"
                        mime.contains("wordprocessingml") -> "docx"
                        mime.contains("msword") -> "doc"
                        mime.contains("presentationml") -> "pptx"
                        mime.contains("ms-powerpoint") -> "ppt"
                        mime.contains("spreadsheetml") -> "xlsx"
                        mime.contains("ms-excel") -> "xls"
                        mime.contains("csv") -> "csv"
                        mime.contains("epub") -> "epub"
                        mime.contains("zip") -> "zip"
                        mime.startsWith("image/") -> mime.substringAfter("image/").substringBefore('+')
                        mime.startsWith("video/") -> mime.substringAfter("video/").substringBefore('+')
                        mime.startsWith("audio/") -> mime.substringAfter("audio/").substringBefore('+')
                        else -> "bin"
                    }
                    "shared_file_${System.currentTimeMillis() % 10000}.$extGuess"
                }
            }
            if (forcePdfExtension && !displayName.endsWith(".pdf", ignoreCase = true)) {
                displayName = "${displayName.substringBeforeLast('.', displayName)}.pdf"
            }

            val cacheDir = File(ctx.cacheDir, "external_open").apply { mkdirs() }
            cleanupOldExternalCache(cacheDir, activeViewerPath())

            val directPath = if (uri.scheme == "file") uri.path?.takeIf { it.isNotBlank() } else null
            val directFile = directPath?.let { File(it) }
            val targetFile: File = if (directFile != null && directFile.exists() && directFile.canRead()) {
                directFile
            } else {
                val safeName = displayName.replace(Regex("""[\\/:*?"<>|]"""), "_")
                val uriHash = Integer.toHexString(uri.toString().hashCode())
                val uniquePrefix = "${System.currentTimeMillis()}_${uriHash}_"
                val dest = File(cacheDir, "$uniquePrefix$safeName")
                val copiedFromResolver = cr.openInputStream(uri)?.use { ins ->
                    FileOutputStream(dest).use { fos -> ins.copyTo(fos) }
                    true
                } ?: false
                if (!copiedFromResolver) {
                    if (directFile != null && directFile.exists()) {
                        runCatching {
                            directFile.inputStream().use { ins ->
                                FileOutputStream(dest).use { fos -> ins.copyTo(fos) }
                            }
                        }.getOrElse { throw IllegalStateException("Cannot read file stream", it) }
                    } else {
                        throw IllegalStateException("Cannot read file stream")
                    }
                }
                dest
            }

            val ext = if (forcePdfExtension) "pdf" else targetFile.extension.lowercase()
            val category = when {
                forcePdfExtension || ext == "pdf" -> FileCategory.PDFS
                mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif") -> FileCategory.IMAGES
                mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "avi", "webm", "m4v", "3gp") -> FileCategory.VIDEOS
                mime.startsWith("audio/") || ext in setOf("mp3", "flac", "wav", "m4a", "aac", "ogg", "opus") -> FileCategory.AUDIO
                ext in FileOpener.WORD_EXTENSIONS -> FileCategory.WORD
                ext in FileOpener.PPT_EXTENSIONS -> FileCategory.PPT
                ext in FileOpener.EXCEL_EXTENSIONS -> FileCategory.EXCEL
                ext in setOf("epub", "mobi", "azw3") -> FileCategory.EBOOKS
                ext in FileOpener.ARCHIVE_EXTENSIONS -> FileCategory.ARCHIVES
                else -> FileCategory.DOCUMENTS
            }
            val size = targetFile.length()
            val mod = targetFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
            val resolvedMime = if (forcePdfExtension) {
                "application/pdf"
            } else {
                mime.ifBlank { FileOpener.resolveMimeType(targetFile.name) }
            }
            FileItem(
                id = targetFile.absolutePath,
                name = displayName,
                path = targetFile.absolutePath,
                parentPath = targetFile.parent ?: "",
                volumeKind = StorageVolumeKind.INTERNAL,
                isDirectory = false,
                category = category,
                extension = ext,
                mimeCategory = resolvedMime,
                sizeBytes = size,
                formattedSize = formatFileSize(size),
                modifiedMillis = mod,
                formattedDate = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(mod)),
                mimeType = resolvedMime,
                contentUri = uri.toString()
            )
        }
    }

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
        if (pageUris.isEmpty() && fallbackPdfUri == null) {
            showStatus("Document scan cancelled")
            return
        }
        viewModelScope.launch {
            markSelfMediaWrite()
            showStatus("Running built-in OCR & building searchable PDF…")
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
                    formattedDate = SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(mod)),
                    mimeType = "application/pdf"
                )
                _uiState.update {
                    it.copy(
                        activeSheet = ActiveSheet.OcrResult(
                            pdfFile = scannedItem,
                            extractedText = ocrText
                        ),
                        statusBanner = "Saved OCR PDF to Documents/AeroFiles/${pdfFile.name}"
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

            val res = UpdateChecker.downloadUpdateApk(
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
            val verification = ApkVerifier.verifyDownloadedApk(
                context = ctx,
                apkFile = apkFile,
                expectedSizeBytes = expected?.assetSizeBytes ?: 0L,
                expectedSha256Hex = expected?.expectedSha256
            )
            if (verification is ApkVerificationResult.Invalid) {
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
            if (!UpdateChecker.canRequestPackageInstalls(ctx)) {
                _uiState.update {
                    it.copy(
                        updateState = it.updateState.copy(
                            awaitingInstallPermission = true,
                            statusLabel = "Allow install from unknown sources"
                        ),
                        statusBanner = "Enable 'Allow from this source' to finish installing the update"
                    )
                }
                onNeedInstallPermission(UpdateChecker.buildInstallPermissionIntent(ctx))
                return@launch
            }
            _uiState.update {
                it.copy(
                    activeSheet = ActiveSheet.None,
                    updateState = it.updateState.copy(awaitingInstallPermission = false)
                )
            }
            onLaunchInstaller(UpdateChecker.buildPackageInstallerIntent(ctx, apkFile))
        }
    }

    fun resumePendingUpdateInstall(onLaunchInstaller: (Intent) -> Unit) {
        val state = _uiState.value.updateState
        if (!state.awaitingInstallPermission) return
        val path = state.downloadedApkPath ?: return
        val ctx = getApplication<Application>()
        viewModelScope.launch(safeHandler) {
            val apkFile = File(path)
            val ready = withContext(Dispatchers.IO) {
                apkFile.exists() && UpdateChecker.canRequestPackageInstalls(ctx)
            }
            if (ready) {
                _uiState.update {
                    it.copy(
                        activeSheet = ActiveSheet.None,
                        updateState = it.updateState.copy(
                            awaitingInstallPermission = false,
                            statusLabel = "Installing ${state.availableUpdate?.versionTag ?: "update"}…"
                        )
                    )
                }
                onLaunchInstaller(UpdateChecker.buildPackageInstallerIntent(ctx, apkFile))
            }
        }
    }

    private fun reloadCurrentList(silent: Boolean = false) {
        listJob?.cancel()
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
                    current.copy(isLoading = true, categoryStates = nextCategoryStates)
                }
            }

            val items = when {
                requestVolume == StorageVolumeKind.VAULT && !state.isVaultUnlocked -> emptyList()
                requestQuery.isNotBlank() -> {
                    _uiState.update { it.copy(isSearchingPdfContent = state.searchInsidePdfContent) }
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
                    val queried = repository.queryCategory(
                        category = requestCategory,
                        sortOrder = requestSortOrder,
                        bookmarks = state.bookmarks,
                        colorTags = state.colorTags
                    )
                    categoryLruCache.put(requestCategory, queried)
                    queried
                }
                else -> {
                    val useShizuku = withContext(Dispatchers.IO) {
                        shizukuBridge.isRestrictedAndroidDataPath(requestPath) && shizukuBridge.hasShizukuPermission()
                    }
                    if (useShizuku) {
                        val shizukuItems = shizukuBridge.listDirectory(
                            dirPath = requestPath,
                            bookmarks = state.bookmarks,
                            colorTags = state.colorTags
                        )
                        repository.sortItems(shizukuItems, requestSortOrder)
                    } else {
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
            val filteredByTag = (if (requestColorTag != null) {
                items.filter { it.colorTag == requestColorTag }
            } else {
                items
            }).distinctBy { it.path }

            var shouldBumpPaging = false
            _uiState.update { current ->
                val updatedCategoryStates = if (requestCategory != FileCategory.ALL) {
                    current.categoryStates + (
                        requestCategory to CategoryUiState(
                            isLoading = false,
                            items = filteredByTag,
                            loadedAtMillis = System.currentTimeMillis()
                        )
                    )
                } else current.categoryStates

                val isStillActiveRequest = current.activeCategoryFilter == requestCategory &&
                    current.currentPath == requestPath &&
                    current.searchQuery == requestQuery &&
                    current.currentVolumeKind == requestVolume &&
                    current.activeColorTagFilter == requestColorTag &&
                    current.sortOrder == requestSortOrder &&
                    current.showHiddenFiles == requestShowHidden

                if (isStillActiveRequest) {
                    if (requestQuery.isBlank()) {
                        loadedContextKey = requestContextKey
                        shouldBumpPaging = true
                    }
                    current.copy(
                        directoryItems = filteredByTag,
                        categoryStates = updatedCategoryStates,
                        isLoading = false,
                        isSearchingPdfContent = false
                    ).syncActiveTab(itemsOverride = filteredByTag)
                } else {
                    current.copy(categoryStates = updatedCategoryStates)
                }
            }
            if (shouldBumpPaging) {
                pagingGeneration.update { it + 1L }
            }
        }
    }

    private fun reloadSecondaryPane() {
        viewModelScope.launch {
            val state = _uiState.value
            val items = repository.listDirectory(
                dirPath = state.secondaryPath,
                volumeKind = StorageVolumeKind.INTERNAL,
                sortOrder = state.sortOrder,
                bookmarks = state.bookmarks,
                colorTags = state.colorTags
            )
            _uiState.update { it.copy(secondaryPaneItems = items) }
        }
    }

    private fun buildBreadcrumbs(currentPath: String, rootPath: String): List<BreadcrumbItem> {
        if (currentPath.isBlank() || rootPath.isBlank()) return emptyList()
        val rootLabel = if (rootPath == resolveInternalRootFallback()) {
            "Internal"
        } else {
            rootPath.substringAfterLast('/').ifBlank { "Storage" }
        }
        if (currentPath == rootPath || !currentPath.startsWith(rootPath)) {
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
        unregisterMediaObserver?.invoke()
        mediaObserverJob?.cancel()
        audioPlayer.release()
        runCatching { wifiServer?.stop() }
        val vaultCache = File(getApplication<Application>().cacheDir, "vault_preview")
        if (vaultCache.exists()) {
            Thread { runCatching { vaultCache.deleteRecursively() } }.start()
        }
        super.onCleared()
    }
}
