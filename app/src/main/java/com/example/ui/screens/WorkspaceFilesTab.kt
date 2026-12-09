package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AddAPhoto
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.WorkspaceFile
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStudioColors
import com.example.workspace.DiffType
import com.example.workspace.FileRevision
import com.example.workspace.LocalWorkspaceManager
import com.example.workspace.ProjectSnapshot

@Composable
fun WorkspaceFilesTab(
    files: List<WorkspaceFile>,
    snapshots: List<ProjectSnapshot>,
    onSaveFile: (path: String, content: String) -> Unit,
    onCreateFile: (path: String, initialContent: String) -> Unit,
    onDeleteFile: (path: String) -> Unit,
    onRenameFile: (oldPath: String, newPath: String) -> Unit,
    canUndo: (String) -> Boolean,
    canRedo: (String) -> Boolean,
    onUndo: (String) -> String?,
    onRedo: (String) -> String?,
    getRevisions: (String) -> List<FileRevision>,
    onCreateSnapshot: (String) -> Unit,
    onRestoreSnapshot: (String) -> Unit
) {
    val studioColors = LocalStudioColors.current
    val clipboard = LocalClipboardManager.current

    var selectedPath by rememberSaveable { mutableStateOf("") }
    if ((selectedPath.isBlank() || files.none { it.path == selectedPath }) && files.isNotEmpty()) {
        selectedPath = files.first().path
    }
    val selectedFile = files.firstOrNull { it.path == selectedPath } ?: files.firstOrNull()

    var editorContent by remember(selectedFile?.path) {
        mutableStateOf(selectedFile?.content.orEmpty())
    }
    var lastSyncedContent by remember(selectedFile?.path) {
        mutableStateOf(selectedFile?.content.orEmpty())
    }
    var externalUpdateAvailable by remember(selectedFile?.path) { mutableStateOf(false) }

    LaunchedEffect(selectedFile?.path, selectedFile?.content) {
        val file = selectedFile ?: return@LaunchedEffect
        val isDirty = editorContent != lastSyncedContent
        if (!isDirty) {
            editorContent = file.content
            lastSyncedContent = file.content
            externalUpdateAvailable = false
        } else if (file.content != lastSyncedContent) {
            externalUpdateAvailable = true
        }
    }

    val isDirty = selectedFile != null && editorContent != selectedFile.content

    var viewMode by rememberSaveable { mutableStateOf("CODE") }
    var showNewFileDialog by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var copiedNotice by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Toolbar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Workspace (${files.size} files)",
                    style = MaterialTheme.typography.titleMedium,
                    color = studioColors.textPrimary
                )
                selectedFile?.let {
                    Text(
                        text = "${it.path} · ${it.language.uppercase()}${if (isDirty) " · unsaved" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDirty) studioColors.warning else studioColors.textSecondary
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                IconButton(
                    onClick = { showNewFileDialog = true },
                    modifier = Modifier.testTag("new_file_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.NoteAdd, contentDescription = "New File", tint = studioColors.accent)
                }
                if (selectedFile != null) {
                    IconButton(onClick = { showRenameDialog = true }) {
                        Icon(Icons.Rounded.EditNote, contentDescription = "Rename File", tint = studioColors.textPrimary)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete File", tint = studioColors.danger)
                    }
                }
                IconButton(onClick = { onCreateSnapshot("Snapshot ${snapshots.size + 1}") }) {
                    Icon(Icons.Rounded.AddAPhoto, contentDescription = "Create Snapshot", tint = studioColors.success)
                }
            }
        }

        if (files.isEmpty()) {
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Empty Workspace", style = MaterialTheme.typography.titleSmall, color = studioColors.textPrimary)
                    Text(
                        text = "Generate a project from the Studio tab, import a ZIP archive, or tap + to create a file manually.",
                        style = MaterialTheme.typography.bodySmall,
                        color = studioColors.textSecondary
                    )
                }
            }
            return@Column
        }

        // File Selector Strip
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            files.forEach { file ->
                val isSelected = file.path == selectedFile?.path
                val fileIsDirty = isSelected && isDirty
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isSelected) studioColors.accent.copy(alpha = 0.14f) else studioColors.surfaceElevated,
                    border = BorderStroke(1.dp, if (isSelected) studioColors.accent else studioColors.border),
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .clickable {
                            selectedPath = file.path
                            copiedNotice = false
                        }
                        .testTag("file_tab_${file.path}")
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text(
                            text = if (fileIsDirty) "${file.path} *" else file.path,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (isSelected) studioColors.accent else studioColors.textPrimary
                        )
                        Text(
                            text = "v${file.version} · ${file.lastModifiedByAgent}",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioColors.textSecondary
                        )
                    }
                }
            }
        }

        if (selectedFile != null) {
            if (externalUpdateAvailable) {
                Surface(
                    color = studioColors.warning.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, studioColors.warning.copy(alpha = 0.5f)),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "File updated remotely while editing.",
                            style = MaterialTheme.typography.bodySmall,
                            color = studioColors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            editorContent = selectedFile.content
                            lastSyncedContent = selectedFile.content
                            externalUpdateAvailable = false
                        }) {
                            Text("Load Latest")
                        }
                        TextButton(onClick = {
                            lastSyncedContent = selectedFile.content
                            externalUpdateAvailable = false
                        }) {
                            Text("Keep Mine")
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = viewMode == "CODE",
                    onClick = { viewMode = "CODE" },
                    label = { Text("Editor") }
                )
                FilterChip(
                    selected = viewMode == "DIFF",
                    onClick = { viewMode = "DIFF" },
                    label = { Text("Diff") },
                    leadingIcon = { Icon(Icons.Rounded.Difference, null, Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = viewMode == "HISTORY",
                    onClick = { viewMode = "HISTORY" },
                    label = { Text("History") },
                    leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(16.dp)) }
                )
                FilterChip(
                    selected = viewMode == "SNAPSHOTS",
                    onClick = { viewMode = "SNAPSHOTS" },
                    label = { Text("Snapshots (${snapshots.size})") }
                )
            }

            when (viewMode) {
                "CODE" -> {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = {
                                onUndo(selectedFile.path)?.let {
                                    editorContent = it
                                    lastSyncedContent = it
                                }
                            },
                            enabled = canUndo(selectedFile.path)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo", modifier = Modifier.size(16.dp))
                        }
                        OutlinedButton(
                            onClick = {
                                onRedo(selectedFile.path)?.let {
                                    editorContent = it
                                    lastSyncedContent = it
                                }
                            },
                            enabled = canRedo(selectedFile.path)
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo", modifier = Modifier.size(16.dp))
                        }
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(editorContent))
                                copiedNotice = true
                            }
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Code", modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(if (copiedNotice) "Copied" else "Copy")
                        }
                        if (isDirty) {
                            OutlinedButton(
                                onClick = {
                                    editorContent = selectedFile.content
                                    lastSyncedContent = selectedFile.content
                                    externalUpdateAvailable = false
                                }
                            ) {
                                Icon(Icons.Rounded.Restore, contentDescription = "Revert", modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Revert")
                            }
                        }
                        Button(
                            onClick = {
                                lastSyncedContent = editorContent
                                externalUpdateAvailable = false
                                onSaveFile(selectedFile.path, editorContent)
                            },
                            enabled = isDirty,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = studioColors.success,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier.testTag("save_file_button")
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = "Save", modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save")
                        }
                    }

                    OutlinedTextField(
                        value = editorContent,
                        onValueChange = { editorContent = it },
                        textStyle = TextStyle(
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                            color = studioColors.textPrimary
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = studioColors.codeBackground,
                            unfocusedContainerColor = studioColors.codeBackground,
                            focusedBorderColor = studioColors.accent,
                            unfocusedBorderColor = studioColors.border
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .testTag("code_editor_field")
                    )
                }

                "DIFF" -> {
                    val revisions = remember(selectedFile.path, selectedFile.version) {
                        getRevisions(selectedFile.path)
                    }
                    val prevText = if (revisions.size >= 2) revisions[revisions.size - 2].content else ""
                    val diffLines = remember(prevText, editorContent) {
                        LocalWorkspaceManager.computeLineDiff(prevText, editorContent)
                    }
                    Surface(
                        color = studioColors.codeBackground,
                        border = BorderStroke(1.dp, studioColors.border),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        LazyColumn(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                            items(diffLines) { dl ->
                                val bg = when (dl.type) {
                                    DiffType.ADDED -> studioColors.success.copy(alpha = 0.14f)
                                    DiffType.REMOVED -> studioColors.danger.copy(alpha = 0.14f)
                                    DiffType.CONTEXT -> studioColors.codeBackground
                                }
                                val prefix = when (dl.type) {
                                    DiffType.ADDED -> "+"
                                    DiffType.REMOVED -> "-"
                                    DiffType.CONTEXT -> " "
                                }
                                val fg = when (dl.type) {
                                    DiffType.ADDED -> studioColors.success
                                    DiffType.REMOVED -> studioColors.danger
                                    DiffType.CONTEXT -> studioColors.textSecondary
                                }
                                Text(
                                    text = "$prefix ${dl.text}",
                                    style = TextStyle(
                                        fontFamily = JetBrainsMonoFamily,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Normal
                                    ),
                                    color = fg,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(bg)
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }

                "HISTORY" -> {
                    val revisions = remember(selectedFile.path, selectedFile.version) {
                        getRevisions(selectedFile.path).reversed()
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(revisions, key = { it.version }) { rev ->
                            Surface(
                                color = studioColors.surface,
                                border = BorderStroke(1.dp, studioColors.border),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "Version ${rev.version} · ${rev.agentName}",
                                            style = MaterialTheme.typography.titleSmall,
                                            color = studioColors.textPrimary
                                        )
                                        Text(
                                            text = "${rev.content.length} chars",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = studioColors.textSecondary
                                        )
                                    }
                                    OutlinedButton(onClick = {
                                        editorContent = rev.content
                                        lastSyncedContent = rev.content
                                        onSaveFile(selectedFile.path, rev.content)
                                        viewMode = "CODE"
                                    }) {
                                        Text("Restore")
                                    }
                                }
                            }
                        }
                    }
                }

                "SNAPSHOTS" -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(snapshots, key = { it.id }) { snap ->
                            Surface(
                                color = studioColors.surface,
                                border = BorderStroke(1.dp, studioColors.border),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = snap.label,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = studioColors.textPrimary
                                        )
                                        Text(
                                            text = "${snap.fileCount} files",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = studioColors.textSecondary
                                        )
                                    }
                                    OutlinedButton(onClick = { onRestoreSnapshot(snap.id) }) {
                                        Text("Restore")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewFileDialog) {
        var newPath by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFileDialog = false },
            title = { Text("New Workspace File") },
            text = {
                OutlinedTextField(
                    value = newPath,
                    onValueChange = { newPath = it },
                    label = { Text("Relative path (e.g. src/utils.js)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = newPath.trim()
                    if (clean.isNotBlank()) {
                        onCreateFile(clean, "")
                        selectedPath = clean
                    }
                    showNewFileDialog = false
                }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFileDialog = false }) { Text("Cancel") } }
        )
    }

    if (showRenameDialog && selectedFile != null) {
        var renamed by remember { mutableStateOf(selectedFile.path) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename File") },
            text = {
                OutlinedTextField(
                    value = renamed,
                    onValueChange = { renamed = it },
                    label = { Text("New path") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = renamed.trim()
                    if (clean.isNotBlank() && clean != selectedFile.path) {
                        onRenameFile(selectedFile.path, clean)
                        selectedPath = clean
                    }
                    showRenameDialog = false
                }) { Text("Rename") }
            },
            dismissButton = { TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") } }
        )
    }

    if (showDeleteConfirm && selectedFile != null) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete File?") },
            text = { Text("Remove ${selectedFile.path} from the workspace?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteFile(selectedFile.path)
                        showDeleteConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = studioColors.danger)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } }
        )
    }
}
