package com.expressive.files.domain.updater

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import com.expressive.files.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

sealed interface ApkVerificationResult {
    data class Valid(val sha256Hex: String, val sizeBytes: Long) : ApkVerificationResult
    data class Invalid(val reason: String) : ApkVerificationResult
}

/**
 * Cryptographic pre-install verifier for downloaded GitHub Release APKs.
 *
 * ### How `GET_SIGNING_CERTIFICATES` & Integrity Verification Work
 * 1. **Byte-Length Guard:** Checks that the downloaded `.apk` exists, exceeds `5 MB` (rejecting empty
 *    or HTML error payloads), and matches GitHub's reported `assetSizeBytes` when known.
 * 2. **Local SHA-256 Digest:** Streams the APK in 64 KB chunks on [Dispatchers.IO] through
 *    `MessageDigest.getInstance("SHA-256")` and compares against the release's `.sha256` checksum
 *    (if provided in assets or release notes).
 * 3. **Signing Certificate & Package ID Check (`GET_SIGNING_CERTIFICATES`):**
 *    Uses `PackageManager.getPackageArchiveInfo(apkPath, PackageManager.GET_SIGNING_CERTIFICATES)`
 *    on Android 9+ (API 28+, falling back to `GET_SIGNATURES` on API 26–27) to parse the APK's
 *    signing block and confirm:
 *    - `packageName == BuildConfig.APPLICATION_ID`, and
 *    - the archive's SHA-256 certificate fingerprint matches the currently installed AeroFiles build,
 *      preventing tampered, truncated, or mismatched-key APKs from reaching `PackageInstaller`.
 *    Any failure automatically deletes the partial/invalid APK file.
 */
object ApkVerifier {

    private const val MIN_VALID_APK_BYTES = 5L * 1024L * 1024L // 5 MB

    suspend fun verifyDownloadedApk(
        context: Context,
        apkFile: File,
        expectedSizeBytes: Long,
        expectedSha256Hex: String?
    ): ApkVerificationResult = withContext(Dispatchers.IO) {
        if (!apkFile.exists()) {
            return@withContext ApkVerificationResult.Invalid("Downloaded APK is missing.")
        }

        val actualSize = apkFile.length()
        if (actualSize <= MIN_VALID_APK_BYTES) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid("Downloaded APK is incomplete ($actualSize bytes).")
        }
        if (expectedSizeBytes > 0L && actualSize != expectedSizeBytes) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid(
                "APK size mismatch (expected $expectedSizeBytes bytes, got $actualSize bytes)."
            )
        }

        val localSha256 = runCatching { computeFileSha256(apkFile) }.getOrNull()
        if (localSha256.isNullOrBlank()) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid("Unable to compute APK SHA-256 checksum.")
        }

        val cleanExpected = expectedSha256Hex?.trim()?.lowercase()
        if (!cleanExpected.isNullOrBlank() && cleanExpected.length == 64 && localSha256 != cleanExpected) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid(
                "SHA-256 checksum verification failed. Please retry download."
            )
        }

        val pm = context.packageManager
        val archiveInfo = readPackageArchiveInfo(pm, apkFile.absolutePath)
        if (archiveInfo == null) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid("Downloaded file is not a valid Android APK archive.")
        }

        if (archiveInfo.packageName != BuildConfig.APPLICATION_ID) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid(
                "Package ID mismatch (${archiveInfo.packageName} != ${BuildConfig.APPLICATION_ID})."
            )
        }

        val installedCerts = readInstalledCertDigests(pm, context.packageName)
        val archiveCerts = extractCertSha256Digests(archiveInfo)
        if (archiveCerts.isEmpty()) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid("Downloaded APK has no valid signing certificate.")
        }
        if (installedCerts.isNotEmpty() && installedCerts.intersect(archiveCerts).isEmpty()) {
            apkFile.delete()
            return@withContext ApkVerificationResult.Invalid(
                "APK signing certificate does not match installed AeroFiles key."
            )
        }

        ApkVerificationResult.Valid(sha256Hex = localSha256, sizeBytes = actualSize)
    }

    fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(64 * 1024)
        FileInputStream(file).use { ins ->
            while (true) {
                val read = ins.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun readPackageArchiveInfo(pm: PackageManager, apkPath: String): PackageInfo? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageArchiveInfo(apkPath, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageArchiveInfo(apkPath, flags)
        }
    }.getOrNull()

    @Suppress("DEPRECATION")
    private fun readInstalledCertDigests(pm: PackageManager, packageName: String): Set<String> = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(flags.toLong()))
        } else {
            pm.getPackageInfo(packageName, flags)
        }
        extractCertSha256Digests(info)
    }.getOrDefault(emptySet())

    @Suppress("DEPRECATION")
    private fun extractCertSha256Digests(info: PackageInfo): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val signingInfo = info.signingInfo
            when {
                signingInfo == null -> info.signatures
                signingInfo.hasMultipleSigners() -> signingInfo.apkContentsSigners
                else -> signingInfo.signingCertificateHistory
            }
        } else {
            info.signatures
        } ?: return emptySet()

        val md = MessageDigest.getInstance("SHA-256")
        return signatures.mapNotNull { sig ->
            runCatching {
                md.reset()
                md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
            }.getOrNull()
        }.toSet()
    }
}
