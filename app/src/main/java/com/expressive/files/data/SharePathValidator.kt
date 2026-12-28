package com.expressive.files.data

import android.content.Context
import com.expressive.files.domain.fileops.AtomicFileOperations
import java.io.File
import java.nio.file.Files

internal data class SharePolicyRoots(
    val dataDir: File?,
    val filesDir: File,
    val cacheDir: File,
    val externalFilesDir: File?,
    val externalCacheDir: File?
) {
    companion object {
        fun fromContext(context: Context): SharePolicyRoots = SharePolicyRoots(
            dataDir = runCatching { context.dataDir }.getOrNull(),
            filesDir = context.filesDir,
            cacheDir = context.cacheDir,
            externalFilesDir = context.getExternalFilesDir(null),
            externalCacheDir = context.externalCacheDir
        )
    }
}

/**
 * Canonical-path and symlink validator guarding every FileProvider / ContentProvider URI grant.
 * Blocks all app-private sensitive locations (Vault blobs/meta/previews, Tink DataStore secrets,
 * SharedPreferences, crash logs, and Recycle Bin internals) even across traversal or symlink attacks.
 */
internal object SharePathValidator {

    private val ALLOWED_FILES_SUBDIRS = setOf("AeroFiles")
    private val ALLOWED_CACHE_SUBDIRS = setOf("shared_staging")
    private val ALLOWED_EXTERNAL_FILES_SUBDIRS = setOf("Documents")

    fun validateShareableFile(context: Context, candidate: File): Result<File> =
        validateShareableFile(candidate, SharePolicyRoots.fromContext(context))

    fun validateShareableFile(candidate: File, roots: SharePolicyRoots): Result<File> {
        if (!candidate.exists() || !candidate.isFile) {
            return Result.failure(IllegalArgumentException("File cannot be shared: ${candidate.name}"))
        }

        val canonical = runCatching { candidate.canonicalFile }.getOrElse {
            return Result.failure(SecurityException("Cannot resolve canonical path for sharing"))
        }
        if (!canonical.exists() || !canonical.isFile) {
            return Result.failure(IllegalArgumentException("Resolved share target is not a readable file"))
        }

        if (!isCanonicalTargetAllowed(canonical, roots)) {
            return Result.failure(SecurityException("Sharing private application or Vault data is not permitted"))
        }

        // If the input path itself is a symlink whose target resolves elsewhere, require both link and target safety.
        val isSymlink = runCatching { Files.isSymbolicLink(candidate.toPath()) }.getOrDefault(false)
        if (isSymlink && !isCanonicalTargetAllowed(canonical, roots)) {
            return Result.failure(SecurityException("Symbolic link target cannot be shared"))
        }

        return Result.success(canonical)
    }

    internal fun isCanonicalTargetAllowed(canonicalFile: File, roots: SharePolicyRoots): Boolean {
        // Explicit high-sensitivity subtrees inside app storage
        val explicitBlocked = buildList {
            add(File(roots.filesDir, "vault"))
            add(File(roots.filesDir, "vault_meta"))
            add(File(roots.filesDir, "datastore"))
            add(File(roots.filesDir, ".trash"))
            add(File(roots.cacheDir, VaultCryptoDelegate.VAULT_PREVIEW_DIR))
            add(File(roots.cacheDir, "last_crash.txt"))
            roots.externalFilesDir?.let { add(File(it, ".trash")) }
            roots.dataDir?.let {
                add(File(it, "shared_prefs"))
                add(File(it, "databases"))
            }
        }
        if (explicitBlocked.any { blocked -> AtomicFileOperations.isSameOrDescendant(blocked, canonicalFile) }) {
            return false
        }

        // Inside filesDir: only explicitly exported AeroFiles outputs are shareable.
        if (AtomicFileOperations.isSameOrDescendant(roots.filesDir, canonicalFile)) {
            return ALLOWED_FILES_SUBDIRS.any { dir ->
                AtomicFileOperations.isSameOrDescendant(File(roots.filesDir, dir), canonicalFile)
            }
        }

        // Inside cacheDir: only explicitly staged share outputs are shareable.
        if (AtomicFileOperations.isSameOrDescendant(roots.cacheDir, canonicalFile)) {
            return ALLOWED_CACHE_SUBDIRS.any { dir ->
                AtomicFileOperations.isSameOrDescendant(File(roots.cacheDir, dir), canonicalFile)
            }
        }

        // Inside externalFilesDir: only Documents exports are shareable (excludes .trash and updates).
        val extFiles = roots.externalFilesDir
        if (extFiles != null && AtomicFileOperations.isSameOrDescendant(extFiles, canonicalFile)) {
            return ALLOWED_EXTERNAL_FILES_SUBDIRS.any { dir ->
                AtomicFileOperations.isSameOrDescendant(File(extFiles, dir), canonicalFile)
            }
        }

        // Inside externalCacheDir: never expose raw cache files externally.
        val extCache = roots.externalCacheDir
        if (extCache != null && AtomicFileOperations.isSameOrDescendant(extCache, canonicalFile)) {
            return false
        }

        // Any other path inside private app dataDir (not already matched by allowed filesDir/cacheDir subdirs) is blocked.
        val dataDir = roots.dataDir
        if (dataDir != null && AtomicFileOperations.isSameOrDescendant(dataDir, canonicalFile)) {
            return false
        }

        return true
    }
}
