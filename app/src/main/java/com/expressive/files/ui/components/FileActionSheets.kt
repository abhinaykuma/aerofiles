package com.expressive.files.ui.components

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.ActiveSheet
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.ColorTag
import com.expressive.files.data.DuplicateGroup
import com.expressive.files.data.FileCategory
import com.expressive.files.platform.DistributionPackages
import com.expressive.files.platform.DistributionUpdater
import com.expressive.files.data.FileItem
import com.expressive.files.data.InstalledAppInfo
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.SortOrder
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.VaultAuthType
import com.expressive.files.data.VaultSecuritySettings
import com.expressive.files.ui.motion.MotionSpecs
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.bouncyContentSize
import com.expressive.files.ui.screens.categoryAccent
import com.expressive.files.ui.screens.categoryIcon
import com.expressive.files.ui.theme.ExpressiveRadius

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionSheets(
    activeSheet: ActiveSheet,
    currentSortOrder: SortOrder,
    currentPath: String,
    duplicateGroups: List<DuplicateGroup>,
    installedApps: List<InstalledAppInfo>,
    recentImages: List<FileItem>,
    wifiServerRunning: Boolean,
    wifiServerUrl: String,
    wifiServerError: String?,
    updateState: AppUpdateUiState,
    vaultSettings: VaultSecuritySettings,
    onDismiss: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit = {},
    onRequestAllFilesAccess: () -> Unit,
    onRequestMediaAccess: () -> Unit,
    onSelectSortOrder: (SortOrder) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameFile: (String, String) -> Unit,
    onCompressArchive: (String) -> Unit,
    onToggleBookmark: (String) -> Unit,
    onAssignColorTag: (List<String>, ColorTag?) -> Unit,
    onOpenColorTagPicker: (List<String>) -> Unit,
    onOpenImageTools: (List<FileItem>) -> Unit,
    onMoveToVault: (FileItem) -> Unit,
    onMoveToTrash: (FileItem) -> Unit,
    onShredTrash: (FileItem) -> Unit,
    onRestoreFromTrash: (FileItem) -> Unit,
    onRequestRename: (FileItem) -> Unit,
    onRequestCompressSingle: (FileItem) -> Unit,
    onOpenInBuiltInViewer: (FileItem) -> Unit,
    onOpenExternally: (FileItem) -> Unit,
    onShareFile: (FileItem) -> Unit,
    onRunAutoOrganize: (String) -> Unit,
    onDeleteDuplicates: (List<String>) -> Unit,
    onBatchRename: (List<Pair<String, String>>) -> Unit,
    onExportApk: (InstalledAppInfo) -> Unit,
    onInstallApk: (InstalledAppInfo) -> Unit,
    onToggleWifiServer: (String?) -> Unit,
    onSaveJanitorRule: (JanitorRule) -> Unit,
    onStartAppUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    onSaveVaultSetup: (VaultAuthType, String?, Boolean, Boolean, Boolean) -> Unit,
    onTriggerVaultBiometric: () -> Unit,
    onRefreshAll: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    if (activeSheet is ActiveSheet.None) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(
            topStart = ExpressiveRadius.Sheet,
            topEnd = ExpressiveRadius.Sheet
        ),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp,
        dragHandle = {
            Box(
                modifier = Modifier
                    .padding(vertical = 12.dp)
                    .width(42.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant)
            )
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .bouncyContentSize()
        ) {
            when (activeSheet) {
                is ActiveSheet.PermissionOnboarding -> PermissionSheetContent(
                    onMedia = { onDismiss(); onRequestMediaAccess() },
                    onGrant = {
                        onDismiss()
                        onRequestAllFilesAccess()
                    },
                    onOpenPrivacyPolicy = onOpenPrivacyPolicy,
                    onDismiss = onDismiss
                )

                is ActiveSheet.FileDetails -> FileDetailsSheetContent(
                    file = activeSheet.file,
                    onOpenBuiltIn = { onOpenInBuiltInViewer(activeSheet.file) },
                    onOpenExternal = { onOpenExternally(activeSheet.file) },
                    onShare = { onShareFile(activeSheet.file) },
                    onToggleBookmark = { onToggleBookmark(activeSheet.file.path) },
                    onOpenColorTag = { onOpenColorTagPicker(listOf(activeSheet.file.path)) },
                    onOpenImageTools = { onOpenImageTools(listOf(activeSheet.file)) },
                    onCompress = { onRequestCompressSingle(activeSheet.file) },
                    onRename = { onRequestRename(activeSheet.file) },
                    onMoveToVault = { onMoveToVault(activeSheet.file) },
                    onTrash = { onMoveToTrash(activeSheet.file) },
                    onShred = { onShredTrash(activeSheet.file) },
                    onRestore = { onRestoreFromTrash(activeSheet.file) }
                )

                is ActiveSheet.SortOptions -> SortOptionsSheetContent(
                    current = currentSortOrder,
                    onSelect = onSelectSortOrder
                )

                is ActiveSheet.CreateFolder -> CreateFolderSheetContent(
                    onCreate = onCreateFolder,
                    onCancel = onDismiss
                )

                is ActiveSheet.RenameItem -> RenameSheetContent(
                    file = activeSheet.file,
                    onRename = { onRenameFile(activeSheet.file.path, it) },
                    onCancel = onDismiss
                )

                is ActiveSheet.CompressArchive -> CompressArchiveSheetContent(
                    items = activeSheet.items,
                    onCompress = onCompressArchive,
                    onCancel = onDismiss
                )

                is ActiveSheet.ColorTagPicker -> ColorTagPickerSheetContent(
                    count = activeSheet.paths.size,
                    onSelectTag = { tag -> onAssignColorTag(activeSheet.paths, tag) }
                )

                is ActiveSheet.ImageTools -> ImageToolsSheetContent(
                    files = activeSheet.files,
                    onDone = { msg ->
                        onStatusMessage(msg)
                        onRefreshAll()
                        onDismiss()
                    }
                )

                is ActiveSheet.AutoOrganize -> AutoOrganizeSheetContent(
                    defaultPath = currentPath,
                    onRun = onRunAutoOrganize,
                    onCancel = onDismiss
                )

                is ActiveSheet.DuplicateFinder -> DuplicateFinderSheetContent(
                    groups = duplicateGroups,
                    onDeleteCopies = onDeleteDuplicates,
                    onClose = onDismiss
                )

                is ActiveSheet.ApkInspector -> DistributionPackages.ApkInspectorSheet(
                    apps = installedApps,
                    onExportApk = onExportApk,
                    onInstallApk = onInstallApk
                )

                is ActiveSheet.NetworkBrowser -> NetworkBrowserSheetContent(
                    onDownloaded = { msg ->
                        onStatusMessage(msg)
                        onRefreshAll()
                    }
                )

                is ActiveSheet.WifiTransfer -> WifiTransferSheetContent(
                    running = wifiServerRunning,
                    url = wifiServerUrl,
                    error = wifiServerError,
                    onToggle = onToggleWifiServer
                )

                is ActiveSheet.AutomationRuleEditor -> AutomationRuleEditorSheetContent(
                    existing = activeSheet.existing,
                    defaultSource = currentPath,
                    onSave = onSaveJanitorRule,
                    onCancel = onDismiss
                )

                is ActiveSheet.BatchPatternRename -> BatchPatternRenameSheetContent(
                    items = activeSheet.items,
                    onApply = onBatchRename,
                    onCancel = onDismiss
                )

                is ActiveSheet.AppUpdate -> DistributionUpdater.AppUpdateSheet(
                    updateState = updateState,
                    onUpdateNow = onStartAppUpdate,
                    onLater = onDismissUpdate
                )

                is ActiveSheet.VaultSetup -> VaultSetupSheetContent(
                    currentSettings = vaultSettings,
                    isChanging = activeSheet.isChanging,
                    onSave = { type, secret, fp, face ->
                        onSaveVaultSetup(type, secret, fp, face, !activeSheet.isChanging)
                    },
                    onCancel = onDismiss
                )

                is ActiveSheet.ImageStudioTool -> ImageStudioToolSheetContent(
                    initialMode = activeSheet.mode,
                    recentImages = recentImages,
                    onDone = { msg ->
                        onStatusMessage(msg)
                        onRefreshAll()
                        onDismiss()
                    },
                    onStatusMessage = onStatusMessage
                )

                is ActiveSheet.DocsConverter -> DocsConverterSheetContent(
                    onDone = { msg ->
                        onStatusMessage(msg)
                        onRefreshAll()
                        onDismiss()
                    },
                    onStatusMessage = onStatusMessage,
                    initialPreset = activeSheet.preset
                )

                is ActiveSheet.DocsCompressor -> DocsCompressorSheetContent(
                    initialMode = activeSheet.mode,
                    onDone = { msg ->
                        onStatusMessage(msg)
                        onRefreshAll()
                        onDismiss()
                    },
                    onStatusMessage = onStatusMessage,
                    initialLockUnlock = activeSheet.initialLockUnlock
                )

                is ActiveSheet.ImagesToPdf -> ImagesToPdfSheetContent(
                    onDismiss = onDismiss,
                    onCreated = { file ->
                        onStatusMessage("Created ${file.name}")
                        onRefreshAll()
                        onDismiss()
                    }
                )

                is ActiveSheet.HtmlToPdf -> HtmlToPdfSheetContent(
                    onDismiss = onDismiss,
                    onCreated = { file ->
                        onStatusMessage("Created ${file.name}")
                        onRefreshAll()
                        onDismiss()
                    }
                )

                is ActiveSheet.SplitPdf -> SplitPdfSheetContent(
                    onDismiss = onDismiss,
                    onCompleted = { files ->
                        onStatusMessage("Split into ${files.size} PDF file(s)")
                        onRefreshAll()
                        onDismiss()
                    }
                )

                is ActiveSheet.MergePdf -> MergePdfSheetContent(
                    onDismiss = onDismiss,
                    onCreated = { file ->
                        onStatusMessage("Merged ${file.name}")
                        onRefreshAll()
                        onDismiss()
                    }
                )

                is ActiveSheet.OcrResult -> OcrResultSheetContent(
                    pdfFile = activeSheet.pdfFile,
                    extractedText = activeSheet.extractedText,
                    onOpenPdf = { onOpenInBuiltInViewer(activeSheet.pdfFile) },
                    onSharePdf = { onShareFile(activeSheet.pdfFile) },
                    onStatusMessage = onStatusMessage
                )

                is ActiveSheet.PrivacyPolicy -> PrivacyPolicySheetContent(onClose = onDismiss)

                ActiveSheet.None -> Unit
            }
        }
    }
}

@Composable
private fun PermissionSheetContent(
    onGrant: () -> Unit,
    onMedia: () -> Unit,
    onOpenPrivacyPolicy: () -> Unit,
    onDismiss: () -> Unit
) {
    val modern = android.os.Build.VERSION.SDK_INT >= 30
    val isPlay = com.expressive.files.BuildConfig.IS_PLAY_STORE
    var showLearnMore by remember { mutableStateOf(false) }

    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(modifier = Modifier.height(14.dp))
        Text(if (isPlay) "Allow file access" else "Choose your access", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "AeroFiles needs access to your shared storage so you can browse folders, move and copy files, manage documents, find duplicates and restore deleted files. Your files stay on your device unless you choose to share or transfer them.",
            style = MaterialTheme.typography.bodyMedium
        )
        if (!isPlay) {
            Spacer(modifier = Modifier.height(10.dp))
            Text("Installed apps", style = MaterialTheme.typography.titleSmall)
            Text("APK Inspector can list installed apps to show versions and export APKs. This list stays on your device. Android handles app visibility separately, without a permission prompt.",
                style = MaterialTheme.typography.bodyMedium)
        }
        AnimatedVisibility(visible = showLearnMore) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = if (modern) "Why All files access is requested" else "Why storage access is requested",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = if (modern) {
                            "A file manager handles arbitrary folders, ZIP archives, office documents, duplicates, and managed Bin recovery across shared storage, which cannot be performed reliably with single-file pickers alone. If you choose Not now, you can still use the Private Vault, PDF picker tools, Network shares, Crash diagnostics, and Settings."
                        } else {
                            "Android 8–10 requires read and write storage permission to organize folders and documents. If you decline, you can still use Private Vault and Settings anytime."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    BouncyButton(
                        onClick = onOpenPrivacyPolicy,
                        text = "Read Privacy Policy",
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(14.dp))
        BouncyButton(
            onClick = onGrant,
            leadingIcon = Icons.Rounded.FolderOpen,
            text = if (isPlay) "Allow file access" else if (modern) "Open storage settings" else "Allow storage access",
            modifier = Modifier.fillMaxWidth()
        )
        if (!isPlay && android.os.Build.VERSION.SDK_INT >= 33) {
            Spacer(modifier = Modifier.height(10.dp))
            Text("For media browsing only, choose photos, videos or music instead. Notifications show transfer progress and can be declined.",
                style = MaterialTheme.typography.bodyMedium)
            BouncyButton(onClick = onMedia, text = "Choose media access", modifier = Modifier.fillMaxWidth())
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BouncyButton(
                onClick = { showLearnMore = !showLearnMore },
                text = if (showLearnMore) "Hide details" else "Learn more",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = onDismiss,
                text = if (isPlay) "Not now" else "Later",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun FileDetailsSheetContent(
    file: FileItem,
    onOpenBuiltIn: () -> Unit,
    onOpenExternal: () -> Unit,
    onShare: () -> Unit,
    onToggleBookmark: () -> Unit,
    onOpenColorTag: () -> Unit,
    onOpenImageTools: () -> Unit,
    onCompress: () -> Unit,
    onRename: () -> Unit,
    onMoveToVault: () -> Unit,
    onTrash: () -> Unit,
    onShred: () -> Unit,
    onRestore: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(ExpressiveRadius.InnerContainer))
                .background(categoryAccent(file.category).copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = categoryIcon(file.category),
                contentDescription = null,
                tint = categoryAccent(file.category),
                modifier = Modifier.size(26.dp)
            )
        }
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(file.name, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text("${file.sizeLabel} • ${file.modifiedLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!file.isEncrypted) BouncyIconButton(
            onClick = onToggleBookmark,
            icon = if (file.isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
            contentDescription = "Bookmark",
            active = file.isBookmarked
        )
    }

    Spacer(modifier = Modifier.height(12.dp))

    Surface(
        shape = RoundedCornerShape(ExpressiveRadius.InnerContainer),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Path: ${file.path}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("MIME: ${file.mimeType}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    if (!file.isDirectory) {
        Spacer(modifier = Modifier.height(12.dp))
        val isPlayRestrictedApk = file.category == FileCategory.APKS && !DistributionPackages.allowApkInstallIntents
        if (isPlayRestrictedApk) {
            Text(
                text = "Local APK package file. You can browse, rename, copy, move, share, or move it to Bin.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                BouncyButton(onClick = onOpenBuiltIn, leadingIcon = Icons.Rounded.Visibility, text = "Open Viewer", modifier = Modifier.weight(1f))
                if (!file.isEncrypted) BouncyButton(
                    onClick = onOpenExternal,
                    leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                    text = if (file.category == FileCategory.APKS) "Install APK" else "Open With…",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    if (file.volumeKind == StorageVolumeKind.TRASH) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = onRestore, leadingIcon = Icons.Rounded.RestoreFromTrash, text = "Recover", modifier = Modifier.weight(1f))
            BouncyButton(
                onClick = onShred,
                leadingIcon = Icons.Rounded.DeleteForever,
                text = "Shred Forever",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
        }
    } else if (file.volumeKind == StorageVolumeKind.VAULT) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = onRestore, leadingIcon = Icons.Rounded.RestoreFromTrash, text = "Decrypt & Restore", modifier = Modifier.weight(1f))
            BouncyButton(
                onClick = onShred,
                leadingIcon = Icons.Rounded.DeleteForever,
                text = "Shred",
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BouncyButton(
                    onClick = onRename,
                    leadingIcon = Icons.Rounded.Edit,
                    text = "Rename",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                BouncyButton(
                    onClick = onOpenColorTag,
                    leadingIcon = Icons.AutoMirrored.Rounded.Label,
                    text = "Tag",
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                BouncyIconButton(onClick = onCompress, icon = Icons.Rounded.FolderZip, contentDescription = "Zip")
                BouncyIconButton(onClick = onShare, icon = Icons.Rounded.Share, contentDescription = "Share")
            }
            if (file.category == FileCategory.IMAGES) {
                BouncyButton(
                    onClick = onOpenImageTools,
                    leadingIcon = Icons.Rounded.Image,
                    text = "Image Studio (EXIF Strip, Resize, Convert, Watermark)",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!file.isDirectory) {
                    BouncyButton(
                        onClick = onMoveToVault,
                        leadingIcon = Icons.Rounded.Lock,
                        text = "Encrypt to Vault",
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
                        contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                }
                BouncyButton(
                    onClick = onTrash,
                    leadingIcon = Icons.Rounded.DeleteOutline,
                    text = "Bin",
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SortOptionsSheetContent(current: SortOrder, onSelect: (SortOrder) -> Unit) {
    Text("Sort Files", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SortOrder.entries.forEach { order ->
            val selected = order == current
            Surface(
                shape = RoundedCornerShape(ExpressiveRadius.InnerContainer),
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClick(pressedScale = 0.97f) { onSelect(order) }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(order.label, style = MaterialTheme.typography.titleSmall)
                    AnimatedVisibility(visible = selected, enter = MotionSpecs.PopEnter, exit = MotionSpecs.PopExit) {
                        Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreateFolderSheetContent(onCreate: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Text("New Folder", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(14.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Folder name") },
        singleLine = true,
        shape = RoundedCornerShape(ExpressiveRadius.InnerContainer),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        BouncyButton(onClick = { onCreate(name) }, enabled = name.isNotBlank(), leadingIcon = Icons.Rounded.CreateNewFolder, text = "Create", modifier = Modifier.weight(1f))
    }
}

@Composable
private fun RenameSheetContent(file: FileItem, onRename: (String) -> Unit, onCancel: () -> Unit) {
    var name by remember(file.path) { mutableStateOf(file.name) }
    Text("Rename Item", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(14.dp))
    OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("Name") },
        singleLine = true,
        shape = RoundedCornerShape(ExpressiveRadius.InnerContainer),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        BouncyButton(onClick = { onRename(name) }, enabled = name.isNotBlank(), leadingIcon = Icons.Rounded.Edit, text = "Save", modifier = Modifier.weight(1f))
    }
}

@Composable
private fun CompressArchiveSheetContent(items: List<FileItem>, onCompress: (String) -> Unit, onCancel: () -> Unit) {
    var archiveName by remember { mutableStateOf("aerofiles_bundle.zip") }
    Text("Create ZIP (${items.size} item${if (items.size == 1) "" else "s"})", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(14.dp))
    OutlinedTextField(
        value = archiveName,
        onValueChange = { archiveName = it },
        label = { Text("Archive file name") },
        singleLine = true,
        shape = RoundedCornerShape(ExpressiveRadius.InnerContainer),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        BouncyButton(onClick = { onCompress(archiveName) }, leadingIcon = Icons.Rounded.FolderZip, text = "Compress", modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ColorTagPickerSheetContent(count: Int, onSelectTag: (ColorTag?) -> Unit) {
    Text("Color Tag ($count item${if (count == 1) "" else "s"})", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(14.dp))
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ColorTag.entries.forEach { tag ->
            val c = Color(tag.colorHex)
            Surface(
                shape = RoundedCornerShape(ExpressiveRadius.InnerContainer),
                color = c.copy(alpha = 0.14f),
                modifier = Modifier
                    .fillMaxWidth()
                    .bouncyClick(pressedScale = 0.97f) { onSelectTag(tag) }
            ) {
                Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(modifier = Modifier.size(16.dp).clip(CircleShape).background(c))
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(tag.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        BouncyButton(
            onClick = { onSelectTag(null) },
            text = "Clear Tag",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
