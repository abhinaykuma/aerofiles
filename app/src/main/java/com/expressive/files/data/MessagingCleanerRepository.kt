package com.expressive.files.data

import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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

        val formatter = SimpleDateFormat("dd MMM", Locale.getDefault())
        val groups = mutableListOf<MessagingClutterGroup>()

        for ((id, appAndTitle, candidateDirs) in targets) {
            val foundFiles = mutableListOf<File>()
            val existingDirs = mutableListOf<String>()
            var primaryFolder = candidateDirs.first()
            for (path in candidateDirs) {
                val dir = File(path)
                if (dir.exists() && dir.isDirectory) {
                    if (existingDirs.isEmpty()) primaryFolder = path
                    existingDirs += path
                    collectFilesRecursive(dir, foundFiles)
                }
            }
            if (foundFiles.isNotEmpty()) {
                val totalBytes = foundFiles.sumOf { it.length() }
                val items = foundFiles
                    .sortedByDescending { it.length() }
                    .take(50)
                    .map { f ->
                        MessagingClutterItem(
                            name = f.name,
                            path = f.absolutePath,
                            sizeBytes = f.length(),
                            sizeLabel = formatFileSize(f.length()),
                            modifiedLabel = formatter.format(Date(f.lastModified()))
                        )
                    }
                groups += MessagingClutterGroup(
                    id = id,
                    appName = appAndTitle.first,
                    bucketTitle = appAndTitle.second,
                    folderPath = primaryFolder,
                    folderPaths = existingDirs,
                    totalBytes = totalBytes,
                    sizeLabel = formatFileSize(totalBytes),
                    itemCount = foundFiles.size,
                    items = items,
                    selected = id.startsWith("wa_sent") || id == "wa_gifs" || id == "tg_media"
                )
            }
        }
        groups.sortedByDescending { it.totalBytes }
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
