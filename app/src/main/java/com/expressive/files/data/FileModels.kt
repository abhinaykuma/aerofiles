package com.expressive.files.data

import androidx.compose.runtime.Immutable
import com.expressive.files.ui.screens.DocsToolEntry
import com.expressive.files.ui.theme.ThemeMode
import kotlinx.serialization.Serializable
import java.util.Locale

enum class AppDestination(val label: String) {
    HOME("Overview"),
    BROWSE("Files"),
    TOOLS("Tools")
}

@Serializable
enum class StorageVolumeKind(val label: String) {
    INTERNAL("Internal"),
    REMOVABLE("Removable"),
    VAULT("Vault"),
    TRASH("Bin")
}

@Serializable
@Immutable
data class StorageVolumeInfo(
    val id: String,
    val label: String,
    val kind: StorageVolumeKind,
    val rootPath: String,
    val totalBytes: Long,
    val usedBytes: Long,
    val freeBytes: Long,
    val usedLabel: String,
    val totalLabel: String,
    val freeLabel: String,
    val itemCount: Int = 0
)

@Serializable
@Immutable
data class BreadcrumbItem(
    val path: String,
    val label: String
)

@Serializable
enum class FileCategory(val label: String) {
    ALL("All"),
    IMAGES("Images"),
    VIDEOS("Videos"),
    AUDIO("Audio"),
    DOCUMENTS("Documents"),
    PDFS("PDFs"),
    WORD("Word"),
    PPT("PPT"),
    EXCEL("Excel"),
    EBOOKS("Ebooks"),
    APKS("APKs"),
    ARCHIVES("Archives"),
    DOWNLOADS("Downloads"),
    RECENTS("Recents"),
    BOOKMARKS("Bookmarks")
}

enum class SortOrder(val label: String) {
    NAME_ASC("Name (A–Z)"),
    SIZE_DESC("Largest first"),
    DATE_DESC("Recently modified"),
    TYPE("File type")
}

@Serializable
enum class ColorTag(val label: String, val colorHex: Long) {
    RED("Urgent", 0xFFE53935),
    ORANGE("Work", 0xFFFB8C00),
    YELLOW("Review", 0xFFFDD835),
    GREEN("Personal", 0xFF43A047),
    BLUE("Study", 0xFF1E88E5),
    PURPLE("Archive", 0xFF8E24AA)
}

@Serializable
@Immutable
data class CategoryBucket(
    val category: FileCategory,
    val label: String,
    val totalBytes: Long,
    val sizeLabel: String,
    val itemCount: Int
)

@Serializable
@Immutable
data class FileItem(
    val id: String,
    val name: String,
    val path: String,
    val parentPath: String,
    val volumeKind: StorageVolumeKind,
    val isDirectory: Boolean,
    val category: FileCategory,
    val extension: String,
    val mimeCategory: String,
    val sizeBytes: Long,
    val formattedSize: String,
    val modifiedMillis: Long,
    val formattedDate: String,
    val mimeType: String,
    val childCount: Int = 0,
    val contentUri: String? = null,
    val thumbnailUri: String? = null,
    val durationLabel: String? = null,
    val durationMs: Long = 0L,
    val artist: String? = null,
    val album: String? = null,
    val isBookmarked: Boolean = false,
    val isEncrypted: Boolean = false,
    val previewPath: String? = null,
    val colorTag: ColorTag? = null,
    val matchedSnippet: String? = null
) {
    val sizeLabel: String get() = formattedSize
    val modifiedLabel: String get() = formattedDate
}

@Immutable
data class DuplicateGroup(
    val sha256: String,
    val sizeBytes: Long,
    val sizeLabel: String,
    val files: List<FileItem>
)

@Immutable
data class CleanupSuggestion(
    val id: String,
    val title: String,
    val subtitle: String,
    val sizeBytes: Long,
    val sizeLabel: String,
    val filePaths: List<String>,
    val selected: Boolean = true
)

@Immutable
data class MessagingClutterItem(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val sizeLabel: String,
    val modifiedLabel: String
)

@Immutable
data class MessagingClutterGroup(
    val id: String,
    val appName: String,
    val bucketTitle: String,
    val folderPath: String,
    val folderPaths: List<String> = emptyList(),
    val totalBytes: Long,
    val sizeLabel: String,
    val itemCount: Int,
    val items: List<MessagingClutterItem>,
    val scannedPaths: List<String> = items.map { it.path },
    val selected: Boolean = true
)

@Immutable
data class InstalledAppInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val apkPath: String,
    val apkSizeBytes: Long,
    val apkSizeLabel: String,
    val permissions: List<String>,
    val signingSha256: String,
    val isSystemApp: Boolean
)

enum class NetworkProtocol(val label: String) {
    SMB("SMB 2/3"),
    FTP("FTP"),
    WEBDAV("WebDAV")
}

@Serializable
@Immutable
data class NetworkConnectionConfig(
    val id: String,
    val name: String,
    val protocol: String,
    val host: String,
    val port: Int,
    val shareOrBasePath: String,
    val username: String
)

@Immutable
data class RemoteEntry(
    val name: String,
    val remotePath: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val sizeLabel: String
)

@Serializable
enum class JanitorTriggerType(val label: String) {
    ON_FILE_CREATED("When File Appears"),
    PERIODIC_DAILY("Daily Schedule"),
    ON_WIFI_CHARGING("Wi-Fi + Charging")
}

@Serializable
enum class JanitorActionType(val label: String) {
    MOVE_TO_FOLDER("Move to Folder"),
    COPY_TO_FOLDER("Copy to Folder"),
    EXTRACT_ZIP("Extract Archive"),
    COMPRESS_WEBP("Compress to WebP"),
    LOCK_IN_VAULT("Encrypt to Vault"),
    MOVE_TO_TRASH("Move to Bin")
}

@Serializable
@Immutable
data class AutomationActionRecord(
    val sourcePath: String,
    val destinationPath: String,
    val actionType: JanitorActionType
)

@Serializable
@Immutable
data class JanitorRule(
    val id: String,
    val name: String,
    val isEnabled: Boolean = false,
    val triggerType: JanitorTriggerType = JanitorTriggerType.PERIODIC_DAILY,
    val sourceFolderPath: String,
    val extensions: List<String>,
    val namePrefixFilter: String = "",
    val filenameRegex: String = "",
    val minSizeBytes: Long = 0L,
    val checkDuplicateHash: Boolean = false,
    val actionType: JanitorActionType,
    val destinationFolderPath: String = "",
    val minAgeDays: Int = 0,
    val lastRunTimestamp: Long = 0L,
    val lastMovedCount: Int = 0
)

@Serializable
@Immutable
data class JanitorLogEntry(
    val timestampMillis: Long,
    val timestampLabel: String,
    val ruleName: String,
    val movedCount: Int,
    val summary: String,
    val actionRecords: List<AutomationActionRecord> = emptyList(),
    val undone: Boolean = false
)

@Serializable
enum class HomeSection(val label: String) {
    SPACE_ANALYZER("Space Analyzer"),
    VOLUMES("Storage Volumes"),
    CATEGORIES("Categories"),
    RECENT_FILES("Recent Files")
}

@Serializable
data class TrashMetadata(
    val trashPath: String,
    val originalPath: String,
    val originalName: String,
    val deletedAtMillis: Long,
    val sizeBytes: Long
)

enum class AccentPreset(val label: String, val seedHex: Long) {
    EXPRESSIVE_BLUE("Cobalt Blue", 0xFF1E5DF8),
    ROYAL_VIOLET("Royal Violet", 0xFF6750A4),
    EMERALD_MINT("Emerald Mint", 0xFF0E7C66),
    CORAL_ROSE("Coral Rose", 0xFFD83B5E),
    AMBER_GOLD("Amber Gold", 0xFFC77700)
}

enum class UiDensity(val label: String) {
    COMPACT("Compact"),
    STANDARD("Balanced"),
    COMFORTABLE("Cozy")
}

enum class MotionFeel(val label: String) {
    SNAPPY("Snappy"),
    EXPRESSIVE("Expressive"),
    GENTLE("Gentle")
}

@Immutable
data class AppearanceSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val amoledBlack: Boolean = false,
    val dynamicColor: Boolean = true,
    val accentPreset: AccentPreset = AccentPreset.ROYAL_VIOLET,
    val cornerRadiusDp: Float = 26f,
    val navBarFloating: Boolean = true,
    val showNavBarLabels: Boolean = true,
    val uiDensity: UiDensity = UiDensity.STANDARD,
    val startInFiles: Boolean = false,
    val motionFeel: MotionFeel = MotionFeel.EXPRESSIVE,
    val gridColumns: Int = 2,
    val showFileExtensions: Boolean = true,
    val showHiddenFiles: Boolean = false
)

enum class ClipboardMode { COPY, MOVE }

@Serializable
@Immutable
data class FileClipboard(
    val mode: ClipboardMode,
    val items: List<FileItem>
)

@Immutable
data class ArchiveEntryInfo(
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val sizeLabel: String
)

enum class TransferConflictAction {
    REPLACE,
    KEEP_BOTH,
    SKIP,
    OVERWRITE_IF_NEWER
}

@Immutable
data class TransferConflictPrompt(
    val sourceName: String,
    val destPath: String,
    val sourceSizeLabel: String,
    val destSizeLabel: String,
    val sourceNewer: Boolean
)

@Immutable
data class TransferTaskState(
    val currentFileName: String,
    val bytesCopied: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val progressFraction: Float,
    val isPaused: Boolean,
    val queuedCount: Int,
    val completedCount: Int,
    val isMove: Boolean,
    val pendingConflict: TransferConflictPrompt? = null
)

sealed interface ActiveViewer {
    data object None : ActiveViewer
    data class ImageViewer(val file: FileItem) : ActiveViewer
    data class VideoViewer(val file: FileItem) : ActiveViewer
    data class AudioViewer(val file: FileItem) : ActiveViewer
    data class PdfViewer(val file: FileItem) : ActiveViewer
    data class TextViewer(val file: FileItem, val content: String, val isTruncated: Boolean) : ActiveViewer
    data class WordViewer(val file: FileItem) : ActiveViewer
    data class PptViewer(val file: FileItem) : ActiveViewer
    data class ExcelViewer(val file: FileItem) : ActiveViewer
    data class FontPreviewer(val file: FileItem) : ActiveViewer
    data class ArchiveViewer(val file: FileItem, val entries: List<ArchiveEntryInfo>) : ActiveViewer
}

sealed interface ActiveSheet {
    data object None : ActiveSheet
    data object PermissionOnboarding : ActiveSheet
    data class FileDetails(val file: FileItem) : ActiveSheet
    data object SortOptions : ActiveSheet
    data object CreateFolder : ActiveSheet
    data class RenameItem(val file: FileItem) : ActiveSheet
    data class BatchPatternRename(val items: List<FileItem>) : ActiveSheet
    data class CompressArchive(val items: List<FileItem>) : ActiveSheet
    data class ColorTagPicker(val paths: List<String>) : ActiveSheet
    data class ImageTools(val files: List<FileItem>) : ActiveSheet
    data object AutoOrganize : ActiveSheet
    data object DuplicateFinder : ActiveSheet
    data object ApkInspector : ActiveSheet
    data object NetworkBrowser : ActiveSheet
    data object WifiTransfer : ActiveSheet
    data class AutomationRuleEditor(val existing: JanitorRule? = null) : ActiveSheet
    data object AppUpdate : ActiveSheet
    data class VaultSetup(val isChanging: Boolean = false) : ActiveSheet
    data class ImageStudioTool(val mode: ImageEditMode) : ActiveSheet
    data class DocsConverter(val preset: DocsToolEntry? = null) : ActiveSheet
    data class DocsCompressor(
        val mode: DocsCompressorMode = DocsCompressorMode.COMPRESS_SIZE,
        val initialLockUnlock: Boolean? = null
    ) : ActiveSheet
    data object ImagesToPdf : ActiveSheet
    data object HtmlToPdf : ActiveSheet
    data object SplitPdf : ActiveSheet
    data object MergePdf : ActiveSheet
    data class OcrResult(val pdfFile: FileItem, val extractedText: String) : ActiveSheet
    data object PrivacyPolicy : ActiveSheet
}

enum class DocsCompressorMode(val title: String, val subtitle: String) {
    COMPRESS_SIZE("Compress Docs", "Compress PDF, Excel & PPT to target KB"),
    PDF_PASSWORD("PDF Password", "Add or remove password protection on PDF")
}

enum class ImageEditMode(val title: String, val subtitle: String) {
    TARGET_KB("Target KB", "Shrink or enlarge the file to an exact size"),
    PIXEL_COMPRESS("Pixel Compressor", "Scale pixel resolution & compression density"),
    DIMENSION_RESIZE("Dimension Resizer", "Change exact width × height dimensions"),
    CONVERT_FORMAT("Format Converter", "Convert photos between JPG, JPEG, PNG, WEBP & BMP")
}

@Serializable
@Immutable
data class BrowserTabState(
    val id: String,
    val title: String = "Files",
    val currentVolumeId: String = "internal",
    val currentVolumeKind: StorageVolumeKind = StorageVolumeKind.INTERNAL,
    val currentPath: String = "",
    val pathBreadcrumbs: List<BreadcrumbItem> = emptyList(),
    val activeCategoryFilter: FileCategory = FileCategory.ALL,
    val directoryItems: List<FileItem> = emptyList(),
    val sortOrder: SortOrder = SortOrder.NAME_ASC,
    val searchQuery: String = ""
)

enum class VaultAuthType(val label: String) {
    NONE("Not Set"),
    PIN("PIN"),
    PASSWORD("Password"),
    PATTERN("Pattern")
}

@Immutable
data class VaultSecuritySettings(
    val lockType: VaultAuthType = VaultAuthType.NONE,
    val credentialHash: String = "",
    val salt: String = "",
    val useFingerprint: Boolean = false,
    val useFaceLock: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilEpochMs: Long = 0L,
    val elapsedDeadline: Long = 0L,
    val ready: Boolean = false,
    val recoveryRequired: Boolean = false
) {
    fun remainingMs() = (if (elapsedDeadline > 0) elapsedDeadline - android.os.SystemClock.elapsedRealtime()
        else lockoutUntilEpochMs - System.currentTimeMillis()).coerceAtLeast(0L)
    val isLockedOut get() = remainingMs() > 0
    val isConfigured: Boolean
        get() = lockType != VaultAuthType.NONE && credentialHash.isNotBlank()
}

typealias CategoryType = FileCategory

@Immutable
data class CategoryUiState(
    val isLoading: Boolean = false,
    val items: List<FileItem> = emptyList(),
    val loadedAtMillis: Long = 0L
)

@Immutable
data class AudioPlaybackState(
    val queue: List<FileItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 1L,
    val isShuffled: Boolean = false,
    val repeatMode: Int = 0,
    val isNowPlayingExpanded: Boolean = false
) {
    val currentTrack: FileItem?
        get() = queue.getOrNull(currentIndex)
}

@Immutable
enum class CleanerLoadStatus {
    IDLE,
    SCANNING,
    LOADED,
    ERROR
}

@Immutable
data class FileManagerUiState(
    val hasAllFilesAccess: Boolean = false,
    val hasMediaAccess: Boolean = false,
    val isLoading: Boolean = false,
    val isSearchingPdfContent: Boolean = false,
    val launchReady: Boolean = false,
    val currentDestination: AppDestination = AppDestination.HOME,
    val currentVolumeId: String = "internal",
    val currentVolumeKind: StorageVolumeKind = StorageVolumeKind.INTERNAL,
    val currentPath: String = "",
    val pathBreadcrumbs: List<BreadcrumbItem> = emptyList(),
    val secondaryPath: String = "",
    val isDualPane: Boolean = false,
    val isGridView: Boolean = false,
    val showHiddenFiles: Boolean = false,
    val activeCategoryFilter: FileCategory = FileCategory.ALL,
    val categoryStates: Map<FileCategory, CategoryUiState> = emptyMap(),
    val activeColorTagFilter: ColorTag? = null,
    val sortOrder: SortOrder = SortOrder.NAME_ASC,
    val searchQuery: String = "",
    val searchInsidePdfContent: Boolean = true,
    val directoryItems: List<FileItem> = emptyList(),
    val secondaryPaneItems: List<FileItem> = emptyList(),
    val recentFiles: List<FileItem> = emptyList(),
    val bookmarks: Set<String> = emptySet(),
    val colorTags: Map<String, ColorTag> = emptyMap(),
    val selectedPaths: Set<String> = emptySet(),
    val clipboard: FileClipboard? = null,
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val categoryBuckets: List<CategoryBucket> = emptyList(),
    val categoryOrder: List<FileCategory> = emptyList(),
    val homeSectionOrder: List<HomeSection> = HomeSection.entries,
    val hasBackHistory: Boolean = false,
    val cleanupSuggestions: List<CleanupSuggestion> = emptyList(),
    val cleanupScanStatus: CleanerLoadStatus = CleanerLoadStatus.IDLE,
    val cleanupScanError: String? = null,
    val duplicateGroups: List<DuplicateGroup> = emptyList(),
    val messagingCleaning: Boolean = false,
    val messagingStatus: String? = null,
    val messagingClutter: List<MessagingClutterGroup> = emptyList(),
    val messagingScanStatus: CleanerLoadStatus = CleanerLoadStatus.IDLE,
    val messagingScanError: String? = null,
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val janitorRules: List<JanitorRule> = emptyList(),
    val janitorLogs: List<JanitorLogEntry> = emptyList(),
    val transferState: TransferTaskState? = null,
    val wifiServerRunning: Boolean = false,
    val wifiServerError: String? = null,
    val wifiServerUrl: String = "",
    val isStorageCardExpanded: Boolean = false,
    val isVaultUnlocked: Boolean = false,
    val showVaultReset: Boolean = false,
    val showVaultUnlock: Boolean = false,
    val vaultSettings: VaultSecuritySettings = VaultSecuritySettings(),
    val browserTabs: List<BrowserTabState> = emptyList(),
    val activeBrowserTabIndex: Int = 0,
    val showSettings: Boolean = false,
    val showSupport: Boolean = false,
    val showAutomationOverlay: Boolean = false,
    val showGlobalSearch: Boolean = false,
    val globalSearchQuery: String = "",
    val globalSearchResults: List<FileItem> = emptyList(),
    val isGlobalSearching: Boolean = false,
    val appearance: AppearanceSettings = AppearanceSettings(),
    val activeSheet: ActiveSheet = ActiveSheet.None,
    val activeViewer: ActiveViewer = ActiveViewer.None,
    val audioState: AudioPlaybackState = AudioPlaybackState(),
    val updateState: AppUpdateUiState = AppUpdateUiState(),
    val pendingRemoval: RemovalRequest? = null,
    val binNotice: String? = null,
    val statusBanner: String? = null
) {
    val isSelectionMode: Boolean get() = selectedPaths.isNotEmpty()

    val selectedItems: List<FileItem>
        get() = directoryItems.filter { it.path in selectedPaths }

    val primaryVolume: StorageVolumeInfo?
        get() = volumes.firstOrNull { it.kind == StorageVolumeKind.INTERNAL }

    val selectedCleanupBytes: Long
        get() = cleanupSuggestions.filter { it.selected }.sumOf { it.sizeBytes }

    val selectedMessagingBytes: Long
        get() = messagingClutter.filter { it.selected }.sumOf { it.totalBytes }
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val kb = 1024.0
    val mb = kb * 1024.0
    val gb = mb * 1024.0
    return when {
        bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.US, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.US, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

val FileManagerUiState.canPasteHere: Boolean
    get() = currentVolumeKind != StorageVolumeKind.VAULT && currentVolumeKind != StorageVolumeKind.TRASH

internal fun initialDestination(startInFiles: Boolean, restored: AppDestination?): AppDestination =
    restored ?: if (startInFiles) AppDestination.BROWSE else AppDestination.HOME

internal val StorageVolumeKind.deletesPermanently: Boolean
    get() = this == StorageVolumeKind.TRASH || this == StorageVolumeKind.VAULT

data class RemovalRequest(val paths: List<String>, val kind: StorageVolumeKind, val name: String? = null) {
    val permanent: Boolean get() = kind.deletesPermanently
    val subject: String get() = name ?: if (paths.size == 1) "1 item" else "${paths.size} items"
}
