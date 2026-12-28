package com.expressive.files.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.core.net.toUri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.BatchImageConversionResult
import com.expressive.files.data.CompressedImageResult
import com.expressive.files.data.FileCategory
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.data.ImageEditMode
import com.expressive.files.data.ImageOutputFormat
import com.expressive.files.data.ImageProcessor
import com.expressive.files.data.ImageSourceInfo
import com.expressive.files.data.StorageVolumeKind
import com.expressive.files.data.formatFileSize
import com.expressive.files.ui.motion.bouncyClick
import kotlinx.coroutines.launch

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImageStudioToolSheetContent(
    initialMode: ImageEditMode,
    recentImages: List<FileItem>,
    onDone: (String) -> Unit,
    onStatusMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var activeMode by remember(initialMode) { mutableStateOf(initialMode) }
    var selectedSource by remember { mutableStateOf<String?>(null) }
    var sourceInfo by remember { mutableStateOf<ImageSourceInfo?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var resultInfo by remember { mutableStateOf<CompressedImageResult?>(null) }
    var outputFormat by remember { mutableStateOf(ImageOutputFormat.JPG) }

    // Mode 1: Target KB Compressor state
    var targetKbText by remember { mutableStateOf("150") }

    // Mode 2: Pixel Compressor state
    var pixelScalePct by remember { mutableFloatStateOf(60f) }
    var pixelQuality by remember { mutableFloatStateOf(80f) }

    // Mode 3: Dimension Resizer state
    var widthText by remember { mutableStateOf("1080") }
    var heightText by remember { mutableStateOf("1080") }
    var lockAspect by remember { mutableStateOf(true) }

    // Mode 4: Format Converter state
    var convertQuality by remember { mutableFloatStateOf(90f) }
    var webpLossless by remember { mutableStateOf(false) }
    var preserveTransparency by remember { mutableStateOf(true) }
    var resizeInConvert by remember { mutableStateOf(false) }
    var convertMaxEdgePx by remember { mutableIntStateOf(1440) }
    var batchSources by remember { mutableStateOf<List<String>>(emptyList()) }
    var batchResult by remember { mutableStateOf<BatchImageConversionResult?>(null) }
    var batchProgressText by remember { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            selectedSource = uri.toString()
            batchSources = emptyList()
            batchResult = null
            sourceInfo = null
            resultInfo = null
            errorMessage = null
        }
    }

    val batchImagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            val list = uris.map { it.toString() }
            batchSources = list
            selectedSource = list.first()
            sourceInfo = null
            resultInfo = null
            batchResult = null
            errorMessage = null
        }
    }

    LaunchedEffect(selectedSource) {
        val src = selectedSource ?: return@LaunchedEffect
        errorMessage = null
        ImageProcessor.inspectImageSource(context, src)
            .onSuccess { info ->
                sourceInfo = info
                widthText = info.width.toString()
                heightText = info.height.toString()
            }
            .onFailure { err ->
                sourceInfo = null
                errorMessage = err.message ?: "Unable to read selected image"
            }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(text = activeMode.title, style = MaterialTheme.typography.titleLarge)
        Text(
            text = activeMode.subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        // Mode Switcher
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ImageEditMode.entries, key = { it.name }, contentType = { "studio_mode" }) { mode ->
                BouncyFilterChip(
                    selected = activeMode == mode,
                    onClick = {
                        activeMode = mode
                        resultInfo = null
                        errorMessage = null
                        if (mode == ImageEditMode.TARGET_KB &&
                            outputFormat !in listOf(ImageOutputFormat.JPG, ImageOutputFormat.JPEG, ImageOutputFormat.WEBP)
                        ) {
                            outputFormat = ImageOutputFormat.JPG
                        }
                    },
                    label = when (mode) {
                        ImageEditMode.TARGET_KB -> "Target KB"
                        ImageEditMode.PIXEL_COMPRESS -> "Pixel Scale"
                        ImageEditMode.DIMENSION_RESIZE -> "Dimensions"
                        ImageEditMode.CONVERT_FORMAT -> "Convert Format"
                    },
                    leadingIcon = when (mode) {
                        ImageEditMode.TARGET_KB -> Icons.Rounded.Compress
                        ImageEditMode.PIXEL_COMPRESS -> Icons.Rounded.GridOn
                        ImageEditMode.DIMENSION_RESIZE -> Icons.Rounded.AspectRatio
                        ImageEditMode.CONVERT_FORMAT -> Icons.Rounded.Transform
                    }
                )
            }
        }

        // Section 1: Source Image (no auto image suggestion by default)
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "1. Source Photo",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                BouncyButton(
                    onClick = { imagePicker.launch("image/*") },
                    leadingIcon = Icons.Rounded.PhotoLibrary,
                    text = if (selectedSource == null) "Pick Image from Device" else "Choose Different Photo",
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                )
                if (activeMode == ImageEditMode.CONVERT_FORMAT) {
                    BouncyButton(
                        onClick = { batchImagePicker.launch("image/*") },
                        leadingIcon = Icons.Rounded.PhotoLibrary,
                        text = if (batchSources.size > 1) {
                            "Batch Queue: ${batchSources.size} photos (Change)"
                        } else {
                            "Pick Multiple Photos for Batch Convert"
                        },
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                sourceInfo?.let { info ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = info.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${info.width} × ${info.height} px • ${formatFileSize(info.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Section 2: Output Format
        val availableFormats = if (activeMode == ImageEditMode.TARGET_KB) {
            listOf(ImageOutputFormat.JPG, ImageOutputFormat.JPEG, ImageOutputFormat.WEBP)
        } else {
            listOf(
                ImageOutputFormat.JPG,
                ImageOutputFormat.JPEG,
                ImageOutputFormat.PNG,
                ImageOutputFormat.WEBP,
                ImageOutputFormat.BMP,
                ImageOutputFormat.ICO
            )
        }
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "2. Output Format",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    availableFormats.forEach { fmt ->
                        BouncyFilterChip(
                            selected = outputFormat == fmt,
                            onClick = {
                                outputFormat = fmt
                                errorMessage = null
                                resultInfo = null
                            },
                            label = fmt.ext.uppercase()
                        )
                    }
                }
            }
        }

        when (activeMode) {
            ImageEditMode.TARGET_KB -> {
                val targetKb = targetKbText.toIntOrNull()?.takeIf { it > 0 }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "3. Target File Size",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf(10, 25, 50, 100, 200, 500).forEach { preset ->
                                BouncyFilterChip(
                                    selected = targetKbText == preset.toString(),
                                    onClick = { targetKbText = preset.toString() },
                                    label = "$preset KB"
                                )
                            }
                        }
                        OutlinedTextField(
                            value = targetKbText,
                            onValueChange = { raw -> targetKbText = raw.filter { it.isDigit() }.take(6) },
                            label = { Text("Exact target size (KB)") },
                            suffix = { Text("KB") },
                            isError = targetKb == null,
                            supportingText = {
                                Text(if (targetKb == null) "Enter at least 1 KB."
                                    else "1 KB = 1,024 bytes. Extra space is filled with padding. It adds no image detail.")
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
                errorMessage?.let { msg -> ImageErrorBanner(msg) }
                BouncyButton(
                    onClick = {
                        val src = selectedSource ?: return@BouncyButton
                        val kb = targetKb ?: return@BouncyButton
                        isProcessing = true
                        errorMessage = null
                        resultInfo = null
                        scope.launch {
                            try {
                                ImageProcessor.compressToTargetKb(context, src, kb, outputFormat)
                                    .onSuccess { res -> resultInfo = res }
                                    .onFailure { err ->
                                        val msg = "Sizing failed: ${err.message ?: "Unable to decode image"}"
                                        errorMessage = msg
                                        onStatusMessage(msg)
                                    }
                            } finally {
                                isProcessing = false
                            }
                        }
                    },
                    enabled = selectedSource != null && !isProcessing && targetKb != null,
                    text = if (isProcessing) "Sizing…" else if (targetKb == null) "Set file size" else "Save at $targetKb KB",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            ImageEditMode.PIXEL_COMPRESS -> {
                val srcW = sourceInfo?.width ?: 1000
                val srcH = sourceInfo?.height ?: 1000
                val estW = (srcW * (pixelScalePct / 100f)).toInt().coerceAtLeast(16)
                val estH = (srcH * (pixelScalePct / 100f)).toInt().coerceAtLeast(16)

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(14.dp)
                ) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Pixel Resolution Scale", style = MaterialTheme.typography.titleSmall)
                        Text("${pixelScalePct.toInt()}% ($estW × $estH)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pixelScalePct,
                        onValueChange = { pixelScalePct = it },
                        valueRange = 15f..100f
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Compression Quality", style = MaterialTheme.typography.titleSmall)
                        Text("${pixelQuality.toInt()}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pixelQuality,
                        onValueChange = { pixelQuality = it },
                        valueRange = 20f..100f
                    )
                }

                errorMessage?.let { msg -> ImageErrorBanner(msg) }
                BouncyButton(
                    onClick = {
                        val src = selectedSource ?: return@BouncyButton
                        isProcessing = true
                        errorMessage = null
                        resultInfo = null
                        scope.launch {
                            try {
                                ImageProcessor.compressPixels(
                                    context = context,
                                    sourceUriOrPath = src,
                                    scalePercent = pixelScalePct.toInt(),
                                    quality = pixelQuality.toInt(),
                                    outputFormat = outputFormat
                                ).onSuccess { res -> resultInfo = res }
                                    .onFailure { err ->
                                        val msg = "Pixel compress failed: ${err.message ?: "Unable to decode image"}"
                                        errorMessage = msg
                                        onStatusMessage(msg)
                                    }
                            } finally {
                                isProcessing = false
                            }
                        }
                    },
                    enabled = selectedSource != null && !isProcessing,
                    text = if (isProcessing) "Processing…" else "Compress Pixels (${pixelScalePct.toInt()}%)",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            ImageEditMode.DIMENSION_RESIZE -> {
                val origW = (sourceInfo?.width ?: 1080).coerceAtLeast(1)
                val origH = (sourceInfo?.height ?: 1080).coerceAtLeast(1)
                val ratio = origH.toFloat() / origW.toFloat()

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(1920 to 1080, 1280 to 720, 1024 to 1024, 800 to 600).forEach { (pw, ph) ->
                        BouncyFilterChip(
                            selected = widthText == pw.toString() && heightText == ph.toString(),
                            onClick = {
                                lockAspect = false
                                widthText = pw.toString()
                                heightText = ph.toString()
                            },
                            label = "${pw}×${ph}"
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = widthText,
                        onValueChange = { raw ->
                            val clean = raw.filter { it.isDigit() }.take(5)
                            widthText = clean
                            if (lockAspect) {
                                clean.toIntOrNull()?.let { w ->
                                    heightText = (w * ratio).toInt().coerceAtLeast(16).toString()
                                }
                            }
                        },
                        label = { Text("Width (px)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = heightText,
                        onValueChange = { raw ->
                            val clean = raw.filter { it.isDigit() }.take(5)
                            heightText = clean
                            if (lockAspect) {
                                clean.toIntOrNull()?.let { h ->
                                    widthText = (h / ratio).toInt().coerceAtLeast(16).toString()
                                }
                            }
                        },
                        label = { Text("Height (px)") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.weight(1f)
                    )
                }

                BouncyFilterChip(
                    selected = lockAspect,
                    onClick = { lockAspect = !lockAspect },
                    label = if (lockAspect) "Aspect Ratio Locked" else "Free Aspect Ratio",
                    leadingIcon = if (lockAspect) Icons.Rounded.Link else Icons.Rounded.LinkOff
                )

                val wVal = widthText.toIntOrNull() ?: origW
                val hVal = heightText.toIntOrNull() ?: origH
                errorMessage?.let { msg -> ImageErrorBanner(msg) }
                BouncyButton(
                    onClick = {
                        val src = selectedSource ?: return@BouncyButton
                        isProcessing = true
                        errorMessage = null
                        resultInfo = null
                        scope.launch {
                            try {
                                ImageProcessor.resizeDimensions(
                                    context = context,
                                    sourceUriOrPath = src,
                                    targetWidth = wVal,
                                    targetHeight = hVal,
                                    outputFormat = outputFormat
                                ).onSuccess { res -> resultInfo = res }
                                    .onFailure { err ->
                                        val msg = "Resize failed: ${err.message ?: "Unable to decode image"}"
                                        errorMessage = msg
                                        onStatusMessage(msg)
                                    }
                            } finally {
                                isProcessing = false
                            }
                        }
                    },
                    enabled = selectedSource != null && !isProcessing,
                    text = if (isProcessing) "Resizing…" else "Resize to ${wVal} × ${hVal} px",
                    modifier = Modifier.fillMaxWidth()
                )
            }

            ImageEditMode.CONVERT_FORMAT -> {
                val isWebp = outputFormat == ImageOutputFormat.WEBP
                val supportsAlpha = outputFormat in listOf(
                    ImageOutputFormat.PNG,
                    ImageOutputFormat.WEBP,
                    ImageOutputFormat.ICO
                )
                val supportsQuality = outputFormat == ImageOutputFormat.JPG ||
                    outputFormat == ImageOutputFormat.JPEG ||
                    (isWebp && !webpLossless)

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "3. Conversion Settings",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )

                        if (isWebp) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BouncyFilterChip(
                                    selected = !webpLossless,
                                    onClick = { webpLossless = false },
                                    label = "WebP Lossy"
                                )
                                BouncyFilterChip(
                                    selected = webpLossless,
                                    onClick = { webpLossless = true },
                                    label = "WebP Lossless"
                                )
                            }
                            Text(
                                text = if (webpLossless) {
                                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                                        "Uses Android 11+ WEBP_LOSSLESS with exact pixel fidelity."
                                    } else {
                                        "Uses legacy WebP lossless encoding (quality 100) for Android 10 compatibility."
                                    }
                                } else {
                                    "WebP Lossy shrinks photos efficiently while optionally preserving alpha transparency."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (supportsQuality) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Output Quality", style = MaterialTheme.typography.titleSmall)
                                Text("${convertQuality.toInt()}%", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                            }
                            Slider(
                                value = convertQuality,
                                onValueChange = { convertQuality = it },
                                valueRange = 30f..100f
                            )
                        } else if (!isWebp) {
                            Text(
                                text = "Lossless ${outputFormat.ext.uppercase()} conversion preserves full pixel detail.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (supportsAlpha) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Preserve Transparency", style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        text = "Keeps alpha channel; off fills transparent pixels white",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = preserveTransparency,
                                    onCheckedChange = { preserveTransparency = it }
                                )
                            }
                        } else {
                            Text(
                                text = "${outputFormat.ext.uppercase()} is opaque — transparent regions are matted onto white.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Resize Dimensions", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = if (resizeInConvert) "Fit longest edge to $convertMaxEdgePx px" else "Original dimensions preserved",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = resizeInConvert,
                                onCheckedChange = { resizeInConvert = it }
                            )
                        }

                        if (resizeInConvert) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(2048, 1440, 1080, 720).forEach { edge ->
                                    BouncyFilterChip(
                                        selected = convertMaxEdgePx == edge,
                                        onClick = { convertMaxEdgePx = edge },
                                        label = "${edge}px"
                                    )
                                }
                            }
                        }

                        sourceInfo?.let { info ->
                            val estBytes = ImageProcessor.estimateConvertedSizeBytes(
                                width = info.width,
                                height = info.height,
                                originalBytes = info.sizeBytes,
                                fmt = outputFormat,
                                quality = convertQuality.toInt(),
                                webpLossless = webpLossless,
                                maxResizeEdgePx = if (resizeInConvert) convertMaxEdgePx else null
                            )
                            Text(
                                text = "Est. output ~${formatFileSize(estBytes)} • Creates a new copy (originals untouched). EXIF orientation is applied to pixels.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                errorMessage?.let { msg -> ImageErrorBanner(msg) }
                batchProgressText?.let { progress ->
                    Text(
                        text = progress,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                BouncyButton(
                    onClick = {
                        val queue = if (batchSources.size > 1) batchSources else listOfNotNull(selectedSource)
                        if (queue.isEmpty()) return@BouncyButton
                        isProcessing = true
                        errorMessage = null
                        resultInfo = null
                        batchResult = null
                        batchProgressText = if (queue.size > 1) "Converting 0 of ${queue.size}…" else null
                        val maxEdge = if (resizeInConvert) convertMaxEdgePx else null
                        scope.launch {
                            try {
                                if (queue.size > 1) {
                                    val batch = ImageProcessor.convertBatch(
                                        context = context,
                                        sources = queue,
                                        outputFormat = outputFormat,
                                        quality = convertQuality.toInt(),
                                        webpLossless = webpLossless,
                                        maxResizeEdgePx = maxEdge,
                                        preserveTransparency = preserveTransparency
                                    ) { done, total ->
                                        batchProgressText = "Converting $done of $total…"
                                    }
                                    batchResult = batch
                                    if (batch.outputs.isEmpty() && batch.failures.isNotEmpty()) {
                                        val msg = "Batch conversion failed: ${batch.failures.first().second}"
                                        errorMessage = msg
                                        onStatusMessage(msg)
                                    }
                                } else {
                                    ImageProcessor.convertPhotoFormat(
                                        context = context,
                                        sourceUriOrPath = queue.first(),
                                        outputFormat = outputFormat,
                                        quality = convertQuality.toInt(),
                                        webpLossless = webpLossless,
                                        maxResizeEdgePx = maxEdge,
                                        preserveTransparency = preserveTransparency
                                    ).onSuccess { res -> resultInfo = res }
                                        .onFailure { err ->
                                            val msg = "Format conversion failed: ${err.message ?: "Unable to decode image"}"
                                            errorMessage = msg
                                            onStatusMessage(msg)
                                        }
                                }
                            } finally {
                                isProcessing = false
                                batchProgressText = null
                            }
                        }
                    },
                    enabled = (selectedSource != null || batchSources.isNotEmpty()) && !isProcessing,
                    text = when {
                        isProcessing -> batchProgressText ?: "Converting…"
                        batchSources.size > 1 -> "Convert ${batchSources.size} Photos to ${outputFormat.ext.uppercase()}"
                        else -> "Convert Photo to ${outputFormat.ext.uppercase()}"
                    },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        resultInfo?.let { res ->
            val savedDirLabel = res.outputFile.parentFile?.let { p ->
                val gp = p.parentFile?.name
                if (!gp.isNullOrBlank()) "$gp/${p.name}" else p.name
            } ?: "AeroFiles"
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                        Text("Saved to $savedDirLabel", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    }
                    val savingsPct = ImageProcessor.calculateCompressionSavingsPercent(
                        originalBytes = res.originalBytes,
                        outputBytes = res.outputBytes
                    )
                    val deltaLabel = when {
                        savingsPct > 0 -> "${savingsPct}% smaller"
                        savingsPct < 0 -> "${-savingsPct}% larger"
                        else -> "same size"
                    }
                    Text(
                        text = "${res.outputFile.name}\n${res.width} × ${res.height} px • ${formatFileSize(res.originalBytes)} → ${formatFileSize(res.outputBytes)} ($deltaLabel)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        BouncyButton(
                            onClick = {
                                val outItem = FileItem(
                                    id = res.outputFile.absolutePath,
                                    name = res.outputFile.name,
                                    path = res.outputFile.absolutePath,
                                    parentPath = res.outputFile.parent.orEmpty(),
                                    volumeKind = StorageVolumeKind.INTERNAL,
                                    isDirectory = false,
                                    category = FileCategory.IMAGES,
                                    extension = res.outputFile.extension,
                                    mimeCategory = "image",
                                    sizeBytes = res.outputBytes,
                                    formattedSize = formatFileSize(res.outputBytes),
                                    modifiedMillis = res.outputFile.lastModified(),
                                    formattedDate = "Just now",
                                    mimeType = "image/${res.outputFile.extension}"
                                )
                                FileOpener.shareFile(context, outItem)
                            },
                            leadingIcon = Icons.Rounded.Share,
                            text = "Share",
                            containerColor = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        BouncyButton(
                            onClick = { onDone("Saved ${res.outputFile.name} (${formatFileSize(res.outputBytes)})") },
                            text = "Done",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        batchResult?.let { batch ->
            val totalOrig = batch.outputs.sumOf { it.originalBytes }
            val totalOut = batch.outputs.sumOf { it.outputBytes }
            val savingsPct = ImageProcessor.calculateCompressionSavingsPercent(totalOrig, totalOut)
            val deltaLabel = when {
                savingsPct > 0 -> "${savingsPct}% smaller"
                savingsPct < 0 -> "${-savingsPct}% larger"
                else -> "same size"
            }
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null)
                        Text(
                            "Converted ${batch.outputs.size} photo(s)" + if (batch.failures.isNotEmpty()) " (${batch.failures.size} failed)" else "",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Text(
                        text = "${formatFileSize(totalOrig)} → ${formatFileSize(totalOut)} ($deltaLabel)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    BouncyButton(
                        onClick = { onDone("Converted ${batch.outputs.size} photo(s) to ${outputFormat.ext.uppercase()}") },
                        text = "Done",
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun PrivacyPolicySheetContent(onClose: () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isPlay = com.expressive.files.BuildConfig.IS_PLAY_STORE
    val hasScanner = com.expressive.files.BuildConfig.HAS_GMS_SCANNER
    val hasUpdater = com.expressive.files.BuildConfig.ENABLE_SELF_UPDATER
    val policyUrl = com.expressive.files.BuildConfig.PRIVACY_POLICY_URL

    val sections = buildList {
        add(
            "Files and permissions" to if (isPlay) {
                "All files access (Android 11+) or legacy storage access (Android 8–10) lets AeroFiles browse folders, organize documents, detect duplicates and manage the Bin across shared storage. You can revoke permissions anytime in Android settings."
            } else {
                "All files access lets you browse, edit and delete files in shared storage. Media access covers the photos, videos and audio Android allows. APK Inspector reads installed app names and versions locally so you can inspect or export APKs. You can change permissions in Android settings."
            }
        )
        add(
            "Local history & crash logs" to "Preferences, bookmarks, search caches and opt-in automation history stay on this device. Up to 100 video resume positions are stored under hashed identifiers and cleared when finished. Uncaught crash traces write locally to last_crash.txt and are never uploaded automatically."
        )
        add(
            "Bin and cleaners" to "The messaging cleaner scans selected media folders on-device. Cleaning moves files to the local Bin (.trash) with original paths for restoration until shredded permanently."
        )
        add(
            "Private Vault" to "Vault files and sidecar metadata are encrypted with Tink AES-256-GCM keys protected by Android Keystore. Failed unlock attempts trigger a cooldown, and previews wipe automatically on lock or exit. External sharing is blocked in the Vault. Uninstalling this edition, clearing app data, or resetting the Vault permanently removes access—keep separate backups."
        )
        add(
            "Wi-Fi PC Transfer" to "Starting the server makes shared files available to a browser on your Wi-Fi over plain HTTP. The optional password restricts access, but HTTP does not encrypt files or credentials in transit. Stop the server when finished."
        )
        add(
            "Remote connections" to if (isPlay) {
                "SMB, FTP and WebDAV send connection details and selected files only to the server you configure. Saved connection passwords are encrypted locally via Tink + Android Keystore. FTP sends files and credentials without encryption. This edition requires HTTPS for WebDAV."
            } else {
                "Android 17+ asks for nearby local network access when starting Wi-Fi transfer or remote shares. SMB, FTP and WebDAV connect to the server you choose (FTP and http:// are unencrypted). Saved passwords are encrypted locally."
            }
        )
        if (!isPlay) {
            add(
                "Optional support" to "Share AeroFiles sends a public download link to the app you choose. UPI opens a payment app with the recipient and amount. Buy Me a Coffee and GitHub open external services with their own privacy policies. AeroFiles does not store payment details or unlock features for money."
            )
        }
        add(
            "Scanner & edition features" to when {
                isPlay && hasScanner ->
                    "Document scanning and OCR run on-device via Google ML Kit. Scanned documents stay on your device; Google's bundled ML Kit DataTransport library may transmit anonymous operational diagnostics (app/device specs, latency, error codes) over HTTPS to Google. Updates are managed through Google Play."
                hasScanner && hasUpdater ->
                    "Full uses Google ML Kit for on-device document scanning and OCR (Google DataTransport may send operational diagnostics over HTTPS). Update checks contact GitHub over HTTPS, which receives standard request info such as your IP address."
                else ->
                    "FOSS omits Google ML Kit and built-in GitHub update checks. All document tools work strictly on-device."
            }
        )
        add(
            "Contact & deletion" to "Do not share private files or personal data in public issues. For private privacy/security inquiries, use GitHub Security Advisories or the developer contact listed on the store page."
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Privacy Policy", style = MaterialTheme.typography.titleLarge)
        Text(
            text = "AeroFiles works locally by default with zero ads or ad tracking.",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary
        )

        sections.forEach { (heading, body) ->
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(heading, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(body, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        if (policyUrl.startsWith("https://", ignoreCase = true)) {
            BouncyButton(
                onClick = {
                    val intent = android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        policyUrl.toUri()
                    )
                    runCatching { context.startActivity(intent) }.onFailure {
                        android.widget.Toast.makeText(
                            context,
                            "No browser available to open online policy.",
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                },
                text = "Open Online Privacy Policy",
                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.fillMaxWidth()
            )
        }

        BouncyButton(
            onClick = onClose,
            text = "Close",
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ImageErrorBanner(message: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(Icons.Rounded.ErrorOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Text(text = message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}
