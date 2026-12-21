package com.expressive.files.data

import android.content.Context
import androidx.core.content.edit
import java.security.MessageDigest

internal fun videoIdentity(path: String, contentUri: String?, id: String) =
    if (path.isBlank() || "/cache/external_open/" in path) contentUri ?: path.ifBlank { id } else path

internal fun videoBookmarkKey(identity: String, size: Long): String {
    val digest = MessageDigest.getInstance("SHA-256").digest("$size:$identity".toByteArray())
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

// Unknown duration during preparation or teardown must not erase an existing checkpoint.
internal fun videoCheckpoint(position: Long, duration: Long, ended: Boolean): Long? = when {
    ended -> 0L
    duration <= 0 -> null
    position >= duration -> 0L
    else -> position.coerceAtLeast(0L)
}

internal class VideoBookmarks(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("video_positions", Context.MODE_PRIVATE)

    fun read(key: String): Long = prefs.getLong(key, 0L)

    fun save(key: String, position: Long) {
        if (read(key) == position) return
        val recent = prefs.getString("recent", "").orEmpty().split('|').filter { it.isNotEmpty() && it != key }
        prefs.edit {
            if (position == 0L) {
                remove(key)
                putString("recent", recent.joinToString("|"))
            } else {
                recent.drop(99).forEach { remove(it) }
                putString("recent", (listOf(key) + recent.take(99)).joinToString("|"))
                putLong(key, position)
            }
        }
    }
}
