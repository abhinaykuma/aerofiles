package com.expressive.files.ui.screens

import com.expressive.files.data.FileItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal class AudioGroups(private val groups: List<AudioGroupBucket>) : List<AudioGroupBucket> by groups {
    private val byKey = groups.associateBy { it.key }
    fun tracksFor(key: String): List<FileItem> = byKey[key]?.tracks.orEmpty()
}

internal suspend fun prepareAudioGroups(rows: List<FileItem>, tab: AudioGroupTab): AudioGroups {
    if (tab == AudioGroupTab.SONGS || rows.isEmpty()) return AudioGroups(emptyList())
    return withContext(Dispatchers.Default) {
        AudioGroups(groupTracks(rows, tab) { ensureActive() })
    }
}

internal fun groupTracks(
    rows: List<FileItem>,
    tab: AudioGroupTab,
    checkActive: () -> Unit = {}
): List<AudioGroupBucket> {
    if (tab == AudioGroupTab.SONGS) return emptyList()
    val grouped = linkedMapOf<String, MutableList<FileItem>>()
    for ((index, track) in rows.withIndex()) {
        if (index % 256 == 0) checkActive()
        val name = when (tab) {
            AudioGroupTab.ALBUMS -> track.album?.takeIf { it.isNotBlank() } ?: "Single / Unknown Album"
            AudioGroupTab.ARTISTS -> track.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist"
            AudioGroupTab.FOLDERS -> track.parentPath.ifBlank { "Device Audio" }
            AudioGroupTab.SONGS -> return emptyList()
        }
        grouped.getOrPut(name) { ArrayList() }.add(track)
    }
    checkActive()
    val sorted = grouped.entries.sortedBy {
        if (tab == AudioGroupTab.FOLDERS) it.key.substringAfterLast('/').lowercase() else it.key.lowercase()
    }
    return sorted.map { (name, tracks) ->
        val count = "${tracks.size} track(s)"
        when (tab) {
            AudioGroupTab.ALBUMS -> AudioGroupBucket(
                "album:$name", name, "${tracks.first().artist ?: "Various Artists"} • $count", tracks
            )
            AudioGroupTab.ARTISTS -> AudioGroupBucket("artist:$name", name, count, tracks)
            AudioGroupTab.FOLDERS -> AudioGroupBucket(
                "folder:$name", name.substringAfterLast('/').ifBlank { "Music" }, count, tracks
            )
            AudioGroupTab.SONGS -> return emptyList()
        }
    }
}
