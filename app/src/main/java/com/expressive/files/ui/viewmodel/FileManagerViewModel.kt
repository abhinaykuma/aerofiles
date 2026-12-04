package com.expressive.files.ui.viewmodel

import android.app.Application
import android.content.Intent
import android.os.Environment
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileClipboard
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileManagerUiState
import com.expressive.files.data.FileOpener
import com.expressive.files.data.InstalledAppInfo
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.MessagingCleanerRepository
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
import com.expressive.files.service.AudioPlaybackManager
import com.expressive.files.service.AudioTrackDetails
import com.expressive.files.service.FileTransferService
import com.expressive.files.service.JanitorScheduler
import com.expressive.files.service.WifiTransferServer
import com.expressive.files.shizuku.ShizukuBridge
import com.expressive.files.ui.theme.ThemeMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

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

    private var listJob: Job? = null
    private var refreshJob: Job? = null
    private var globalSearchJob: Job? = null
    private var lastFullRefreshAtMillis: Long = 0L
    private var wifiServer: WifiTransferServer? = null
    private var unregisterMediaObserver: (() -> Unit)? = null

    init {
        observePreferences()
        observeTransferService()
        observeAudioPlayer()
        unregisterMediaObserver = storageCache.observeMediaStoreChanges {
            categoryLruCache.evictAll()
            refreshAll()
        }
        loadCachedSnapshotThenRefresh()
        schedulePostFirstFrameUpdateCheck()
    }

    private fun schedulePostFirstFrameUpdateCheck() {
        UpdateChecker.scheduleBackgroundUpdateChecks(getApplication())
        viewModelScope.launch {
            delay(1600L)
            checkForUpdates(userInitiated = false)
        }
    }

    private fun loadCachedSnapshotThenRefresh() {
        viewModelScope.launch {
            val cached = storageCache.loadCachedSnapshot()
            if (cached != null && (cached.volumes.isNotEmpty() || cached.categoryBuckets.isNotEmpty())) {
                _uiState.update { state ->
                    state.copy(
                        volumes = if (state.volumes.isEmpty()) cached.volumes else state.volumes,
                        categoryBuckets = if (state.categoryBuckets.isEmpty()) {
                            applyCategoryOrder(cached.categoryBuckets, state.categoryOrder)
                        } else {
                            state.categoryBuckets
                        },
                        recentFiles = if (state.recentFiles.isEmpty()) cached.recentFiles else state.recentFiles
                    )
                }
            }
            refreshAll()
        }
    }

    private fun createInitialState(): FileManagerUiState {
        val internalRoot = Environment.getExternalStorageDirectory().absolutePath
        val downloadsPath = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        val crumbs = buildBreadcrumbs(internalRoot, internalRoot)
        val firstTab = BrowserTabState(
            id = "tab_1",
            title = "Internal",
            currentVolumeId = "internal",
            currentVolumeKind = StorageVolumeKind.INTERNAL,
            currentPath = internalRoot,
            pathBreadcrumbs = crumbs
        )
        return FileManagerUiState(
            hasAllFilesAccess = repository.hasAllFilesAccess(),
            hasMediaAccess = repository.hasAnyReadableAccess(),
            currentPath = internalRoot,
            pathBreadcrumbs = crumbs,
            secondaryPath = downloadsPath,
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
                JanitorScheduler.syncSchedule(getApplication(), rules.any { it.isEnabled })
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
            dataStore.vaultSecurityFlow.collect { vs ->
                _uiState.update { it.copy(vaultSettings = vs) }
            }
        }
    }

    private fun observeTransferService() {
        viewModelScope.launch {
            FileTransferService.transferState.collect { tState ->
                _uiState.update { it.copy(transferState = tState) }
            }
        }
        viewModelScope.launch {
            FileTransferService.completionEvents.collect { msg ->
                if (!msg.isNullOrBlank()) {
                    _uiState.update { it.copy(statusBanner = msg) }
                    FileTransferService.consumeCompletionEvent()
                    refreshAll()
                }
            }
        }
    }

    fun refreshAll() = refreshAll(force = true)

    fun refreshAll(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && lastFullRefreshAtMillis > 0L && (now - lastFullRefreshAtMillis) < 3000L) {
            return
        }
        lastFullRefreshAtMillis = now

        val allAccess = repository.hasAllFilesAccess()
        val mediaAccess = repository.hasAnyReadableAccess()
        val shizukuRunning = shizukuBridge.isShizukuRunning()
        val shizukuPerm = shizukuBridge.hasShizukuPermission()
        _uiState.update {
            it.copy(
                hasAllFilesAccess = allAccess,
                hasMediaAccess = mediaAccess,
                shizukuAvailable = shizukuRunning,
                shizukuGranted = shizukuPerm
            )
        }
        refreshJob?.cancel()
        refreshJob = viewModelScope.launch {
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
            reloadCurrentList()
            if (_uiState.value.isDualPane) reloadSecondaryPane()

            // Non-blocking secondary background scans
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

    fun selectDestination(destination: AppDestination) {
        val leavingVault = destination != AppDestination.BROWSE &&
            (_uiState.value.isVaultUnlocked || _uiState.value.currentVolumeKind == StorageVolumeKind.VAULT)
        _uiState.update { s ->
            val lockedState = if (leavingVault) {
                s.copy(
                    isVaultUnlocked = false,
                    showVaultUnlock = false,
                    directoryItems = if (s.currentVolumeKind == StorageVolumeKind.VAULT) emptyList() else s.directoryItems
                )
            } else {
                s
            }
            lockedState.copy(currentDestination = destination, selectedPaths = emptySet())
        }
        if (destination == AppDestination.BROWSE) reloadCurrentList()
    }

    fun openVolume(volume: StorageVolumeInfo, requireBiometricUnlock: () -> Unit) {
        if (volume.kind == StorageVolumeKind.VAULT && !_uiState.value.isVaultUnlocked) {
            requireBiometricUnlock()
            return
        }
        val leavingVault = volume.kind != StorageVolumeKind.VAULT && _uiState.value.isVaultUnlocked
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
                selectedPaths = emptySet(),
                isVaultUnlocked = if (leavingVault) false else it.isVaultUnlocked,
                showVaultUnlock = false
            ).syncActiveTab()
        }
        reloadCurrentList()
    }

    fun openCategoryInBrowser(category: FileCategory) {
        switchToCategory(category = category, jumpToBrowser = true)
    }

    fun setCategoryFilter(category: FileCategory) {
        switchToCategory(category = category, jumpToBrowser = false)
    }

    private fun switchToCategory(category: FileCategory, jumpToBrowser: Boolean) {
        val internalRoot = Environment.getExternalStorageDirectory().absolutePath
        val cachedRaw = if (category != FileCategory.ALL) categoryLruCache.get(category) else null
        val currentState = _uiState.value
        val cachedSorted = if (cachedRaw != null) {
            val tag = if (jumpToBrowser) null else currentState.activeColorTagFilter
            val sorted = repository.sortItems(cachedRaw, currentState.sortOrder)
            if (tag != null) sorted.filter { it.colorTag == tag } else sorted
        } else {
            emptyList()
        }

        _uiState.update { state ->
            val updatedCategoryStates = if (category == FileCategory.ALL) {
                state.categoryStates
            } else if (cachedRaw != null) {
                state.categoryStates + (category to CategoryUiState(isLoading = false, items = cachedSorted))
            } else {
                state.categoryStates + (category to CategoryUiState(isLoading = true, items = emptyList()))
            }

            state.copy(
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
                directoryItems = if (category != FileCategory.ALL) cachedSorted else state.directoryItems,
                isLoading = category != FileCategory.ALL && cachedRaw == null,
                isVaultUnlocked = if (jumpToBrowser && state.currentVolumeKind == StorageVolumeKind.INTERNAL) {
                    false
                } else {
                    state.isVaultUnlocked && state.currentVolumeKind == StorageVolumeKind.VAULT
                }
            ).syncActiveTab()
        }

        reloadCurrentList(silent = cachedRaw != null)
    }

    fun addBrowserTab() {
        val internalRoot = Environment.getExternalStorageDirectory().absolutePath
        val crumbs = buildBreadcrumbs(internalRoot, internalRoot)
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
                isVaultUnlocked = false,
                showVaultUnlock = false
            )
        }
        reloadCurrentList()
    }

    fun selectBrowserTab(index: Int) {
        val current = _uiState.value
        if (index == current.activeBrowserTabIndex || index !in current.browserTabs.indices) return
        _uiState.update { state ->
            val synced = state.syncActiveTab()
            val target = synced.browserTabs[index]
            val leavingVault = synced.currentVolumeKind == StorageVolumeKind.VAULT &&
                target.currentVolumeKind != StorageVolumeKind.VAULT
            synced.copy(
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
                directoryItems = if (target.currentVolumeKind == StorageVolumeKind.VAULT && !synced.isVaultUnlocked) {
                    emptyList()
                } else {
                    target.directoryItems
                },
                isVaultUnlocked = if (leavingVault || target.currentVolumeKind == StorageVolumeKind.VAULT) {
                    false
                } else {
                    synced.isVaultUnlocked
                },
                showVaultUnlock = false
            )
        }
        reloadCurrentList(silent = true)
    }

    fun closeBrowserTab(index: Int) {
        val current = _uiState.value
        if (current.browserTabs.size <= 1 || index !in current.browserTabs.indices) return
        var needsReload = false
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
                directoryItems = if (index == state.activeBrowserTabIndex) activeTab.directoryItems else state.directoryItems,
                isVaultUnlocked = if (activeTab.currentVolumeKind == StorageVolumeKind.VAULT) {
                    false
                } else {
                    synced.isVaultUnlocked && state.currentVolumeKind == StorageVolumeKind.VAULT
                },
                showVaultUnlock = false
            )
        }
        if (needsReload) reloadCurrentList(silent = true)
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
        _uiState.update { it.copy(activeColorTagFilter = tag, selectedPaths = emptySet()) }
        reloadCurrentList()
    }

    fun openFileOrFolder(file: FileItem) {
        if (_uiState.value.isSelectionMode) {
            toggleFileSelection(file.path)
            return
        }
        if (file.isDirectory) {
            val volRoot = _uiState.value.volumes.firstOrNull { it.id == _uiState.value.currentVolumeId }?.rootPath
                ?: Environment.getExternalStorageDirectory().absolutePath
            _uiState.update {
                it.copy(
                    currentPath = file.path,
                    pathBreadcrumbs = buildBreadcrumbs(file.path, volRoot),
                    activeCategoryFilter = FileCategory.ALL,
                    activeColorTagFilter = null,
                    searchQuery = "",
                    selectedPaths = emptySet()
                ).syncActiveTab()
            }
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
    }

    fun navigateToBreadcrumb(targetPath: String) {
        val volRoot = _uiState.value.volumes.firstOrNull { it.id == _uiState.value.currentVolumeId }?.rootPath
            ?: Environment.getExternalStorageDirectory().absolutePath
        _uiState.update {
            it.copy(
                currentPath = targetPath,
                pathBreadcrumbs = buildBreadcrumbs(targetPath, volRoot),
                activeCategoryFilter = FileCategory.ALL,
                selectedPaths = emptySet()
            ).syncActiveTab()
        }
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
        _uiState.update { it.copy(sortOrder = order, activeSheet = ActiveSheet.None).syncActiveTab() }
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
        FileTransferService.enqueue(
            context = getApplication(),
            sourcePaths = clip.items.map { it.path },
            destDirPath = destPath,
            isMove = isMove
        )
        _uiState.update {
            it.copy(
                clipboard = null,
                statusBanner = "${if (isMove) "Moving" else "Copying"} ${clip.items.size} item(s) in background…"
            )
        }
    }

    fun toggleTransferPause() {
        FileTransferService.togglePause()
    }

    fun cancelTransfer() {
        FileTransferService.cancelTransfer()
    }

    fun resolveTransferConflict(action: TransferConflictAction, applyToAll: Boolean) {
        FileTransferService.resolveConflict(action, applyToAll)
    }

    fun batchRenameFiles(renames: List<Pair<String, String>>) {
        if (renames.isEmpty()) {
            dismissSheet()
            return
        }
        viewModelScope.launch {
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
        viewModelScope.launch {
            val res = repository.compressToZip(
                sourcePaths = targets.map { it.path },
                destDirPath = state.currentPath,
                archiveName = archiveName
            )
            _uiState.update {
                it.copy(
                    selectedPaths = emptySet(),
                    activeSheet = ActiveSheet.None,
                    statusBanner = res.fold(
                        onSuccess = { z -> "Created ${z.name} (${formatFileSize(z.length())})" },
                        onFailure = { e -> "Compression failed: ${e.message}" }
                    )
                )
            }
            refreshAll()
        }
    }

    fun extractArchive(archive: FileItem) {
        val destParent = File(archive.path).parent ?: _uiState.value.currentPath
        viewModelScope.launch {
            val res = repository.extractArchive(archive.path, destParent)
            _uiState.update {
                it.copy(
                    activeViewer = ActiveViewer.None,
                    activeSheet = ActiveSheet.None,
                    statusBanner = res.fold(
                        onSuccess = { d -> "Extracted into \"${d.name}\"" },
                        onFailure = { e -> "Extract failed: ${e.message}" }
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

    fun openVaultUnlock() {
        _uiState.update { it.copy(showVaultUnlock = true, activeSheet = ActiveSheet.None) }
    }

    fun closeVaultUnlock() {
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
        val vaultVol = _uiState.value.volumes.firstOrNull { it.kind == StorageVolumeKind.VAULT }
        val vaultPath = vaultVol?.rootPath ?: repository.getVaultDirectory().absolutePath
        _uiState.update {
            it.copy(
                isVaultUnlocked = true,
                showVaultUnlock = false,
                activeSheet = if (it.activeSheet is ActiveSheet.VaultSetup) ActiveSheet.None else it.activeSheet,
                currentDestination = AppDestination.BROWSE,
                currentVolumeId = vaultVol?.id ?: "vault",
                currentVolumeKind = StorageVolumeKind.VAULT,
                currentPath = vaultPath,
                pathBreadcrumbs = listOf(BreadcrumbItem(vaultPath, "Vault")),
                activeCategoryFilter = FileCategory.ALL,
                statusBanner = "Vault unlocked"
            ).syncActiveTab()
        }
        reloadCurrentList()
    }

    fun lockVault() = lockVault(silent = false)

    fun lockVault(silent: Boolean) {
        val wasUnlockedOrInVault = _uiState.value.isVaultUnlocked ||
            _uiState.value.showVaultUnlock ||
            _uiState.value.currentVolumeKind == StorageVolumeKind.VAULT
        if (!wasUnlockedOrInVault) return
        _uiState.update { s ->
            val sanitizedTabs = s.browserTabs.map { tab ->
                if (tab.currentVolumeKind == StorageVolumeKind.VAULT) tab.copy(directoryItems = emptyList()) else tab
            }
            s.copy(
                isVaultUnlocked = false,
                showVaultUnlock = false,
                directoryItems = if (s.currentVolumeKind == StorageVolumeKind.VAULT) emptyList() else s.directoryItems,
                browserTabs = sanitizedTabs,
                statusBanner = if (silent) s.statusBanner else "Vault locked"
            )
        }
    }

    fun runAutoOrganize(folderPath: String) {
        viewModelScope.launch {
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
        val vol = _uiState.value.volumes.firstOrNull { targetPath.startsWith(it.rootPath) }
        val volKind = vol?.kind ?: StorageVolumeKind.INTERNAL
        val volRoot = vol?.rootPath ?: Environment.getExternalStorageDirectory().absolutePath
        val resolved = if (File(targetPath).isDirectory) targetPath else (File(targetPath).parent ?: volRoot)
        _uiState.update {
            it.copy(
                currentDestination = AppDestination.BROWSE,
                currentVolumeId = vol?.id ?: "internal",
                currentVolumeKind = volKind,
                currentPath = resolved,
                pathBreadcrumbs = buildBreadcrumbs(resolved, volRoot),
                activeCategoryFilter = FileCategory.ALL,
                selectedPaths = emptySet(),
                isVaultUnlocked = if (volKind != StorageVolumeKind.VAULT) false else it.isVaultUnlocked,
                showVaultUnlock = false
            ).syncActiveTab()
        }
        reloadCurrentList()
    }

    fun requestShizukuPermission() {
        shizukuBridge.requestPermission()
    }

    fun onShizukuPermissionResult(granted: Boolean) {
        _uiState.update {
            it.copy(
                shizukuAvailable = shizukuBridge.isShizukuRunning(),
                shizukuGranted = granted,
                statusBanner = if (granted) "Shizuku Android/data access granted" else "Shizuku permission denied"
            )
        }
        if (granted) reloadCurrentList()
    }

    fun deleteDuplicateCopies(paths: List<String>) {
        viewModelScope.launch {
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
        val allPaths = selected.flatMap { grp ->
            val dir = File(grp.folderPath)
            if (dir.exists()) dir.walkTopDown().filter { it.isFile && !it.name.equals(".nomedia", true) }.map { it.absolutePath }.toList()
            else grp.items.map { it.path }
        }
        val bytes = selected.sumOf { it.totalBytes }
        viewModelScope.launch {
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
        viewModelScope.launch {
            val updated = _uiState.value.janitorRules.map { r ->
                if (r.id == ruleId) r.copy(isEnabled = !r.isEnabled) else r
            }
            dataStore.saveJanitorRules(updated)
        }
    }

    fun saveJanitorRule(rule: JanitorRule) {
        viewModelScope.launch {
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
        viewModelScope.launch {
            val updated = _uiState.value.janitorRules.filterNot { it.id == ruleId }
            dataStore.saveJanitorRules(updated)
            showStatus("Deleted Janitor rule")
        }
    }

    fun runJanitorNow() {
        val workId = JanitorScheduler.runNow(getApplication())
        showStatus("Automation rules running…")
        viewModelScope.launch {
            WorkManager.getInstance(getApplication()).getWorkInfoByIdFlow(workId).collect { info ->
                if (info?.state == WorkInfo.State.SUCCEEDED) {
                    showStatus("Automation rules finished")
                    refreshAll()
                } else if (info?.state == WorkInfo.State.FAILED) {
                    showStatus("Automation run failed — check permissions")
                }
            }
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
            runCatching { server.stop() }
            wifiServer = null
            _uiState.update { it.copy(wifiServerRunning = false, wifiServerUrl = "", statusBanner = "Wi-Fi server stopped") }
        } else {
            runCatching {
                val created = WifiTransferServer(Environment.getExternalStorageDirectory(), 8080)
                created.start()
                wifiServer = created
                val ip = WifiTransferServer.resolveDeviceIpAddress(getApplication())
                val url = "http://$ip:8080"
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
            delay(120L)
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
        val currentUpdate = _uiState.value.updateState
        val existingPath = currentUpdate.downloadedApkPath
        if (existingPath != null && File(existingPath).exists()) {
            triggerApkInstallOrRequestPermission(File(existingPath), onNeedInstallPermission, onLaunchInstaller)
            return
        }

        val info = currentUpdate.availableUpdate ?: return
        if (currentUpdate.isDownloading) return

        _uiState.update {
            it.copy(
                updateState = it.updateState.copy(
                    isDownloading = true,
                    downloadProgress = 0f,
                    downloadedBytes = 0L,
                    totalDownloadBytes = info.assetSizeBytes,
                    errorMessage = null,
                    statusLabel = "Downloading ${info.versionTag}…"
                )
            )
        }

        viewModelScope.launch {
            val res = UpdateChecker.downloadUpdateApk(
                context = getApplication(),
                update = info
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
                            statusLabel = "Ready to install ${info.versionTag}"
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
            return
        }
        _uiState.update {
            it.copy(
                activeSheet = ActiveSheet.None,
                updateState = it.updateState.copy(awaitingInstallPermission = false)
            )
        }
        onLaunchInstaller(UpdateChecker.buildPackageInstallerIntent(ctx, apkFile))
    }

    fun resumePendingUpdateInstall(onLaunchInstaller: (Intent) -> Unit) {
        val state = _uiState.value.updateState
        if (!state.awaitingInstallPermission) return
        val path = state.downloadedApkPath ?: return
        val apkFile = File(path)
        val ctx = getApplication<Application>()
        if (apkFile.exists() && UpdateChecker.canRequestPackageInstalls(ctx)) {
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

    private fun reloadCurrentList(silent: Boolean = false) {
        listJob?.cancel()
        listJob = viewModelScope.launch {
            val state = _uiState.value
            val requestCategory = state.activeCategoryFilter
            val requestPath = state.currentPath
            val requestQuery = state.searchQuery
            val requestVolume = state.currentVolumeKind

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
                state.currentVolumeKind == StorageVolumeKind.VAULT && !state.isVaultUnlocked -> emptyList()
                state.searchQuery.isNotBlank() -> {
                    _uiState.update { it.copy(isSearchingPdfContent = state.searchInsidePdfContent) }
                    repository.universalSearch(
                        query = state.searchQuery,
                        volumeKind = state.currentVolumeKind,
                        currentPath = state.currentPath,
                        searchInsidePdfAndText = state.searchInsidePdfContent,
                        sortOrder = state.sortOrder,
                        bookmarks = state.bookmarks,
                        colorTags = state.colorTags
                    )
                }
                requestCategory != FileCategory.ALL && state.currentVolumeKind == StorageVolumeKind.INTERNAL -> {
                    val queried = repository.queryCategory(
                        category = requestCategory,
                        sortOrder = state.sortOrder,
                        bookmarks = state.bookmarks,
                        colorTags = state.colorTags
                    )
                    categoryLruCache.put(requestCategory, queried)
                    queried
                }
                else -> {
                    if (shizukuBridge.isRestrictedAndroidDataPath(state.currentPath) && shizukuBridge.hasShizukuPermission()) {
                        val shizukuItems = shizukuBridge.listDirectory(
                            dirPath = state.currentPath,
                            bookmarks = state.bookmarks,
                            colorTags = state.colorTags
                        )
                        repository.sortItems(shizukuItems, state.sortOrder)
                    } else {
                        repository.listDirectory(
                            dirPath = state.currentPath,
                            volumeKind = state.currentVolumeKind,
                            sortOrder = state.sortOrder,
                            bookmarks = state.bookmarks,
                            colorTags = state.colorTags
                        )
                    }
                }
            }
            val filteredByTag = if (state.activeColorTagFilter != null) {
                items.filter { it.colorTag == state.activeColorTagFilter }
            } else items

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
                    current.currentVolumeKind == requestVolume

                if (isStillActiveRequest) {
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
        val rootLabel = if (rootPath == Environment.getExternalStorageDirectory().absolutePath) {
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
        audioPlayer.release()
        runCatching { wifiServer?.stop() }
        super.onCleared()
    }
}
