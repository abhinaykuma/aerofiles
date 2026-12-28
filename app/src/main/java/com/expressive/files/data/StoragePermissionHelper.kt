package com.expressive.files.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import com.expressive.files.BuildConfig

/**
 * Single source of truth for scoped storage, all-files access, media permissions,
 * and notification permission checks across UI, ViewModel, Repository, and Workers.
 */
object StoragePermissionHelper {

    fun hasAllFilesAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            hasPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) &&
                hasPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
    }

    fun hasMediaAccess(context: Context): Boolean {
        if (BuildConfig.IS_PLAY_STORE) {
            return hasAllFilesAccess(context)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            (Build.VERSION.SDK_INT >= 34 && hasPermission(context, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) ||
                hasPermission(context, Manifest.permission.READ_MEDIA_IMAGES) ||
                hasPermission(context, Manifest.permission.READ_MEDIA_VIDEO) ||
                hasPermission(context, Manifest.permission.READ_MEDIA_AUDIO)
        } else {
            hasPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    fun hasAnyReadableAccess(context: Context): Boolean =
        hasAllFilesAccess(context) || hasMediaAccess(context)

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            hasPermission(context, Manifest.permission.POST_NOTIFICATIONS)
        } else {
            true
        }
    }

    private fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
}
