package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ai.gateway.ProviderConfig
import com.example.data.model.AgentRole
import com.example.data.model.AgentTask
import com.example.data.model.ProjectMemory
import com.example.data.model.RoutingMode
import com.example.data.model.StudioProject
import com.example.data.model.TargetType
import com.example.data.model.TaskStatus
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStudioColors
import com.example.ui.viewmodel.AgentChatMessage
import com.example.ui.viewmodel.UiState
import com.example.workspace.StarterTemplates

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioPromptTab(
    projectsState: UiState<List<StudioProject>>,
    activeProject: StudioProject?,
    tasks: List<AgentTask>,
    memory: ProjectMemory?,
    chatMessages: List<AgentChatMessage>,
    providers: List<ProviderConfig>,
    routingMode: RoutingMode,
    selectedProviderId: String,
    selectedModel: String,
    isOrchestrating: Boolean,
    onSelectProject: (String) -> Unit,
    onCreateProject: (name: String, desc: String, target: TargetType, framework: String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onImportZip: () -> Unit,
    onRunPrompt: (String) -> Unit,
    onStopOrchestration: () -> Unit,
    onRepairErrors: () -> Unit,
    onChangeRouting: (RoutingMode, String, String) -> Unit,
    onLaunchStarterTemplate: (String) -> Unit = {}
) {
    val studioColors = LocalStudioColors.current
    var promptText by rememberSaveable { mutableStateOf("") }
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var projectPendingDelete by remember { mutableStateOf<StudioProject?>(null) }
    var showModelMenu by remember { mutableStateOf(false) }
    var showMemoryExpanded by rememberSaveable { mutableStateOf(false) }

    val projects = (projectsState as? UiState.Success)?.data.orEmpty()
    val readyProviders = providers.filter { it.isReadyToUse() }
    val completedTasks = tasks.count {
        it.status == TaskStatus.COMPLETED.name || it.status == TaskStatus.REPAIRED.name
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Workspace Projects Header & Strip
        item {
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Workspaces (${projects.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = studioColors.textPrimary
                            )
                            Text(
                                text = activeProject?.framework ?: "Create or select a project",
                                style = MaterialTheme.typography.bodySmall,
                                color = studioColors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onImportZip,
                                modifier = Modifier.testTag("import_zip_button")
                            ) {
                                Icon(Icons.Rounded.FolderZip, contentDescription = "Import ZIP", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import")
                            }
                            Button(
                                onClick = { showNewProjectDialog = true },
                                modifier = Modifier.testTag("new_project_button"),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                )
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = "New Project", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("New")
                            }
                        }
                    }

                    when (projectsState) {
                        is UiState.Loading -> {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = studioColors.accent
                            )
                        }
                        is UiState.Error -> {
                            Text(
                                text = projectsState.message,
                                color = studioColors.danger,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        is UiState.Success -> {
                            if (projects.isEmpty()) {
                                Text(
                                    text = "No projects yet. Create one or submit a prompt below to scaffold a starter workspace.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studioColors.textSecondary
                                )
                            } else {
                                Row(
                                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    projects.forEach { proj ->
                                        val selected = proj.id == activeProject?.id
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = if (selected) {
                                                studioColors.accent.copy(alpha = 0.14f)
                                            } else {
                                                studioColors.surfaceElevated
                                            },
                                            border = BorderStroke(
                                                1.dp,
                                                if (selected) studioColors.accent else studioColors.border
                                            ),
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { onSelectProject(proj.id) }
                                                .testTag("project_chip_${proj.id}")
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Column {
                                                    Text(
                                                        text = proj.name,
                                                        style = MaterialTheme.typography.labelLarge,
                                                        color = if (selected) studioColors.accent else studioColors.textPrimary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                    Text(
                                                        text = "${proj.targetType} · ${proj.fileCount} files",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = studioColors.textSecondary
                                                    )
                                                }
                                                if (selected) {
                                                    IconButton(
                                                        onClick = { projectPendingDelete = proj },
                                                        modifier = Modifier.size(48.dp)
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.DeleteOutline,
                                                            contentDescription = "Delete project",
                                                            tint = studioColors.textSecondary,
                                                            modifier = Modifier.size(18.dp)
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
                }
            }
        }

        // Prompt Composer & Intelligent Model Router
        item {
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = routingMode == RoutingMode.AUTO,
                                onClick = { onChangeRouting(RoutingMode.AUTO, selectedProviderId, selectedModel) },
                                label = { Text("Auto Router") },
                                modifier = Modifier.testTag("routing_auto_chip")
                            )
                            FilterChip(
                                selected = routingMode == RoutingMode.MANUAL,
                                onClick = { onChangeRouting(RoutingMode.MANUAL, selectedProviderId, selectedModel) },
                                label = { Text("Manual") },
                                modifier = Modifier.testTag("routing_manual_chip")
                            )
                        }

                        Box {
                            AssistChip(
                                onClick = { showModelMenu = true },
                                label = {
                                    val activeProvName = providers.firstOrNull { it.id == selectedProviderId }?.name ?: "Auto"
                                    Text(
                                        text = if (routingMode == RoutingMode.AUTO) "${readyProviders.size} Ready"
                                        else "$activeProvName · $selectedModel",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("model_selector_chip")
                            )
                            DropdownMenu(
                                expanded = showModelMenu,
                                onDismissRequest = { showModelMenu = false }
                            ) {
                                if (readyProviders.isEmpty()) {
                                    DropdownMenuItem(
                                        text = { Text("No ready providers configured") },
                                        onClick = { showModelMenu = false }
                                    )
                                } else {
                                    readyProviders.forEach { p ->
                                        p.availableModels.take(4).forEach { mod ->
                                            DropdownMenuItem(
                                                text = { Text("${p.name}: $mod") },
                                                onClick = {
                                                    onChangeRouting(RoutingMode.MANUAL, p.id, mod)
                                                    showModelMenu = false
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = promptText,
                        onValueChange = { promptText = it },
                        label = { Text("Describe the website or Android app to build or refine") },
                        placeholder = { Text("e.g. Build a responsive analytics dashboard with dark/light toggle and interactive filter tabs") },
                        minLines = 3,
                        maxLines = 6,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("studio_prompt_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = {
                                val submitted = promptText
                                promptText = ""
                                onRunPrompt(submitted)
                            },
                            enabled = !isOrchestrating && promptText.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("run_prompt_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            if (isOrchestrating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Orchestrating...")
                            } else {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(if (activeProject == null) "Generate App" else "Build / Continue")
                            }
                        }

                        if (isOrchestrating) {
                            OutlinedButton(
                                onClick = onStopOrchestration,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("stop_build_button")
                            ) {
                                Icon(Icons.Rounded.StopCircle, contentDescription = "Stop", tint = studioColors.danger)
                                Spacer(Modifier.width(4.dp))
                                Text("Stop", color = studioColors.danger)
                            }
                        } else if (activeProject != null) {
                            OutlinedButton(
                                onClick = onRepairErrors,
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("repair_button")
                            ) {
                                Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Repair", modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Repair")
                            }
                        }
                    }

                    if (activeProject == null || tasks.isEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                "Design an eco-friendly sustainability platform landing page with organic biophilic elements, carbon footprint calculator preview, impact metrics, and certification badges. Use earth tones and greens.",
                                "SaaS landing page with pricing toggle & interactive contact form",
                                "Kanban task board with status columns & local storage",
                                "API Latency & Cost Monitor dashboard with clean tables"
                            ).forEach { sample ->
                                AssistChip(
                                    onClick = { promptText = sample },
                                    label = { Text(sample.take(36) + "…", style = MaterialTheme.typography.labelSmall) }
                                )
                            }
                        }
                    }

                    // Instant Starter Templates Showcase
                    StarterTemplates.all().firstOrNull()?.let { ecoTemplate ->
                        Surface(
                            color = studioColors.surfaceElevated,
                            border = BorderStroke(1.dp, studioColors.success.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(studioColors.success.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Eco,
                                        contentDescription = null,
                                        tint = studioColors.success,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = ecoTemplate.title,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = studioColors.textPrimary
                                    )
                                    Text(
                                        text = ecoTemplate.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = studioColors.textSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onLaunchStarterTemplate(ecoTemplate.id) },
                                    enabled = !isOrchestrating,
                                    modifier = Modifier.testTag("launch_eco_template_button")
                                ) {
                                    Text("Preview", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                        }
                    }
                }
            }
        }

        // Persistent Project Memory
        if (memory != null) {
            item {
                Surface(
                    color = studioColors.surface,
                    border = BorderStroke(1.dp, studioColors.border),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showMemoryExpanded = !showMemoryExpanded }
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Psychology,
                                    contentDescription = null,
                                    tint = studioColors.success,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Project Memory",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = studioColors.textPrimary
                                )
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "${memory.handoffCount} handoffs",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = studioColors.accent
                                )
                                Icon(
                                    imageVector = if (showMemoryExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = if (showMemoryExpanded) "Collapse memory" else "Expand memory",
                                    tint = studioColors.textSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        Text(
                            text = "Provider: ${memory.lastProviderId.ifBlank { "None" }} · Build: ${memory.lastSuccessfulBuild.ifBlank { "Pending" }}",
                            style = MaterialTheme.typography.bodySmall,
                            color = studioColors.textSecondary
                        )
                        AnimatedVisibility(visible = showMemoryExpanded) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(top = 6.dp)
                            ) {
                                Text("Architecture", style = MaterialTheme.typography.labelLarge, color = studioColors.accent)
                                Text(
                                    text = memory.architectureDoc.take(900),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studioColors.textPrimary
                                )
                                Text("Dependencies", style = MaterialTheme.typography.labelLarge, color = studioColors.accent)
                                Text(
                                    text = memory.dependencyState,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studioColors.textSecondary
                                )
                                if (memory.knownErrors.isNotBlank()) {
                                    Text("Known Errors", style = MaterialTheme.typography.labelLarge, color = studioColors.danger)
                                    Text(
                                        text = memory.knownErrors,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = studioColors.danger
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Orchestrator Task Pipeline (DAG)
        if (tasks.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Agent Execution Graph",
                            style = MaterialTheme.typography.titleMedium,
                            color = studioColors.textPrimary
                        )
                        Text(
                            text = "$completedTasks/${tasks.size} done",
                            style = MaterialTheme.typography.labelMedium,
                            color = studioColors.accent
                        )
                    }
                    LinearProgressIndicator(
                        progress = { (completedTasks.toFloat() / tasks.size.coerceAtLeast(1)).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                        color = studioColors.success,
                        trackColor = studioColors.surfaceElevated
                    )
                }
            }
            items(tasks, key = { it.id }) { task ->
                TaskGraphCard(task)
            }
        }

        // Live Agent Activity Feed
        if (chatMessages.isNotEmpty()) {
            item {
                Text(
                    text = "Agent Activity",
                    style = MaterialTheme.typography.titleMedium,
                    color = studioColors.textPrimary
                )
            }
            items(chatMessages.reversed(), key = { it.id }) { msg ->
                Surface(
                    color = if (msg.isUser) studioColors.accent.copy(alpha = 0.1f) else studioColors.surface,
                    border = BorderStroke(
                        1.dp,
                        if (msg.isUser) studioColors.accent.copy(alpha = 0.4f) else studioColors.border
                    ),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = msg.sender,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (msg.isUser) studioColors.accent else studioColors.success
                        )
                        Text(
                            text = msg.text,
                            style = MaterialTheme.typography.bodySmall,
                            color = studioColors.textPrimary
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            onDismiss = { showNewProjectDialog = false },
            onConfirm = { name, desc, target, fw ->
                showNewProjectDialog = false
                onCreateProject(name, desc, target, fw)
            }
        )
    }

    projectPendingDelete?.let { proj ->
        AlertDialog(
            onDismissRequest = { projectPendingDelete = null },
            title = { Text("Delete Project?") },
            text = {
                Text("Delete \"${proj.name}\" and its workspace files from your account? This cannot be undone.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProject(proj.id)
                        projectPendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = studioColors.danger)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { projectPendingDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun TaskGraphCard(task: AgentTask) {
    val studioColors = LocalStudioColors.current
    val status = TaskStatus.fromRaw(task.status)
    val role = AgentRole.fromRaw(task.agentRole)
    val statusColor = when (status) {
        TaskStatus.COMPLETED, TaskStatus.REPAIRED -> studioColors.success
        TaskStatus.RUNNING -> studioColors.accent
        TaskStatus.FAILED -> studioColors.danger
        TaskStatus.PENDING -> studioColors.warning
    }

    Surface(
        color = studioColors.surface,
        border = BorderStroke(1.dp, studioColors.border),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(9.dp)
                            .clip(CircleShape)
                            .background(statusColor)
                    )
                    Text(
                        text = role.displayName,
                        style = MaterialTheme.typography.labelLarge,
                        color = statusColor
                    )
                }
                Text(
                    text = status.name,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = statusColor,
                    modifier = Modifier
                        .background(statusColor.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Text(
                text = task.title,
                style = MaterialTheme.typography.titleSmall,
                color = studioColors.textPrimary
            )
            if (task.lockedFiles.isNotEmpty()) {
                Text(
                    text = "Files: ${task.lockedFiles.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = studioColors.textSecondary
                )
            }
            if (task.outputSummary.isNotBlank()) {
                Text(
                    text = task.outputSummary,
                    style = MaterialTheme.typography.bodySmall,
                    color = studioColors.textSecondary
                )
            }
            if (task.providerUsed.isNotBlank()) {
                Text(
                    text = "${task.providerUsed} · ${task.modelUsed} · retries ${task.retryCount}",
                    style = MaterialTheme.typography.labelSmall,
                    color = studioColors.accent
                )
            }
        }
    }
}

@Composable
private fun NewProjectDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String, TargetType, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var target by remember { mutableStateOf(TargetType.WEB) }
    var framework by remember { mutableStateOf("HTML + Tailwind + JS") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Create Studio Project") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Project Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_project_name_input")
                )
                OutlinedTextField(
                    value = desc,
                    onValueChange = { desc = it },
                    label = { Text("Goal / Prompt Summary") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Target Platform", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TargetType.entries.forEach { t ->
                        FilterChip(
                            selected = target == t,
                            onClick = {
                                target = t
                                framework = when (t) {
                                    TargetType.WEB -> "HTML + Tailwind + JS"
                                    TargetType.ANDROID -> "Kotlin + Jetpack Compose"
                                    TargetType.FULLSTACK -> "React + Node.js + Capacitor"
                                }
                            },
                            label = { Text(t.name) }
                        )
                    }
                }
                OutlinedTextField(
                    value = framework,
                    onValueChange = { framework = it },
                    label = { Text("Framework Stack") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name.ifBlank { "Forge Project" }, desc, target, framework) },
                modifier = Modifier.testTag("confirm_create_project_button")
            ) {
                Text("Create")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
