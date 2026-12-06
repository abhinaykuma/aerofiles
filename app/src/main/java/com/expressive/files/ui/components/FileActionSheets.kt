package com.expressive.files.ui.components

import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.BuildConfig
import com.expressive.files.data.ActiveSheet
import com.expressive.files.data.AppUpdateUiState
import com.expressive.files.data.BurstPhotoGroup
import com.expressive.files.data.ColorTag
import com.expressive.files.data.DuplicateGroup
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.ImageEditMode
import com.expressive.files.data.formatFileSize
import com.expressive.files.data.ImageOutputFormat
import com.expressive.files.data.ImageProcessor
import com.expressive.files.data.InstalledAppInfo
import com.expressive.files.data.JanitorActionType
import com.expressive.files.data.JanitorRule
import com.expressive.files.data.JanitorTriggerType
import com.expressive.files.data.NetworkConnectionConfig
import com.expressive.files.data.NetworkProtocol
import com.expressive.files.data.NetworkRepository
import com.expressive.files.data.RemoteEntry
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileActionSheets(
    activeSheet: ActiveSheet,
    currentSortOrder: SortOrder,
    currentPath: String,
    duplicateGroups: List<DuplicateGroup>,
    burstGroups: List<BurstPhotoGroup>,
    installedApps: List<InstalledAppInfo>,
    recentImages: List<FileItem>,
    wifiServerRunning: Boolean,
    wifiServerUrl: String,
    updateState: AppUpdateUiState,
    vaultSettings: VaultSecuritySettings,
    onDismiss: () -> Unit,
    onRequestAllFilesAccess: () -> Unit,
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
    onTrashBurstPhotos: (List<String>) -> Unit,
    onBatchRename: (List<Pair<String, String>>) -> Unit,
    onExportApk: (InstalledAppInfo) -> Unit,
    onInstallApk: (InstalledAppInfo) -> Unit,
    onToggleWifiServer: () -> Unit,
    onSaveJanitorRule: (JanitorRule) -> Unit,
    onStartAppUpdate: () -> Unit,
    onDismissUpdate: () -> Unit,
    onSaveVaultSetup: (VaultAuthType, String?, Boolean, Boolean, Boolean) -> Unit,
    onVerifyVaultCredential: (String) -> Boolean,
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
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
                .bouncyContentSize()
        ) {
            when (activeSheet) {
                is ActiveSheet.PermissionOnboarding -> PermissionSheetContent(
                    onGrant = {
                        onDismiss()
                        onRequestAllFilesAccess()
                    },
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

                is ActiveSheet.ApkInspector -> ApkInspectorSheetContent(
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
                    onToggle = onToggleWifiServer
                )

                is ActiveSheet.JanitorRuleEditor -> JanitorRuleEditorSheetContent(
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

                is ActiveSheet.BurstCleaner -> BurstCleanerSheetContent(
                    groups = burstGroups,
                    onTrashPaths = onTrashBurstPhotos,
                    onClose = onDismiss
                )

                is ActiveSheet.AppUpdate -> AppUpdateSheetContent(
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
private fun PermissionSheetContent(onGrant: () -> Unit, onDismiss: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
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
        Text("Enable All Files Access", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Required on Android 11+ to browse directories, search inside PDFs, run automation rules, and manage documents/archives.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(18.dp))
        BouncyButton(onClick = onGrant, leadingIcon = Icons.Rounded.FolderOpen, text = "Open Storage Settings", modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(8.dp))
        BouncyButton(
            onClick = onDismiss,
            text = "Later",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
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
        BouncyIconButton(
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
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = onOpenBuiltIn, leadingIcon = Icons.Rounded.Visibility, text = "Open Viewer", modifier = Modifier.weight(1f))
            BouncyButton(
                onClick = onOpenExternal,
                leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew,
                text = if (file.category == FileCategory.APKS) "Install APK" else "Open With…",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f)
            )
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
                    leadingIcon = Icons.Rounded.Label,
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

@Composable
private fun ImageToolsSheetContent(
    files: List<FileItem>,
    onDone: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    val first = files.firstOrNull() ?: return
    var selectedFormat by remember { mutableStateOf(ImageOutputFormat.WEBP) }
    var maxDimension by remember { mutableIntStateOf(1600) }
    var squareCrop by remember { mutableStateOf(false) }
    var watermark by remember { mutableStateOf("") }
    var batchPrefix by remember { mutableStateOf("Photo") }

    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Image Studio (${files.size} selected)", style = MaterialTheme.typography.titleLarge)

        BouncyButton(
            onClick = {
                scope.launch {
                    var ok = 0
                    files.forEach { f ->
                        if (ImageProcessor.stripExifMetadata(f.path).isSuccess) ok++
                    }
                    onDone("Stripped EXIF/GPS metadata from $ok image(s)")
                }
            },
            text = "Strip EXIF & GPS Location",
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier.fillMaxWidth()
        )

        Text("Convert & Export (${first.name})", style = MaterialTheme.typography.titleSmall)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ImageOutputFormat.entries) { fmt ->
                BouncyFilterChip(selected = selectedFormat == fmt, onClick = { selectedFormat = fmt }, label = fmt.name)
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(0 to "Original", 2048 to "2048px", 1080 to "1080px", 512 to "512px")) { (dim, lbl) ->
                BouncyFilterChip(selected = maxDimension == dim, onClick = { maxDimension = dim }, label = lbl)
            }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .bouncyClick { squareCrop = !squareCrop }
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("1:1 Square Center Crop", style = MaterialTheme.typography.titleSmall)
            BouncySwitch(checked = squareCrop, onCheckedChange = { squareCrop = it })
        }
        OutlinedTextField(
            value = watermark,
            onValueChange = { watermark = it },
            label = { Text("Watermark text (optional)") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        BouncyButton(
            onClick = {
                scope.launch {
                    ImageProcessor.processAndSave(first.path, maxDimension, squareCrop, selectedFormat, watermark)
                        .onSuccess { out -> onDone("Saved ${out.name}") }
                        .onFailure { err -> onDone("Image failed: ${err.message}") }
                }
            },
            text = "Export Processed ${selectedFormat.name}",
            modifier = Modifier.fillMaxWidth()
        )

        if (files.size > 1) {
            OutlinedTextField(
                value = batchPrefix,
                onValueChange = { batchPrefix = it },
                label = { Text("Batch rename pattern prefix") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth()
            )
            BouncyButton(
                onClick = {
                    scope.launch {
                        ImageProcessor.batchPatternRename(files.map { it.path }, batchPrefix)
                            .onSuccess { n -> onDone("Renamed $n files as ${batchPrefix}_1…") }
                    }
                },
                text = "Batch Rename ${files.size} Files",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun AutoOrganizeSheetContent(defaultPath: String, onRun: (String) -> Unit, onCancel: () -> Unit) {
    var folderPath by remember { mutableStateOf(defaultPath) }
    Text("Auto-Organize Folder", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        "Sorts loose files into PDFs/, Presentations/, Documents/, Spreadsheets/, Ebooks/, Installers/, Archives/, Images/, Videos/, and Audio/.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(14.dp))
    OutlinedTextField(
        value = folderPath,
        onValueChange = { folderPath = it },
        label = { Text("Target folder path") },
        singleLine = true,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth()
    )
    Spacer(modifier = Modifier.height(16.dp))
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        BouncyButton(onClick = { onRun(folderPath) }, leadingIcon = Icons.Rounded.AutoFixHigh, text = "Organize Now", modifier = Modifier.weight(1f))
    }
}

@Composable
private fun DuplicateFinderSheetContent(
    groups: List<DuplicateGroup>,
    onDeleteCopies: (List<String>) -> Unit,
    onClose: () -> Unit
) {
    Text("Exact SHA-256 Duplicates (${groups.size} groups)", style = MaterialTheme.typography.titleLarge)
    Spacer(modifier = Modifier.height(10.dp))
    if (groups.isEmpty()) {
        Text("No exact duplicate files found on storage.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(14.dp))
        BouncyButton(onClick = onClose, text = "Done", modifier = Modifier.fillMaxWidth())
    } else {
        LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(groups, key = { it.sha256 }) { grp ->
                Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("${grp.files.firstOrNull()?.name ?: "Duplicate"} • ${grp.sizeLabel} each", style = MaterialTheme.typography.titleSmall)
                        Text("${grp.files.size} identical copies (SHA-256 ${grp.sha256.take(12)}…)", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(modifier = Modifier.height(8.dp))
                        BouncyButton(
                            onClick = { onDeleteCopies(grp.files.drop(1).map { it.path }) },
                            text = "Keep 1, Trash ${grp.files.size - 1} Copy",
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ApkInspectorSheetContent(
    apps: List<InstalledAppInfo>,
    onExportApk: (InstalledAppInfo) -> Unit,
    onInstallApk: (InstalledAppInfo) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var inspected by remember { mutableStateOf<InstalledAppInfo?>(null) }

    val inspectedApp = inspected
    if (inspectedApp != null) {
        val app = inspectedApp
        Text(app.appName, style = MaterialTheme.typography.titleLarge)
        Text("${app.packageName} • v${app.versionName} (${app.versionCode})", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(modifier = Modifier.height(10.dp))
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("APK Size: ${app.apkSizeLabel}", style = MaterialTheme.typography.bodyMedium)
                Text("Signer SHA-256: ${app.signingSha256}", style = MaterialTheme.typography.bodyMedium)
                Text("Permissions (${app.permissions.size}): ${app.permissions.take(6).joinToString { it.substringAfterLast('.') }}", style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = { onExportApk(app) }, leadingIcon = Icons.Rounded.Download, text = "Export APK", modifier = Modifier.weight(1f))
            BouncyButton(onClick = { onInstallApk(app) }, leadingIcon = Icons.Rounded.Android, text = "Reinstall", containerColor = MaterialTheme.colorScheme.secondaryContainer, contentColor = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.weight(1f))
        }
        Spacer(modifier = Modifier.height(8.dp))
        BouncyButton(onClick = { inspected = null }, text = "Back to App List", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.fillMaxWidth())
    } else {
        Text("APK Inspector & Extractor (${apps.size})", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(10.dp))
        OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Filter installed apps") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        Spacer(modifier = Modifier.height(10.dp))
        val filtered = apps.filter { query.isBlank() || it.appName.contains(query, true) || it.packageName.contains(query, true) }
        LazyColumn(modifier = Modifier.heightIn(max = 360.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(filtered, key = { it.packageName }) { app ->
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().bouncyClick(pressedScale = 0.97f) { inspected = app }
                ) {
                    Row(modifier = Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Android, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${app.packageName} • ${app.apkSizeLabel}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NetworkBrowserSheetContent(onDownloaded: (String) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { NetworkRepository(context) }
    var saved by remember { mutableStateOf<List<NetworkConnectionConfig>>(emptyList()) }
    LaunchedEffect(repo) {
        saved = withContext(Dispatchers.IO) { repo.loadSavedConnections() }
    }
    var protocol by remember { mutableStateOf(NetworkProtocol.SMB) }
    var name by remember { mutableStateOf("Studio NAS") }
    var host by remember { mutableStateOf("192.168.1.20") }
    var portText by remember { mutableStateOf("445") }
    var sharePath by remember { mutableStateOf("Shared") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var activeConfig by remember { mutableStateOf<NetworkConnectionConfig?>(null) }
    var remoteEntries by remember { mutableStateOf<List<RemoteEntry>>(emptyList()) }
    var currentSubPath by remember { mutableStateOf("") }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    val active = activeConfig
    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SMB / FTP / WebDAV Clients", style = MaterialTheme.typography.titleLarge)
        if (active == null) {
            if (saved.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(saved, key = { it.id }) { cfg ->
                        BouncyFilterChip(
                            selected = false,
                            onClick = {
                                activeConfig = cfg
                                currentSubPath = ""
                                scope.launch {
                                    val pwd = withContext(Dispatchers.IO) { repo.getPassword(cfg.id) }
                                    repo.listRemoteDirectory(cfg, pwd, "")
                                        .onSuccess { remoteEntries = it; statusMsg = null }
                                        .onFailure { statusMsg = "Connect failed: ${it.message}" }
                                }
                            },
                            label = "${cfg.name} (${cfg.protocol})",
                            leadingIcon = Icons.Rounded.Lan
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                NetworkProtocol.entries.forEach { p ->
                    BouncyFilterChip(
                        selected = protocol == p,
                        onClick = {
                            protocol = p
                            portText = when (p) {
                                NetworkProtocol.SMB -> "445"
                                NetworkProtocol.FTP -> "21"
                                NetworkProtocol.WEBDAV -> "443"
                            }
                        },
                        label = p.label
                    )
                }
            }
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display name") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("Host / IP") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(2f))
                OutlinedTextField(value = portText, onValueChange = { portText = it }, label = { Text("Port") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
            }
            OutlinedTextField(value = sharePath, onValueChange = { sharePath = it }, label = { Text("Share / Base path") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
                OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
            }
            BouncyButton(
                onClick = {
                    val cfg = NetworkConnectionConfig(
                        id = UUID.randomUUID().toString().take(8),
                        name = name.ifBlank { host },
                        protocol = protocol.name,
                        host = host.trim(),
                        port = portText.toIntOrNull() ?: 445,
                        shareOrBasePath = sharePath.trim(),
                        username = username.trim()
                    )
                    activeConfig = cfg
                    currentSubPath = ""
                    scope.launch {
                        val updatedSaved = withContext(Dispatchers.IO) {
                            repo.saveConnection(cfg, password)
                            repo.loadSavedConnections()
                        }
                        saved = updatedSaved
                        repo.listRemoteDirectory(cfg, password, "")
                            .onSuccess { remoteEntries = it; statusMsg = null }
                            .onFailure { statusMsg = "Connection error: ${it.message}" }
                    }
                },
                leadingIcon = Icons.Rounded.Lan,
                text = "Save & Connect (Encrypted)",
                modifier = Modifier.fillMaxWidth()
            )
            statusMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
        } else {
            val cfg = active
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${cfg.name} / $currentSubPath", style = MaterialTheme.typography.titleSmall)
                BouncyButton(onClick = { activeConfig = null; remoteEntries = emptyList() }, text = "Disconnect", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface)
            }
            statusMsg?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium) }
            remoteEntries.take(25).forEach { entry ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    modifier = Modifier.fillMaxWidth().bouncyClick {
                        scope.launch {
                            val pwd = withContext(Dispatchers.IO) { repo.getPassword(cfg.id) }
                            if (entry.isDirectory) {
                                currentSubPath = entry.remotePath
                                repo.listRemoteDirectory(cfg, pwd, entry.remotePath)
                                    .onSuccess { remoteEntries = it }
                                    .onFailure { statusMsg = it.message }
                            } else {
                                val dl = withContext(Dispatchers.IO) {
                                    android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                                }
                                repo.downloadRemoteFile(cfg, pwd, entry.remotePath, entry.name, dl)
                                    .onSuccess { onDownloaded("Downloaded ${it.name} to Downloads") }
                                    .onFailure { statusMsg = "Download failed: ${it.message}" }
                            }
                        }
                    }
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(if (entry.isDirectory) Icons.Rounded.Folder else Icons.Rounded.Download, contentDescription = null)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(entry.name, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.sizeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

@Composable
private fun WifiTransferSheetContent(running: Boolean, url: String, onToggle: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier.size(58.dp).clip(CircleShape).background(if (running) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.Wifi, contentDescription = null)
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text("Manage on PC (Wi-Fi Web Server)", style = MaterialTheme.typography.titleLarge)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = if (running) "Open this address in any PC browser on the same Wi-Fi:\n$url" else "Host a local NanoHTTPD web server to upload, download, and browse phone files from your PC.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(16.dp))
        BouncyButton(
            onClick = onToggle,
            leadingIcon = Icons.Rounded.Wifi,
            text = if (running) "Stop Wi-Fi Server" else "Start Wi-Fi Server",
            containerColor = if (running) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primary,
            contentColor = if (running) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JanitorRuleEditorSheetContent(
    existing: JanitorRule?,
    defaultSource: String,
    onSave: (JanitorRule) -> Unit,
    onCancel: () -> Unit
) {
    var name by remember { mutableStateOf(existing?.name ?: "Custom Rule") }
    var triggerType by remember { mutableStateOf(existing?.triggerType ?: JanitorTriggerType.ON_FILE_CREATED) }
    var source by remember { mutableStateOf(existing?.sourceFolderPath ?: defaultSource) }
    var extensionsText by remember { mutableStateOf(existing?.extensions?.joinToString(", ") ?: "pdf, docx, apk") }
    var prefix by remember { mutableStateOf(existing?.namePrefixFilter ?: "") }
    var minAgeText by remember { mutableStateOf((existing?.minAgeDays ?: 0).toString()) }
    var actionType by remember { mutableStateOf(existing?.actionType ?: JanitorActionType.MOVE_TO_FOLDER) }
    var dest by remember {
        mutableStateOf(
            existing?.destinationFolderPath?.ifBlank { "${File(defaultSource).parent ?: defaultSource}/Organized" }
                ?: "${File(defaultSource).parent ?: defaultSource}/Organized"
        )
    }

    val needsDestFolder = actionType in setOf(
        JanitorActionType.MOVE_TO_FOLDER,
        JanitorActionType.COPY_TO_FOLDER,
        JanitorActionType.EXTRACT_ZIP,
        JanitorActionType.COMPRESS_WEBP
    )

    Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(if (existing == null) "New Automation Rule" else "Edit Automation Rule", style = MaterialTheme.typography.titleLarge)
        OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule name") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())

        Text("Trigger Schedule", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JanitorTriggerType.entries.forEach { trig ->
                BouncyFilterChip(selected = triggerType == trig, onClick = { triggerType = trig }, label = trig.label)
            }
        }

        OutlinedTextField(value = source, onValueChange = { source = it }, label = { Text("Watched folder path") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = extensionsText, onValueChange = { extensionsText = it }, label = { Text("Extensions (blank = all files)") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = prefix, onValueChange = { prefix = it }, label = { Text("Prefix filter") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1.5f))
            OutlinedTextField(value = minAgeText, onValueChange = { minAgeText = it }, label = { Text("Min age (days)") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.weight(1f))
        }

        Text("Automation Action", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            JanitorActionType.entries.forEach { act ->
                BouncyFilterChip(selected = actionType == act, onClick = { actionType = act }, label = act.label)
            }
        }
        if (needsDestFolder) {
            OutlinedTextField(value = dest, onValueChange = { dest = it }, label = { Text("Destination folder path") }, singleLine = true, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth())
        } else if (actionType == JanitorActionType.UPLOAD_TO_DRIVE) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                    text = "Automatically detects new files in the watched folder and prepares a 1-tap Google Drive upload.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(onClick = onCancel, text = "Cancel", containerColor = MaterialTheme.colorScheme.surfaceContainerHigh, contentColor = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
            BouncyButton(
                onClick = {
                    val rule = JanitorRule(
                        id = existing?.id ?: "rule_${UUID.randomUUID().toString().take(8)}",
                        name = name.trim().ifBlank { "Automation Rule" },
                        isEnabled = existing?.isEnabled ?: false,
                        triggerType = triggerType,
                        sourceFolderPath = source.trim(),
                        extensions = extensionsText.split(',').map { it.trim().lowercase().removePrefix(".") }.filter { it.isNotBlank() },
                        namePrefixFilter = prefix.trim(),
                        actionType = actionType,
                        destinationFolderPath = if (needsDestFolder) dest.trim() else "",
                        minAgeDays = minAgeText.toIntOrNull()?.coerceAtLeast(0) ?: 0,
                        lastRunTimestamp = existing?.lastRunTimestamp ?: 0L,
                        lastMovedCount = existing?.lastMovedCount ?: 0
                    )
                    onSave(rule)
                },
                text = "Save Rule",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BatchPatternRenameSheetContent(
    items: List<FileItem>,
    onApply: (List<Pair<String, String>>) -> Unit,
    onCancel: () -> Unit
) {
    var template by remember { mutableStateOf("{Name}_{Counter:001}.{ext}") }
    var findText by remember { mutableStateOf("") }
    var replaceText by remember { mutableStateOf("") }
    var startIndex by remember { mutableIntStateOf(1) }
    var padDigits by remember { mutableIntStateOf(3) }

    val resolutionByPath = remember { mutableStateMapOf<String, String>() }
    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd", Locale.US) }

    LaunchedEffect(items) {
        withContext(Dispatchers.IO) {
            items.forEach { file ->
                if (file.isDirectory || resolutionByPath.containsKey(file.path)) return@forEach
                val resLabel = when (file.category) {
                    FileCategory.IMAGES -> runCatching {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(file.path, opts)
                        if (opts.outWidth > 0 && opts.outHeight > 0) "${opts.outWidth}x${opts.outHeight}" else ""
                    }.getOrDefault("")
                    FileCategory.VIDEOS -> runCatching {
                        val mmr = MediaMetadataRetriever()
                        try {
                            mmr.setDataSource(file.path)
                            val w = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                            val h = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                            if (w > 0 && h > 0) "${w}x${h}" else ""
                        } finally {
                            mmr.release()
                        }
                    }.getOrDefault("")
                    else -> ""
                }
                if (resLabel.isNotEmpty()) {
                    resolutionByPath[file.path] = resLabel
                }
            }
        }
    }

    val counterFormatRegex = remember { Regex("\\{Counter:(0+)\\}", RegexOption.IGNORE_CASE) }

    val previewRenames = remember(items, template, findText, replaceText, startIndex, padDigits, resolutionByPath.size) {
        items.mapIndexed { idx, file ->
            val rawName = if (file.isDirectory) file.name else file.name.substringBeforeLast('.', file.name)
            val ext = if (file.isDirectory) "" else file.extension
            val cleanBase = if (findText.isNotEmpty()) rawName.replace(findText, replaceText) else rawName
            val num = startIndex + idx
            val paddedIndex = num.toString().padStart(padDigits.coerceIn(1, 5), '0')
            val dateStr = dateFormatter.format(Date(file.modifiedMillis))
            val folderName = File(file.parentPath).name.ifBlank { "Files" }
            val resTag = resolutionByPath[file.path].orEmpty()

            var formatted = counterFormatRegex.replace(template) { m ->
                num.toString().padStart(m.groupValues[1].length.coerceIn(1, 6), '0')
            }
            formatted = formatted
                .replace("{Name}", cleanBase, ignoreCase = true)
                .replace("{Counter}", paddedIndex, ignoreCase = true)
                .replace("{index}", paddedIndex, ignoreCase = true)
                .replace("{Date}", dateStr, ignoreCase = true)
                .replace("{Folder}", folderName, ignoreCase = true)
                .replace("{Res}", resTag, ignoreCase = true)
                .replace("{ext}", ext, ignoreCase = true)
                .replace("..", ".")
                .replace("__", "_")
                .trim(' ', '_', '-', '.')
            if (formatted.isBlank()) formatted = file.name
            file to formatted
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Batch Rename (${items.size})", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "Tokens: {Name}, {Date}, {Counter:001}, {Folder}, {Res}, {ext}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            value = template,
            onValueChange = { template = it },
            label = { Text("Pattern template") },
            singleLine = true,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = findText,
                onValueChange = { findText = it },
                label = { Text("Find") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
            OutlinedTextField(
                value = replaceText,
                onValueChange = { replaceText = it },
                label = { Text("Replace") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.weight(1f)
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Start:", style = MaterialTheme.typography.labelLarge)
            listOf(1, 10, 100).forEach { start ->
                BouncyFilterChip(selected = startIndex == start, onClick = { startIndex = start }, label = "$start")
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text("Pad:", style = MaterialTheme.typography.labelLarge)
            listOf(1, 2, 3).forEach { p ->
                BouncyFilterChip(selected = padDigits == p, onClick = { padDigits = p }, label = "${p}d")
            }
        }
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(previewRenames.take(15), key = { it.first.path }) { (file, newName) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text("  →  ", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    Text(
                        text = newName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(
                onClick = onCancel,
                text = "Cancel",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = { onApply(previewRenames.map { it.first.path to it.second }) },
                leadingIcon = Icons.Rounded.Edit,
                text = "Rename All",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun BurstCleanerSheetContent(
    groups: List<BurstPhotoGroup>,
    onTrashPaths: (List<String>) -> Unit,
    onClose: () -> Unit
) {
    val totalReclaimable = remember(groups) { groups.sumOf { it.reclaimableBytes } }
    val allRedundant = remember(groups) {
        groups.flatMap { grp -> grp.photos.filter { it.path != grp.bestPath }.map { it.path } }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.tertiaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = MaterialTheme.colorScheme.onTertiaryContainer)
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("Perceptual Burst-Shot Cleaner", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = if (groups.isEmpty()) "No near-identical burst photos detected"
                    else "${groups.size} cluster(s) • ${formatFileSize(totalReclaimable)} reclaimable",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (groups.isNotEmpty()) {
            BouncyButton(
                onClick = { onTrashPaths(allRedundant) },
                leadingIcon = Icons.Rounded.DeleteOutline,
                text = "Trash All ${allRedundant.size} Extra Shots (${formatFileSize(totalReclaimable)})",
                modifier = Modifier.fillMaxWidth()
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(groups, key = { it.id }) { grp ->
                    val extras = grp.photos.filter { it.path != grp.bestPath }
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${grp.photos.size} similar shots • Save ${grp.reclaimableLabel}",
                                    style = MaterialTheme.typography.titleSmall
                                )
                                BouncyButton(
                                    onClick = { onTrashPaths(extras.map { it.path }) },
                                    text = "Clean (${extras.size})",
                                    containerColor = MaterialTheme.colorScheme.errorContainer,
                                    contentColor = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(grp.photos, key = { it.path }) { photo ->
                                    val isBest = photo.path == grp.bestPath
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier
                                            .width(84.dp)
                                            .clip(RoundedCornerShape(14.dp))
                                            .then(
                                                if (isBest) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(14.dp))
                                                else Modifier
                                            )
                                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                            .padding(6.dp)
                                    ) {
                                        FileThumbnailBox(file = photo, size = 64.dp, decodeSizePx = 160)
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = if (isBest) "Best" else photo.formattedSize,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isBest) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        BouncyButton(
            onClick = onClose,
            text = "Done",
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun AppUpdateSheetContent(
    updateState: AppUpdateUiState,
    onUpdateNow: () -> Unit,
    onLater: () -> Unit
) {
    val info = updateState.availableUpdate ?: return
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.SystemUpdate,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text("AeroFiles Update Ready", style = MaterialTheme.typography.titleLarge)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = info.versionTag,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = "Current v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 220.dp)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp)
            ) {
                Text("What's New", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = info.changelog,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (updateState.isDownloading || updateState.downloadedApkPath != null) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                BouncyProgressBar(
                    fraction = updateState.downloadProgress.coerceIn(0f, 1f),
                    color = MaterialTheme.colorScheme.primary
                )
                val pct = (updateState.downloadProgress * 100f).toInt().coerceIn(0, 100)
                val progressText = if (updateState.downloadedApkPath != null && !updateState.isDownloading) {
                    "Downloaded (${formatFileSize(updateState.downloadedBytes)}) • Ready to install"
                } else {
                    "Downloading ${info.assetName} • $pct% (${formatFileSize(updateState.downloadedBytes)})"
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        updateState.errorMessage?.let { err ->
            Text(
                text = err,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error
            )
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            BouncyButton(
                onClick = onLater,
                enabled = !updateState.isDownloading,
                text = "Later",
                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            BouncyButton(
                onClick = onUpdateNow,
                enabled = !updateState.isDownloading,
                leadingIcon = Icons.Rounded.SystemUpdate,
                text = when {
                    updateState.isDownloading -> "Downloading…"
                    updateState.downloadedApkPath != null -> "Install Now"
                    updateState.errorMessage != null -> "Retry Download"
                    else -> "Update Now"
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
