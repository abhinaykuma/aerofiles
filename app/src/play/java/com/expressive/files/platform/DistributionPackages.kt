package com.expressive.files.platform

import android.content.Context
import androidx.compose.runtime.Composable
import com.expressive.files.data.InstalledAppInfo
import java.io.File

/**
 * Google Play package boundary: omits QUERY_ALL_PACKAGES app enumeration and APK installation intents.
 * Ordinary local `.apk` files remain manageable (browse, rename, copy, move, share, delete/Bin).
 */
internal object DistributionPackages {
    const val supportsApkInspector: Boolean = false
    const val allowApkInstallIntents: Boolean = false

    suspend fun loadInstalledApps(context: Context, includeSystem: Boolean = false): List<InstalledAppInfo> =
        emptyList()

    suspend fun exportApkToDownloads(context: Context, app: InstalledAppInfo): Result<File> =
        Result.failure(UnsupportedOperationException("APK Inspector is unavailable in the Google Play edition."))

    fun launchApkInstaller(context: Context, apkFile: File): Result<Unit> =
        Result.failure(UnsupportedOperationException("Installing APK packages is disabled in the Google Play edition."))

    @Composable
    fun ApkInspectorSheet(
        apps: List<InstalledAppInfo>,
        onExportApk: (InstalledAppInfo) -> Unit,
        onInstallApk: (InstalledAppInfo) -> Unit
    ) = Unit
}
