package com.expressive.files.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class SharePathValidatorTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun buildFixture(): Triple<SharePolicyRoots, File, File> {
        val root = temp.root
        val dataDir = File(root, "data_app").apply { mkdirs() }
        val filesDir = File(dataDir, "files").apply { mkdirs() }
        val cacheDir = File(dataDir, "cache").apply { mkdirs() }
        val extRoot = File(root, "ext_app").apply { mkdirs() }
        val extFiles = File(extRoot, "files").apply { mkdirs() }
        val extCache = File(extRoot, "cache").apply { mkdirs() }
        val sharedStorage = File(root, "sdcard").apply { mkdirs() }
        val removableStorage = File(root, "sd_removable").apply { mkdirs() }

        val roots = SharePolicyRoots(
            dataDir = dataDir,
            filesDir = filesDir,
            cacheDir = cacheDir,
            externalFilesDir = extFiles,
            externalCacheDir = extCache
        )
        return Triple(roots, sharedStorage, removableStorage)
    }

    private fun touch(file: File, content: String = "test"): File {
        file.parentFile?.mkdirs()
        file.writeText(content)
        return file
    }

    @Test
    fun blocksAllPrivateVaultSecretTrashAndCrashPaths() {
        val (roots, sharedStorage, _) = buildFixture()
        val forbidden = listOf(
            touch(File(roots.filesDir, "vault/uuid.aes")),
            touch(File(roots.filesDir, "vault_meta/uuid.aes.meta")),
            touch(File(roots.filesDir, "datastore/vault_secrets_v2.tink")),
            touch(File(roots.filesDir, "datastore/network_secrets_v2.tink")),
            touch(File(roots.filesDir, ".trash/deleted.jpg")),
            touch(File(roots.dataDir, "shared_prefs/aerofiles_tink_vault_secrets.xml")),
            touch(File(roots.dataDir, "databases/aero.db")),
            touch(File(roots.cacheDir, "${VaultCryptoDelegate.VAULT_PREVIEW_DIR}/decrypted.pdf")),
            touch(File(roots.cacheDir, "last_crash.txt")),
            touch(File(roots.cacheDir, "arbitrary_cache.tmp")),
            touch(File(roots.externalFilesDir, ".trash/trashed_video.mp4")),
            touch(File(roots.externalFilesDir, "updates/update.apk")),
            touch(File(roots.externalCacheDir, "thumb.png")),
            File(sharedStorage, "../data_app/files/vault/uuid.aes")
        )

        for (candidate in forbidden) {
            val res = SharePathValidator.validateShareableFile(candidate, roots)
            assertTrue("Expected blocked for ${candidate.path}", res.isFailure)
        }
    }

    @Test
    fun allowsOrdinaryInternalRemovableAndSafeExportFiles() {
        val (roots, sharedStorage, removableStorage) = buildFixture()
        val allowed = listOf(
            touch(File(sharedStorage, "DCIM/photo.jpg")),
            touch(File(removableStorage, "Movies/big_video.mkv")),
            touch(File(roots.filesDir, "AeroFiles/output.pdf")),
            touch(File(roots.externalFilesDir, "Documents/AeroFiles/export.pdf")),
            touch(File(roots.cacheDir, "shared_staging/crop.png"))
        )

        for (candidate in allowed) {
            val res = SharePathValidator.validateShareableFile(candidate, roots)
            assertTrue("Expected allowed for ${candidate.path}: ${res.exceptionOrNull()}", res.isSuccess)
            assertEquals(candidate.canonicalFile, res.getOrNull())
        }
    }

    @Test
    fun rejectsDirectoriesAndMissingFiles() {
        val (roots, sharedStorage, _) = buildFixture()
        val dir = File(sharedStorage, "Folder").apply { mkdirs() }
        val missing = File(sharedStorage, "does_not_exist.txt")

        assertTrue(SharePathValidator.validateShareableFile(dir, roots).isFailure)
        assertTrue(SharePathValidator.validateShareableFile(missing, roots).isFailure)
    }

    @Test
    fun blocksSymlinkPointingIntoPrivateVaultWhenSupported() {
        val (roots, sharedStorage, _) = buildFixture()
        val vaultTarget = touch(File(roots.filesDir, "vault/secret.aes"), "ciphertext")
        val linkFile = File(sharedStorage, "innocent_name.pdf")
        val created = runCatching {
            Files.createSymbolicLink(linkFile.toPath(), vaultTarget.toPath())
            true
        }.getOrDefault(false)
        if (!created) return

        val res = SharePathValidator.validateShareableFile(linkFile, roots)
        assertTrue("Symlink to Vault must be rejected", res.isFailure)
    }
}
