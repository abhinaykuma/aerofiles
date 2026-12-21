package com.expressive.files.ui.components

import androidx.core.net.toUri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Share
import com.expressive.files.data.DateFormatUtils
import com.expressive.files.data.formatFileSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.expressive.files.data.ActiveViewer
import com.expressive.files.data.videoIdentity
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.VaultCryptoDelegate
import com.expressive.files.data.security.LegacyCredentialReader
import com.expressive.files.data.security.TinkKeyManager
import com.expressive.files.data.security.VaultStreamingEngine
import com.expressive.files.ui.motion.predictiveBackGesture
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun UniversalFileViewerDialog(
    viewer: ActiveViewer,
    onDismiss: () -> Unit,
    onOpenDetails: (FileItem) -> Unit,
    onExtractArchive: (FileItem) -> Unit,
    onRefreshAfterEdit: () -> Unit = {},
    onStatusMessage: (String) -> Unit
) {
    if (viewer is ActiveViewer.None) return

    val context = LocalContext.current
    val initialFile = when (viewer) {
        is ActiveViewer.ImageViewer -> viewer.file
        is ActiveViewer.VideoViewer -> viewer.file
        is ActiveViewer.AudioViewer -> viewer.file
        is ActiveViewer.PdfViewer -> viewer.file
        is ActiveViewer.TextViewer -> viewer.file
        is ActiveViewer.WordViewer -> viewer.file
        is ActiveViewer.PptViewer -> viewer.file
        is ActiveViewer.ExcelViewer -> viewer.file
        is ActiveViewer.FontPreviewer -> viewer.file
        is ActiveViewer.ArchiveViewer -> viewer.file
        ActiveViewer.None -> return
    }
    var file by remember(
        initialFile.path,
        initialFile.contentUri,
        initialFile.modifiedMillis,
        initialFile.sizeBytes
    ) { mutableStateOf(initialFile) }
    val preview = file.previewPath?.let { file.copy(path = it, contentUri = null) } ?: file
    var imageVersion by remember(initialFile.path, initialFile.modifiedMillis) { androidx.compose.runtime.mutableIntStateOf(0) }
    var showPhotoEditor by remember(initialFile.path) { mutableStateOf(false) }

    if (viewer is ActiveViewer.ImageViewer && showPhotoEditor) {
        PhotoEditorScreen(
            file = file,
            onDismiss = { showPhotoEditor = false },
            onSaved = { savedFile ->
                val size = savedFile.length()
                val mod = savedFile.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis()
                file = file.copy(
                    id = savedFile.absolutePath,
                    name = savedFile.name,
                    path = savedFile.absolutePath,
                    parentPath = savedFile.parent ?: file.parentPath,
                    extension = savedFile.extension.lowercase(),
                    sizeBytes = size,
                    formattedSize = formatFileSize(size),
                    modifiedMillis = mod,
                    formattedDate = DateFormatUtils.formatShortDate(mod),
                    mimeType = FileOpener.resolveMimeType(savedFile.name)
                )
                imageVersion++
                showPhotoEditor = false
                onRefreshAfterEdit()
            },
            onStatusMessage = onStatusMessage
        )
        return
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(50f)
            .predictiveBackGesture(onBack = onDismiss),
        color = MaterialTheme.colorScheme.background
    ) {
            if (viewer is ActiveViewer.WordViewer) {
                OfficeViewerScreen(
                    file = preview,
                    isPowerPoint = false,
                    onDismiss = onDismiss,
                    onStatusMessage = onStatusMessage
                )
            } else if (viewer is ActiveViewer.VideoViewer) {
                VlcVideoPlayerScreen(
                    file = preview,
                    identity = videoIdentity(file.path, file.contentUri, file.id),
                    onDismiss = onDismiss,
                    onStatusMessage = onStatusMessage
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .displayCutoutPadding()
                        .imePadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        BouncyIconButton(
                            onClick = onDismiss,
                            icon = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Close viewer"
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = file.name,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${file.sizeLabel} • ${file.mimeType}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (viewer is ActiveViewer.ImageViewer && !file.isEncrypted) {
                            BouncyIconButton(
                                onClick = { showPhotoEditor = true },
                                icon = Icons.Rounded.Edit,
                                contentDescription = "Edit photo",
                                active = true
                            )
                        }
                        BouncyIconButton(
                            onClick = { onOpenDetails(file) },
                            icon = Icons.Rounded.Info,
                            contentDescription = "File details"
                        )
                        if (!file.isEncrypted) {
                            BouncyIconButton(
                                onClick = {
                                    FileOpener.shareFile(context, file).onFailure {
                                        onStatusMessage(it.message ?: "Unable to share file")
                                    }
                                },
                                icon = Icons.Rounded.Share,
                                contentDescription = "Share file"
                            )
                            BouncyIconButton(
                                onClick = {
                                    FileOpener.openExternally(context, file).onFailure {
                                        onStatusMessage(it.message ?: "No external app found")
                                    }
                                },
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Open in external app",
                                active = true
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        when (viewer) {
                            is ActiveViewer.ImageViewer -> ZoomableImageContent(file, imageVersion)
                            is ActiveViewer.AudioViewer -> Media3AudioPlayer(preview)
                            is ActiveViewer.PdfViewer -> PdfViewerAndAnnotator(
                                file = file,
                                onStatusMessage = onStatusMessage,
                                onRefreshAfterEdit = onRefreshAfterEdit
                            )
                            is ActiveViewer.PptViewer -> PptViewerScreen(preview, onStatusMessage)
                            is ActiveViewer.TextViewer -> SyntaxCodeViewer(
                                text = viewer.content,
                                fileName = file.name,
                                isTruncated = viewer.isTruncated,
                                onCopied = { onStatusMessage("Copied text to clipboard") }
                            )
                            is ActiveViewer.ExcelViewer -> SpreadsheetGridViewer(
                                file = preview,
                                onOpenExternal = {
                                    FileOpener.openExternally(context, file).onFailure {
                                        onStatusMessage(it.message ?: "No Sheets app installed")
                                    }
                                }
                            )
                            is ActiveViewer.FontPreviewer -> FontFilePreviewer(preview)
                            is ActiveViewer.ArchiveViewer -> ArchiveBrowserViewer(
                                file = file,
                                entries = viewer.entries,
                                onExtractHere = { if (!file.isEncrypted) onExtractArchive(file) }
                            )
                            else -> Unit
                        }
                    }
                }
            }
        }
    }

@Composable
private fun ZoomableImageContent(file: FileItem, imageVersion: Int = 0) {
    val context = LocalContext.current
    val corner = LocalExpressiveCornerRadius.current
    var retry by remember(file, imageVersion) { androidx.compose.runtime.mutableIntStateOf(0) }
    var bitmap by remember(file, imageVersion, retry) { mutableStateOf<Bitmap?>(null) }
    var loading by remember(file, imageVersion, retry) { mutableStateOf(true) }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    val dm = androidx.compose.ui.platform.LocalResources.current.displayMetrics
    LaunchedEffect(file, imageVersion, retry) {
        bitmap = withContext(Dispatchers.IO) {
            decodeSampledBitmap(
                context = context,
                file = file,
                reqWidth = dm.widthPixels.coerceIn(720, 2048),
                reqHeight = dm.heightPixels.coerceIn(720, 2048)
            )
        }
        loading = false
    }

    Surface(
        shape = RoundedCornerShape(corner),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    if (nextScale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX
                        translationY = offsetY
                    }
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                if (loading) {
                    Text("Loading image…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Couldn’t open this image. Check the file and storage access.")
                        androidx.compose.material3.TextButton(onClick = { retry++ }) { Text("Try again") }
                    }
                }
            }
        }
    }
}

private fun decodeSampledBitmap(
    context: android.content.Context,
    file: FileItem,
    reqWidth: Int,
    reqHeight: Int
): Bitmap? {
    return runCatching {
        if (file.isEncrypted && file.volumeKind == StorageVolumeKind.VAULT) {
            val engine = VaultStreamingEngine(
                streamingAeadProvider = { TinkKeyManager.getVaultStreamingAead(context) },
                metadataAeadProvider = { TinkKeyManager.getVaultSecretsAead(context) },
                legacyInputOpener = { enc -> LegacyCredentialReader.openLegacyVaultFileInput(context, enc) }
            )
            val encFile = File(file.path)
            return@runCatching VaultCryptoDelegate.decodeSampledBitmapFromStream(
                openStream = { engine.openDecryptingStream(encFile) },
                reqWidth = reqWidth,
                reqHeight = reqHeight
            )
        }

        val physical = File(file.path)
        VaultCryptoDelegate.decodeSampledBitmapFromStream(
            openStream = {
                runCatching { physical.takeIf { it.isFile }?.inputStream() }.getOrNull()
                    ?: (file.contentUri ?: file.path.takeIf { it.startsWith("content://") })?.let {
                        context.contentResolver.openInputStream(it.toUri())
                    }
            },
            reqWidth = reqWidth,
            reqHeight = reqHeight
        )
    }.getOrNull()
}
