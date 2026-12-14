package com.expressive.files.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateLeft
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Flip
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.FileItem
import com.expressive.files.data.ImageOutputFormat
import com.expressive.files.data.ImageProcessor
import com.expressive.files.data.PhotoFilterPreset
import com.expressive.files.ui.motion.bouncyClick
import com.expressive.files.ui.motion.predictiveBackGesture
import com.expressive.files.ui.theme.LocalExpressiveCornerRadius
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private enum class PhotoEditorTab(val label: String) {
    TRANSFORM("Transform"),
    ADJUST("Adjust"),
    FILTERS("Filters"),
    EXPORT("Export")
}

private enum class CropAspectOption(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    SQUARE("1:1", 1f),
    FOUR_THREE("4:3", 4f / 3f),
    THREE_FOUR("3:4", 3f / 4f),
    SIXTEEN_NINE("16:9", 16f / 9f),
    NINE_SIXTEEN("9:16", 9f / 16f)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoEditorScreen(
    file: FileItem,
    onDismiss: () -> Unit,
    onSaved: (File) -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val corner = LocalExpressiveCornerRadius.current

    var previewBitmap by remember(file.path) { mutableStateOf<Bitmap?>(null) }
    var activeTab by remember { mutableStateOf(PhotoEditorTab.TRANSFORM) }

    var rotationDegrees by remember { mutableFloatStateOf(0f) }
    var flipH by remember { mutableStateOf(false) }
    var flipV by remember { mutableStateOf(false) }
    var cropAspect by remember { mutableStateOf(CropAspectOption.ORIGINAL) }

    var brightness by remember { mutableFloatStateOf(0f) }
    var contrast by remember { mutableFloatStateOf(1f) }
    var saturation by remember { mutableFloatStateOf(1f) }
    var preset by remember { mutableStateOf(PhotoFilterPreset.ORIGINAL) }

    var watermarkText by remember { mutableStateOf("") }
    var outputFormat by remember {
        val ext = file.extension.lowercase()
        mutableStateOf(
            when (ext) {
                "png" -> ImageOutputFormat.PNG
                "webp" -> ImageOutputFormat.WEBP
                else -> ImageOutputFormat.JPG
            }
        )
    }
    var isSaving by remember { mutableStateOf(false) }
    var canReplaceOriginal by remember(file.path, file.contentUri) { mutableStateOf(false) }

    LaunchedEffect(file.path, file.contentUri) {
        val (loadedBmp, writable) = withContext(Dispatchers.IO) {
            val isPhysicalReadable = !file.path.startsWith("content://") && File(file.path).let { it.exists() && it.canRead() }
            val isWritable = !file.path.startsWith("content://") && File(file.path).let { it.exists() && it.canWrite() }
            val bmp = runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                if (isPhysicalReadable) {
                    BitmapFactory.decodeFile(file.path, bounds)
                } else {
                    val uri = if (file.path.startsWith("content://")) Uri.parse(file.path)
                    else file.contentUri?.let { Uri.parse(it) } ?: return@runCatching null
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, bounds)
                    }
                }
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1440) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                if (isPhysicalReadable) {
                    BitmapFactory.decodeFile(file.path, opts)
                } else {
                    val uri = if (file.path.startsWith("content://")) Uri.parse(file.path)
                    else file.contentUri?.let { Uri.parse(it) } ?: return@runCatching null
                    context.contentResolver.openInputStream(uri)?.use {
                        BitmapFactory.decodeStream(it, null, opts)
                    }
                }
            }.getOrNull()
            bmp to isWritable
        }
        previewBitmap = loadedBmp
        canReplaceOriginal = writable
    }

    val colorMatrix = remember(brightness, contrast, saturation, preset) {
        ColorMatrix(
            ImageProcessor.buildPhotoColorMatrix(
                brightness = brightness,
                contrast = contrast,
                saturation = saturation,
                preset = preset
            ).array
        )
    }

    fun resetAllEdits() {
        rotationDegrees = 0f
        flipH = false
        flipV = false
        cropAspect = CropAspectOption.ORIGINAL
        brightness = 0f
        contrast = 1f
        saturation = 1f
        preset = PhotoFilterPreset.ORIGINAL
        watermarkText = ""
    }

    fun triggerSave(overwrite: Boolean) {
        if (isSaving) return
        isSaving = true
        scope.launch {
            val source = withContext(Dispatchers.IO) {
                if (!file.path.startsWith("content://") && File(file.path).exists()) file.path
                else (file.contentUri ?: file.path)
            }
            val res = ImageProcessor.applyPhotoEditsAndSave(
                context = context,
                sourcePathOrUri = source,
                rotationDegrees = rotationDegrees,
                flipHorizontal = flipH,
                flipVertical = flipV,
                cropAspectRatio = cropAspect.ratio,
                brightness = brightness,
                contrast = contrast,
                saturation = saturation,
                preset = preset,
                watermarkText = watermarkText.trim(),
                outputFormat = outputFormat,
                overwriteOriginal = overwrite
            )
            isSaving = false
            res.onSuccess { savedFile ->
                onStatusMessage("Saved photo: ${savedFile.name}")
                onSaved(savedFile)
            }.onFailure { err ->
                onStatusMessage("Photo edit failed: ${err.message}")
            }
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .predictiveBackGesture(onBack = onDismiss),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .imePadding()
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                BouncyIconButton(
                    onClick = onDismiss,
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Cancel editing"
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Edit Photo",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = file.name,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BouncyIconButton(
                    onClick = ::resetAllEdits,
                    icon = Icons.Rounded.RestartAlt,
                    contentDescription = "Reset edits"
                )
                if (isSaving) {
                    CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.5.dp)
                } else {
                    BouncyButton(
                        onClick = { triggerSave(overwrite = false) },
                        leadingIcon = Icons.Rounded.Check,
                        text = "Save"
                    )
                }
            }

            // Live Preview Stage
            Surface(
                shape = RoundedCornerShape(corner),
                color = Color(0xFF0E0E12),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        val aspectRatio = cropAspect.ratio
                        val previewModifier = if (aspectRatio != null) {
                            Modifier
                                .padding(16.dp)
                                .aspectRatio(aspectRatio)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.5.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.85f), RoundedCornerShape(14.dp))
                        } else {
                            Modifier
                                .fillMaxSize()
                                .padding(12.dp)
                        }
                        Box(modifier = previewModifier, contentAlignment = Alignment.Center) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Edited preview",
                                contentScale = if (cropAspect.ratio != null) ContentScale.Crop else ContentScale.Fit,
                                colorFilter = ColorFilter.colorMatrix(colorMatrix),
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        rotationZ = rotationDegrees
                                        scaleX = if (flipH) -1f else 1f
                                        scaleY = if (flipV) -1f else 1f
                                    }
                            )
                        }
                    } else {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                color = Color.White,
                                strokeWidth = 2.5.dp
                            )
                            Text("Loading editor…", color = Color.White.copy(alpha = 0.78f))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Mode Tabs
            LazyRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(PhotoEditorTab.entries, key = { it.name }, contentType = { "editor_tab" }) { tab ->
                    val icon = when (tab) {
                        PhotoEditorTab.TRANSFORM -> Icons.Rounded.Crop
                        PhotoEditorTab.ADJUST -> Icons.Rounded.Tune
                        PhotoEditorTab.FILTERS -> Icons.Rounded.AutoFixHigh
                        PhotoEditorTab.EXPORT -> Icons.Rounded.Save
                    }
                    BouncyFilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = tab.label,
                        leadingIcon = icon
                    )
                }
            }

            // Active Tool Controls Panel
            Surface(
                shape = RoundedCornerShape(topStart = corner, topEnd = corner),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 10.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (activeTab) {
                        PhotoEditorTab.TRANSFORM -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BouncyButton(
                                    onClick = { rotationDegrees = (rotationDegrees - 90f) % 360f },
                                    leadingIcon = Icons.AutoMirrored.Rounded.RotateLeft,
                                    text = "-90°",
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                BouncyButton(
                                    onClick = { rotationDegrees = (rotationDegrees + 90f) % 360f },
                                    leadingIcon = Icons.AutoMirrored.Rounded.RotateRight,
                                    text = "+90°",
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                BouncyIconButton(
                                    onClick = { flipH = !flipH },
                                    icon = Icons.Rounded.Flip,
                                    contentDescription = "Flip Horizontal",
                                    active = flipH
                                )
                            }
                            Text("Crop Ratio", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                CropAspectOption.entries.forEach { opt ->
                                    BouncyFilterChip(
                                        selected = cropAspect == opt,
                                        onClick = { cropAspect = opt },
                                        label = opt.label
                                    )
                                }
                            }
                        }

                        PhotoEditorTab.ADJUST -> {
                            EditorSliderRow(
                                label = "Brightness",
                                valueLabel = "${brightness.roundToInt()}",
                                value = brightness,
                                valueRange = -80f..80f,
                                onValueChange = { brightness = it }
                            )
                            EditorSliderRow(
                                label = "Contrast",
                                valueLabel = "${(contrast * 100f).roundToInt()}%",
                                value = contrast,
                                valueRange = 0.5f..1.8f,
                                onValueChange = { contrast = it }
                            )
                            EditorSliderRow(
                                label = "Saturation",
                                valueLabel = "${(saturation * 100f).roundToInt()}%",
                                value = saturation,
                                valueRange = 0f..2f,
                                onValueChange = { saturation = it }
                            )
                        }

                        PhotoEditorTab.FILTERS -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                PhotoFilterPreset.entries.forEach { p ->
                                    BouncyFilterChip(
                                        selected = preset == p,
                                        onClick = { preset = p },
                                        label = p.label
                                    )
                                }
                            }
                        }

                        PhotoEditorTab.EXPORT -> {
                            OutlinedTextField(
                                value = watermarkText,
                                onValueChange = { watermarkText = it },
                                label = { Text("Watermark text (optional)") },
                                singleLine = true,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                listOf(ImageOutputFormat.JPG, ImageOutputFormat.PNG, ImageOutputFormat.WEBP).forEach { fmt ->
                                    BouncyFilterChip(
                                        selected = outputFormat == fmt,
                                        onClick = { outputFormat = fmt },
                                        label = fmt.ext.uppercase()
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                BouncyButton(
                                    onClick = { triggerSave(overwrite = false) },
                                    enabled = !isSaving,
                                    text = "Save Copy",
                                    modifier = Modifier.weight(1f)
                                )
                                if (canReplaceOriginal) {
                                    BouncyButton(
                                        onClick = { triggerSave(overwrite = true) },
                                        enabled = !isSaving,
                                        text = "Replace Original",
                                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorSliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
            Text(valueLabel, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value = value, onValueChange = onValueChange, valueRange = valueRange)
    }
}
