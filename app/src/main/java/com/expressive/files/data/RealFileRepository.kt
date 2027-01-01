package com.expressive.files.data

import com.expressive.files.BuildConfig

import androidx.core.net.toUri
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.first
import android.app.ActivityManager
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ComponentCallbacks2
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.expressive.files.domain.fileops.AtomicFileOperations
import com.expressive.files.ui.components.PowerPointParser
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * Production Android storage repository with:
 * - Real StorageManager removable volume detection & StatFs capacity
 * - MediaStore + filesystem 14-bucket categorization & pre-formatted IO metadata
 * - Managed Recycle Bin (.trash) with restore & permanent shred
 * - AES256-GCM EncryptedFile Private Vault
 * - PDFBox universal content indexing & search
 * - Commons-Compress archive engine (.zip, .tar, .gz, .7z)
 * - SHA-256 exact duplicate finder & Auto-Organize rules engine
 */
class RealFileRepository(
    private val context: Context,
    private val dataStore: PreferencesDataStore
) {
    private val vaultDir: File get() = File(context.filesDir, "vault").apply { mkdirs() }
    private val vaultMetaDir: File get() = File(context.filesDir, "vault_meta").apply { mkdirs() }
    private val trashDir: File
        get() = (context.getExternalFilesDir(".trash") ?: File(context.filesDir, ".trash")).apply {
            mkdirs()
        }

    private val vaultDelegate = VaultCryptoDelegate(
        context = context,
        vaultDir = { vaultDir },
        vaultMetaDir = { vaultMetaDir },
        resolveRestoreTarget = ::resolveRestoreTarget,
        scanMedia = ::scanMedia,
        sortItems = ::sortItems
    )

    private val archiveDelegate = ArchiveRepositoryDelegate(
        openStreamForPathOrUri = ::openStreamForPathOrUri,
        resolveContentDisplayName = ::resolveContentDisplayName,
        withResolvedReadablePath = { path, ext, block -> withResolvedReadablePath(path, ext, block) },
        scanMedia = ::scanMedia
    )

    private val isLowRamDevice: Boolean by lazy {
        runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            am?.isLowRamDevice == true
        }.getOrDefault(false)
    }

    private data class CachedDirectorySnapshot(
        val dirModifiedMillis: Long,
        val cachedAtMillis: Long,
        val items: List<FileItem>
    )

    // Incremental in-memory PDF/text index: path -> (lastModifiedMillis, extractedLowerText)
    private val contentIndexCache = object : android.util.LruCache<String, Pair<Long, String>>(
        if (isLowRamDevice) 3 * 1024 * 1024 else 8 * 1024 * 1024
    ) {
        override fun sizeOf(key: String, value: Pair<Long, String>) = 64 + 2 * (key.length + value.second.length)
    }

    // Bounded directory snapshot cache keyed by "$canonicalOrAbsPath|$showHiddenFiles" and costed by item count.
    // Vault listings are never stored here; writes and MediaObserver events invalidate affected paths immediately.
    private val directorySnapshotCache = object : android.util.LruCache<String, CachedDirectorySnapshot>(
        if (isLowRamDevice) 4_000 else 10_000
    ) {
        override fun sizeOf(key: String, value: CachedDirectorySnapshot): Int =
            value.items.size.coerceAtLeast(1)
    }

    // Warmed file-catalog cache to avoid redundant full MediaStore + 3500-file disk walks per keystroke
    @Volatile
    private var cachedSearchCandidates: List<FileItem> = emptyList()

    @Volatile
    private var cachedCandidatesAtMillis: Long = 0L

    private val docGroupCategories = setOf(
        FileCategory.DOCUMENTS,
        FileCategory.PDFS,
        FileCategory.WORD,
        FileCategory.PPT,
        FileCategory.EXCEL,
        FileCategory.EBOOKS
    )

    fun invalidateDirectoryCache(vararg paths: String) {
        if (paths.isEmpty()) {
            invalidateAllCaches()
            return
        }
        val prefixes = paths.filter { it.isNotBlank() }.flatMap { raw ->
            val f = File(raw)
            listOfNotNull(raw, f.parent).distinct()
        }.toSet()
        synchronized(directorySnapshotCache) {
            val snapshotKeys = directorySnapshotCache.snapshot().keys
            for (cacheKey in snapshotKeys) {
                val dirPart = cacheKey.substringBefore('|')
                if (dirPart in prefixes) {
                    directorySnapshotCache.remove(cacheKey)
                }
            }
        }
        cachedSearchCandidates = emptyList()
        cachedCandidatesAtMillis = 0L
    }

    fun invalidateAllCaches() {
        synchronized(directorySnapshotCache) {
            directorySnapshotCache.evictAll()
        }
        cachedSearchCandidates = emptyList()
        cachedCandidatesAtMillis = 0L
    }

    @Suppress("DEPRECATION")
    fun trimMemoryCaches(level: Int) {
        when {
            level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> {
                invalidateAllCaches()
                contentIndexCache.evictAll()
            }
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level == ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> {
                synchronized(directorySnapshotCache) {
                    directorySnapshotCache.trimToSize(directorySnapshotCache.maxSize() / 2)
                }
                contentIndexCache.trimToSize(contentIndexCache.maxSize() / 2)
                cachedSearchCandidates = emptyList()
                cachedCandidatesAtMillis = 0L
            }
        }
    }

    @Volatile
    private var pdfBoxInitialized = false

    private fun ensurePdfBox() {
        if (!pdfBoxInitialized) {
            synchronized(this) {
                if (!pdfBoxInitialized) {
                    runCatching { PDFBoxResourceLoader.init(context.applicationContext) }
                    pdfBoxInitialized = true
                }
            }
        }
    }

    fun hasAllFilesAccess(): Boolean = StoragePermissionHelper.hasAllFilesAccess(context)

    fun hasMediaAccess(): Boolean = StoragePermissionHelper.hasMediaAccess(context)

    fun hasAnyReadableAccess(): Boolean = StoragePermissionHelper.hasAnyReadableAccess(context)

    fun getTrashDirectory(): File = trashDir
    fun getVaultDirectory(): File = vaultDir

    suspend fun loadStorageVolumes(): List<StorageVolumeInfo> = withContext(Dispatchers.IO) {
        val volumes = mutableListOf<StorageVolumeInfo>()
        val storageManager = context.getSystemService(Context.STORAGE_SERVICE) as StorageManager

        // Internal storage (always present)
        val internalDir = Environment.getExternalStorageDirectory()
        val internalStat = runCatching { StatFs(internalDir.absolutePath) }.getOrNull()
        val intTotal = internalStat?.totalBytes ?: 0L
        val intFree = internalStat?.availableBytes ?: 0L
        val intUsed = (intTotal - intFree).coerceAtLeast(0L)
        volumes += StorageVolumeInfo(
            id = "internal",
            label = "Internal Storage",
            kind = StorageVolumeKind.INTERNAL,
            rootPath = internalDir.absolutePath,
            totalBytes = intTotal,
            usedBytes = intUsed,
            freeBytes = intFree,
            usedLabel = formatFileSize(intUsed),
            totalLabel = formatFileSize(intTotal),
            freeLabel = formatFileSize(intFree),
            itemCount = internalDir.list()?.size ?: 0
        )

        // Real removable SD Card / USB OTG volumes only when mounted
        runCatching { storageManager.storageVolumes }.getOrDefault(emptyList()).forEachIndexed { idx, vol ->
            runCatching {
                if (vol.isRemovable && vol.state == Environment.MEDIA_MOUNTED) {
                    val dir = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        vol.directory
                    } else {
                        findSecondaryVolumeFallbackDir(idx)
                    }
                    if (dir != null && dir.exists() && dir.canRead()) {
                        val stat = runCatching { StatFs(dir.absolutePath) }.getOrNull()
                        val total = stat?.totalBytes ?: 0L
                        val free = stat?.availableBytes ?: 0L
                        val used = (total - free).coerceAtLeast(0L)
                        volumes += StorageVolumeInfo(
                            id = "removable_${vol.uuid ?: idx}",
                            label = runCatching { vol.getDescription(context) }.getOrNull()
                                ?.takeIf { it.isNotBlank() } ?: "Removable Drive",
                            kind = StorageVolumeKind.REMOVABLE,
                            rootPath = dir.absolutePath,
                            totalBytes = total,
                            usedBytes = used,
                            freeBytes = free,
                            usedLabel = formatFileSize(used),
                            totalLabel = formatFileSize(total),
                            freeLabel = formatFileSize(free),
                            itemCount = runCatching { dir.list()?.size }.getOrNull() ?: 0
                        )
                    }
                }
            }
        }

        // Biometric Encrypted Vault
        val vaultFiles = vaultDir.listFiles()?.filter { it.isFile } ?: emptyList()
        val vaultBytes = vaultFiles.sumOf { it.length() }
        volumes += StorageVolumeInfo(
            id = "vault",
            label = "Vault",
            kind = StorageVolumeKind.VAULT,
            rootPath = vaultDir.absolutePath,
            totalBytes = intFree.coerceAtLeast(vaultBytes),
            usedBytes = vaultBytes,
            freeBytes = intFree,
            usedLabel = formatFileSize(vaultBytes),
            totalLabel = "AES-256",
            freeLabel = "${vaultFiles.size} encrypted",
            itemCount = vaultFiles.size
        )

        // Managed Bin (.trash) — reuse persisted TrashMetadata sizes in O(1) before falling back to tree walk
        val trashFiles = trashDir.listFiles().orEmpty()
        val trashMeta = if (trashFiles.isNotEmpty()) dataStore.getTrashMetadata() else emptyMap()
        val trashBytes = trashFiles.sumOf { f ->
            trashMeta[f.absolutePath]?.sizeBytes ?: if (f.isFile) f.length() else directorySize(f)
        }
        volumes += StorageVolumeInfo(
            id = "trash",
            label = "Bin",
            kind = StorageVolumeKind.TRASH,
            rootPath = trashDir.absolutePath,
            totalBytes = intFree.coerceAtLeast(trashBytes),
            usedBytes = trashBytes,
            freeBytes = intFree,
            usedLabel = formatFileSize(trashBytes),
            totalLabel = "Bin",
            freeLabel = "${trashFiles.size} items",
            itemCount = trashFiles.size
        )

        volumes
    }

    private fun findSecondaryVolumeFallbackDir(indexHint: Int): File? {
        val dirs = context.getExternalFilesDirs(null).drop(1).filterNotNull()
        val candidate = dirs.getOrNull((indexHint - 1).coerceAtLeast(0)) ?: dirs.firstOrNull() ?: return null
        val rootPath = candidate.absolutePath.substringBefore("/Android/data/", "")
        if (rootPath.isBlank()) return null
        val root = File(rootPath)
        return if (root.exists() && root.canRead()) root else null
    }

    data class DeviceInventory(
        val buckets: List<CategoryBucket>,
        val recentFiles: List<FileItem>
    )

    suspend fun loadDeviceInventory(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): DeviceInventory = withContext(Dispatchers.IO) {
        if (!hasAnyReadableAccess()) {
            return@withContext DeviceInventory(emptyList(), mergeRecentOutputs(emptyList(), bookmarks, colorTags))
        }

        val allIndexed = queryAllMediaStoreFiles(bookmarks, colorTags)
        val downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val downloadsList = if (downloadsDir.exists() && downloadsDir.canRead()) {
            downloadsDir.listFiles()
                ?.filter { !it.name.startsWith(".") }
                ?.map { fileToItem(it, StorageVolumeKind.INTERNAL, bookmarks, colorTags) }
                ?.distinctBy { it.path }
                ?: emptyList()
        } else {
            emptyList()
        }

        fun bookmarkLookup(rows: List<FileItem>): Map<String, FileItem> {
            if (!BuildConfig.OPTIMIZE_FILE_LISTINGS) return rows.associateBy { it.path }
            if (bookmarks.isEmpty()) return emptyMap()
            return rows.asSequence().filter { it.path in bookmarks }.associateBy { it.path }
        }
        val byPath = bookmarkLookup(allIndexed)
        val downloadsByPath = bookmarkLookup(downloadsList)
        val recents = mergeRecentOutputs(allIndexed, bookmarks, colorTags)
        val bookmarked = bookmarks.mapNotNull { path ->
            byPath[path] ?: downloadsByPath[path] ?: run {
                val f = File(path)
                if (f.exists() && !AtomicFileOperations.isSameOrDescendant(vaultDir, f)) {
                    fileToItem(f, StorageVolumeKind.INTERNAL, bookmarks, colorTags)
                } else null
            }
        }.distinctBy { it.path }

        val bucketCategories = listOf(
            FileCategory.IMAGES,
            FileCategory.VIDEOS,
            FileCategory.AUDIO,
            FileCategory.DOCUMENTS,
            FileCategory.PDFS,
            FileCategory.WORD,
            FileCategory.PPT,
            FileCategory.EXCEL,
            FileCategory.EBOOKS,
            FileCategory.APKS,
            FileCategory.ARCHIVES,
            FileCategory.DOWNLOADS,
            FileCategory.RECENTS,
            FileCategory.BOOKMARKS
        )

        if (BuildConfig.OPTIMIZE_FILE_LISTINGS) {
            val totals = inventoryBuckets(
                bucketCategories, docGroupCategories, allIndexed, downloadsList, recents, bookmarked
            )
            return@withContext DeviceInventory(totals, recents)
        }

        val groupedByCategory = allIndexed.groupBy { it.category }
        val allDocItems = docGroupCategories.flatMap { cat -> groupedByCategory[cat].orEmpty() }
        val buckets = bucketCategories.map { cat ->
            val matching = when (cat) {
                FileCategory.DOWNLOADS -> downloadsList
                FileCategory.RECENTS -> recents
                FileCategory.BOOKMARKS -> bookmarked
                FileCategory.DOCUMENTS -> allDocItems
                else -> groupedByCategory[cat].orEmpty()
            }
            val bytes = matching.sumOf { it.sizeBytes }
            CategoryBucket(
                category = cat,
                label = cat.label,
                totalBytes = bytes,
                sizeLabel = formatFileSize(bytes),
                itemCount = matching.size
            )
        }

        DeviceInventory(buckets = buckets, recentFiles = recents)
    }

    suspend fun mergeRecentOutputs(
        indexed: List<FileItem>, bookmarks: Set<String>, colorTags: Map<String, ColorTag>
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val outputs = ToolOutputs.recent(context).mapNotNull { path ->
            val file = File(path)
            if (!file.isFile || !file.canRead() || AtomicFileOperations.isSameOrDescendant(vaultDir, file)) null
            else fileToItem(file, StorageVolumeKind.INTERNAL, bookmarks, colorTags)
        }
        if (BuildConfig.OPTIMIZE_FILE_LISTINGS) recentWindow(outputs, indexed)
        else (outputs + indexed).distinctBy { it.path }.sortedByDescending { it.modifiedMillis }.take(30)
    }

    suspend fun listDirectory(
        dirPath: String,
        volumeKind: StorageVolumeKind,
        sortOrder: SortOrder,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        showHiddenFiles: Boolean = false
    ): List<FileItem> = withContext(Dispatchers.IO) {
        if (volumeKind == StorageVolumeKind.VAULT) {
            return@withContext listVaultItems(bookmarks, colorTags, sortOrder)
        }
        val dir = File(dirPath)
        if (!dir.exists() || !dir.isDirectory) return@withContext emptyList()
        val cacheKey = "${dir.absolutePath}|${showHiddenFiles && volumeKind != StorageVolumeKind.TRASH}"
        val dirMod = dir.lastModified()
        val now = System.currentTimeMillis()
        if (volumeKind != StorageVolumeKind.TRASH) {
            val cached = synchronized(directorySnapshotCache) { directorySnapshotCache.get(cacheKey) }
            if (cached != null &&
                cached.dirModifiedMillis == dirMod &&
                (now - cached.cachedAtMillis) <= 30_000L
            ) {
                val hydrated = applyBookmarksAndTags(cached.items, bookmarks, colorTags)
                return@withContext sortItems(hydrated, sortOrder)
            }
        }

        val trashMeta = if (volumeKind == StorageVolumeKind.TRASH) dataStore.getTrashMetadata() else emptyMap()
        val mapped = enumerateDirectoryNio(dir, volumeKind, showHiddenFiles, bookmarks, colorTags, trashMeta)
            .distinctBy { it.path }

        if (volumeKind != StorageVolumeKind.TRASH && mapped.size <= directorySnapshotCache.maxSize()) {
            synchronized(directorySnapshotCache) {
                directorySnapshotCache.put(
                    cacheKey,
                    CachedDirectorySnapshot(
                        dirModifiedMillis = dirMod,
                        cachedAtMillis = System.currentTimeMillis(),
                        items = mapped
                    )
                )
            }
        }
        sortItems(mapped, sortOrder)
    }

    private fun applyBookmarksAndTags(
        items: List<FileItem>,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> = items.map { item ->
        val bookmarked = item.path in bookmarks
        val tag = colorTags[item.path]
        if (bookmarked == item.isBookmarked && tag == item.colorTag) item
        else item.copy(isBookmarked = bookmarked, colorTag = tag)
    }

    private fun enumerateDirectoryNio(
        dir: File,
        volumeKind: StorageVolumeKind,
        showHiddenFiles: Boolean,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        trashMeta: Map<String, TrashMetadata>
    ): List<FileItem> {
        val includeHidden = showHiddenFiles || volumeKind == StorageVolumeKind.TRASH
        val parentPath = dir.absolutePath
        val items = ArrayList<FileItem>(64)
        val nioOk = runCatching {
            Files.newDirectoryStream(dir.toPath()).use { stream ->
                for (entry in stream) {
                    val file = entry.toFile()
                    val name = file.name
                    if (!includeHidden && name.startsWith(".")) continue
                    val rawAttrs = Files.readAttributes(entry, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
                    val attrs = if (rawAttrs.isSymbolicLink) {
                        runCatching { Files.readAttributes(entry, BasicFileAttributes::class.java) }.getOrDefault(rawAttrs)
                    } else {
                        rawAttrs
                    }
                    val item = attributesToItem(
                        file = file,
                        parentPath = parentPath,
                        isDir = attrs.isDirectory,
                        sizeBytes = if (attrs.isDirectory) 0L else attrs.size(),
                        modifiedMillis = attrs.lastModifiedTime().toMillis(),
                        volumeKind = volumeKind,
                        bookmarks = bookmarks,
                        colorTags = colorTags
                    )
                    val meta = trashMeta[item.path]
                    items += if (meta != null) {
                        item.copy(formattedDate = "Deleted ${formatRelativeDate(meta.deletedAtMillis)}")
                    } else {
                        item
                    }
                }
            }
            true
        }.getOrDefault(false)
        if (nioOk) return items

        return dir.listFiles().orEmpty()
            .filter { includeHidden || !it.name.startsWith(".") }
            .map { file ->
                val item = fileToItem(file, volumeKind, bookmarks, colorTags)
                val meta = trashMeta[file.absolutePath]
                if (meta != null) {
                    item.copy(formattedDate = "Deleted ${formatRelativeDate(meta.deletedAtMillis)}")
                } else {
                    item
                }
            }
    }

    suspend fun queryCategory(
        category: FileCategory,
        sortOrder: SortOrder,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> = withContext(Dispatchers.IO) {
        if (!hasAnyReadableAccess() && category != FileCategory.BOOKMARKS) {
            return@withContext if (category == FileCategory.RECENTS) {
                mergeRecentOutputs(emptyList(), bookmarks, colorTags)
            } else emptyList()
        }
        val hasAllAccess = hasAllFilesAccess()
        val items = when (category) {
            FileCategory.ALL -> emptyList()
            FileCategory.IMAGES -> {
                val map = LinkedHashMap<String, FileItem>()
                querySingleMediaStoreUri(
                    uri = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    forcedCategory = FileCategory.IMAGES,
                    bookmarks = bookmarks,
                    colorTags = colorTags
                ).forEach { map.putIfAbsent(it.path, it) }
                if (hasAllAccess) {
                    supplementPublicDirs(map, bookmarks, colorTags) { it.category == FileCategory.IMAGES }
                }
                map.values.toList()
            }
            FileCategory.VIDEOS -> {
                val map = LinkedHashMap<String, FileItem>()
                querySingleMediaStoreUri(
                    uri = MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    forcedCategory = FileCategory.VIDEOS,
                    bookmarks = bookmarks,
                    colorTags = colorTags
                ).forEach { map.putIfAbsent(it.path, it) }
                if (hasAllAccess) {
                    supplementPublicDirs(map, bookmarks, colorTags, videosOnly = true) { it.category == FileCategory.VIDEOS }
                }
                map.values.toList()
            }
            FileCategory.AUDIO -> {
                val map = LinkedHashMap<String, FileItem>()
                querySingleMediaStoreUri(
                    uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    forcedCategory = FileCategory.AUDIO,
                    bookmarks = bookmarks,
                    colorTags = colorTags
                ).forEach { map.putIfAbsent(it.path, it) }
                if (hasAllAccess) {
                    supplementPublicDirs(map, bookmarks, colorTags) { it.category == FileCategory.AUDIO }
                }
                map.values.toList()
            }
            FileCategory.DOWNLOADS -> {
                val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                if (dl.exists()) {
                    dl.listFiles().orEmpty()
                        .filter { !it.name.startsWith(".") }
                        .map { fileToItem(it, StorageVolumeKind.INTERNAL, bookmarks, colorTags) }
                } else emptyList()
            }
            FileCategory.BOOKMARKS -> bookmarks.mapNotNull { path ->
                val f = File(path)
                if (f.exists() && !AtomicFileOperations.isSameOrDescendant(vaultDir, f)) fileToItem(f, StorageVolumeKind.INTERNAL, bookmarks, colorTags) else null
            }
            FileCategory.RECENTS -> mergeRecentOutputs(
                queryAllMediaStoreFiles(bookmarks, colorTags, perStoreLimit = 60),
                bookmarks,
                colorTags
            )
            else -> queryIndexedDocumentOrPackageCategory(category, bookmarks, colorTags)
        }
        // Media and document queries merged by path already. Keep the defensive
        // pass for raw filesystem/bookmark inputs and preserve the Recents order.
        when {
            category == FileCategory.RECENTS -> items
            BuildConfig.OPTIMIZE_FILE_LISTINGS && category != FileCategory.DOWNLOADS &&
                category != FileCategory.BOOKMARKS -> sortItems(items, sortOrder)
            else -> sortItems(items.distinctBy { it.path }, sortOrder)
        }
    }

    private fun extensionsForCategory(category: FileCategory): Set<String> = when (category) {
        FileCategory.PDFS -> setOf("pdf")
        FileCategory.WORD -> setOf("doc", "docx", "rtf", "odt")
        FileCategory.PPT -> setOf("ppt", "pptx", "odp")
        FileCategory.EXCEL -> setOf("xls", "xlsx", "csv", "ods")
        FileCategory.EBOOKS -> setOf("epub", "mobi", "azw3", "fb2")
        FileCategory.APKS -> setOf("apk", "xapk", "apks")
        FileCategory.ARCHIVES -> setOf("zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso")
        FileCategory.DOCUMENTS -> setOf(
            "pdf", "doc", "docx", "rtf", "odt",
            "ppt", "pptx", "odp", "xls", "xlsx", "csv", "ods",
            "epub", "mobi", "azw3", "fb2",
            "txt", "md", "log", "json", "xml", "html", "htm",
            "kt", "java", "py", "js", "ts", "yml", "yaml", "ttf", "otf"
        )
        else -> emptySet()
    }

    private fun queryIndexedDocumentOrPackageCategory(
        category: FileCategory,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> {
        val exts = extensionsForCategory(category)
        if (exts.isEmpty()) return emptyList()
        val whereClause = exts.joinToString(" OR ") { "LOWER(${MediaStore.MediaColumns.DISPLAY_NAME}) LIKE ?" }
        val args = exts.map { "%.$it" }.toTypedArray()

        val collected = LinkedHashMap<String, FileItem>()
        querySingleMediaStoreUri(
            uri = MediaStore.Files.getContentUri("external"),
            forcedCategory = if (category == FileCategory.DOCUMENTS) null else category,
            bookmarks = bookmarks,
            colorTags = colorTags,
            selection = whereClause,
            selectionArgs = args
        ).forEach { collected[it.path] = it }

        if (hasAllFilesAccess()) {
            supplementPublicDirs(collected, bookmarks, colorTags) { item ->
                if (category == FileCategory.DOCUMENTS) {
                    item.category in setOf(
                        FileCategory.DOCUMENTS,
                        FileCategory.PDFS,
                        FileCategory.WORD,
                        FileCategory.PPT,
                        FileCategory.EXCEL,
                        FileCategory.EBOOKS
                    )
                } else {
                    item.category == category
                }
            }
        }
        return collected.values.toList()
    }

    /**
     * Universal Search: Matches filenames/metadata AND text inside .pdf (PDFBox PDFTextStripper),
     * .txt, .md, and .csv files incrementally on Dispatchers.IO.
     */
    suspend fun universalSearch(
        query: String,
        volumeKind: StorageVolumeKind,
        currentPath: String,
        searchInsidePdfAndText: Boolean,
        sortOrder: SortOrder,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val needle = query.trim().lowercase()
        if (needle.isBlank()) return@withContext emptyList()

        val candidates = LinkedHashMap<String, FileItem>()
        if (volumeKind == StorageVolumeKind.INTERNAL && hasAnyReadableAccess()) {
            queryAllMediaStoreFiles(bookmarks, colorTags).forEach { candidates[it.path] = it }
        }

        // Shallow breadth-first walk of active folder to include folders & unindexed files
        val start = File(currentPath)
        if (start.exists() && start.canRead()) {
            val queue = ArrayDeque<File>()
            queue.add(start)
            var count = 0
            while (queue.isNotEmpty() && count < 2000) {
                val node = queue.removeFirst()
                val children = node.listFiles() ?: continue
                for (child in children) {
                    count++
                    if (!BuildConfig.OPTIMIZE_FILE_LISTINGS || child.absolutePath !in candidates) {
                        candidates.putIfAbsent(
                            child.absolutePath,
                            fileToItem(child, volumeKind, bookmarks, colorTags)
                        )
                    }
                    if (child.isDirectory && !child.name.startsWith(".") && count < 2000) {
                        queue.addLast(child)
                    }
                }
            }
        }

        val matches = mutableListOf<FileItem>()
        for (item in candidates.values) {
            val artistMatch = item.artist?.lowercase()?.contains(needle) == true
            val albumMatch = item.album?.lowercase()?.contains(needle) == true
            if (item.name.lowercase().contains(needle) || artistMatch || albumMatch) {
                matches += item
                continue
            }
            if (searchInsidePdfAndText && !item.isDirectory) {
                val ext = item.name.substringAfterLast('.', "").lowercase()
                if (ext in SEARCHABLE_CONTENT_EXTS) {
                    val snippet = findContentSnippet(item.path, item.modifiedMillis, ext, needle)
                    if (snippet != null) {
                        matches += item.copy(matchedSnippet = snippet)
                    }
                }
            }
        }
        // The candidate map is keyed by FileItem.path and each match is emitted once.
        sortItems(if (BuildConfig.OPTIMIZE_FILE_LISTINGS) matches else matches.distinctBy { it.path }, sortOrder)
    }

    /**
     * In-depth Global Search invoked from Overview: scans filenames, folder paths, artist/album metadata,
     * and extracts readable content inside PDF, Word, PowerPoint, Excel, EPUB, lyrics, code, and text files.
     */
    suspend fun warmSearchIndex(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ) = withContext(Dispatchers.IO) {
        val candidates = collectSearchCandidates(bookmarks, colorTags, forceRefresh = true)
        val sem = Semaphore(2)
        val docsToWarm = candidates
            .asSequence()
            .filter { !it.isDirectory }
            .filter { item ->
                val ext = item.name.substringAfterLast('.', "").lowercase()
                ext in SEARCHABLE_CONTENT_EXTS && item.sizeBytes <= 8L * 1024L * 1024L
            }
            .sortedByDescending { it.modifiedMillis }
            .take(40)
            .toList()

        coroutineScope {
            docsToWarm.map { item ->
                async {
                    sem.withPermit {
                        ensureActive()
                        val ext = item.name.substringAfterLast('.', "").lowercase()
                        if (item.path.startsWith("content://")) {
                            val cached = contentIndexCache[item.path]
                            if (cached == null || cached.first != item.modifiedMillis) {
                                val extracted = extractSearchableText(item.path, ext)
                                contentIndexCache.put(item.path, item.modifiedMillis to extracted)
                            }
                        } else {
                            val file = File(item.path)
                            if (file.exists() && file.canRead()) {
                                val cached = contentIndexCache[file.absolutePath]
                                if (cached == null || cached.first != file.lastModified()) {
                                    val extracted = extractSearchableText(file.absolutePath, ext)
                                    contentIndexCache.put(file.absolutePath, file.lastModified() to extracted)
                                }
                            }
                        }
                    }
                }
            }.awaitAll()
        }
    }

    private fun collectSearchCandidates(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        forceRefresh: Boolean = false
    ): List<FileItem> {
        val now = System.currentTimeMillis()
        val existing = cachedSearchCandidates
        if (!forceRefresh && existing.isNotEmpty() && (now - cachedCandidatesAtMillis) < 60_000L) {
            return existing
        }

        val candidates = LinkedHashMap<String, FileItem>()
        if (hasAnyReadableAccess()) {
            queryAllMediaStoreFiles(bookmarks, colorTags).forEach { candidates[it.path] = it }
        }

        val root = Environment.getExternalStorageDirectory()
        val scanRoots = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            root
        ).distinctBy { it.absolutePath }

        var walked = 0
        for (dirRoot in scanRoots) {
            if (!dirRoot.exists() || !dirRoot.canRead() || walked >= 2500) continue
            val queue = ArrayDeque<File>()
            queue.add(dirRoot)
            while (queue.isNotEmpty() && walked < 2500) {
                val node = queue.removeFirst()
                val children = node.listFiles() ?: continue
                for (child in children) {
                    if (child.name == "Android" && child.parentFile == root) continue
                    walked++
                    candidates.putIfAbsent(
                        child.absolutePath,
                        fileToItem(child, StorageVolumeKind.INTERNAL, bookmarks, colorTags)
                    )
                    if (child.isDirectory && !child.name.startsWith(".") && walked < 2500) {
                        queue.addLast(child)
                    }
                }
            }
        }
        val list = candidates.values.toList()
        cachedSearchCandidates = list
        cachedCandidatesAtMillis = System.currentTimeMillis()
        return list
    }

    suspend fun deepGlobalSearch(
        query: String,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> = deepGlobalSearchStreaming(
        query = query,
        bookmarks = bookmarks,
        colorTags = colorTags,
        onPartialResults = {}
    )

    suspend fun deepGlobalSearchStreaming(
        query: String,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        onPartialResults: (List<FileItem>) -> Unit
    ): List<FileItem> = withContext(Dispatchers.IO) {
        val needle = query.trim().lowercase()
        if (needle.isBlank()) return@withContext emptyList()

        // Stage 0 (SQL fast path ~10ms): hit MediaStore index directly while cold cache warms
        if (cachedSearchCandidates.isEmpty() && hasAnyReadableAccess()) {
            val sqlFast = querySingleMediaStoreUri(
                uri = MediaStore.Files.getContentUri("external"),
                forcedCategory = null,
                bookmarks = bookmarks,
                colorTags = colorTags,
                selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?",
                selectionArgs = arrayOf("%${query.trim()}%"),
                limit = 50
            )
            if (sqlFast.isNotEmpty()) {
                onPartialResults(sqlFast)
            }
        }

        val candidates = collectSearchCandidates(bookmarks, colorTags)
        val prefixNameMatches = mutableListOf<FileItem>()
        val containsNameMatches = mutableListOf<FileItem>()
        val cachedContentMatches = mutableListOf<FileItem>()
        val uncachedDocs = mutableListOf<Pair<FileItem, String>>()

        // Pass 1 (instant, <15ms): Filename, audio metadata, and already-cached text index
        for (item in candidates) {
            ensureActive()
            val lowerName = item.name.lowercase()
            if (lowerName.startsWith(needle)) {
                prefixNameMatches += item
                continue
            }
            val inName = lowerName.contains(needle)
            val inMeta = item.artist?.lowercase()?.contains(needle) == true ||
                item.album?.lowercase()?.contains(needle) == true
            if (inName || inMeta) {
                containsNameMatches += item
                continue
            }
            if (!item.isDirectory && item.sizeBytes <= 10L * 1024L * 1024L) {
                val ext = lowerName.substringAfterLast('.', "")
                if (ext in SEARCHABLE_CONTENT_EXTS) {
                    val cached = contentIndexCache[item.path]
                    if (cached != null && cached.first == item.modifiedMillis) {
                        val snippet = extractSnippet(cached.second, needle)
                        if (snippet != null) {
                            cachedContentMatches += item.copy(matchedSnippet = snippet)
                        }
                    } else {
                        uncachedDocs += (item to ext)
                    }
                }
            }
        }

        val nameMatches = prefixNameMatches + containsNameMatches
        val initialResults = (nameMatches + cachedContentMatches).distinctBy { it.path }.take(80)
        onPartialResults(initialResults)

        if (initialResults.size >= 35 || uncachedDocs.isEmpty()) {
            return@withContext initialResults
        }

        // Pass 2 (parallel IO): scan top 60 newest uncached documents concurrently
        val streamedContent = java.util.Collections.synchronizedList(mutableListOf<FileItem>())
        val semaphore = Semaphore(6)
        val prioritized = uncachedDocs.sortedByDescending { it.first.modifiedMillis }.take(60)

        coroutineScope {
            prioritized.map { (item, ext) ->
                async {
                    semaphore.withPermit {
                        ensureActive()
                        if (cachedContentMatches.size + streamedContent.size + nameMatches.size >= 60) return@async
                        val snippet = findContentSnippet(item.path, item.modifiedMillis, ext, needle)
                        if (snippet != null) {
                            streamedContent.add(item.copy(matchedSnippet = snippet))
                            val merged = synchronized(streamedContent) {
                                (nameMatches + cachedContentMatches + streamedContent)
                                    .distinctBy { it.path }
                                    .take(80)
                            }
                            onPartialResults(merged)
                        }
                    }
                }
            }.awaitAll()
        }

        synchronized(streamedContent) {
            (nameMatches + cachedContentMatches + streamedContent)
                .distinctBy { it.path }
                .take(80)
        }
    }

    private fun extractSnippet(text: String, lowerNeedle: String): String? {
        val idx = text.lowercase().indexOf(lowerNeedle)
        if (idx < 0) return null
        val start = (idx - 32).coerceAtLeast(0)
        val end = (idx + lowerNeedle.length + 72).coerceAtMost(text.length)
        return "Match: \"…${text.substring(start, end).replace('\n', ' ').replace(Regex("\\s+"), " ").trim()}…\""
    }

    private suspend fun findContentSnippet(
        pathOrUri: String,
        modifiedMillis: Long,
        ext: String,
        lowerNeedle: String
    ): String? {
        val isContentUri = pathOrUri.startsWith("content://")
        val stamp: Long
        val cacheKey: String
        if (isContentUri) {
            cacheKey = pathOrUri
            stamp = modifiedMillis
        } else {
            val file = File(pathOrUri)
            if (!file.exists() || !file.canRead() || file.length() > 14L * 1024L * 1024L) return null
            cacheKey = file.absolutePath
            stamp = file.lastModified()
        }
        val cached = contentIndexCache[cacheKey]
        val text = if (cached != null && cached.first == stamp) {
            cached.second
        } else {
            val extracted = extractSearchableText(pathOrUri, ext)
            contentIndexCache.put(cacheKey, stamp to extracted)
            extracted
        }
        return extractSnippet(text, lowerNeedle)
    }

    private suspend fun extractSearchableText(pathOrUri: String, ext: String): String {
        return runCatching {
            val isContentUri = pathOrUri.startsWith("content://")
            when (ext) {
                "pdf" -> {
                    ensurePdfBox()
                    if (isContentUri) {
                        context.contentResolver.openInputStream(pathOrUri.toUri())?.use { ins ->
                            PDDocument.load(ins, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                                PDFTextStripper().apply {
                                    startPage = 1
                                    endPage = doc.numberOfPages.coerceAtMost(12)
                                }.getText(doc)
                            }
                        }.orEmpty()
                    } else {
                        PDDocument.load(File(pathOrUri), MemoryUsageSetting.setupTempFileOnly()).use { doc ->
                            PDFTextStripper().apply {
                                startPage = 1
                                endPage = doc.numberOfPages.coerceAtMost(12)
                            }.getText(doc)
                        }
                    }
                }
                "doc", "docx" -> {
                    withResolvedReadablePath(pathOrUri, ext) { localPath ->
                        OfficeDocumentEngine.loadWordParagraphs(localPath)
                            .getOrNull()
                            ?.joinToString("\n") { it.text }
                            .orEmpty()
                    }
                }
                "ppt", "pptx" -> {
                    withResolvedReadablePath(pathOrUri, ext) { localPath ->
                        val deck = PowerPointParser.parsePresentation(localPath, decodeImages = false)
                        deck.slides.joinToString("\n") { s ->
                            buildString {
                                if (s.title.isNotBlank()) appendLine(s.title)
                                s.bodyBlocks.forEach { appendLine(it.text) }
                                if (s.speakerNotes.isNotBlank()) appendLine(s.speakerNotes)
                            }
                        }
                    }
                }
                "xls", "xlsx" -> {
                    withResolvedReadablePath(pathOrUri, ext) { localPath ->
                        val sheet = OfficeDocumentEngine.loadSpreadsheet(localPath).getOrNull()
                        sheet?.rows?.joinToString("\n") { r -> r.joinToString(" ") }.orEmpty()
                    }
                }
                "epub" -> {
                    openStreamForPathOrUri(pathOrUri)?.use { ins ->
                        extractEpubPlainText(ins)
                    }.orEmpty()
                }
                else -> {
                    openStreamForPathOrUri(pathOrUri)?.bufferedReader()?.use { reader ->
                        val buf = CharArray(160_000)
                        val n = reader.read(buf)
                        if (n > 0) String(buf, 0, n) else ""
                    }.orEmpty()
                }
            }
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }.getOrDefault("")
    }

    private fun openStreamForPathOrUri(pathOrUri: String): InputStream? {
        return if (pathOrUri.startsWith("content://")) {
            context.contentResolver.openInputStream(pathOrUri.toUri())
        } else {
            val file = File(pathOrUri)
            if (file.exists() && file.canRead()) FileInputStream(file) else null
        }
    }

    private inline fun <T> withResolvedReadablePath(
        pathOrUri: String,
        ext: String,
        block: (String) -> T
    ): T {
        if (!pathOrUri.startsWith("content://")) {
            return block(pathOrUri)
        }
        val tmp = File.createTempFile("search_", ".$ext", context.cacheDir)
        return try {
            context.contentResolver.openInputStream(pathOrUri.toUri())?.use { ins ->
                FileOutputStream(tmp).use { out -> ins.copyTo(out, bufferSize = 16 * 1024) }
            }
            block(tmp.absolutePath)
        } finally {
            runCatching { tmp.delete() }
        }
    }

    private fun extractEpubPlainText(stream: InputStream): String {
        val sb = StringBuilder()
        runCatching {
            ZipArchiveInputStream(BufferedInputStream(stream)).use { zis ->
                var entry: ZipArchiveEntry? = zis.nextEntry
                while (entry != null && sb.length < 180_000) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".txt"))) {
                        val chunk = zis.readBytes().toString(Charsets.UTF_8)
                            .replace(Regex("<[^>]+>"), " ")
                        sb.append(chunk).append('\n')
                    }
                    entry = zis.nextEntry
                }
            }
        }
        return sb.toString()
    }

    companion object {
        private val trashMutex = kotlinx.coroutines.sync.Mutex()
        private val SEARCHABLE_CONTENT_EXTS = setOf(
            "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "epub",
            "txt", "md", "csv", "tsv", "log", "json", "xml", "html", "htm",
            "lrc", "srt", "kt", "java", "py", "js", "ts", "css", "yaml", "yml", "ini", "conf"
        )

        fun classifyFileName(fileName: String): FileCategory =
            FileOpener.resolveCategory(fileName)

        internal fun computePartialFingerprint(file: File, size: Long): String {
            return runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                val chunk = 4096
                val offsets = if (size <= (chunk * 4L)) {
                    longArrayOf(0L)
                } else {
                    longArrayOf(0L, (size / 2L) - (chunk / 2L), size - chunk)
                }
                val readLen = if (size <= (chunk * 4L)) size.toInt() else chunk
                val buf = ByteBuffer.allocate(readLen)
                FileChannel.open(file.toPath(), StandardOpenOption.READ).use { ch ->
                    for (pos in offsets) {
                        buf.clear()
                        var position = pos.coerceAtLeast(0L)
                        while (buf.hasRemaining()) {
                            val n = ch.read(buf, position)
                            if (n <= 0) break
                            position += n
                        }
                        buf.flip()
                        if (buf.hasRemaining()) digest.update(buf)
                    }
                }
                toHex(digest.digest())
            }.getOrDefault("")
        }

        internal fun computeSha256(file: File): String {
            return runCatching {
                val digest = MessageDigest.getInstance("SHA-256")
                val buf = ByteArray(128 * 1024)
                FileInputStream(file).use { fis ->
                    var n = fis.read(buf)
                    while (n > 0) {
                        digest.update(buf, 0, n)
                        n = fis.read(buf)
                    }
                }
                toHex(digest.digest())
            }.getOrDefault("")
        }

        private fun toHex(bytes: ByteArray): String {
            val hex = CharArray(bytes.size * 2)
            val digits = "0123456789abcdef"
            for (i in bytes.indices) {
                val v = bytes[i].toInt() and 0xFF
                hex[i * 2] = digits[v ushr 4]
                hex[i * 2 + 1] = digits[v and 0x0F]
            }
            return String(hex)
        }
    }

    private fun querySingleMediaStoreUri(
        uri: Uri,
        forcedCategory: FileCategory? = null,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        limit: Int = Int.MAX_VALUE
    ): List<FileItem> {
        val out = ArrayList<FileItem>(if (limit in 1..256) limit else 64)
        val seenKeys = HashSet<String>()
        val allFilesAccess = hasAllFilesAccess()
        val effectiveSelection = buildMediaStoreSelection(selection)
        val projection = when (forcedCategory) {
            FileCategory.VIDEOS -> arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.Video.VideoColumns.DURATION
            )
            FileCategory.AUDIO -> arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.Audio.AudioColumns.DURATION,
                MediaStore.Audio.AudioColumns.ARTIST,
                MediaStore.Audio.AudioColumns.ALBUM
            )
            else -> arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.MIME_TYPE
            )
        }
        runCatching {
            val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && limit != Int.MAX_VALUE) {
                val args = Bundle().apply {
                    if (!effectiveSelection.isNullOrBlank()) {
                        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, effectiveSelection)
                    }
                    if (!selectionArgs.isNullOrEmpty()) {
                        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, selectionArgs)
                    }
                    putStringArray(
                        ContentResolver.QUERY_ARG_SORT_COLUMNS,
                        arrayOf(MediaStore.MediaColumns.DATE_MODIFIED, MediaStore.MediaColumns._ID)
                    )
                    putInt(ContentResolver.QUERY_ARG_SORT_DIRECTION, ContentResolver.QUERY_SORT_DIRECTION_DESCENDING)
                    putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
                }
                context.contentResolver.query(uri, projection, args, null)
            } else {
                context.contentResolver.query(
                    uri,
                    projection,
                    effectiveSelection,
                    selectionArgs,
                    "${MediaStore.MediaColumns.DATE_MODIFIED} DESC, ${MediaStore.MediaColumns._ID} DESC"
                )
            }
            cursor?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val dataCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
                val durCol = cursor.getColumnIndex(MediaStore.MediaColumns.DURATION)
                val artistCol = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ARTIST)
                val albumCol = cursor.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM)
                if (idCol < 0) return@use

                while (cursor.moveToNext() && out.size < limit) {
                    val id = cursor.getLong(idCol)
                    val path = if (dataCol >= 0) cursor.getString(dataCol) ?: "" else ""
                    if (isExcludedMediaPath(path)) continue
                    val name = (if (nameCol >= 0) cursor.getString(nameCol) else null)
                        ?: File(path).name
                    if (name.isBlank() || name.startsWith(".") || name.startsWith(".trashed-")) continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol).coerceAtLeast(0L) else 0L
                    if (size <= 0L) continue
                    val mime = (if (mimeCol >= 0) cursor.getString(mimeCol) else null)
                        ?: FileOpener.resolveMimeType(name)
                    if (mime == "inode/directory" || mime == "vnd.android.document/directory") continue
                    val cat = forcedCategory ?: inferCategory(name)
                    if (cat == FileCategory.ALL) continue
                    val modMillis = if (modCol >= 0) cursor.getLong(modCol) * 1000L else 0L
                    val contentUri = ContentUris.withAppendedId(uri, id).toString()
                    val key = path.ifBlank { contentUri }
                    if (allFilesAccess && path.isNotBlank()) {
                        if (!File(path).isFile) continue
                    }
                    if (!seenKeys.add(key)) continue

                    val ext = name.substringAfterLast('.', "").lowercase()
                    val rawDurMs = if (durCol >= 0) cursor.getLong(durCol).coerceAtLeast(0L) else 0L
                    val durLabel = if (rawDurMs > 0L) formatDurationBadge(rawDurMs) else null
                    val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                    val cleanArtist = rawArtist?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                    val cleanAlbum = rawAlbum?.takeIf { it.isNotBlank() && it != "<unknown>" }
                    val thumb = if (cat == FileCategory.IMAGES || cat == FileCategory.VIDEOS) contentUri else null
                    out += FileItem(
                        id = key,
                        name = name,
                        path = key,
                        parentPath = File(path).parent ?: "",
                        volumeKind = StorageVolumeKind.INTERNAL,
                        isDirectory = false,
                        category = cat,
                        extension = ext,
                        mimeCategory = mimeCategoryFor(cat, mime),
                        sizeBytes = size,
                        formattedSize = formatFileSize(size),
                        modifiedMillis = modMillis,
                        formattedDate = formatRelativeDate(modMillis),
                        mimeType = mime,
                        contentUri = contentUri,
                        thumbnailUri = thumb,
                        durationLabel = durLabel,
                        durationMs = rawDurMs,
                        artist = cleanArtist,
                        album = cleanAlbum,
                        isBookmarked = key in bookmarks,
                        colorTag = colorTags[key]
                    )
                }
            }
        }
        // seenKeys above uses the same absolute path or content URI as FileItem.path.
        return if (BuildConfig.OPTIMIZE_FILE_LISTINGS) out else out.distinctBy { it.path }
    }

    private fun buildMediaStoreSelection(callerSelection: String?): String? {
        val clauses = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            clauses += "${MediaStore.MediaColumns.IS_PENDING} = 0"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            clauses += "${MediaStore.MediaColumns.IS_TRASHED} = 0"
        }
        if (!callerSelection.isNullOrBlank()) {
            clauses += "($callerSelection)"
        }
        return if (clauses.isEmpty()) null else clauses.joinToString(" AND ")
    }

    private fun isExcludedMediaPath(path: String): Boolean {
        if (path.isBlank()) return false
        return path.contains("/Android/data/") ||
            path.contains("/Android/obb/") ||
            path.contains("/.trash", ignoreCase = true) ||
            path.contains("/.thumbnails/", ignoreCase = true) ||
            path.contains("/.trashed-", ignoreCase = true) ||
            path.contains("/.")
    }

    private inline fun supplementPublicDirs(
        collected: MutableMap<String, FileItem>,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        videosOnly: Boolean = false,
        predicate: (FileItem) -> Boolean
    ) {
        val dirs = listOf(
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS)
        )
        for (dir in dirs) {
            if (!dir.exists() || !dir.isDirectory) continue
            val queue = ArrayDeque<Pair<File, Int>>()
            queue.add(dir to 0)
            while (queue.isNotEmpty()) {
                val (curr, depth) = queue.removeFirst()
                curr.listFiles().orEmpty().forEach { child ->
                    if (child.isDirectory) {
                        if (depth < 2 && !child.name.startsWith(".")) queue.addLast(child to depth + 1)
                    } else if (!child.name.startsWith(".") && !collected.containsKey(child.absolutePath) &&
                        (!videosOnly || inferCategory(child.name) == FileCategory.VIDEOS) && child.length() > 0L) {
                        val item = fileToItem(child, StorageVolumeKind.INTERNAL, bookmarks, colorTags)
                        if (item.category != FileCategory.ALL && predicate(item)) {
                            collected[child.absolutePath] = item
                        }
                    }
                }
            }
        }
    }

    private fun queryAllMediaStoreFiles(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        perStoreLimit: Int = Int.MAX_VALUE
    ): List<FileItem> {
        val collected = LinkedHashMap<String, FileItem>()
        // Query specialized media stores first so rich duration/artist/album metadata is preserved
        listOf(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI to FileCategory.IMAGES,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI to FileCategory.VIDEOS,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to FileCategory.AUDIO
        ).forEach { (uri, forced) ->
            querySingleMediaStoreUri(
                uri = uri,
                forcedCategory = forced,
                bookmarks = bookmarks,
                colorTags = colorTags,
                limit = perStoreLimit
            ).forEach { collected.putIfAbsent(it.path, it) }
        }

        // Only index non-A/V documents/packages/archives from MediaStore.Files in SQL so Images/Video/Audio rows
        // are filtered natively in MediaProvider instead of crossing Binder twice.
        val docCategories = setOf(
            FileCategory.DOCUMENTS, FileCategory.PDFS, FileCategory.WORD, FileCategory.PPT,
            FileCategory.EXCEL, FileCategory.EBOOKS, FileCategory.APKS, FileCategory.ARCHIVES
        )
        val nonMediaSelection =
            "${MediaStore.Files.FileColumns.MEDIA_TYPE} NOT IN (" +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE}, " +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE_AUDIO}, " +
                "${MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO})"
        querySingleMediaStoreUri(
            uri = MediaStore.Files.getContentUri("external"),
            forcedCategory = null,
            bookmarks = bookmarks,
            colorTags = colorTags,
            selection = nonMediaSelection,
            limit = perStoreLimit
        ).forEach { item ->
            if (item.category in docCategories) {
                collected.putIfAbsent(item.path, item)
            }
        }

        if (perStoreLimit == Int.MAX_VALUE && hasAllFilesAccess()) {
            supplementPublicDirs(collected, bookmarks, colorTags) { true }
        }

        return collected.values.toList()
    }

    /**
     * Auto-Organize Rules Engine: sorts files in a target folder into categorized subfolders.
     */
    suspend fun autoOrganizeFolder(folderPath: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(folderPath)
            if (!dir.exists() || !dir.isDirectory) throw IllegalStateException("Folder unavailable")
            var moved = 0
            val changedPaths = mutableListOf<String>()
            for (file in dir.listFiles().orEmpty()) {
                if (!file.isFile || file.name.startsWith(".")) continue
                val targetFolderName = when (inferCategory(file.name)) {
                    FileCategory.PDFS -> "PDFs"
                    FileCategory.PPT -> "Presentations"
                    FileCategory.WORD, FileCategory.DOCUMENTS -> "Documents"
                    FileCategory.EXCEL -> "Spreadsheets"
                    FileCategory.EBOOKS -> "Ebooks"
                    FileCategory.APKS -> "Installers"
                    FileCategory.ARCHIVES -> "Archives"
                    FileCategory.IMAGES -> "Images"
                    FileCategory.VIDEOS -> "Videos"
                    FileCategory.AUDIO -> "Audio"
                    else -> continue
                }
                val destDir = File(dir, targetFolderName).apply { mkdirs() }
                val target = uniqueChild(destDir, file.name)
                if (com.expressive.files.domain.fileops.AtomicFileOperations.atomicMove(file, target)) {
                    moved++
                    changedPaths += target.absolutePath
                }
            }
            if (changedPaths.isNotEmpty()) {
                invalidateDirectoryCache(folderPath)
                scanMedia(changedPaths)
            }
            moved
        }
    }

    /**
     * Ultra-Fast 3-Stage Exact SHA-256 Duplicate Finder:
     * 1. Walk with NIO `Files.walkFileTree` (single `stat` per file) and group by exact `sizeBytes`.
     * 2. For size collisions (>= 2), hash 12 KB partial fingerprint (4 KB head + 4 KB mid + 4 KB tail) in parallel.
     * 3. Only for partial-hash collisions (> 16 KB), compute full SHA-256 in parallel using a 128 KB buffer.
     */
    suspend fun findExactDuplicates(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<DuplicateGroup> = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) return@withContext emptyList()
        val root = Environment.getExternalStorageDirectory()
        val rootPath = root.toPath()
        val bySize = HashMap<Long, MutableList<File>>(1024)
        var regularCount = 0

        runCatching {
            Files.walkFileTree(rootPath, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    coroutineContext.ensureActive()
                    if (dir == rootPath) return FileVisitResult.CONTINUE
                    val name = dir.fileName?.toString() ?: ""
                    if (name.startsWith(".") || name == "Android") {
                        return FileVisitResult.SKIP_SUBTREE
                    }
                    val depth = (dir.nameCount - rootPath.nameCount).coerceAtLeast(0)
                    return if (depth > 6) FileVisitResult.SKIP_SUBTREE else FileVisitResult.CONTINUE
                }

                override fun visitFile(filePath: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) {
                        val size = attrs.size()
                        val name = filePath.fileName?.toString() ?: ""
                        if (size > 512L && !name.startsWith(".")) {
                            bySize.getOrPut(size) { ArrayList(2) }.add(filePath.toFile())
                            regularCount++
                            if (regularCount >= 25_000) return FileVisitResult.TERMINATE
                        }
                    }
                    return FileVisitResult.CONTINUE
                }

                override fun visitFileFailed(file: Path, exc: IOException?): FileVisitResult = FileVisitResult.CONTINUE
            })
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }

        val sizeCollisions = bySize.entries.filter { it.value.size >= 2 }
        if (sizeCollisions.isEmpty()) return@withContext emptyList()

        val ioPool = Semaphore(4)
        val groups = coroutineScope {
            // Stage 2: Parallel 12 KB head/mid/tail fingerprint eliminates 99%+ non-duplicates
            val partialBuckets = sizeCollisions.map { (size, candidates) ->
                async {
                    val byPartial = HashMap<String, MutableList<File>>(candidates.size)
                    candidates.map { file ->
                        async {
                            ioPool.withPermit {
                                ensureActive()
                                partialFingerprint(file, size)
                            } to file
                        }
                    }.awaitAll().forEach { (fp, file) ->
                        if (fp.isNotEmpty()) {
                            byPartial.getOrPut(fp) { ArrayList(2) }.add(file)
                        }
                    }
                    size to byPartial.values.filter { it.size >= 2 }
                }
            }.awaitAll()

            // Stage 3: Parallel full 128 KB-buffered SHA-256 only on surviving partial collisions > 16 KB
            partialBuckets.flatMap { (size, buckets) ->
                buckets.map { matchingPartial ->
                    async {
                        val bySha = matchingPartial.map { file ->
                            async {
                                ioPool.withPermit {
                                    ensureActive()
                                    sha256Of(file)
                                } to file
                            }
                        }.awaitAll().groupBy({ it.first }, { it.second })

                        bySha.entries.mapNotNull { (hash, dupes) ->
                            if (hash.isNotBlank() && dupes.size >= 2) {
                                DuplicateGroup(
                                    sha256 = hash,
                                    sizeBytes = size,
                                    sizeLabel = formatFileSize(size),
                                    files = dupes.map { fileToItem(it, StorageVolumeKind.INTERNAL, bookmarks, colorTags) }
                                        .distinctBy { it.path }
                                )
                            } else null
                        }
                    }
                }
            }.awaitAll().flatten()
        }

        groups.sortedByDescending { it.sizeBytes * (it.files.size - 1) }
    }

    suspend fun scanCleanupSuggestions(): List<CleanupSuggestion> = withContext(Dispatchers.IO) {
        if (!hasAllFilesAccess()) return@withContext emptyList()
        val root = Environment.getExternalStorageDirectory()
        val apks = mutableListOf<File>()
        val largeFiles = mutableListOf<File>()
        val tempAndEmpty = mutableListOf<File>()

        val queue = ArrayDeque<Pair<File, Int>>()
        queue.add(root to 0)
        var visited = 0
        while (queue.isNotEmpty() && visited < 5000) {
            val (dir, depth) = queue.removeFirst()
            for (file in dir.listFiles().orEmpty()) {
                visited++
                if (file.isDirectory) {
                    val children = file.listFiles()
                    if (children != null && children.isEmpty() && !file.name.startsWith(".")) {
                        tempAndEmpty += file
                    } else if (depth < 4 && !file.name.startsWith(".") && file.name != "Android") {
                        queue.addLast(file to depth + 1)
                    }
                } else {
                    val lower = file.name.lowercase()
                    val size = file.length()
                    if (lower.endsWith(".apk") || lower.endsWith(".xapk")) apks += file
                    if (size >= 50L * 1024L * 1024L) largeFiles += file
                    if (lower.endsWith(".tmp") || lower.endsWith(".log") || size == 0L) tempAndEmpty += file
                }
            }
        }

        buildList {
            if (apks.isNotEmpty()) {
                val bytes = apks.sumOf { it.length() }
                add(
                    CleanupSuggestion(
                        id = "clean_apks",
                        title = "Residual APK & XAPK Installers",
                        subtitle = "${apks.size} installer packages found",
                        sizeBytes = bytes,
                        sizeLabel = formatFileSize(bytes),
                        filePaths = apks.map { it.absolutePath },
                        selected = true
                    )
                )
            }
            if (tempAndEmpty.isNotEmpty()) {
                val bytes = tempAndEmpty.sumOf { if (it.isFile) it.length() else 0L }
                add(
                    CleanupSuggestion(
                        id = "clean_temp",
                        title = "Empty Folders, Logs & 0-Byte Files",
                        subtitle = "${tempAndEmpty.size} clutter items",
                        sizeBytes = bytes,
                        sizeLabel = formatFileSize(bytes),
                        filePaths = tempAndEmpty.map { it.absolutePath },
                        selected = true
                    )
                )
            }
            if (largeFiles.isNotEmpty()) {
                val bytes = largeFiles.sumOf { it.length() }
                add(
                    CleanupSuggestion(
                        id = "clean_large",
                        title = "Large Files (> 50 MB)",
                        subtitle = "${largeFiles.size} heavy files on storage",
                        sizeBytes = bytes,
                        sizeLabel = formatFileSize(bytes),
                        filePaths = largeFiles.map { it.absolutePath },
                        selected = false
                    )
                )
            }
        }
    }

    suspend fun createFolder(parentPath: String, name: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val safeName = com.expressive.files.domain.fileops.AtomicFileOperations.validateSingleSegmentName(name)
            val target = File(parentPath, safeName)
            if (target.exists()) throw IllegalStateException("\"$safeName\" already exists")
            if (!target.mkdirs()) throw IllegalStateException("Cannot create folder here")
            invalidateDirectoryCache(parentPath)
            val scanPaths = mutableListOf(target.absolutePath)
            collectMediaScanPaths(target, scanPaths)
            scanMedia(scanPaths.distinct())
            target
        }
    }

    suspend fun renameFile(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        val src = File(path)
        if (!src.exists()) return@withContext Result.failure(IllegalStateException("File not found"))
        if (src.parentFile?.absolutePath == vaultDir.absolutePath) {
            return@withContext vaultDelegate.renameVaultItem(path, newName)
        }
        runCatching {
            val parent = src.parentFile ?: throw IllegalStateException("Cannot resolve parent directory")
            val safeName = com.expressive.files.domain.fileops.AtomicFileOperations.validateSingleSegmentName(newName)
            val dest = File(parent, safeName)
            if (com.expressive.files.domain.fileops.AtomicFileOperations.canonicalPathSafe(src) ==
                com.expressive.files.domain.fileops.AtomicFileOperations.canonicalPathSafe(dest)
            ) {
                return@runCatching dest
            }
            if (dest.exists()) throw IllegalStateException("\"$safeName\" already exists")
            if (src.isDirectory && AtomicFileOperations.canonicalPathSafe(src) != AtomicFileOperations.canonicalPathSafe(dest)) {
                val mediaPaths = mutableListOf(path, dest.absolutePath)
                collectMediaScanPaths(src, mediaPaths)
                if (!src.renameTo(dest)) throw IllegalStateException("Rename failed")
                collectMediaScanPaths(dest, mediaPaths)
                invalidateDirectoryCache(parent.absolutePath, path, dest.absolutePath)
                scanMedia(mediaPaths.distinct())
                return@runCatching dest
            }
            if (!src.renameTo(dest)) throw IllegalStateException("Rename failed")
            invalidateDirectoryCache(parent.absolutePath)
            scanMedia(listOf(path, dest.absolutePath))
            dest
        }
    }

    suspend fun copyOrMove(
        sourcePaths: List<String>,
        destDirPath: String,
        move: Boolean
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = File(destDirPath)
            if (!destDir.exists() || !destDir.isDirectory) throw IllegalStateException("Invalid destination")
            var count = 0
            val scanPaths = mutableListOf<String>()
            for (srcPath in sourcePaths) {
                if (srcPath.startsWith("content://")) {
                    if (move) continue
                    val uri = srcPath.toUri()
                    val displayName = com.expressive.files.domain.fileops.AtomicFileOperations.sanitizeExternalFileName(
                        resolveContentDisplayName(uri),
                        fallback = "file_${System.currentTimeMillis()}"
                    )
                    val target = uniqueChild(destDir, displayName)
                    val copied = context.contentResolver.openInputStream(uri)?.use { input ->
                        com.expressive.files.domain.fileops.AtomicFileOperations.atomicWrite(target) { out ->
                            input.copyTo(out, bufferSize = 32 * 1024)
                        }
                        true
                    } ?: false
                    if (copied) {
                        count++
                        scanPaths += target.absolutePath
                    }
                    continue
                }
                val src = File(srcPath)
                if (!src.exists()) continue
                if (src.isDirectory && com.expressive.files.domain.fileops.AtomicFileOperations.isSameOrDescendant(src, destDir)) {
                    continue
                }
                var target = File(destDir, src.name)
                if (com.expressive.files.domain.fileops.AtomicFileOperations.canonicalPathSafe(target) ==
                    com.expressive.files.domain.fileops.AtomicFileOperations.canonicalPathSafe(src)
                ) continue
                if (target.exists() && !move) target = uniqueChild(destDir, src.name)
                val oldNested = if (move) buildList { collectMediaScanPaths(src, this) } else emptyList()
                val ok = if (move) {
                    com.expressive.files.domain.fileops.AtomicFileOperations.atomicMove(src, target)
                } else {
                    runCatching {
                        com.expressive.files.domain.fileops.AtomicFileOperations.atomicCopy(src, target)
                        true
                    }.getOrDefault(false)
                }
                if (ok) {
                    count++
                    scanPaths += target.absolutePath
                    collectMediaScanPaths(target, scanPaths)
                    if (move) scanPaths.addAll(oldNested)
                }
            }
            if (scanPaths.isNotEmpty()) {
                invalidateAllCaches()
                scanMedia(scanPaths)
            }
            count
        }
    }

    private fun resolveContentDisplayName(uri: Uri): String? {
        val raw = runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
        return raw?.let {
            com.expressive.files.domain.fileops.AtomicFileOperations.sanitizeExternalFileName(it)
        }
    }

    // Managed Recycle Bin
    suspend fun moveToTrash(
        paths: List<String>,
        filesOnly: Boolean = false,
        onProgress: (Int, Int) -> Unit = { _, _ -> }
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            var processed = 0
            val bin = trashDir
            val scanPaths = mutableListOf<String>()
            try {
                for (batch in paths.chunked(32)) {
                    trashMutex.withLock {
                        val changes = mutableMapOf<String, TrashMetadata>()
                        try {
                            for (path in batch) {
                                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                                val src = File(path)
                                processed++
                                if (if (filesOnly) !src.isFile else !src.exists()) continue
                                val size = if (filesOnly) src.length() else directorySize(src)
                                if (!filesOnly) collectMediaScanPaths(src, scanPaths)
                                val dest = uniqueChild(bin, src.name)
                                var moved = false
                                try {
                                    moved = AtomicFileOperations.atomicMove(src, dest)
                                    if (moved) {
                                        count++
                                        if (filesOnly) scanPaths += path
                                    }
                                } catch (_: IOException) {
                                    // Preserve partial directory moves and continue with the remaining files.
                                } finally {
                                    if (moved || dest.exists()) changes[dest.absolutePath] =
                                        TrashMetadata(dest.absolutePath, path, src.name, System.currentTimeMillis(), size)
                                }
                                onProgress(processed, count)
                            }
                        } finally {
                            // Flush completed moves even when the coroutine was cancelled.
                            dataStore.updateTrashBatch(changes)
                        }
                    }
                }
            } finally {
                if (count > 0) invalidateAllCaches()
                scanPaths.chunked(500).forEach { scanMedia(it) }
            }
            count
        }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
    }

    private fun resolveRestoreTarget(originalPath: String?, fallbackName: String): File {
        if (!originalPath.isNullOrBlank()) {
            val orig = File(originalPath)
            val origParent = orig.parentFile
            if (origParent != null) {
                origParent.mkdirs()
                return if (orig.exists()) uniqueChild(origParent, orig.name) else orig
            }
        }
        val dl = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
        return uniqueChild(dl, fallbackName.ifBlank { "restored_file" })
    }

    suspend fun restoreFromTrash(trashPath: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(trashPath)
            if (!src.exists()) throw IllegalStateException("Trash item missing")
            val metaMap = dataStore.getTrashMetadata()
            val meta = metaMap[trashPath]
            val target = resolveRestoreTarget(meta?.originalPath, src.name)
            val moved = com.expressive.files.domain.fileops.AtomicFileOperations.atomicMove(src, target)
            if (!moved) throw IllegalStateException("Could not restore \"${src.name}\"")
            dataStore.updateTrashMetadata(trashPath)
            invalidateDirectoryCache(target.absolutePath)

            val scanPaths = mutableListOf(target.absolutePath)
            collectMediaScanPaths(target, scanPaths)
            scanMedia(scanPaths.distinct())
            target.absolutePath
        }
    }

    suspend fun restoreManyFromTrash(trashPaths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val metaMap = dataStore.getTrashMetadata()
            val scanned = mutableListOf<String>()
            var restored = 0
            for (trashPath in trashPaths) {
                val src = File(trashPath)
                if (!src.exists()) continue
                val meta = metaMap[trashPath]
                val target = resolveRestoreTarget(meta?.originalPath, src.name)
                val moved = runCatching {
                    com.expressive.files.domain.fileops.AtomicFileOperations.atomicMove(src, target)
                }.getOrDefault(false)
                if (moved) {
                    dataStore.updateTrashMetadata(trashPath)
                    scanned += target.absolutePath
                    collectMediaScanPaths(target, scanned)
                    restored++
                }
            }

            if (scanned.isNotEmpty()) {
                invalidateAllCaches()
                scanMedia(scanned)
            }
            restored
        }
    }

    suspend fun shredPermanently(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            var count = 0
            val scanPaths = mutableListOf<String>()
            for (path in paths) {
                val file = File(path)
                if (!file.exists()) continue
                shredFileRecursive(file)
                if (file.exists()) continue
                if (file.parentFile == vaultDir) {
                    val sidecar = File(vaultMetaDir, "${file.name}.meta")
                    if (sidecar.exists()) shredFileRecursive(sidecar)
                }
                dataStore.updateTrashMetadata(path)
                scanPaths += path
                count++
            }

            if (scanPaths.isNotEmpty()) {
                invalidateAllCaches()
                scanMedia(scanPaths)
            }
            count
        }
    }

    private fun shredFileRecursive(file: File) {
        if (file.isDirectory) {
            file.listFiles().orEmpty().forEach { shredFileRecursive(it) }
        } else if (file.length() in 1L..(32L * 1024L * 1024L)) {
            runCatching {
                val rnd = SecureRandom()
                val buf = ByteArray(8192)
                var remaining = file.length()
                FileOutputStream(file).use { fos ->
                    while (remaining > 0L) {
                        rnd.nextBytes(buf)
                        val chunk = remaining.coerceAtMost(buf.size.toLong()).toInt()
                        fos.write(buf, 0, chunk)
                        remaining -= chunk
                    }
                    fos.fd.sync()
                }
            }
        }
        file.delete()
    }

    // Encrypted Biometric Private Vault (Tink StreamingAead AERO_V2 + legacy EncryptedFile via VaultCryptoDelegate)
    suspend fun encryptIntoVault(sourcePath: String): Result<File> {
        val settings = dataStore.vaultSecurityFlow.first()
        if (!settings.isConfigured || settings.recoveryRequired) {
            return Result.failure(IllegalStateException("Set up the Vault lock before adding files"))
        }
        return vaultDelegate.encryptIntoVault(sourcePath).also { res ->
            if (res.isSuccess) invalidateDirectoryCache(sourcePath)
        }
    }

    suspend fun readVaultTextPreview(vaultPath: String, maxBytes: Int = 256_000): Result<Pair<String, Boolean>> =
        vaultDelegate.readVaultTextPreview(vaultPath, maxBytes)

    suspend fun decryptVaultFileToCache(vaultPath: String): Result<File> =
        vaultDelegate.decryptVaultFileToCache(vaultPath)

    suspend fun restoreFromVault(vaultPath: String): Result<String> =
        vaultDelegate.restoreFromVault(vaultPath).also { res ->
            res.onSuccess { restoredPath -> invalidateDirectoryCache(restoredPath) }
        }

    private fun listVaultItems(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        sortOrder: SortOrder
    ): List<FileItem> = vaultDelegate.listVaultItems(bookmarks, colorTags, sortOrder)

    // Archive Engine (.zip creation + .zip, .tar, .gz, .7z browsing & extraction via ArchiveRepositoryDelegate)
    suspend fun compressToZip(
        sourcePaths: List<String>,
        destDirPath: String,
        archiveName: String
    ): Result<File> = archiveDelegate.compressToZip(sourcePaths, destDirPath, archiveName).also { res ->
        if (res.isSuccess) invalidateDirectoryCache(destDirPath)
    }

    suspend fun listArchiveEntries(archivePath: String): List<ArchiveEntryInfo> =
        archiveDelegate.listArchiveEntries(archivePath)

    suspend fun extractArchive(archivePath: String, destParentPath: String): Result<File> =
        archiveDelegate.extractArchive(archivePath, destParentPath).also { res ->
            if (res.isSuccess) invalidateDirectoryCache(destParentPath)
        }

    suspend fun readTextPreview(
        filePath: String,
        maxBytes: Int = VaultCryptoDelegate.DEFAULT_TEXT_PREVIEW_BYTES
    ): Pair<String, Boolean> =
        withContext(Dispatchers.IO) {
            val ins = openStreamForPathOrUri(filePath) ?: return@withContext ("File not found." to false)
            ins.use { stream ->
                VaultCryptoDelegate.readBoundedTextFromStream(stream, maxBytes)
            }
        }

    fun scanMedia(paths: List<String>) {
        if (paths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(context, paths.distinct().toTypedArray(), null, null)
            }
        }
    }

    private fun collectMediaScanPaths(root: File, out: MutableList<String>, limit: Int = 500) {
        if (out.size >= limit) return
        out += root.absolutePath
        if (root.isDirectory) {
            root.listFiles().orEmpty().forEach { child ->
                if (out.size >= limit) return
                collectMediaScanPaths(child, out, limit)
            }
        }
    }

    private fun fileToItem(
        file: File,
        volumeKind: StorageVolumeKind,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): FileItem {
        val isDir = file.isDirectory
        val size = if (isDir) 0L else file.length()
        val mod = file.lastModified()
        return attributesToItem(
            file = file,
            parentPath = file.parent ?: "",
            isDir = isDir,
            sizeBytes = size,
            modifiedMillis = mod,
            volumeKind = volumeKind,
            bookmarks = bookmarks,
            colorTags = colorTags
        )
    }

    private fun attributesToItem(
        file: File,
        parentPath: String,
        isDir: Boolean,
        sizeBytes: Long,
        modifiedMillis: Long,
        volumeKind: StorageVolumeKind,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): FileItem {
        val cat = if (isDir) FileCategory.ALL else inferCategory(file.name)
        val ext = if (isDir) "" else file.name.substringAfterLast('.', "").lowercase()
        val mime = if (isDir) "inode/directory" else FileOpener.resolveMimeType(file.name)
        val thumb = if (!isDir && (cat == FileCategory.IMAGES || cat == FileCategory.VIDEOS)) {
            Uri.fromFile(file).toString()
        } else null
        return FileItem(
            id = file.absolutePath,
            name = file.name,
            path = file.absolutePath,
            parentPath = parentPath,
            volumeKind = volumeKind,
            isDirectory = isDir,
            category = cat,
            extension = ext,
            mimeCategory = if (isDir) "folder" else mimeCategoryFor(cat, mime),
            sizeBytes = sizeBytes,
            formattedSize = if (isDir) "Folder" else formatFileSize(sizeBytes),
            modifiedMillis = modifiedMillis,
            formattedDate = formatRelativeDate(modifiedMillis),
            mimeType = mime,
            childCount = 0,
            thumbnailUri = thumb,
            isBookmarked = file.absolutePath in bookmarks,
            isEncrypted = volumeKind == StorageVolumeKind.VAULT,
            colorTag = colorTags[file.absolutePath]
        )
    }

    private fun mimeCategoryFor(cat: FileCategory, mime: String): String =
        FileOpener.resolveMimeCategory(cat, mime)

    private fun formatDurationBadge(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        val m = sec / 60L
        val s = sec % 60L
        return String.format(Locale.US, "%02d:%02d", m, s)
    }

    internal fun sortItems(items: List<FileItem>, order: SortOrder): List<FileItem> {
        return items.sortedWith(
            compareByDescending<FileItem> { it.isDirectory }.then(
                when (order) {
                    SortOrder.NAME_ASC -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
                    SortOrder.SIZE_DESC -> compareByDescending { it.sizeBytes }
                    SortOrder.DATE_DESC -> compareByDescending { it.modifiedMillis }
                    SortOrder.TYPE -> compareBy<FileItem> { it.category.name }.thenBy { it.name }
                }
            )
        )
    }

    fun inferCategory(fileName: String): FileCategory = classifyFileName(fileName)

    internal fun partialFingerprint(file: File, size: Long): String = computePartialFingerprint(file, size)

    internal fun sha256Of(file: File): String = computeSha256(file)

    private fun directorySize(file: File): Long {
        if (!file.exists()) return 0L
        if (!file.isDirectory) return file.length()
        return file.listFiles()?.sumOf { directorySize(it) } ?: 0L
    }

    fun uniqueChild(parent: File, baseName: String): File =
        com.expressive.files.domain.fileops.AtomicFileOperations.uniqueChild(parent, baseName)

    private fun formatRelativeDate(millis: Long): String = DateFormatUtils.formatRelativeDate(millis)
}
