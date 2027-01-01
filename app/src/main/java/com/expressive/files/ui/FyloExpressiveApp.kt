package com.expressive.files.ui

import androidx.core.net.toUri
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.edit
import android.os.Environment
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.pager.PagerState
import androidx.compose.animation.AnimatedVisibility
import com.expressive.files.ui.components.DestinationPager
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.expressive.files.data.ActiveSheet
import com.expressive.files.data.AppDestination
import com.expressive.files.ui.components.canReverseCategory
import com.expressive.files.data.ClipboardMode
import com.expressive.files.data.DocsCompressorMode
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileOpener
import com.expressive.files.data.StoragePermissionHelper
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.ui.components.AudioMiniPlayerBar
import com.expressive.files.ui.components.AudioNowPlayingScreen
import com.expressive.files.ui.components.BouncyFab
import com.expressive.files.ui.components.CategoryRevealCoordinator
import com.expressive.files.ui.components.navigationTabs
import com.expressive.files.ui.components.ExpressiveNavDestination
import com.expressive.files.ui.components.ExpressiveNavigationBar
import com.expressive.files.ui.components.FileActionSheets
import com.expressive.files.ui.components.FloatingSelectionPill
import com.expressive.files.ui.components.FolderScrollKey
import com.expressive.files.ui.components.FolderScrollPositionStore
import com.expressive.files.ui.components.rootPage
import com.expressive.files.ui.components.resolveBeyondViewportPageCount
import com.expressive.files.ui.components.TransferProgressAndConflictOverlay
import com.expressive.files.ui.components.UniversalFileViewerDialog
import com.expressive.files.ui.components.VaultUnlockFullScreen
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture
import com.expressive.files.ui.screens.AutomationScreen
import com.expressive.files.ui.screens.BrowseScreen
import com.expressive.files.ui.screens.DocsToolEntry
import com.expressive.files.ui.screens.GlobalSearchOverlay
import com.expressive.files.ui.screens.HomeScreen
import com.expressive.files.ui.screens.overviewState
import com.expressive.files.ui.screens.SupportScreen
import com.expressive.files.ui.screens.SettingsScreen
import com.expressive.files.ui.screens.ToolsScreen
import com.expressive.files.BuildConfig
import com.expressive.files.data.DirectoryListing
import com.expressive.files.data.paging.DirectoryPagingSource
import com.expressive.files.platform.DocumentScanPlatform
import com.expressive.files.ui.theme.BouncyFileManagerTheme
import com.expressive.files.ui.viewmodel.FileManagerViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun FyloExpressiveApp(
    viewModel: FileManagerViewModel = viewModel(),
    openUpdateFromNotification: Boolean = false,
    onConsumedUpdateNotification: () -> Unit = {},
    externalOpenUri: Uri? = null,
    externalOpenToken: Long = 0L,
    onConsumedExternalUri: () -> Unit = {}
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    if (BuildConfig.BUILD_TYPE == "benchmark") {
        com.expressive.files.perf.TrackPerformance(state)
    }
    // Compose the navigation bar and pager with the resolved route on their first frame.
    if (!state.launchReady) return
    val audioDetails by viewModel.audioTrackDetails.collectAsStateWithLifecycle()
    val transferQueueTasks by viewModel.transferQueueTasks.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val settingsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.refreshAll()
    }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.refreshAll()
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.resumePendingUpdateInstall { installIntent ->
            runCatching { context.startActivity(installIntent) }.onFailure { err ->
                viewModel.showStatus("Installer launch failed: ${err.message}")
            }
        }
    }

    // Document Scanner result launcher (ML Kit + OCR on full flavor; pure image-to-PDF picker on FOSS flavor)
    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val (pageUris, pdfUri) = DocumentScanPlatform.parseScanResult(result.data)
            viewModel.handleScannedDocumentResult(pageUris, pdfUri)
        }
    }


    val editPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.openPickedPdfForEditing(uri)
        }
    }

    val printPdfPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.printPickedPdf(context as? Activity, uri)
        }
    }

    val launchDocumentScanner: () -> Unit = {
        if (BuildConfig.HAS_GMS_SCANNER) {
            val activity = context as? Activity
            if (activity != null) {
                DocumentScanPlatform.startDocumentScan(
                    activity = activity,
                    onIntentSender = { intentSender ->
                        scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                    },
                    onFailure = { err ->
                        viewModel.showStatus("Document scanner unavailable: ${err.localizedMessage}")
                    }
                )
            }
        }
    }

    val requestStorageAccess: () -> Unit = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                data = "package:${context.packageName}".toUri()
            }
            val launched = runCatching { settingsLauncher.launch(appIntent); true }.getOrDefault(false) ||
                runCatching { settingsLauncher.launch(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); true }.getOrDefault(false) ||
                runCatching {
                    settingsLauncher.launch(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
                    )
                    true
                }.getOrDefault(false)
            if (!launched) {
                viewModel.showStatus("Storage settings screen is unavailable on this device. Open Android Settings → Apps → AeroFiles → Permissions.")
            }
        } else {
            val perms = arrayOf(
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            )
            mediaPermissionLauncher.launch(perms)
        }
    }

    val launchVaultBiometricPrompt: () -> Unit = {
        val vs = state.vaultSettings
        if (!vs.isLockedOut && (vs.useFingerprint || vs.useFaceLock)) {
            val activity = context as? FragmentActivity
            val bm = BiometricManager.from(context)
            val authenticators = if (vs.useFaceLock) {
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            } else {
                BiometricManager.Authenticators.BIOMETRIC_STRONG
            }
            if (activity != null && bm.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS) {
                val prompt = BiometricPrompt(
                    activity,
                    ContextCompat.getMainExecutor(context),
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            viewModel.onVaultBiometricSuccess()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON &&
                                errorCode != BiometricPrompt.ERROR_USER_CANCELED
                            ) {
                                viewModel.showStatus("Biometric check: $errString")
                            }
                        }
                    }
                )
                val titleText = when {
                    vs.useFingerprint && vs.useFaceLock -> "Unlock with Fingerprint or Face"
                    vs.useFingerprint -> "Unlock with Fingerprint"
                    else -> "Unlock with Face Lock"
                }
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(titleText)
                    .setSubtitle("Authenticate to access AES256-GCM Private Vault")
                    .setNegativeButtonText("Use ${vs.lockType.label}")
                    .setAllowedAuthenticators(authenticators)
                    .build()
                prompt.authenticate(info)
            } else {
                viewModel.showStatus("Biometric hardware unavailable — use ${vs.lockType.label}")
            }
        }
    }

    state.pendingRemoval?.let { request ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = viewModel::cancelRemoval,
            title = { Text(if (request.permanent) "Delete permanently?" else "Move to Bin?") },
            text = {
                Text(if (request.permanent)
                    "Delete ${request.subject} from ${request.kind.label}? This cannot be undone."
                else "Move ${request.subject} to the Bin? You can restore it from Overview → Bin.")
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = viewModel::cancelRemoval) { Text("Cancel") }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = viewModel::confirmRemoval) {
                    Text(if (request.permanent) "Delete permanently" else "Move to Bin")
                }
            }
        )
    }

    if (state.showVaultReset) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = viewModel::dismissVaultReset,
            title = { Text("Forgot / Reset Vault") },
            text = { Text("Vault credentials cannot be read. Without the original streaming key, old encrypted files are unrecoverable. Reset permanently deletes all Vault files, metadata and keys. This cannot be undone.") },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = viewModel::dismissVaultReset) { Text("Cancel") }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = viewModel::confirmVaultReset) { Text("Delete files and reset") }
            }
        )
    }

    val promptBiometricVault: () -> Unit = {
        val vs = state.vaultSettings
        if (!vs.isConfigured || vs.recoveryRequired) {
            viewModel.openVaultSetup(isChanging = false)
        } else {
            viewModel.openVaultUnlock()
            if (!vs.isLockedOut && (vs.useFingerprint || vs.useFaceLock)) {
                launchVaultBiometricPrompt()
            }
        }
    }

    LaunchedEffect(openUpdateFromNotification) {
        if (openUpdateFromNotification) {
            viewModel.openAppUpdateFromNotification()
            onConsumedUpdateNotification()
        }
    }

    LaunchedEffect(externalOpenUri, externalOpenToken) {
        if (externalOpenUri != null) {
            viewModel.openExternalContentUri(externalOpenUri)
            onConsumedExternalUri()
        }
    }

    val guidance = remember(context) {
        if (BuildConfig.ENABLE_COLD_START_OPT) null
        else context.getSharedPreferences("permission_guidance", android.content.Context.MODE_PRIVATE)
    }
    LaunchedEffect(Unit) {
        val shouldPrompt = if (BuildConfig.ENABLE_COLD_START_OPT) {
            withContext(Dispatchers.IO) {
                val prefs = context.getSharedPreferences("permission_guidance", android.content.Context.MODE_PRIVATE)
                !prefs.getBoolean("shown", false) && !StoragePermissionHelper.hasAllFilesAccess(context)
            }
        } else {
            guidance?.getBoolean("shown", false) == false && !StoragePermissionHelper.hasAllFilesAccess(context)
        }
        if (externalOpenUri == null && !openUpdateFromNotification && state.activeSheet is ActiveSheet.None && shouldPrompt) {
            viewModel.openSheet(ActiveSheet.PermissionOnboarding)
        }
    }
    val requestMediaAccess: () -> Unit = {
        if (BuildConfig.IS_PLAY_STORE) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !StoragePermissionHelper.hasNotificationPermission(context)) {
                mediaPermissionLauncher.launch(arrayOf(Manifest.permission.POST_NOTIFICATIONS))
            } else {
                requestStorageAccess()
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val needed = buildList {
                if (!StoragePermissionHelper.hasMediaAccess(context)) {
                    add(Manifest.permission.READ_MEDIA_IMAGES)
                    add(Manifest.permission.READ_MEDIA_VIDEO)
                    if (Build.VERSION.SDK_INT >= 34) add(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
                    add(Manifest.permission.READ_MEDIA_AUDIO)
                }
                if (!StoragePermissionHelper.hasNotificationPermission(context)) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (needed.isNotEmpty()) {
                mediaPermissionLauncher.launch(needed.toTypedArray())
            } else viewModel.refreshAll()
        } else {
            mediaPermissionLauncher.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE))
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> viewModel.refreshAll(force = false)
                Lifecycle.Event.ON_STOP -> if ((context as? Activity)?.isChangingConfigurations != true) viewModel.lockVault(silent = true)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(state.statusBanner) {
        if (state.statusBanner != null) {
            delay(if (state.binNotice == state.statusBanner) 7000L else 3200L)
            viewModel.dismissBanner()
        }
    }

    val tabs = remember { navigationTabs(BuildConfig.ENABLE_COLD_START_OPT) }
    val destinations = remember(tabs) {
        listOf(
            ExpressiveNavDestination(AppDestination.HOME, AppDestination.HOME.label, Icons.Rounded.Home, Icons.Outlined.Home),
            ExpressiveNavDestination(AppDestination.BROWSE, AppDestination.BROWSE.label, Icons.Rounded.Folder, Icons.Outlined.Folder),
            ExpressiveNavDestination(AppDestination.TOOLS, AppDestination.TOOLS.label, Icons.Rounded.Build, Icons.Outlined.Build)
        ).filter { it.route in tabs }
    }

    BouncyFileManagerTheme(
        themeMode = state.appearance.themeMode,
        amoledBlack = state.appearance.amoledBlack,
        dynamicColor = state.appearance.dynamicColor,
        accentPreset = state.appearance.accentPreset,
        cornerRadiusDp = state.appearance.cornerRadiusDp,
        uiDensity = state.appearance.uiDensity,
        motionFeel = state.appearance.motionFeel
    ) {
        // The restored view model is the source of truth, including Start in Files.
        val pager = remember { PagerState(currentPage = rootPage(state.currentDestination, tabs)) { tabs.size } }
        val refreshing by viewModel.pullRefreshing.collectAsStateWithLifecycle()
        val idleWarmupReady by viewModel.idleWarmupReady.collectAsStateWithLifecycle()
        val isBinDeleting by viewModel.isBinDeleteInFlight.collectAsStateWithLifecycle()
        val categoryRevealCoordinator = remember { CategoryRevealCoordinator() }
        val standalone = BuildConfig.ENABLE_COLD_START_OPT
        val categoryBack: () -> Unit = {
            val latest = viewModel.uiState.value
            if (!standalone || !viewModel.canReturnFromCategory() ||
                !categoryRevealCoordinator.beginReturn(latest.activeCategoryFilter) {
                    if (viewModel.canReturnFromCategory()) viewModel.handleSystemBack()
                    else categoryRevealCoordinator.cancelAll()
                }
            ) {
                viewModel.handleSystemBack()
            }
        }
        val selectRoot: (AppDestination) -> Unit = { destination ->
            val latest = viewModel.uiState.value
            val handled = standalone && canReverseCategory(latest, destination) &&
                categoryRevealCoordinator.beginReturn(latest.activeCategoryFilter) {
                    if (canReverseCategory(viewModel.uiState.value, destination)) {
                        viewModel.selectDestination(destination)
                    } else categoryRevealCoordinator.cancelAll()
                }
            if (!handled) {
                if (standalone && latest.currentDestination == AppDestination.BROWSE) {
                    categoryRevealCoordinator.cancelAll()
                    pager.requestScrollToPage(rootPage(destination, tabs))
                }
                viewModel.selectDestination(destination)
            }
        }
        val scrollPositionStore = remember { FolderScrollPositionStore() }
        val knownTabIds = remember { mutableStateOf<Set<String>>(emptySet()) }
        LaunchedEffect(state.browserTabs) {
            val currentIds = state.browserTabs.mapTo(HashSet()) { it.id }
            val removed = knownTabIds.value - currentIds
            if (removed.isNotEmpty()) {
                removed.forEach(scrollPositionStore::clearTab)
            }
            knownTabIds.value = currentIds
        }
        val gesturesEnabled = !state.isSelectionMode && state.activeSheet is ActiveSheet.None &&
            !state.showSettings && !state.showGlobalSearch && !state.showVaultUnlock &&
            !(state.currentVolumeKind == StorageVolumeKind.VAULT && !state.isVaultUnlocked)
        val showNewFolderFab = !state.isSelectionMode && !categoryRevealCoordinator.isRevealingOrPending &&
            state.currentDestination == AppDestination.BROWSE &&
            !(state.currentVolumeKind == StorageVolumeKind.VAULT && !state.isVaultUnlocked) &&
            state.hasAllFilesAccess

        Box(
            modifier = Modifier
                .fillMaxSize()
                .predictiveBackGesture(
                    enabled = viewModel.canHandleBackNow(state)
                ) {
                    categoryBack()
                }
        ) {
            Scaffold(
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            containerColor = MaterialTheme.colorScheme.background,
            bottomBar = {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        AnimatedVisibility(
                            visible = !state.isSelectionMode &&
                                state.audioState.currentTrack != null &&
                                !state.audioState.isNowPlayingExpanded,
                            enter = MotionSpecs.MiniPlayerEnter,
                            exit = MotionSpecs.MiniPlayerExit,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        ) {
                            val audioPosMs by viewModel.audioPositionMs.collectAsStateWithLifecycle()
                            AudioMiniPlayerBar(
                                audioState = state.audioState,
                                trackDetails = audioDetails,
                                onExpand = viewModel::expandAudioPlayer,
                                onTogglePlayPause = viewModel::toggleAudioPlayPause,
                                onSkipNext = viewModel::skipAudioNext,
                                onStop = viewModel::stopAudioPlayback,
                                positionMs = audioPosMs
                            )
                        }

                        AnimatedVisibility(
                            visible = !state.isSelectionMode,
                            enter = MotionSpecs.BouncyEnter,
                            exit = MotionSpecs.BouncyExit
                        ) {
                            ExpressiveNavigationBar(
                                destinations = destinations,
                                currentRoute = state.currentDestination,
                                pagePosition = { if (state.currentDestination !in tabs) 0f else pager.currentPage + pager.currentPageOffsetFraction },
                                floating = state.appearance.navBarFloating,
                                showLabels = state.appearance.showNavBarLabels,
                                onSelect = selectRoot
                            )
                        }
                    }

                    FloatingSelectionPill(
                        visible = state.isSelectionMode,
                        selectedCount = state.selectedPaths.size,
                        allSelected = if (BuildConfig.OPTIMIZE_FILE_LISTINGS) {
                            val items = state.directoryItems
                            remember((items as? DirectoryListing)?.identity ?: items, state.selectedPaths) {
                                items.isNotEmpty() && state.selectedPaths.size >= items.size &&
                                    items.all { it.path in state.selectedPaths }
                            }
                        } else {
                            state.directoryItems.isNotEmpty() && state.directoryItems.all { it.path in state.selectedPaths }
                        },
                        isTrashOrVaultMode = state.currentVolumeKind == StorageVolumeKind.TRASH ||
                            state.currentVolumeKind == StorageVolumeKind.VAULT,
                        onToggleSelectAll = viewModel::selectAllVisible,
                        onClearSelection = viewModel::clearSelection,
                        onRecover = { viewModel.restoreSelectedFromTrash() },
                        onMove = { viewModel.stageClipboard(ClipboardMode.MOVE) },
                        onCopy = { viewModel.stageClipboard(ClipboardMode.COPY) },
                        onBatchRename = {
                            val selected = state.selectedItems
                            if (selected.isNotEmpty()) {
                                viewModel.openSheet(ActiveSheet.BatchPatternRename(selected))
                            }
                        },
                        onZip = {
                            val selected = state.selectedItems
                            if (selected.isNotEmpty()) viewModel.openSheet(ActiveSheet.CompressArchive(selected))
                        },
                        onMoveToVault = viewModel::encryptSelectionToVault,
                        onColorTag = {
                            viewModel.openSheet(ActiveSheet.ColorTagPicker(state.selectedPaths.toList()))
                        },
                        onShare = {
                            val uris = state.selectedItems
                                .filter { !it.isDirectory }
                                .mapNotNull { item ->
                                    FileOpener.resolveContentUri(context, item)?.let { it to item.mimeType }
                                }
                            FileOpener.shareMultiple(context, uris).onFailure {
                                viewModel.showStatus(it.message ?: "Unable to share")
                            }
                        },
                        onDelete = viewModel::requestSelectionRemoval
                    )
                }
            },
            floatingActionButton = {
                AnimatedVisibility(
                    visible = showNewFolderFab,
                    enter = MotionSpecs.PopEnter,
                    exit = MotionSpecs.PopExit
                ) {
                    BouncyFab(
                        onClick = { viewModel.openSheet(ActiveSheet.CreateFolder) },
                        icon = Icons.Rounded.CreateNewFolder,
                        contentDescription = "New Folder"
                    )
                }
            }
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = innerPadding.calculateBottomPadding())
            ) {
                DestinationPager(
                        tabs = tabs,
                        reveal = categoryRevealCoordinator,
                        category = state.activeCategoryFilter,
                        motionFeel = state.appearance.motionFeel,
                        pager = pager,
                        current = state.currentDestination,
                        enabled = gesturesEnabled,
                        refreshing = refreshing,
                        select = viewModel::selectDestination,
                        refresh = viewModel::refreshFromPull,
                        beyondViewportPageCount = resolveBeyondViewportPageCount(
                            enableOpt = BuildConfig.ENABLE_COLD_START_OPT,
                            startupSettled = idleWarmupReady
                        ),
                    ) { destination ->
                        when (destination) {
                            AppDestination.HOME -> HomeScreen(
                                state = if (BuildConfig.OPTIMIZE_FILE_LISTINGS) state.overviewState() else state,
                                onRequestPermission = { viewModel.openSheet(ActiveSheet.PermissionOnboarding) },
                                onOpenSearch = viewModel::openGlobalSearch,
                                onOpenSettings = viewModel::openSettings,
                                onToggleStorageExpanded = viewModel::toggleStorageCardExpanded,
                                onMoveHomeSection = viewModel::moveHomeSection,
                                onResetHomeSectionOrder = viewModel::resetHomeSectionOrder,
                                onOpenVolume = { vol -> viewModel.openVolume(vol, promptBiometricVault) },
                                onOpenCategory = viewModel::openCategoryInBrowser,
                                onOpenCategoryWithOrigin = { cat, origin ->
                                    val latest = viewModel.uiState.value
                                    if (!standalone) {
                                        viewModel.openCategoryInBrowser(cat)
                                    } else if (latest.currentDestination == AppDestination.HOME &&
                                        !categoryRevealCoordinator.isRevealingOrPending) {
                                        if (!latest.isVaultUnlocked) categoryRevealCoordinator.requestReveal(cat, origin)
                                        viewModel.openCategoryInBrowser(cat)
                                    }
                                },
                                onSwapCategories = viewModel::swapSmartCategories,
                            onResetCategoryOrder = viewModel::resetSmartCategoryOrder,
                            onOpenAutoOrganize = { viewModel.openSheet(ActiveSheet.AutoOrganize) },
                            onOpenDuplicates = viewModel::openDuplicateFinder,
                            onOpenFile = viewModel::openFileViewer,
                            onOpenFileDetails = { viewModel.openSheet(ActiveSheet.FileDetails(it)) },
                            onToggleBookmark = viewModel::toggleBookmark,
                            onQuickClean = viewModel::runSelectedCleanup
                        )

                        AppDestination.BROWSE -> {
                            val hideOffscreenVault = BuildConfig.ENABLE_COLD_START_OPT &&
                                state.currentDestination != AppDestination.BROWSE &&
                                state.currentVolumeKind == StorageVolumeKind.VAULT &&
                                !state.isVaultUnlocked
                            val listing = state.directoryItems as? DirectoryListing
                            val pagedDirectoryFiles = when {
                                hideOffscreenVault -> null
                                !BuildConfig.OPTIMIZE_FILE_LISTINGS ->
                                    viewModel.pagedDirectoryItems.collectAsLazyPagingItems()
                                listing == null || listing.isEmpty() || state.isDualPane ||
                                    state.searchQuery.isNotBlank() ||
                                    state.activeCategoryFilter == FileCategory.AUDIO ||
                                    (state.currentVolumeKind == StorageVolumeKind.VAULT && !state.isVaultUnlocked) -> null
                                else -> {
                                    val folder = FolderScrollKey(
                                        state.browserTabs.getOrNull(state.activeBrowserTabIndex)?.id ?: "tab_default",
                                        state.currentVolumeKind, state.currentPath, state.activeCategoryFilter
                                    )
                                    // A fresh 60-row page would clamp a restored scroll position. Use
                                    // the existing lazy list directly when resuming a scrolled folder.
                                    val pages = remember(listing.identity, folder) {
                                        if ((scrollPositionStore.get(folder)?.index ?: 0) > 0) null
                                        else DirectoryPagingSource.createDirectoryPager { listing }
                                    }
                                    pages?.collectAsLazyPagingItems()
                                }
                            }
                            val browseState = if (hideOffscreenVault) {
                                state.copy(directoryItems = emptyList(), selectedPaths = emptySet())
                            } else {
                                state
                            }
                            BrowseScreen(
                                state = browseState,
                                pagedFiles = pagedDirectoryFiles,
                                scrollPositionStore = scrollPositionStore,
                                isBinDeleting = isBinDeleting,
                                onShredExactBinTargets = viewModel::shredExactFromTrash,
                                onRequestStoragePermission = { viewModel.openSheet(ActiveSheet.PermissionOnboarding) },
                                onSelectVolume = { vol -> viewModel.openVolume(vol, promptBiometricVault) },
                                onSelectCategoryFilter = viewModel::setCategoryFilter,
                                onSelectColorTagFilter = viewModel::setColorTagFilter,
                                onSearchQueryChange = viewModel::updateSearchQuery,
                                onSearchSubmit = viewModel::submitSearchQuery,
                                onTogglePdfContentSearch = viewModel::toggleSearchInsidePdf,
                                onOpenSettings = viewModel::openSettings,
                                onOpenSortSheet = { viewModel.openSheet(ActiveSheet.SortOptions) },
                                onToggleGridView = viewModel::toggleGridView,
                                onToggleDualPane = viewModel::toggleDualPane,
                                onBreadcrumbClick = viewModel::navigateToBreadcrumb,
                                onNavigateUp = {
                                    if (BuildConfig.ENABLE_COLD_START_OPT && state.pathBreadcrumbs.size <= 1) {
                                        categoryBack()
                                    } else viewModel.navigateUp()
                                },
                                onOpenFileOrFolder = viewModel::openFileOrFolder,
                                onOpenFileDetails = { viewModel.openSheet(ActiveSheet.FileDetails(it)) },
                                onSelectionChange = viewModel::setSelectionPaths,
                                onToggleFileSelection = viewModel::toggleFileSelection,
                                onPasteClipboard = { viewModel.pasteClipboard() },
                                onPasteRight = { viewModel.pasteClipboard(true) },
                                onOpenRight = viewModel::openSecondary,
                                onOpenLeft = viewModel::openPathInBrowser,
                                onStageRight = viewModel::stageSecondary,
                                onRightFile = viewModel::openFileViewer,
                                onUnlockVault = promptBiometricVault,
                                onChangeVaultLock = viewModel::openVaultLockEditor,
                                onLockVault = viewModel::lockVault,
                                onPlayAudioQueue = viewModel::playAudioQueue,
                                onShuffleAudioQueue = viewModel::shuffleAudioQueue,
                                onAddTab = viewModel::addBrowserTab,
                                onSelectTab = viewModel::selectBrowserTab,
                                onCloseTab = viewModel::closeBrowserTab,
                                onRecoverFile = viewModel::restoreItem,
                                onRecoverAllFromBin = {
                                    val paths = state.directoryItems.map { it.path }
                                    viewModel.restoreSelectedFromTrash(paths)
                                },
                                onDeleteAllFromBin = viewModel::shredAllFromTrash,
                                onSwipeRightFile = { file ->
                                    when (state.currentVolumeKind) {
                                        StorageVolumeKind.TRASH -> viewModel.restoreItem(file)
                                        StorageVolumeKind.VAULT -> viewModel.toggleBookmark(file.path)
                                        else -> viewModel.encryptSingleToVault(file)
                                    }
                                },
                                onSwipeLeftFile = viewModel::requestRemoval
                            )
                        }

                        AppDestination.TOOLS -> ToolsScreen(
                            volumes = state.volumes,
                            onLaunchDocumentScanner = launchDocumentScanner,
                            onOpenImageTool = { mode -> viewModel.openSheet(ActiveSheet.ImageStudioTool(mode)) },
                            onOpenDocsTool = { entry ->
                                when (entry) {
                                    DocsToolEntry.IMAGE_TO_PDF -> viewModel.openSheet(ActiveSheet.ImagesToPdf)
                                    DocsToolEntry.WORD_TO_PDF,
                                    DocsToolEntry.EXCEL_TO_PDF,
                                    DocsToolEntry.PPT_TO_PDF,
                                    DocsToolEntry.TXT_TO_PDF,
                                    DocsToolEntry.PDF_TO_WORD,
                                    DocsToolEntry.PDF_TO_EXCEL,
                                    DocsToolEntry.PDF_TO_PPT -> viewModel.openSheet(ActiveSheet.DocsConverter(entry))
                                    DocsToolEntry.HTML_TO_PDF -> viewModel.openSheet(ActiveSheet.HtmlToPdf)
                                    DocsToolEntry.LOCK_PDF -> viewModel.openSheet(
                                        ActiveSheet.DocsCompressor(
                                            mode = DocsCompressorMode.PDF_PASSWORD,
                                            initialLockUnlock = true
                                        )
                                    )
                                    DocsToolEntry.UNLOCK_PDF -> viewModel.openSheet(
                                        ActiveSheet.DocsCompressor(
                                            mode = DocsCompressorMode.PDF_PASSWORD,
                                            initialLockUnlock = false
                                        )
                                    )
                                    DocsToolEntry.EDIT_PDF -> editPdfPicker.launch(arrayOf("application/pdf"))
                                    DocsToolEntry.SPLIT_PDF -> viewModel.openSheet(ActiveSheet.SplitPdf)
                                    DocsToolEntry.MERGE_PDF -> viewModel.openSheet(ActiveSheet.MergePdf)
                                    DocsToolEntry.PRINT_PDF -> printPdfPicker.launch(arrayOf("application/pdf"))
                                }
                            },
                        onOpenSupport = viewModel::openSupport,
                        onOpenPrivacyPolicy = { viewModel.openSheet(ActiveSheet.PrivacyPolicy) }
                    )
                }
                }

                AnimatedVisibility(
                    visible = state.statusBanner != null,
                    enter = MotionSpecs.BouncyEnter,
                    exit = MotionSpecs.BouncyExit,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(
                            start = 16.dp,
                            end = if (showNewFolderFab) 86.dp else 16.dp,
                            bottom = 14.dp
                        )
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .bouncyClick(pressedScale = 0.96f) { viewModel.dismissBanner() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(state.statusBanner.orEmpty(), style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f), maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (state.binNotice != null && state.statusBanner == state.binNotice) {
                                androidx.compose.material3.TextButton(onClick = viewModel::viewBin) {
                                    Text("View Bin", color = MaterialTheme.colorScheme.inversePrimary)
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(Icons.Rounded.Close, contentDescription = "Dismiss")
                        }
                    }
                }

                TransferProgressAndConflictOverlay(
                    transferState = state.transferState,
                    queueTasks = transferQueueTasks,
                    onTogglePause = viewModel::toggleTransferPause,
                    onCancel = viewModel::cancelTransfer,
                    onPauseTask = viewModel::pauseTransferTask,
                    onResumeTask = viewModel::resumeTransferTask,
                    onCancelTask = viewModel::cancelTransferTask,
                    onClearCompletedTasks = viewModel::clearCompletedTransferTasks,
                    onResolveConflict = viewModel::resolveTransferConflict,
                    modifier = Modifier.align(Alignment.TopCenter)
                )
            }
        }

            AnimatedVisibility(
                visible = state.showGlobalSearch,
                enter = MotionSpecs.PopEnter,
                exit = MotionSpecs.PopExit
            ) {
                GlobalSearchOverlay(
                    state = state,
                    onQueryChange = viewModel::updateGlobalSearchQuery,
                    onSearchSubmit = viewModel::submitGlobalSearchQuery,
                    onClose = viewModel::closeGlobalSearch,
                    onOpenFile = { file ->
                        if (file.isDirectory) {
                            viewModel.closeGlobalSearch()
                            viewModel.openPathInBrowser(file.path)
                        } else {
                            viewModel.closeGlobalSearch()
                            viewModel.openFileViewer(file)
                        }
                    },
                    onOpenDetails = { file -> viewModel.openSheet(ActiveSheet.FileDetails(file)) }
                )
            }

            AnimatedVisibility(
                visible = state.showSettings,
                enter = MotionSpecs.ExpressivePlayerEnter,
                exit = MotionSpecs.ExpressivePlayerExit
            ) {
                SettingsScreen(
                    state = state,
                    onBack = viewModel::closeSettings,
                    onRefreshStorage = { viewModel.refreshAll() },
                    onEnsureCleanersLoaded = viewModel::ensureCleanersLoaded,
                    onRetryCleanupScan = viewModel::retryCleanupScan,
                    onRetryMessagingScan = viewModel::retryMessagingScan,
                    onOpenAutomation = viewModel::openAutomationOverlay,
                    onOpenApkInspector = viewModel::openApkInspector,
                    onOpenCompressDocs = {
                        viewModel.openSheet(
                            ActiveSheet.DocsCompressor(
                                mode = DocsCompressorMode.COMPRESS_SIZE,
                                initialLockUnlock = null
                            )
                        )
                    },
                    onToggleMessagingGroup = viewModel::toggleMessagingGroup,
                    onCleanMessagingClutter = viewModel::cleanSelectedMessagingClutter,
                    onToggleCleanupSelection = viewModel::toggleCleanupSuggestion,
                    onRunCleanup = viewModel::runSelectedCleanup,
                    onOpenDuplicateFinder = viewModel::openDuplicateFinder,
                    onOpenWifiTransfer = { viewModel.openSheet(ActiveSheet.WifiTransfer) },
                    onOpenNetworkBrowser = { viewModel.openSheet(ActiveSheet.NetworkBrowser) },
                    onSetThemeMode = viewModel::setThemeMode,
                    onSetAmoledBlack = viewModel::setAmoledBlack,
                    onSetDynamicColor = viewModel::setDynamicColor,
                    onSetAccentPreset = viewModel::setAccentPreset,
                    onSetCornerRadius = viewModel::setCornerRadius,
                    onSetNavBarFloating = viewModel::setNavBarFloating,
                    onSetShowNavBarLabels = viewModel::setShowNavBarLabels,
                    onSetUiDensity = viewModel::setUiDensity,
                    onSetStartInFiles = viewModel::setStartInFiles,
                    onSetMotionFeel = viewModel::setMotionFeel,
                    onSetGridColumns = viewModel::setGridColumns,
                    onSetShowFileExtensions = viewModel::setShowFileExtensions,
                    onSetShowHiddenFiles = viewModel::setShowHiddenFiles,
                    onOpenVaultSettings = viewModel::openVaultLockEditor,
                    onLockVault = viewModel::lockVault,
                    onCheckForUpdates = { viewModel.checkForUpdates(userInitiated = true) },
                    onOpenUpdateSheet = { viewModel.openSheet(ActiveSheet.AppUpdate) },
                    onOpenSupport = viewModel::openSupport,
                    onOpenPrivacyPolicy = { viewModel.openSheet(ActiveSheet.PrivacyPolicy) }
                )
            }

            AnimatedVisibility(
                visible = state.showSupport,
                enter = MotionSpecs.ExpressivePlayerEnter,
                exit = MotionSpecs.ExpressivePlayerExit
            ) {
                SupportScreen(onBack = viewModel::closeSupport)
            }

            AnimatedVisibility(
                visible = state.showAutomationOverlay,
                enter = MotionSpecs.ExpressivePlayerEnter,
                exit = MotionSpecs.ExpressivePlayerExit
            ) {
                AutomationScreen(
                    state = state,
                    onBack = viewModel::closeAutomationOverlay,
                    onToggleRule = viewModel::toggleJanitorRule,
                    onEditRule = { rule -> viewModel.openSheet(ActiveSheet.AutomationRuleEditor(rule)) },
                    onSaveRule = viewModel::saveJanitorRule,
                    onDeleteRule = viewModel::deleteJanitorRule,
                    onRunJanitorNow = viewModel::runJanitorNow,
                    onUndoLog = viewModel::undoAutomationLog
                )
            }

            UniversalFileViewerDialog(
                viewer = state.activeViewer,
                onDismiss = viewModel::closeViewer,
                onOpenDetails = { file ->
                    viewModel.closeViewer()
                    viewModel.openSheet(ActiveSheet.FileDetails(file))
                },
                onExtractArchive = viewModel::extractArchive,
                onRefreshAfterEdit = viewModel::refreshAll,
                onStatusMessage = viewModel::showStatus
            )

            AnimatedVisibility(
                visible = state.audioState.isNowPlayingExpanded && state.audioState.currentTrack != null,
                enter = MotionSpecs.ExpressivePlayerEnter,
                exit = MotionSpecs.ExpressivePlayerExit
            ) {
                val expandedAudioPosMs by viewModel.audioPositionMs.collectAsStateWithLifecycle()
                AudioNowPlayingScreen(
                    audioState = state.audioState,
                    trackDetails = audioDetails,
                    bookmarks = state.bookmarks,
                    onCollapse = viewModel::collapseAudioPlayer,
                    onTogglePlayPause = viewModel::toggleAudioPlayPause,
                    onSkipPrevious = viewModel::skipAudioPrevious,
                    onSkipNext = viewModel::skipAudioNext,
                    onSeekTo = viewModel::seekAudioTo,
                    onToggleShuffle = viewModel::toggleAudioShuffle,
                    onCycleRepeat = viewModel::cycleAudioRepeat,
                    onToggleFavorite = viewModel::toggleBookmark,
                    onOpenTrackDetails = { track ->
                        viewModel.collapseAudioPlayer()
                        viewModel.openSheet(ActiveSheet.FileDetails(track))
                    },
                    onSelectQueueIndex = viewModel::jumpAudioQueueIndex,
                    onRemoveQueueIndex = viewModel::removeAudioQueueIndex,
                    onScanDeviceLyrics = viewModel::scanLyricsForCurrentTrack,
                    onImportLyricsUri = viewModel::importLyricsUriForCurrentTrack,
                    positionMs = expandedAudioPosMs
                )
            }

            AnimatedVisibility(
                visible = state.showVaultUnlock,
                enter = MotionSpecs.ExpressivePlayerEnter,
                exit = MotionSpecs.ExpressivePlayerExit
            ) {
                VaultUnlockFullScreen(
                    settings = state.vaultSettings,
                    onVerifyCredential = viewModel::verifyAndUnlockVault,
                    onTriggerBiometric = launchVaultBiometricPrompt,
                    onCancel = viewModel::closeVaultUnlock
                )
            }

        val imageSource = state.categoryStates[FileCategory.IMAGES]?.items ?: state.recentFiles
        val recentImages = remember(imageSource) {
            imageSource.filter { it.category == FileCategory.IMAGES }
        }

        FileActionSheets(
            activeSheet = state.activeSheet,
            currentSortOrder = state.sortOrder,
            currentPath = state.currentPath,
            duplicateGroups = state.duplicateGroups,
            installedApps = state.installedApps,
            recentImages = recentImages,
            wifiServerRunning = state.wifiServerRunning,
            wifiServerUrl = state.wifiServerUrl,
            wifiServerError = state.wifiServerError,
            updateState = state.updateState,
            vaultSettings = state.vaultSettings,
            onDismiss = {
                if (state.activeSheet is ActiveSheet.PermissionOnboarding) {
                    val prefs = guidance ?: context.getSharedPreferences("permission_guidance", android.content.Context.MODE_PRIVATE)
                    prefs.edit { putBoolean("shown", true) }
                }
                viewModel.dismissSheet()
            },
            onOpenPrivacyPolicy = {
                if (state.activeSheet is ActiveSheet.PermissionOnboarding) {
                    val prefs = guidance ?: context.getSharedPreferences("permission_guidance", android.content.Context.MODE_PRIVATE)
                    prefs.edit { putBoolean("shown", true) }
                }
                viewModel.openSheet(ActiveSheet.PrivacyPolicy)
            },
            onRequestAllFilesAccess = requestStorageAccess,
            onRequestMediaAccess = requestMediaAccess,
            onSelectSortOrder = viewModel::setSortOrder,
            onCreateFolder = viewModel::createFolder,
            onRenameFile = viewModel::renameFile,
            onCompressArchive = viewModel::compressSelectionToArchive,
            onToggleBookmark = viewModel::toggleBookmark,
            onAssignColorTag = viewModel::assignColorTags,
            onOpenColorTagPicker = { paths -> viewModel.openSheet(ActiveSheet.ColorTagPicker(paths)) },
            onOpenImageTools = { files -> viewModel.openSheet(ActiveSheet.ImageTools(files)) },
            onMoveToVault = viewModel::encryptSingleToVault,
            onMoveToTrash = viewModel::requestRemoval,
            onShredTrash = viewModel::requestRemoval,
            onRestoreFromTrash = viewModel::restoreItem,
            onRequestRename = { file -> viewModel.openSheet(ActiveSheet.RenameItem(file)) },
            onRequestCompressSingle = { file -> viewModel.openSheet(ActiveSheet.CompressArchive(listOf(file))) },
            onOpenInBuiltInViewer = { file ->
                viewModel.dismissSheet()
                viewModel.openFileViewer(file)
            },
            onOpenExternally = { file ->
                FileOpener.openExternally(context, file).onFailure {
                    viewModel.showStatus(it.message ?: "No app found to open this file")
                }
            },
            onShareFile = { file ->
                FileOpener.shareFile(context, file).onFailure {
                    viewModel.showStatus(it.message ?: "Unable to share")
                }
            },
            onRunAutoOrganize = viewModel::runAutoOrganize,
            onDeleteDuplicates = viewModel::deleteDuplicateCopies,
            onBatchRename = viewModel::batchRenameFiles,
            onExportApk = viewModel::exportApk,
            onInstallApk = viewModel::installApk,
            onToggleWifiServer = viewModel::toggleWifiTransferServer,
            onSaveJanitorRule = viewModel::saveJanitorRule,
            onStartAppUpdate = {
                if (BuildConfig.ENABLE_SELF_UPDATER) {
                    viewModel.startUpdateDownloadAndInstall(
                        onNeedInstallPermission = { settingsIntent ->
                            unknownSourcesLauncher.launch(settingsIntent)
                        },
                        onLaunchInstaller = { installIntent ->
                            runCatching { context.startActivity(installIntent) }.onFailure { err ->
                                viewModel.showStatus("Installer launch failed: ${err.message}")
                            }
                        }
                    )
                }
            },
            onDismissUpdate = viewModel::dismissUpdatePrompt,
            onSaveVaultSetup = viewModel::saveVaultConfiguration,
            onTriggerVaultBiometric = launchVaultBiometricPrompt,
            onRefreshAll = viewModel::refreshAll,
            onStatusMessage = viewModel::showStatus
        )
        }
    }
}
