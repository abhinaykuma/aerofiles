package com.expressive.files.ui.components

import android.webkit.WebView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.expressive.files.data.FileItem
import com.expressive.files.data.FileOpener
import com.expressive.files.ui.motion.MotionSpecs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Full-screen Word (.doc / .docx) & PowerPoint (.ppt / .pptx) viewer.
 * Delegates PowerPoint decks to PptViewerScreen and Word documents to WordDocumentParser.
 */
@Composable
fun OfficeViewerScreen(
    file: FileItem,
    isPowerPoint: Boolean,
    onDismiss: () -> Unit,
    onStatusMessage: (String) -> Unit
) {
    if (isPowerPoint) {
        PptViewerScreen(
            file = file,
            onStatusMessage = onStatusMessage
        )
        return
    }

    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val bgColorArgb = MaterialTheme.colorScheme.background.toArgb()
    val cardColorArgb = MaterialTheme.colorScheme.surfaceContainerLow.toArgb()
    val textColorArgb = MaterialTheme.colorScheme.onBackground.toArgb()
    val primaryColorArgb = MaterialTheme.colorScheme.primary.toArgb()

    var wordHtml by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<String?>(null) }
    var loadError by remember(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes) { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var showFindBar by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }

    LaunchedEffect(file.path, file.contentUri, file.modifiedMillis, file.sizeBytes, isDark) {
        loadError = null
        withContext(Dispatchers.IO) {
            runCatching {
                WordDocumentParser.parseToHtml(
                    filePath = file.path,
                    bgHex = toCssHex(bgColorArgb),
                    cardHex = toCssHex(cardColorArgb),
                    textHex = toCssHex(textColorArgb),
                    accentHex = toCssHex(primaryColorArgb),
                    context = context,
                    contentUri = file.contentUri
                )
            }
        }.onSuccess { wordHtml = it }
            .onFailure { loadError = it.message ?: "Unable to parse Word document" }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BouncyIconButton(
                onClick = onDismiss,
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Back"
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = file.sizeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                    Text(
                        text = if (file.extension == "doc") "Word 97–2003" else "Word Document",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            BouncyIconButton(
                onClick = { showFindBar = !showFindBar },
                icon = Icons.Rounded.Search,
                contentDescription = "Find in document",
                active = showFindBar,
                size = 40.dp
            )
            BouncyIconButton(
                onClick = { webViewRef?.zoomOut() },
                icon = Icons.Rounded.ZoomOut,
                contentDescription = "Zoom out",
                size = 38.dp
            )
            BouncyIconButton(
                onClick = { webViewRef?.zoomIn() },
                icon = Icons.Rounded.ZoomIn,
                contentDescription = "Zoom in",
                size = 38.dp
            )
                if (!file.isEncrypted) BouncyIconButton(
                onClick = {
                    FileOpener.openExternally(context, file).onFailure {
                        onStatusMessage(it.message ?: "No external Office app installed")
                    }
                },
                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                contentDescription = "Open externally",
                active = true,
                size = 40.dp
            )
        }

        AnimatedVisibility(
            visible = showFindBar,
            enter = MotionSpecs.BouncyEnter,
            exit = MotionSpecs.BouncyExit
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = findQuery,
                    onValueChange = { q ->
                        findQuery = q
                        if (q.isNotBlank()) webViewRef?.findAllAsync(q) else webViewRef?.clearMatches()
                    },
                    placeholder = { Text("Search text inside document…") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.weight(1f)
                )
                BouncyIconButton(
                    onClick = { webViewRef?.findNext(false) },
                    icon = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = "Previous match",
                    size = 40.dp
                )
                BouncyIconButton(
                    onClick = { webViewRef?.findNext(true) },
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Next match",
                    size = 40.dp
                )
                BouncyIconButton(
                    onClick = {
                        findQuery = ""
                        webViewRef?.clearMatches()
                        showFindBar = false
                    },
                    icon = Icons.Rounded.Close,
                    contentDescription = "Close find",
                    size = 40.dp
                )
            }
        }

        when {
            loadError != null -> {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth().padding(28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(44.dp)
                        )
                        Text("Could not decode Word document", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = loadError.orEmpty(),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            wordHtml == null -> {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text("Rendering document…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            else -> {
                val html = wordHtml.orEmpty()
                DisposableEffect(Unit) {
                    onDispose {
                        webViewRef?.let { wv ->
                            runCatching {
                                wv.stopLoading()
                                wv.clearHistory()
                                wv.removeAllViews()
                                wv.destroy()
                            }
                        }
                        webViewRef = null
                    }
                }
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.builtInZoomControls = true
                            settings.displayZoomControls = false
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.javaScriptEnabled = false
                            setBackgroundColor(bgColorArgb)
                            tag = html
                            loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                            webViewRef = this
                        }
                    },
                    update = { wv ->
                        if (wv.tag != html) {
                            wv.tag = html
                            wv.setBackgroundColor(bgColorArgb)
                            wv.loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                        }
                        webViewRef = wv
                    },
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                )
            }
        }
    }
}

private fun toCssHex(argb: Int): String = String.format("#%06X", 0xFFFFFF and argb)
