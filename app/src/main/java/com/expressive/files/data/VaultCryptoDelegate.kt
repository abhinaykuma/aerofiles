package com.expressive.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.expressive.files.data.security.LegacyCredentialReader
import com.expressive.files.data.security.TinkKeyManager
import com.expressive.files.data.security.VaultStreamingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.util.UUID

/**
 * Isolated Private Vault crypto delegate backed by Google Tink StreamingAead (`AERO_V2`)
 * with AEAD-encrypted metadata sidecars, immutable UUID filenames + AAD for O(1) renames,
 * seamless fallback to legacy v1/v2 entries, OOM-capped in-memory previews, and strict
 * temp preview cache wiping.
 */
internal class VaultCryptoDelegate(
    private val context: Context,
    private val vaultDir: () -> File,
    private val vaultMetaDir: () -> File,
    private val resolveRestoreTarget: (originalPath: String?, fallbackName: String) -> File,
    private val scanMedia: (List<String>) -> Unit,
    private val sortItems: (List<FileItem>, SortOrder) -> List<FileItem>
) {

    private val engine by lazy {
        VaultStreamingEngine(
            streamingAeadProvider = { TinkKeyManager.getVaultStreamingAead(context) },
            metadataAeadProvider = { TinkKeyManager.getVaultSecretsAead(context) },
            legacyInputOpener = { encFile -> LegacyCredentialReader.openLegacyVaultFileInput(context, encFile) }
        )
    }

    suspend fun encryptIntoVault(sourcePath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(sourcePath)
            if (!src.exists() || src.isDirectory) throw IllegalStateException("Select a valid file for Vault")
            // Use an immutable random UUID as physical filename + AAD so display renames stay O(1).
            val idName = "${UUID.randomUUID()}.aes"
            val encTarget = File(vaultDir(), idName)
            val metaFile = File(vaultMetaDir(), "$idName.meta")
            var succeeded = false
            try {
                FileInputStream(src).use { input ->
                    engine.encryptStreamToFile(input, encTarget)
                }
                engine.writeEncryptedMetadata(metaFile, src.name, src.absolutePath)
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

    /**
     * O(1) Vault display rename: updates only the AEAD-encrypted `.meta` sidecar without renaming
     * the physical UUID ciphertext or altering its immutable AAD.
     */
    suspend fun renameVaultItem(vaultPath: String, newDisplayName: String): Result<File> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encFile = File(vaultPath)
                if (!encFile.exists()) throw IllegalStateException("Vault file not found")
                val safeName = com.expressive.files.domain.fileops.AtomicFileOperations
                    .validateSingleSegmentName(newDisplayName)
                val metaFile = File(vaultMetaDir(), "${encFile.name}.meta")
                val existing = engine.readMetadata(metaFile)
                val existingParent = existing?.second?.let { File(it).parentFile?.absolutePath }
                val updatedOrigPath = if (!existingParent.isNullOrBlank()) {
                    File(existingParent, safeName).absolutePath
                } else {
                    safeName
                }
                engine.writeEncryptedMetadata(metaFile, safeName, updatedOrigPath)
                encFile
            }
        }

    /**
     * Decrypts a Vault text file up to [maxBytes] (strictly capped at [MAX_TEXT_PREVIEW_BYTES] = 15 MB)
     * purely inside memory without creating a plaintext cache file on disk.
     */
    suspend fun readVaultTextPreview(
        vaultPath: String,
        maxBytes: Int = DEFAULT_TEXT_PREVIEW_BYTES
    ): Result<Pair<String, Boolean>> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = File(vaultPath)
            try {
                engine.openDecryptingStream(encFile).use { stream ->
                    readBoundedTextFromStream(stream, maxBytes)
                }
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Unable to decrypt Vault text (keystore key changed)", e)
            }
        }
    }

    /**
     * Decrypts seek-dependent Vault media/documents (PDF, Video, Office, Archives) into a bounded
     * preview cache wiped immediately on viewer dismiss, Vault lock, or backgrounding.
     */
    suspend fun decryptVaultFileToCache(vaultPath: String): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = File(vaultPath)
            if (!encFile.exists()) throw IllegalStateException("Vault file not found")
            val metaFile = File(vaultMetaDir(), "${encFile.name}.meta")
            val parsedMeta = engine.readMetadata(metaFile)
            val displayName = parsedMeta?.first?.let { File(it).name }
                ?: encFile.name.removeSuffix(".aes")
            val previewDir = File(context.cacheDir, VAULT_PREVIEW_DIR).apply { mkdirs() }
            val uniquePrefix = encFile.name.hashCode().toUInt().toString(16)
            val outFile = File(previewDir, "${uniquePrefix}_$displayName")
            var succeeded = false
            try {
                engine.openDecryptingStream(encFile).use { input ->
                    FileOutputStream(outFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                succeeded = true
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Unable to decrypt Vault file (keystore key changed)", e)
            } catch (e: IOException) {
                if (TinkKeyManager.isKeystoreOrCryptoFailure(e)) {
                    throw IllegalStateException("Unable to decrypt Vault file (keystore key changed)", e)
                }
                throw e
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
            val metaFile = File(vaultMetaDir(), "${encFile.name}.meta")
            val parsedMeta = engine.readMetadata(metaFile)
            val origName = parsedMeta?.first ?: encFile.name.removeSuffix(".aes")
            val origPath = parsedMeta?.second
            val dest = resolveRestoreTarget(origPath, origName)
            var succeeded = false
            try {
                engine.openDecryptingStream(encFile).use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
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

    fun listVaultItems(
        bookmarks: Set<String>,
        colorTags: Map<String, ColorTag>,
        sortOrder: SortOrder
    ): List<FileItem> {
        val dir = vaultDir()
        val items = dir.listFiles().orEmpty()
            .filter { it.isFile && !it.name.endsWith(".tmp") }
            .map { encFile ->
                val metaFile = File(vaultMetaDir(), "${encFile.name}.meta")
                val origName = engine.readMetadata(metaFile)?.first
                    ?: encFile.name.removeSuffix(".aes")
                val cat = FileOpener.resolveCategory(origName)
                val ext = origName.substringAfterLast('.', "").lowercase()
                val mime = FileOpener.resolveMimeType(origName)
                FileItem(
                    id = encFile.absolutePath,
                    name = origName,
                    path = encFile.absolutePath,
                    parentPath = dir.absolutePath,
                    volumeKind = StorageVolumeKind.VAULT,
                    isDirectory = false,
                    category = cat,
                    extension = ext,
                    mimeCategory = FileOpener.resolveMimeCategory(cat, mime),
                    sizeBytes = encFile.length(),
                    formattedSize = formatFileSize(encFile.length()),
                    modifiedMillis = encFile.lastModified(),
                    formattedDate = DateFormatUtils.formatRelativeDate(encFile.lastModified()),
                    mimeType = mime,
                    isBookmarked = encFile.absolutePath in bookmarks,
                    isEncrypted = true,
                    colorTag = colorTags[encFile.absolutePath]
                )
            }
        return sortItems(items.distinctBy { it.path }, sortOrder)
    }

    companion object {
        fun saveVaultPdf(context: Context, preview: File, target: File) {
            val engine = VaultStreamingEngine(
                { TinkKeyManager.getVaultStreamingAead(context) },
                { TinkKeyManager.getVaultSecretsAead(context) },
                { error("Encryption only") }
            )
            preview.inputStream().use { engine.encryptStreamToFile(it, target) }
        }

        const val VAULT_PREVIEW_DIR = "vault_preview"
        const val DEFAULT_TEXT_PREVIEW_BYTES = 256 * 1024
        const val MAX_TEXT_PREVIEW_BYTES = 15 * 1024 * 1024

        /**
         * Reads at most `min(requestedMaxBytes, MAX_TEXT_PREVIEW_BYTES)` (15 MB hard ceiling)
         * incrementally in chunks to avoid upfront multi-megabyte buffer allocations and OOM.
         */
        fun readBoundedTextFromStream(
            stream: InputStream,
            requestedMaxBytes: Int = DEFAULT_TEXT_PREVIEW_BYTES
        ): Pair<String, Boolean> {
            val effectiveMax = requestedMaxBytes.coerceIn(1, MAX_TEXT_PREVIEW_BYTES)
            val chunk = ByteArray(16 * 1024)
            val out = ByteArrayOutputStream(minOf(effectiveMax, 64 * 1024))
            var total = 0
            var truncated = false
            while (true) {
                val remaining = effectiveMax - total
                if (remaining <= 0) {
                    if (stream.read() != -1) truncated = true
                    break
                }
                val toRead = minOf(chunk.size, remaining)
                val n = stream.read(chunk, 0, toRead)
                if (n <= 0) break
                out.write(chunk, 0, n)
                total += n
            }
            return out.toString(Charsets.UTF_8.name()) to truncated
        }

        /**
         * Decodes a sampled [Bitmap] bounded to target screen dimensions without allocating full
         * 40 MP+ bitmaps in RAM.
         */
        fun decodeSampledBitmapFromStream(
            openStream: () -> InputStream?,
            reqWidth: Int,
            reqHeight: Int
        ): Bitmap? {
            val safeW = reqWidth.coerceIn(480, 2048)
            val safeH = reqHeight.coerceIn(480, 2048)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (!readImageBounds(openStream) { BitmapFactory.decodeStream(it, null, bounds) }) return null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            var sample = 1
            val halfH = bounds.outHeight / 2
            val halfW = bounds.outWidth / 2
            while (halfH / sample >= safeH || halfW / sample >= safeW) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            return try {
                openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
            } catch (_: OutOfMemoryError) {
                // Retry at double downsample if device heap is constrained
                decodeOpts.inSampleSize = sample * 2
                runCatching { openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) } }.getOrNull()
            }
        }

        fun wipePreviewCache(context: Context) {
            val previewDir = File(context.cacheDir, VAULT_PREVIEW_DIR)
            if (previewDir.exists()) {
                previewDir.listFiles()?.forEach { child ->
                    runCatching { child.deleteRecursively() }
                }
                runCatching { previewDir.deleteRecursively() }
            }
        }
    }
}

internal fun readImageBounds(open: () -> InputStream?, probe: (InputStream) -> Any?): Boolean =
    // A bounds-only BitmapFactory decode fills Options but returns null even on success.
    open()?.use { probe(it); true } ?: false
