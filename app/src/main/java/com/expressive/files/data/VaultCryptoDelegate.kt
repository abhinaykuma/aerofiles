package com.expressive.files.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.expressive.files.data.security.LegacyCredentialReader
import com.expressive.files.data.security.TinkKeyManager
import com.expressive.files.data.security.VaultStreamingEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.GeneralSecurityException

/**
 * Isolated Private Vault crypto delegate backed by Google Tink StreamingAead (`AERO_V2`)
 * with AEAD-encrypted metadata sidecars, seamless fallback to legacy v1 `EncryptedFile` entries,
 * in-memory streaming previews for images/text, and strict temp preview cache wiping.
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
            val idName = "${System.currentTimeMillis()}_${src.name}.aes"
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
     * Decrypts a Vault text file up to [maxBytes] purely inside memory without creating a plaintext
     * cache file on disk.
     */
    suspend fun readVaultTextPreview(vaultPath: String, maxBytes: Int = 256_000): Result<Pair<String, Boolean>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val encFile = File(vaultPath)
                try {
                    engine.openDecryptingStream(encFile).use { stream ->
                        val buf = ByteArray(maxBytes + 1)
                        var total = 0
                        while (total < buf.size) {
                            val n = stream.read(buf, total, buf.size - total)
                            if (n <= 0) break
                            total += n
                        }
                        val truncated = total > maxBytes
                        val len = if (truncated) maxBytes else total
                        String(buf, 0, len, Charsets.UTF_8) to truncated
                    }
                } catch (e: GeneralSecurityException) {
                    throw IllegalStateException("Unable to decrypt Vault text (keystore key changed)", e)
                }
            }
        }

    /**
     * Decodes a sampled [Bitmap] directly from the decrypting stream in RAM without writing
     * plaintext image bytes to `cacheDir`.
     */
    suspend fun decodeVaultBitmapSampled(
        vaultPath: String,
        reqWidth: Int = 2048,
        reqHeight: Int = 2048
    ): Result<Bitmap?> = withContext(Dispatchers.IO) {
        runCatching {
            val encFile = File(vaultPath)
            try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                engine.openDecryptingStream(encFile).use { stream ->
                    BitmapFactory.decodeStream(stream, null, bounds)
                }
                var sample = 1
                val h = bounds.outHeight
                val w = bounds.outWidth
                if (h > reqHeight || w > reqWidth) {
                    val halfH = h / 2
                    val halfW = w / 2
                    while (halfH / sample >= reqHeight && halfW / sample >= reqWidth) {
                        sample *= 2
                    }
                }
                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
                engine.openDecryptingStream(encFile).use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOpts)
                }
            } catch (e: GeneralSecurityException) {
                throw IllegalStateException("Unable to decrypt Vault image (keystore key changed)", e)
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
            .filter { it.isFile }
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
        const val VAULT_PREVIEW_DIR = "vault_preview"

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
