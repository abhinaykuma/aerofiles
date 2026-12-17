package com.expressive.files.data.security

import com.google.crypto.tink.Aead
import com.google.crypto.tink.StreamingAead
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException

/**
 * Streaming AEAD Vault file and metadata encryption engine backed by Google Tink.
 *
 * File format (`v2`):
 * - Bytes `0..7`: 8-byte magic header `AERO_V2\u0000`
 * - Bytes `8..N`: Tink `StreamingAead` (`AES256_GCM_HKDF_1MB`) ciphertext stream bound with
 *   Associated Authenticated Data (`AAD`) equal to the target filename/id.
 *
 * Files lacking the `AERO_V2\u0000` header transparently fall back to the legacy v1 reader
 * (`EncryptedFile` `AES256_GCM_HKDF_4KB`) for zero-loss backward compatibility.
 */
internal class VaultStreamingEngine(
    private val streamingAeadProvider: () -> StreamingAead,
    private val metadataAeadProvider: () -> Aead,
    private val legacyInputOpener: (File) -> InputStream
) {

    fun encryptStreamToFile(
        input: InputStream,
        targetFile: File,
        associatedData: ByteArray = targetFile.name.toByteArray(Charsets.UTF_8)
    ) {
        val tempFile = File.createTempFile("vault-", ".tmp", targetFile.parentFile)
        var succeeded = false
        try {
            FileOutputStream(tempFile).use { fos ->
                fos.write(FILE_MAGIC_V2)
                streamingAeadProvider().newEncryptingStream(fos, associatedData).use { encOut ->
                    val bufferedOut = BufferedOutputStream(encOut, STREAM_BUFFER_BYTES)
                    val buffer = ByteArray(STREAM_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        bufferedOut.write(buffer, 0, read)
                    }
                    bufferedOut.flush()
                }
            }
                if (!tempFile.renameTo(targetFile)) {
                throw IOException("Failed to finalize encrypted Vault file ${targetFile.name}")
            }
            succeeded = true
        } finally {
            if (!succeeded) {
                runCatching { tempFile.delete() }
            }
        }
    }

    fun openDecryptingStream(
        encFile: File,
        associatedData: ByteArray = encFile.name.toByteArray(Charsets.UTF_8)
    ): InputStream {
        if (!encFile.exists()) throw IOException("Vault file not found: ${encFile.name}")
        val buffered = BufferedInputStream(FileInputStream(encFile), STREAM_BUFFER_BYTES)
        try {
            buffered.mark(FILE_MAGIC_V2.size)
            val header = ByteArray(FILE_MAGIC_V2.size)
            val readLen = readFullyUpTo(buffered, header)
            return if (readLen == FILE_MAGIC_V2.size && header.contentEquals(FILE_MAGIC_V2)) {
                streamingAeadProvider().newDecryptingStream(buffered, associatedData)
            } else {
                runCatching { buffered.close() }
                legacyInputOpener(encFile)
            }
        } catch (error: Throwable) {
            runCatching { buffered.close() }
            if (TinkKeyManager.isKeystoreOrCryptoFailure(error)) TinkKeyManager.invalidateCached()
            throw error
        }
    }

    fun writeEncryptedMetadata(metaFile: File, origName: String, origPath: String) {
        val tempFile = File.createTempFile("meta-", ".tmp", metaFile.parentFile)
        var succeeded = false
        try {
            val payload = "$origName\n$origPath".toByteArray(Charsets.UTF_8)
            val aad = metaFile.name.toByteArray(Charsets.UTF_8)
            val ciphertext = metadataAeadProvider().encrypt(payload, aad)
            FileOutputStream(tempFile).use { fos ->
                fos.write(META_MAGIC_V2)
                fos.write(ciphertext)
                fos.fd.sync()
            }
                if (!tempFile.renameTo(metaFile)) {
                throw IOException("Failed to finalize encrypted Vault metadata")
            }
            succeeded = true
        } finally {
            if (!succeeded) runCatching { tempFile.delete() }
        }
    }

    fun readMetadata(metaFile: File): Pair<String, String?>? {
        if (!metaFile.exists() || !metaFile.isFile) return null
        val bytes = runCatching { metaFile.readBytes() }.getOrNull() ?: return null
        if (bytes.size > META_MAGIC_V2.size &&
            bytes.copyOfRange(0, META_MAGIC_V2.size).contentEquals(META_MAGIC_V2)
        ) {
            return try {
                val ciphertext = bytes.copyOfRange(META_MAGIC_V2.size, bytes.size)
                val aad = metaFile.name.toByteArray(Charsets.UTF_8)
                val plain = metadataAeadProvider().decrypt(ciphertext, aad).toString(Charsets.UTF_8)
                val lines = plain.lines()
                val name = lines.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
                name to lines.getOrNull(1)
            } catch (e: RuntimeException) {
                TinkKeyManager.invalidateCached()
                null
            } catch (_: IOException) {
                null
            } catch (_: GeneralSecurityException) {
                TinkKeyManager.invalidateCached()
                null
            }
        }
        // Legacy plaintext v1 .meta sidecar fallback
        val lines = bytes.toString(Charsets.UTF_8).lines()
        val name = lines.getOrNull(0)?.takeIf { it.isNotBlank() } ?: return null
        return name to lines.getOrNull(1)
    }

    private fun readFullyUpTo(stream: InputStream, dest: ByteArray): Int {
        var total = 0
        while (total < dest.size) {
            val n = stream.read(dest, total, dest.size - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    companion object {
        val FILE_MAGIC_V2: ByteArray = "AERO_V2\u0000".toByteArray(Charsets.US_ASCII)
        val META_MAGIC_V2: ByteArray = "AERO_M2\u0000".toByteArray(Charsets.US_ASCII)
        private const val STREAM_BUFFER_BYTES = 64 * 1024
    }
}
