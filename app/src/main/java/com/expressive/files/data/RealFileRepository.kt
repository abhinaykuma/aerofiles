package com.expressive.files.data

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.os.storage.StorageManager
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.ContextCompat
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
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
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.StandardOpenOption
import java.nio.file.attribute.BasicFileAttributes
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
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

    // Incremental in-memory PDF/text index: path -> (lastModifiedMillis, extractedLowerText)
    private val contentIndexCache = ConcurrentHashMap<String, Pair<Long, String>>()

    // Warmed file-catalog cache to avoid redundant full MediaStore + 3500-file disk walks per keystroke
    @Volatile
    private var cachedSearchCandidates: List<FileItem> = emptyList()

    @Volatile
    private var cachedCandidatesAtMillis: Long = 0L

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

    fun hasAllFilesAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasMediaAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val img = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_IMAGES)
            val vid = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_VIDEO)
            val aud = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_MEDIA_AUDIO)
            img == PackageManager.PERMISSION_GRANTED ||
                vid == PackageManager.PERMISSION_GRANTED ||
                aud == PackageManager.PERMISSION_GRANTED
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasAnyReadableAccess(): Boolean = hasAllFilesAccess() || hasMediaAccess()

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

        // Managed Bin (.trash)
        val trashFiles = trashDir.listFiles().orEmpty()
        val trashBytes = trashFiles.sumOf { directorySize(it) }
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
            return@withContext DeviceInventory(emptyList(), emptyList())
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

        val recents = allIndexed.sortedByDescending { it.modifiedMillis }.take(30)
        val bookmarked = bookmarks.mapNotNull { path ->
            val f = File(path)
            if (f.exists()) fileToItem(f, StorageVolumeKind.INTERNAL, bookmarks, colorTags) else null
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

        val buckets = bucketCategories.map { cat ->
            val matching = when (cat) {
                FileCategory.DOWNLOADS -> downloadsList
                FileCategory.RECENTS -> recents
                FileCategory.BOOKMARKS -> bookmarked
                FileCategory.DOCUMENTS -> allIndexed.filter {
                    it.category in setOf(
                        FileCategory.DOCUMENTS,
                        FileCategory.PDFS,
                        FileCategory.WORD,
                        FileCategory.PPT,
                        FileCategory.EXCEL,
                        FileCategory.EBOOKS
                    )
                }
                else -> allIndexed.filter { it.category == cat }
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
        val trashMeta = if (volumeKind == StorageVolumeKind.TRASH) dataStore.getTrashMetadata() else emptyMap()
        val mapped = dir.listFiles().orEmpty()
            .filter { showHiddenFiles || !it.name.startsWith(".") || volumeKind == StorageVolumeKind.TRASH }
            .map { file ->
                val item = fileToItem(file, volumeKind, bookmarks, colorTags)
                val meta = trashMeta[file.absolutePath]
                if (meta != null) {
                    item.copy(formattedDate = "Deleted ${formatRelativeDate(meta.deletedAtMillis)}")
                } else {
                    item
                }
            }
        sortItems(mapped.distinctBy { it.path }, sortOrder)
    }

    suspend fun queryCategory(
        category: FileCategory,
        sortOrder: SortOrder,
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>
    ): List<FileItem> = withContext(Dispatchers.IO) {
        if (!hasAnyReadableAccess() && category != FileCategory.BOOKMARKS) return@withContext emptyList()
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
                    supplementPublicDirs(map, bookmarks, colorTags) { it.category == FileCategory.VIDEOS }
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
                if (f.exists()) fileToItem(f, StorageVolumeKind.INTERNAL, bookmarks, colorTags) else null
            }
            FileCategory.RECENTS -> queryAllMediaStoreFiles(bookmarks, colorTags)
                .sortedByDescending { it.modifiedMillis }
                .take(30)
            else -> queryIndexedDocumentOrPackageCategory(category, bookmarks, colorTags)
        }
        sortItems(items.distinctBy { it.path }, sortOrder)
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
                    candidates.putIfAbsent(
                        child.absolutePath,
                        fileToItem(child, volumeKind, bookmarks, colorTags)
                    )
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
        sortItems(matches.distinctBy { it.path }, sortOrder)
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
                                contentIndexCache[item.path] = item.modifiedMillis to extracted
                            }
                        } else {
                            val file = File(item.path)
                            if (file.exists() && file.canRead()) {
                                val cached = contentIndexCache[file.absolutePath]
                                if (cached == null || cached.first != file.lastModified()) {
                                    val extracted = extractSearchableText(file.absolutePath, ext)
                                    contentIndexCache[file.absolutePath] = file.lastModified() to extracted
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
            contentIndexCache[cacheKey] = stamp to extracted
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
                        context.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use { ins ->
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
                        val deck = PowerPointParser.parsePresentation(localPath)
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
        }.getOrDefault("")
    }

    private fun openStreamForPathOrUri(pathOrUri: String): InputStream? {
        return if (pathOrUri.startsWith("content://")) {
            context.contentResolver.openInputStream(Uri.parse(pathOrUri))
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
            context.contentResolver.openInputStream(Uri.parse(pathOrUri))?.use { ins ->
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
                var entry: ZipArchiveEntry? = zis.nextZipEntry
                while (entry != null && sb.length < 180_000) {
                    val name = entry.name.lowercase()
                    if (!entry.isDirectory && (name.endsWith(".xhtml") || name.endsWith(".html") || name.endsWith(".htm") || name.endsWith(".txt"))) {
                        val chunk = zis.readBytes().toString(Charsets.UTF_8)
                            .replace(Regex("<[^>]+>"), " ")
                        sb.append(chunk).append('\n')
                    }
                    entry = zis.nextZipEntry
                }
            }
        }
        return sb.toString()
    }

    companion object {
        private const val VAULT_KEY_ALIAS = "aerofiles_vault_master_key"
        private val SEARCHABLE_CONTENT_EXTS = setOf(
            "pdf", "doc", "docx", "ppt", "pptx", "xls", "xlsx", "epub",
            "txt", "md", "csv", "tsv", "log", "json", "xml", "html", "htm",
            "lrc", "srt", "kt", "java", "py", "js", "ts", "css", "yaml", "yml", "ini", "conf"
        )

        fun classifyFileName(fileName: String): FileCategory {
            val ext = fileName.substringAfterLast('.', "").lowercase()
            return when (ext) {
                "png", "jpg", "jpeg", "webp", "gif", "bmp", "heic", "heif", "dng", "svg", "ico" -> FileCategory.IMAGES
                "mp4", "m4v", "mkv", "mov", "webm", "avi", "3gp" -> FileCategory.VIDEOS
                "mp3", "flac", "wav", "ogg", "aac", "m4a", "opus" -> FileCategory.AUDIO
                "pdf" -> FileCategory.PDFS
                "doc", "docx", "odt", "rtf" -> FileCategory.WORD
                "ppt", "pptx", "odp" -> FileCategory.PPT
                "xls", "xlsx", "ods", "csv" -> FileCategory.EXCEL
                "epub", "mobi", "azw3", "fb2" -> FileCategory.EBOOKS
                "apk", "xapk", "apks" -> FileCategory.APKS
                "zip", "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "iso" -> FileCategory.ARCHIVES
                "txt", "md", "log", "json", "xml", "html", "htm", "kt", "java", "py", "js", "ts", "yml", "yaml", "ttf", "otf" ->
                    FileCategory.DOCUMENTS
                else -> FileCategory.ALL
            }
        }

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
            context.contentResolver.query(
                uri,
                projection,
                effectiveSelection,
                selectionArgs,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { cursor ->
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
                        val f = File(path)
                        if (!f.exists() || f.isDirectory) continue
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
        return out.distinctBy { it.path }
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
                    } else if (!child.name.startsWith(".") && child.length() > 0L && !collected.containsKey(child.absolutePath)) {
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
        colorTags: Map<String, ColorTag>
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
                colorTags = colorTags
            ).forEach { collected.putIfAbsent(it.path, it) }
        }

        // Only index non-A/V documents/packages/archives from MediaStore.Files so Images/Video/Audio counts stay exact
        val docCategories = setOf(
            FileCategory.DOCUMENTS, FileCategory.PDFS, FileCategory.WORD, FileCategory.PPT,
            FileCategory.EXCEL, FileCategory.EBOOKS, FileCategory.APKS, FileCategory.ARCHIVES
        )
        querySingleMediaStoreUri(
            uri = MediaStore.Files.getContentUri("external"),
            forcedCategory = null,
            bookmarks = bookmarks,
            colorTags = colorTags
        ).forEach { item ->
            if (item.category in docCategories) {
                collected.putIfAbsent(item.path, item)
            }
        }

        if (hasAllFilesAccess()) {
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
                if (file.renameTo(target)) {
                    moved++
                    changedPaths += target.absolutePath
                } else {
                    file.copyTo(target, overwrite = true)
                    if (file.delete()) {
                        moved++
                        changedPaths += target.absolutePath
                    }
                }
            }
            if (changedPaths.isNotEmpty()) scanMedia(changedPaths)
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
        }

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
            val target = File(parentPath, name.trim())
            if (target.exists()) throw IllegalStateException("\"$name\" already exists")
            if (!target.mkdirs()) throw IllegalStateException("Cannot create folder here")
            scanMedia(listOf(target.absolutePath))
            target
        }
    }

    suspend fun renameFile(path: String, newName: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(path)
            if (!src.exists()) throw IllegalStateException("File not found")
            val parent = src.parentFile ?: throw IllegalStateException("Cannot resolve parent directory")
            val dest = File(parent, newName.trim())
            if (dest.exists()) throw IllegalStateException("\"$newName\" already exists")
            if (!src.renameTo(dest)) throw IllegalStateException("Rename failed")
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
                    val uri = Uri.parse(srcPath)
                    val displayName = resolveContentDisplayName(uri) ?: "file_${System.currentTimeMillis()}"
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
                var target = File(destDir, src.name)
                if (target.absolutePath == src.absolutePath) continue
                if (target.exists() && !move) target = uniqueChild(destDir, src.name)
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
                    if (move) scanPaths += src.absolutePath
                }
            }
            if (scanPaths.isNotEmpty()) scanMedia(scanPaths)
            count
        }
    }

    private fun resolveContentDisplayName(uri: Uri): String? = runCatching {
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

    // Managed Recycle Bin
    suspend fun moveToTrash(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val meta = dataStore.getTrashMetadata().toMutableMap()
            var count = 0
            val scanPaths = mutableListOf<String>()
            for (path in paths) {
                val src = File(path)
                if (!src.exists()) continue
                val origSize = directorySize(src)
                val dest = uniqueChild(trashDir, src.name)
                val moved = src.renameTo(dest) || (src.copyRecursively(dest, overwrite = true) && src.deleteRecursively())
                if (moved) {
                    meta[dest.absolutePath] = TrashMetadata(
                        trashPath = dest.absolutePath,
                        originalPath = src.absolutePath,
                        originalName = src.name,
                        deletedAtMillis = System.currentTimeMillis(),
                        sizeBytes = origSize
                    )
                    scanPaths += src.absolutePath
                    count++
                }
            }
            dataStore.saveTrashMetadata(meta)
            if (scanPaths.isNotEmpty()) scanMedia(scanPaths)
            count
        }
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
            val metaMap = dataStore.getTrashMetadata().toMutableMap()
            val meta = metaMap[trashPath]
            val target = resolveRestoreTarget(meta?.originalPath, src.name)
            if (!src.renameTo(target)) {
                src.copyRecursively(target, overwrite = true)
                src.deleteRecursively()
            }
            metaMap.remove(trashPath)
            dataStore.saveTrashMetadata(metaMap)
            scanMedia(listOf(target.absolutePath))
            target.absolutePath
        }
    }

    suspend fun restoreManyFromTrash(trashPaths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val metaMap = dataStore.getTrashMetadata().toMutableMap()
            val scanned = mutableListOf<String>()
            var restored = 0
            for (trashPath in trashPaths) {
                val src = File(trashPath)
                if (!src.exists()) continue
                val meta = metaMap[trashPath]
                val target = resolveRestoreTarget(meta?.originalPath, src.name)
                if (src.renameTo(target) || (src.copyRecursively(target, overwrite = true) && src.deleteRecursively())) {
                    metaMap.remove(trashPath)
                    scanned += target.absolutePath
                    restored++
                }
            }
            dataStore.saveTrashMetadata(metaMap)
            if (scanned.isNotEmpty()) scanMedia(scanned)
            restored
        }
    }

    suspend fun shredPermanently(paths: List<String>): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val metaMap = dataStore.getTrashMetadata().toMutableMap()
            var count = 0
            val scanPaths = mutableListOf<String>()
            for (path in paths) {
                val file = File(path)
                if (!file.exists()) continue
                shredFileRecursive(file)
                metaMap.remove(path)
                scanPaths += path
                count++
            }
            dataStore.saveTrashMetadata(metaMap)
            if (scanPaths.isNotEmpty()) scanMedia(scanPaths)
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

    // Encrypted Biometric Private Vault (EncryptedFile AES256-GCM)
    private fun vaultMasterKey(): MasterKey = MasterKey.Builder(context, VAULT_KEY_ALIAS)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private fun legacyVaultMasterKey(): MasterKey = MasterKey.Builder(context)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()

    private fun openVaultInputWithFallback(encFile: File): InputStream {
        return try {
            val primary = EncryptedFile.Builder(
                context,
                encFile,
                vaultMasterKey(),
                EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
            ).build()
            primary.openFileInput()
        } catch (primaryErr: Exception) {
            if (primaryErr is GeneralSecurityException || primaryErr is IOException || primaryErr is SecurityException) {
                // Fallback for vault files encrypted prior to dedicated VAULT_KEY_ALIAS
                val legacy = EncryptedFile.Builder(
                    context,
                    encFile,
                    legacyVaultMasterKey(),
                    EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
                ).build()
                legacy.openFileInput()
            } else {
                throw primaryErr
            }
        }
    }

    suspend fun encryptIntoVault(sourcePath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(sourcePath)
            if (!src.exists() || src.isDirectory) throw IllegalStateException("Select a valid file for Vault")
            val idName = "${System.currentTimeMillis()}_${src.name}.aes"
            val encTarget = File(vaultDir, idName)
            val metaFile = File(vaultMetaDir, "$idName.meta")
            var succeeded = false
            try {
                val encryptedFile = EncryptedFile.Builder(
                    context,
                    encTarget,
                    vaultMasterKey(),
                    EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
                ).build()

                FileInputStream(src).use { input ->
                    encryptedFile.openFileOutput().use { output ->
                        input.copyTo(output, bufferSize = 8192)
                    }
                }
                metaFile.writeText("${src.name}\n${src.absolutePath}")
                succeeded = true
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Vault encryption key unavailable on this device", e)
            } finally {
                if (!succeeded) {
                    runCatching { encTarget.delete() }
                    runCatching { metaFile.delete() }
                }
            }
            src.delete()
            scanMedia(listOf(src.absolutePath))
            encTarget
        }
    }

    suspend fun decryptVaultFileToCache(vaultPath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = File(vaultPath)
            if (!encFile.exists()) throw IllegalStateException("Vault file not found")
            val metaLines = File(vaultMetaDir, "${encFile.name}.meta").takeIf { it.exists() }?.readLines()
            val displayName = metaLines?.firstOrNull()?.let { File(it).name }
                ?: encFile.name.removeSuffix(".aes")
            val previewDir = File(context.cacheDir, "vault_preview").apply { mkdirs() }
            val uniquePrefix = encFile.name.hashCode().toUInt().toString(16)
            val outFile = File(previewDir, "${uniquePrefix}_$displayName")
            var succeeded = false
            try {
                openVaultInputWithFallback(encFile).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, bufferSize = 8192)
                    }
                }
                succeeded = true
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Unable to decrypt Vault file (keystore key changed)", e)
            } finally {
                if (!succeeded) {
                    runCatching { outFile.delete() }
                }
            }
            outFile
        }
    }

    suspend fun restoreFromVault(vaultPath: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = File(vaultPath)
            if (!encFile.exists()) throw IllegalStateException("Vault file not found")
            val metaFile = File(vaultMetaDir, "${encFile.name}.meta")
            val metaLines = if (metaFile.exists()) metaFile.readLines() else emptyList()
            val origName = metaLines.getOrNull(0) ?: encFile.name.removeSuffix(".aes")
            val origPath = metaLines.getOrNull(1)
            val dest = resolveRestoreTarget(origPath, origName)
            var succeeded = false
            try {
                openVaultInputWithFallback(encFile).use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output, bufferSize = 8192)
                    }
                }
                succeeded = true
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Unable to restore Vault file (keystore key changed)", e)
            } finally {
                if (!succeeded) {
                    runCatching { dest.delete() }
                }
            }
            encFile.delete()
            metaFile.delete()
            scanMedia(listOf(dest.absolutePath))
            dest.absolutePath
        }
    }

    private fun listVaultItems(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        sortOrder: SortOrder
    ): List<FileItem> {
        val items = vaultDir.listFiles().orEmpty()
            .filter { it.isFile }
            .map { encFile ->
                val metaFile = File(vaultMetaDir, "${encFile.name}.meta")
                val origName = if (metaFile.exists()) {
                    metaFile.readLines().firstOrNull() ?: encFile.name
                } else {
                    encFile.name.removeSuffix(".aes")
                }
                val cat = inferCategory(origName)
                val ext = origName.substringAfterLast('.', "").lowercase()
                val mime = FileOpener.resolveMimeType(origName)
                FileItem(
                    id = encFile.absolutePath,
                    name = origName,
                    path = encFile.absolutePath,
                    parentPath = vaultDir.absolutePath,
                    volumeKind = StorageVolumeKind.VAULT,
                    isDirectory = false,
                    category = cat,
                    extension = ext,
                    mimeCategory = mimeCategoryFor(cat, mime),
                    sizeBytes = encFile.length(),
                    formattedSize = formatFileSize(encFile.length()),
                    modifiedMillis = encFile.lastModified(),
                    formattedDate = formatRelativeDate(encFile.lastModified()),
                    mimeType = mime,
                    isBookmarked = encFile.absolutePath in bookmarks,
                    isEncrypted = true,
                    colorTag = colorTags[encFile.absolutePath]
                )
            }
        return sortItems(items.distinctBy { it.path }, sortOrder)
    }

    // Archive Engine (.zip creation + .zip, .tar, .gz, .7z browsing & extraction via commons-compress)
    suspend fun compressToZip(
        sourcePaths: List<String>,
        destDirPath: String,
        archiveName: String
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val destDir = File(destDirPath)
            val finalName = if (archiveName.endsWith(".zip", ignoreCase = true)) archiveName else "$archiveName.zip"
            val zipFile = uniqueChild(destDir, finalName)
            ZipArchiveOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                for (path in sourcePaths) {
                    val src = File(path)
                    if (src.exists()) addZipEntryRecursive(zos, src, src.name)
                }
            }
            scanMedia(listOf(zipFile.absolutePath))
            zipFile
        }
    }

    private fun addZipEntryRecursive(zos: ZipArchiveOutputStream, file: File, entryName: String) {
        if (file.isDirectory) {
            val entry = ZipArchiveEntry("$entryName/")
            zos.putArchiveEntry(entry)
            zos.closeArchiveEntry()
            file.listFiles().orEmpty().forEach { child ->
                addZipEntryRecursive(zos, child, "$entryName/${child.name}")
            }
        } else {
            val entry = ZipArchiveEntry(file, entryName)
            zos.putArchiveEntry(entry)
            FileInputStream(file).use { it.copyTo(zos, bufferSize = 8192) }
            zos.closeArchiveEntry()
        }
    }

    suspend fun listArchiveEntries(archivePath: String): List<ArchiveEntryInfo> = withContext(Dispatchers.IO) {
        val isContentUri = archivePath.startsWith("content://")
        val displayName = if (isContentUri) {
            resolveContentDisplayName(Uri.parse(archivePath)) ?: ""
        } else {
            File(archivePath).name
        }
        val lower = displayName.lowercase()
        val entries = mutableListOf<ArchiveEntryInfo>()
        runCatching {
            when {
                lower.endsWith(".zip") -> {
                    openStreamForPathOrUri(archivePath)?.use { raw ->
                        ZipArchiveInputStream(BufferedInputStream(raw)).use { zis ->
                            var e = zis.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = zis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                    openStreamForPathOrUri(archivePath)?.use { raw ->
                        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(raw))).use { tis ->
                            var e = tis.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar") -> {
                    openStreamForPathOrUri(archivePath)?.use { raw ->
                        TarArchiveInputStream(BufferedInputStream(raw)).use { tis ->
                            var e = tis.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".gz") -> {
                    val file = if (!isContentUri) File(archivePath) else null
                    val size = file?.length() ?: 0L
                    val innerName = displayName.substringBeforeLast('.', displayName)
                    entries += ArchiveEntryInfo(innerName, false, size, formatFileSize(size))
                }
                lower.endsWith(".7z") -> {
                    withResolvedReadablePath(archivePath, "7z") { localPath ->
                        SevenZFile.Builder().setFile(File(localPath)).get().use { sz ->
                            var e: SevenZArchiveEntry? = sz.nextEntry
                            while (e != null && entries.size < 300) {
                                entries += ArchiveEntryInfo(e.name, e.isDirectory, e.size, formatFileSize(e.size.coerceAtLeast(0L)))
                                e = sz.nextEntry
                            }
                        }
                    }
                }
            }
        }
        entries
    }

    suspend fun extractArchive(archivePath: String, destParentPath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val isContentUri = archivePath.startsWith("content://")
            val displayName = if (isContentUri) {
                resolveContentDisplayName(Uri.parse(archivePath)) ?: "Archive"
            } else {
                File(archivePath).name
            }
            val lower = displayName.lowercase()
            val folderName = displayName.substringBeforeLast('.').substringBeforeLast(".tar").ifBlank { "Extracted" }
            val destDir = uniqueChild(File(destParentPath), folderName).apply { mkdirs() }
            val canonicalDest = destDir.canonicalPath
            val canonicalPrefix = if (canonicalDest.endsWith(File.separator)) {
                canonicalDest
            } else {
                "$canonicalDest${File.separator}"
            }

            fun safeOut(name: String): File {
                val out = File(destDir, name)
                val canonicalOut = out.canonicalPath
                if (canonicalOut != canonicalDest && !canonicalOut.startsWith(canonicalPrefix)) {
                    throw SecurityException("Blocked unsafe archive entry: $name")
                }
                return out
            }

            when {
                lower.endsWith(".zip") -> {
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        ZipArchiveInputStream(BufferedInputStream(ins)).use { zis ->
                            var e = zis.nextEntry
                            while (e != null) {
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { zis.copyTo(it, bufferSize = 8192) }
                                }
                                e = zis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar.gz") || lower.endsWith(".tgz") -> {
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        TarArchiveInputStream(GzipCompressorInputStream(BufferedInputStream(ins))).use { tis ->
                            var e = tis.nextEntry
                            while (e != null) {
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { tis.copyTo(it, bufferSize = 8192) }
                                }
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".tar") -> {
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        TarArchiveInputStream(BufferedInputStream(ins)).use { tis ->
                            var e = tis.nextEntry
                            while (e != null) {
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { tis.copyTo(it, bufferSize = 8192) }
                                }
                                e = tis.nextEntry
                            }
                        }
                    }
                }
                lower.endsWith(".gz") -> {
                    val out = safeOut(displayName.substringBeforeLast('.', "decompressed").ifBlank { "decompressed" })
                    val raw = openStreamForPathOrUri(archivePath)
                        ?: throw IllegalStateException("Cannot open archive")
                    raw.use { ins ->
                        GzipCompressorInputStream(BufferedInputStream(ins)).use { gis ->
                            FileOutputStream(out).use { gis.copyTo(it, bufferSize = 8192) }
                        }
                    }
                }
                lower.endsWith(".7z") -> {
                    withResolvedReadablePath(archivePath, "7z") { localPath ->
                        SevenZFile.Builder().setFile(File(localPath)).get().use { sz ->
                            var e = sz.nextEntry
                            val buf = ByteArray(8192)
                            while (e != null) {
                                val out = safeOut(e.name)
                                if (e.isDirectory) out.mkdirs() else {
                                    out.parentFile?.mkdirs()
                                    FileOutputStream(out).use { fos ->
                                        var read = sz.read(buf)
                                        while (read > 0) {
                                            fos.write(buf, 0, read)
                                            read = sz.read(buf)
                                        }
                                    }
                                }
                                e = sz.nextEntry
                            }
                        }
                    }
                }
                else -> throw IllegalStateException("Extraction supported for .zip, .tar, .tar.gz, .gz, .7z")
            }
            scanMedia(listOf(destDir.absolutePath))
            destDir
        }
    }

    suspend fun readTextPreview(filePath: String, maxBytes: Int = 256_000): Pair<String, Boolean> =
        withContext(Dispatchers.IO) {
            val ins = openStreamForPathOrUri(filePath) ?: return@withContext ("File not found." to false)
            ins.use { stream ->
                val buf = ByteArray(maxBytes + 1)
                var read = 0
                while (read < buf.size) {
                    val c = stream.read(buf, read, buf.size - read)
                    if (c <= 0) break
                    read += c
                }
                val truncated = read > maxBytes
                val textLen = if (truncated) maxBytes else read
                String(buf, 0, textLen, Charsets.UTF_8) to truncated
            }
        }

    fun scanMedia(paths: List<String>) {
        if (paths.isNotEmpty()) {
            runCatching {
                MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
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
        val cat = if (isDir) FileCategory.ALL else inferCategory(file.name)
        val ext = if (isDir) "" else file.name.substringAfterLast('.', "").lowercase()
        val mime = if (isDir) "inode/directory" else FileOpener.resolveMimeType(file.name)
        val size = if (isDir) 0L else file.length()
        val mod = file.lastModified()
        val thumb = if (!isDir && (cat == FileCategory.IMAGES || cat == FileCategory.VIDEOS)) {
            Uri.fromFile(file).toString()
        } else null
        return FileItem(
            id = file.absolutePath,
            name = file.name,
            path = file.absolutePath,
            parentPath = file.parent ?: "",
            volumeKind = volumeKind,
            isDirectory = isDir,
            category = cat,
            extension = ext,
            mimeCategory = if (isDir) "folder" else mimeCategoryFor(cat, mime),
            sizeBytes = size,
            formattedSize = if (isDir) "Folder" else formatFileSize(size),
            modifiedMillis = mod,
            formattedDate = formatRelativeDate(mod),
            mimeType = mime,
            childCount = 0,
            thumbnailUri = thumb,
            isBookmarked = file.absolutePath in bookmarks,
            isEncrypted = volumeKind == StorageVolumeKind.VAULT,
            colorTag = colorTags[file.absolutePath]
        )
    }

    private fun mimeCategoryFor(cat: FileCategory, mime: String): String = when (cat) {
        FileCategory.IMAGES -> "image"
        FileCategory.VIDEOS -> "video"
        FileCategory.AUDIO -> "audio"
        FileCategory.PDFS -> "pdf"
        FileCategory.WORD -> "word"
        FileCategory.PPT -> "ppt"
        FileCategory.EXCEL -> "excel"
        FileCategory.APKS -> "apk"
        FileCategory.ARCHIVES -> "archive"
        else -> mime.substringBefore('/').ifBlank { "file" }
    }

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

    fun uniqueChild(parent: File, baseName: String): File {
        var candidate = File(parent, baseName)
        if (!candidate.exists()) return candidate
        val stem = baseName.substringBeforeLast('.', baseName)
        val ext = if (baseName.contains('.')) ".${baseName.substringAfterLast('.')}" else ""
        var i = 1
        while (candidate.exists()) {
            candidate = File(parent, "$stem ($i)$ext")
            i++
        }
        return candidate
    }

    private fun formatRelativeDate(millis: Long): String {
        if (millis <= 0L) return "Unknown"
        val diff = (System.currentTimeMillis() - millis).coerceAtLeast(0L)
        val minutes = diff / 60_000L
        val hours = minutes / 60L
        val days = hours / 24L
        return when {
            minutes < 2 -> "Just now"
            minutes < 60 -> "${minutes}m ago"
            hours < 24 -> "${hours}h ago"
            days == 1L -> "Yesterday"
            days < 7 -> "${days}d ago"
            else -> SimpleDateFormat("dd MMM yyyy", Locale.getDefault()).format(Date(millis))
        }
    }
}
