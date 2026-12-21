package com.expressive.files.data

import android.os.Environment
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Smart WhatsApp & Telegram Clutter Cleaner scanning real scoped directories on Dispatchers.IO.
 */
class MessagingCleanerRepository {

    suspend fun scanMessagingClutter(): List<MessagingClutterGroup> = withContext(Dispatchers.IO) {
        val root = Environment.getExternalStorageDirectory().absolutePath
        val targets = listOf(
            Triple(
                "wa_sent_images",
                "WhatsApp" to "Sent Images",
                listOf(
                    "$root/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/Sent",
                    "$root/WhatsApp/Media/WhatsApp Images/Sent"
                )
            ),
            Triple(
                "wa_sent_videos",
                "WhatsApp" to "Sent Videos",
                listOf(
                    "$root/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/Sent",
                    "$root/WhatsApp/Media/WhatsApp Video/Sent"
                )
            ),
            Triple(
                "wa_voice",
                "WhatsApp" to "Voice Notes",
                listOf(
                    "$root/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Voice Notes",
                    "$root/WhatsApp/Media/WhatsApp Voice Notes"
                )
            ),
            Triple(
                "wa_gifs",
                "WhatsApp" to "Animated GIFs & Stickers",
                listOf(
                    "$root/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Animated Gifs",
                    "$root/Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Stickers",
                    "$root/WhatsApp/Media/WhatsApp Animated Gifs"
                )
            ),
            Triple(
                "tg_media",
                "Telegram" to "Cached Images & Video",
                listOf(
                    "$root/Android/media/org.telegram.messenger/Telegram/Telegram Images",
                    "$root/Android/media/org.telegram.messenger/Telegram/Telegram Video",
                    "$root/Telegram/Telegram Images",
                    "$root/Telegram/Telegram Video"
                )
            ),
            Triple(
                "tg_docs",
                "Telegram" to "Documents & Audio",
                listOf(
                    "$root/Android/media/org.telegram.messenger/Telegram/Telegram Documents",
                    "$root/Android/media/org.telegram.messenger/Telegram/Telegram Audio",
                    "$root/Telegram/Telegram Documents"
                )
            )
        )

        targets.mapNotNull { (id, labels, paths) -> scanGroup(id, labels, paths) }
            .sortedByDescending { it.totalBytes }
    }

    internal fun scanGroup(id: String, labels: Pair<String, String>, paths: List<String>): MessagingClutterGroup? {
        val dirs = paths.distinct().filter { File(it).isDirectory }
        val files = mutableListOf<File>()
        dirs.forEach { collectFilesRecursive(File(it), files) }
        if (files.isEmpty()) return null
        // Fetch each size once. A comparator that calls File.length() repeatedly is slow on shared storage.
        val sizes = files.map { it to it.length() }
        val total = sizes.sumOf { it.second }
        val preview = sizes.sortedByDescending { it.second }.take(50).map { (file, bytes) ->
            MessagingClutterItem(
                name = file.name, path = file.absolutePath, sizeBytes = bytes,
                sizeLabel = formatFileSize(bytes), modifiedLabel = DateFormatUtils.formatDayMonth(file.lastModified())
            )
        }
        return MessagingClutterGroup(
            id = id, appName = labels.first, bucketTitle = labels.second,
            folderPath = dirs.first(), folderPaths = dirs, totalBytes = total, sizeLabel = formatFileSize(total),
            itemCount = files.size, items = preview, scannedPaths = files.map { it.absolutePath },
            selected = id.startsWith("wa_sent") || id == "wa_gifs" || id == "tg_media"
        )
    }

    private fun collectFilesRecursive(dir: File, out: MutableList<File>) {
        dir.listFiles().orEmpty().forEach { child ->
            if (child.isDirectory) {
                collectFilesRecursive(child, out)
            } else if (child.isFile && !child.name.equals(".nomedia", ignoreCase = true)) {
                out += child
            }
        }
    }
}
