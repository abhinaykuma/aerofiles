package com.expressive.files.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.expressive.files.data.*
import java.io.File

@Composable
internal fun DualBrowser(
    state: FileManagerUiState, open: (FileItem) -> Unit, select: (String) -> Unit,
    view: (FileItem) -> Unit, left: (String) -> Unit, right: (String) -> Unit,
    stage: (List<FileItem>, ClipboardMode) -> Unit, pasteLeft: () -> Unit, pasteRight: () -> Unit
) {
    var selected by remember(state.secondaryPath, state.isSelectionMode) { mutableStateOf(emptySet<String>()) }
    fun toggle(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }
    val clip = state.clipboard
    Column {
        if (selected.isNotEmpty()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { selected = emptySet() }) { Text("Cancel (${selected.size})") }
                for (mode in ClipboardMode.entries) {
                    TextButton(onClick = {
                        stage(state.secondaryPaneItems.filter { it.path in selected }, mode)
                        selected = emptySet()
                    }) { Text(if (mode == ClipboardMode.COPY) "Copy" else "Move") }
                }
            }
        }
        Row(Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            key("left", state.currentPath) {
                PaneColumn(
                    header = { PaneHeader(state, state.currentPath, left, clip, pasteLeft) },
                    files = state.directoryItems, selectedPaths = state.selectedPaths,
                    onClickFile = open, onLongPressFile = { select(it.path) }, modifier = Modifier.weight(1f)
                )
            }
            key("right", state.secondaryPath) {
                PaneColumn(
                    header = { PaneHeader(state, state.secondaryPath, right, clip, pasteRight) },
                    files = state.secondaryPaneItems, selectedPaths = selected,
                    onClickFile = {
                        when {
                            selected.isNotEmpty() -> toggle(it.path)
                            it.isDirectory -> right(it.path)
                            else -> view(it)
                        }
                    },
                    onLongPressFile = { if (!state.isSelectionMode) toggle(it.path) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun PaneHeader(
    state: FileManagerUiState, path: String, navigate: (String) -> Unit, clip: FileClipboard?, paste: () -> Unit
) {
    var picking by remember { mutableStateOf(false) }
    val volume = state.volumes.firstOrNull { File(path).startsWith(File(it.rootPath)) }
    val parent = volume?.let { paneParent(path, it.rootPath) }
    val label = if (parent == null) volume?.label ?: "Storage" else File(path).name
    Row(Modifier.fillMaxWidth()) {
        if (parent != null) IconButton(onClick = { navigate(parent) }) {
            Icon(Icons.Rounded.ArrowUpward, "Up from $label")
        }
        TextButton(onClick = { picking = true }, modifier = Modifier.weight(1f)) {
            Text(label, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Icon(Icons.Rounded.ExpandMore, "Choose folder")
        }
    }
    if (clip != null && !state.isSelectionMode) {
        FilledTonalButton(onClick = paste, modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
            Text("Paste (${clip.items.size})")
        }
    }
    if (picking) FolderPicker(state.volumes, path, false, { picking = false }) {
        picking = false
        navigate(it)
    }
}
