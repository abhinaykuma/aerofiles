package com.expressive.files.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.expressive.files.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun ToolFolderRow(volumes: List<StorageVolumeInfo>) {
    val context = LocalContext.current
    var folder by remember { mutableStateOf(ToolOutputs.selected(context)) }
    var picking by remember { mutableStateOf(false) }
    Surface(onClick = { picking = true }, shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.FolderOpen, null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Save tool outputs to", style = MaterialTheme.typography.titleSmall)
                Text(volumes.firstOrNull { folder.startsWith(File(it.rootPath)) }?.let { volume ->
                    folder.path.replaceFirst(volume.rootPath, volume.label)
                } ?: folder.path, style = MaterialTheme.typography.bodySmall)
            }
            Text("Change", color = MaterialTheme.colorScheme.primary)
        }
    }
    if (picking) FolderPicker(volumes, folder.path, true, { picking = false }) {
        folder = ToolOutputs.selected(context)
        picking = false
    }
}

@Composable
internal fun FolderPicker(
    volumes: List<StorageVolumeInfo>, initial: String, output: Boolean,
    dismiss: () -> Unit, choose: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val roots = volumes.filter { it.kind == StorageVolumeKind.INTERNAL || it.kind == StorageVolumeKind.REMOVABLE }
    var path by remember { mutableStateOf(initial) }
    val root = roots.firstOrNull { File(path).startsWith(File(it.rootPath)) }
    var error by remember(path) { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    fun accept(dir: File?) {
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                !output || ToolOutputs.choose(context, dir)
            }
            saving = false
            if (ok) choose(dir?.path.orEmpty()) else error = "Cannot write here. Choose another folder."
        }
    }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(if (output) "Tool output folder" else "Open folder") },
        text = {
            Column {
                Text(path, style = MaterialTheme.typography.bodySmall)
                root?.let { paneParent(path, it.rootPath) }?.let { parent ->
                    TextButton(onClick = { path = parent }) {
                        Icon(Icons.Rounded.ArrowUpward, null)
                        Text("Up one level")
                    }
                }
                key(path) {
                    val dirs by produceState<List<File>?>(null) {
                        value = withContext(Dispatchers.IO) {
                            val dir = File(path)
                            if (root == null) emptyList() else dir.listFiles { file ->
                                !file.isHidden && file.isDirectory && runCatching {
                                    file.canonicalFile.parentFile == dir.canonicalFile
                                }.getOrDefault(false)
                            }?.sortedBy { it.name.lowercase() }.orEmpty()
                        }
                    }
                    LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        items(roots) { volume ->
                            TextButton(onClick = { path = volume.rootPath }) {
                                Icon(Icons.Rounded.Storage, null)
                                Spacer(Modifier.width(8.dp))
                                Text(volume.label)
                            }
                        }
                        if (dirs == null) item { LinearProgressIndicator() }
                        items(dirs.orEmpty()) { dir ->
                            Row(Modifier.fillMaxWidth().clickable { path = dir.path }.padding(12.dp)) {
                                Icon(Icons.Rounded.Folder, null)
                                Spacer(Modifier.width(8.dp))
                                Text(dir.name)
                            }
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (output) TextButton(onClick = { accept(null) }, enabled = !saving) { Text("Reset to Documents/AeroFiles") }
            }
        },
        confirmButton = {
            Button(onClick = { accept(File(path)) }, enabled = root != null && !saving) { Text("Use this folder") }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } }
    )
}
