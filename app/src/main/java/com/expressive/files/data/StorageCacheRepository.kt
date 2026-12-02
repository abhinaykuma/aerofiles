package com.expressive.files.data

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.storageCacheDataStore by preferencesDataStore(name = "storage_snapshot_cache")

@Serializable
data class StorageSnapshot(
    val updatedAtMillis: Long = 0L,
    val volumes: List<StorageVolumeInfo> = emptyList(),
    val categoryBuckets: List<CategoryBucket> = emptyList(),
    val recentFiles: List<FileItem> = emptyList()
)

/**
 * Cache-first storage repository for instant <16ms cold start.
 * Persists volumes, category counts/sizes, and top 20 recent files into DataStore JSON,
 * and exposes a MediaStore ContentObserver so category counts stay warm in memory.
 */
class StorageCacheRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val snapshotKey = stringPreferencesKey("cached_storage_snapshot_json")

    suspend fun loadCachedSnapshot(): StorageSnapshot? = withContext(Dispatchers.IO) {
        val raw = runCatching { context.storageCacheDataStore.data.first()[snapshotKey] }.getOrNull()
            ?: return@withContext null
        runCatching { json.decodeFromString<StorageSnapshot>(raw) }.getOrNull()
    }

    suspend fun saveSnapshot(
        volumes: List<StorageVolumeInfo>,
        categoryBuckets: List<CategoryBucket>,
        recentFiles: List<FileItem>
    ) = withContext(Dispatchers.IO) {
        val snapshot = StorageSnapshot(
            updatedAtMillis = System.currentTimeMillis(),
            volumes = volumes,
            categoryBuckets = categoryBuckets,
            recentFiles = recentFiles.take(20)
        )
        runCatching {
            val encoded = json.encodeToString(snapshot)
            context.storageCacheDataStore.edit { prefs ->
                prefs[snapshotKey] = encoded
            }
        }
    }

    fun observeMediaStoreChanges(onMediaChanged: () -> Unit): () -> Unit {
        val handler = Handler(Looper.getMainLooper())
        val pendingNotify = Runnable { onMediaChanged() }
        val observer = object : ContentObserver(handler) {
            override fun onChange(selfChange: Boolean) {
                super.onChange(selfChange)
                handler.removeCallbacks(pendingNotify)
                handler.postDelayed(pendingNotify, 900L)
            }
        }

        val resolver = context.contentResolver
        val uris = listOf(
            MediaStore.Files.getContentUri("external"),
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        )
        uris.forEach { uri ->
            runCatching { resolver.registerContentObserver(uri, true, observer) }
        }

        return {
            handler.removeCallbacks(pendingNotify)
            runCatching { resolver.unregisterContentObserver(observer) }
        }
    }
}
