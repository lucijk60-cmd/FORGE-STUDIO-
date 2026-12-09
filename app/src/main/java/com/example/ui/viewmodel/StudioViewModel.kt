package com.example.ui.viewmodel

import android.app.Application
import android.net.Uri
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.agents.MasterOrchestrator
import com.example.ai.gateway.AiProviderType
import com.example.ai.gateway.ProviderConfig
import com.example.ai.gateway.ProviderConfigRepository
import com.example.ai.gateway.ProviderTestResult
import com.example.ai.router.IntelligentModelRouter
import com.example.pipeline.ApkBuildResult
import com.example.pipeline.ApkPipelineStage
import com.example.pipeline.AndroidBuildPipeline
import com.example.data.firestore.StudioFirestoreRepository
import com.example.data.model.AgentTask
import com.example.data.model.AuditLogEntry
import com.example.data.model.BuildLogEntry
import com.example.data.model.BuildStatus
import com.example.data.model.LogLevel
import com.example.data.model.PreviewStatus
import com.example.data.model.ProjectMemory
import com.example.data.model.RoutingMode
import com.example.data.model.StudioProject
import com.example.data.model.TargetType
import com.example.data.model.WorkspaceFile
import com.example.workspace.FileRevision
import com.example.workspace.LocalWorkspaceManager
import com.example.workspace.ProjectSnapshot
import com.example.workspace.StarterTemplates
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.io.OutputStream

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

data class AgentChatMessage(
    val id: String,
    val sender: String,
    val text: String,
    val timestampMs: Long = System.currentTimeMillis(),
    val isUser: Boolean = false
)

data class ConsoleEntry(
    val level: String,
    val message: String,
    val timestampMs: Long = System.currentTimeMillis()
)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class StudioViewModel(
    private val app: Application,
    private val firestoreRepo: StudioFirestoreRepository,
    val currentUserId: String
) : ViewModel() {

    private val providerRepo = ProviderConfigRepository(app, currentUserId)
    private val router = IntelligentModelRouter(providerRepo)
    private val workspaceManager = LocalWorkspaceManager(app, currentUserId)
    private val orchestrator = MasterOrchestrator(router, firestoreRepo, workspaceManager)
    private val apkPipeline = AndroidBuildPipeline(workspaceManager, firestoreRepo)

    val providers: StateFlow<List<ProviderConfig>> = providerRepo.providers
    val remoteRunnerUrl: StateFlow<String> = providerRepo.remoteRunnerUrl

    val projectsState: StateFlow<UiState<List<StudioProject>>> = firestoreRepo.observeProjects(currentUserId)
        .map<List<StudioProject>, UiState<List<StudioProject>>> { list ->
            if (_activeProjectId.value.isBlank() && list.isNotEmpty()) {
                _activeProjectId.value = list.first().id
            }
            UiState.Success(list)
        }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val root = firestoreError ?: error
            Log.w(TAG, "Failed observing projects", root)
            emit(UiState.Error(root.message ?: "Failed to load projects"))
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), UiState.Loading)

    private val _activeProjectId = MutableStateFlow("")
    val activeProjectId: StateFlow<String> = _activeProjectId.asStateFlow()

    val activeProject: StateFlow<StudioProject?> = combine(projectsState, _activeProjectId) { state, id ->
        val list = (state as? UiState.Success)?.data.orEmpty()
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val projectFiles: StateFlow<List<WorkspaceFile>> = _activeProjectId
        .flatMapLatest { pid ->
            if (pid.isBlank()) flowOf(emptyList())
            else firestoreRepo.observeProjectFiles(currentUserId, pid)
                .map { files ->
                    withContext(Dispatchers.IO) {
                        workspaceManager.syncFilesToDisk(pid, files)
                    }
                    files
                }
                .catch { e ->
                    if (e is CancellationException) throw e
                    Log.w(TAG, "Error observing files", e)
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val projectTasks: StateFlow<List<AgentTask>> = _activeProjectId
        .flatMapLatest { pid ->
            if (pid.isBlank()) flowOf(emptyList())
            else firestoreRepo.observeProjectTasks(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val projectMemory: StateFlow<ProjectMemory?> = _activeProjectId
        .flatMapLatest { pid ->
            if (pid.isBlank()) flowOf(null)
            else firestoreRepo.observeProjectMemory(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(null)
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), null)

    val buildLogs: StateFlow<List<BuildLogEntry>> = _activeProjectId
        .flatMapLatest { pid ->
            if (pid.isBlank()) flowOf(emptyList())
            else firestoreRepo.observeBuildLogs(currentUserId, pid)
                .catch { e ->
                    if (e is CancellationException) throw e
                    emit(emptyList())
                }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val auditLogs: StateFlow<List<AuditLogEntry>> = firestoreRepo.observeAuditLogs(currentUserId)
        .catch { e ->
            if (e is CancellationException) throw e
            emit(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    private val _selectedRoutingMode = MutableStateFlow(RoutingMode.AUTO)
    val selectedRoutingMode: StateFlow<RoutingMode> = _selectedRoutingMode.asStateFlow()

    private val _selectedProviderId = MutableStateFlow("firebase_ai_logic")
    val selectedProviderId: StateFlow<String> = _selectedProviderId.asStateFlow()

    private val _selectedModel = MutableStateFlow("gemini-4-hydrogen")
    val selectedModel: StateFlow<String> = _selectedModel.asStateFlow()

    private val _chatMessages = MutableStateFlow<List<AgentChatMessage>>(emptyList())
    val chatMessages: StateFlow<List<AgentChatMessage>> = _chatMessages.asStateFlow()

    private val _isOrchestrating = MutableStateFlow(false)
    val isOrchestrating: StateFlow<Boolean> = _isOrchestrating.asStateFlow()

    private val _previewConsole = MutableStateFlow<List<ConsoleEntry>>(emptyList())
    val previewConsole: StateFlow<List<ConsoleEntry>> = _previewConsole.asStateFlow()

    private val _previewNonce = MutableStateFlow(0)
    val previewNonce: StateFlow<Int> = _previewNonce.asStateFlow()

    private val _apkBuildStage = MutableStateFlow(ApkPipelineStage.IDLE)
    val apkBuildStage: StateFlow<ApkPipelineStage> = _apkBuildStage.asStateFlow()

    private val _apkBuildResult = MutableStateFlow<ApkBuildResult?>(null)
    val apkBuildResult: StateFlow<ApkBuildResult?> = _apkBuildResult.asStateFlow()

    private val _providerTestResults = MutableStateFlow<Map<String, ProviderTestResult>>(emptyMap())
    val providerTestResults: StateFlow<Map<String, ProviderTestResult>> = _providerTestResults.asStateFlow()

    private val _testingProviderId = MutableStateFlow<String?>(null)
    val testingProviderId: StateFlow<String?> = _testingProviderId.asStateFlow()

    private val _bannerMessage = MutableStateFlow<String?>(null)
    val bannerMessage: StateFlow<String?> = _bannerMessage.asStateFlow()

    private val _snapshots = MutableStateFlow<List<ProjectSnapshot>>(emptyList())
    val snapshots: StateFlow<List<ProjectSnapshot>> = _snapshots.asStateFlow()

    private var activeOrchestrationJob: Job? = null

    fun clearBanner() {
        _bannerMessage.value = null
    }

    fun selectProject(projectId: String) {
        _activeProjectId.value = projectId
        _previewConsole.value = emptyList()
        _apkBuildResult.value = null
        _apkBuildStage.value = ApkPipelineStage.IDLE
        val matched = (projectsState.value as? UiState.Success)?.data?.firstOrNull { it.id == projectId }
        if (matched != null) {
            _selectedRoutingMode.value = RoutingMode.fromRaw(matched.routingMode)
            if (matched.selectedProviderId.isNotBlank()) _selectedProviderId.value = matched.selectedProviderId
            if (matched.selectedModel.isNotBlank()) _selectedModel.value = matched.selectedModel
        }
        viewModelScope.launch {
            _snapshots.value = withContext(Dispatchers.IO) {
                workspaceManager.listSnapshots(projectId)
            }
        }
    }

    fun createProject(name: String, description: String, targetType: TargetType, framework: String) {
        viewModelScope.launch {
            val proj = StudioProject(
                name = name.trim().ifBlank { "Untitled App" },
                description = description.trim(),
                targetType = targetType.name,
                framework = framework,
                routingMode = _selectedRoutingMode.value.name,
                selectedProviderId = _selectedProviderId.value,
                selectedModel = _selectedModel.value
            )
            val res = firestoreRepo.createProject(proj)
            res.onSuccess { newId ->
                _activeProjectId.value = newId
                _snapshots.value = emptyList()
                firestoreRepo.appendAuditLog("PROJECT_CREATED", newId, "${proj.name} (${proj.targetType})")
                _bannerMessage.value = "Created project ${proj.name}"
            }.onFailure { err ->
                _bannerMessage.value = "Failed to create project: ${err.message}"
            }
        }
    }

    fun launchStarterTemplate(templateId: String, onLoaded: () -> Unit = {}) {
        val spec = StarterTemplates.findById(templateId) ?: return
        viewModelScope.launch {
            val proj = StudioProject(
                name = spec.projectName,
                description = spec.description,
                targetType = spec.targetType.name,
                framework = spec.framework,
                previewStatus = PreviewStatus.READY.name,
                lastBuildStatus = BuildStatus.SUCCESS.name,
                lastBuildSummary = "Loaded ${spec.title} starter workspace (${spec.files.size} files)",
                routingMode = _selectedRoutingMode.value.name,
                selectedProviderId = _selectedProviderId.value,
                selectedModel = _selectedModel.value,
                fileCount = spec.files.size.toLong()
            )
            firestoreRepo.createProject(proj).onSuccess { newId ->
                withContext(Dispatchers.IO) {
                    spec.files.forEach { (path, content) ->
                        workspaceManager.writeFileWithHistory(newId, path, content, "TEMPLATE", recordUndo = false)
                    }
                }
                spec.files.forEach { (path, content) ->
                    val lang = LocalWorkspaceManager.inferLanguage(path)
                    firestoreRepo.upsertWorkspaceFile(newId, path, lang, content, 1L, "TEMPLATE")
                }
                firestoreRepo.upsertProjectMemory(
                    ProjectMemory(
                        projectId = newId,
                        userId = currentUserId,
                        originalPrompt = spec.description,
                        architectureDoc = spec.architectureSummary,
                        currentPlan = "1. Biophilic earth-tone hero & organic SVG dividers\n2. Interactive carbon footprint calculator preview\n3. Impact metrics & clickable certification badges",
                        dependencyState = "Self-contained HTML5 / CSS3 / Vanilla JS (no external CDN dependencies)",
                        lastSuccessfulBuild = "Starter template ready (${spec.files.size} files)",
                        acceptanceCriteria = "Offline-capable WebView preview with zero runtime console errors"
                    )
                )
                firestoreRepo.appendBuildLog(
                    BuildLogEntry(
                        projectId = newId,
                        category = "TEMPLATE",
                        level = LogLevel.SUCCESS.name,
                        message = "Scaffolded ${spec.title} (${spec.files.joinToString { it.first }})",
                        providerUsed = "ForgeTemplates",
                        modelUsed = "Preset"
                    )
                )
                firestoreRepo.appendAuditLog("TEMPLATE_LOADED", newId, spec.title)
                _activeProjectId.value = newId
                _snapshots.value = emptyList()
                _previewNonce.value += 1
                _bannerMessage.value = "Loaded ${spec.projectName} — ready in Preview"
                onLoaded()
            }.onFailure { err ->
                _bannerMessage.value = "Failed to load template: ${err.message}"
            }
        }
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            firestoreRepo.deleteProject(projectId).onSuccess {
                firestoreRepo.appendAuditLog("PROJECT_DELETED", projectId, "Removed project")
                if (_activeProjectId.value == projectId) _activeProjectId.value = ""
                _bannerMessage.value = "Project deleted"
            }
        }
    }

    fun setRoutingPolicy(mode: RoutingMode, providerId: String, model: String) {
        _selectedRoutingMode.value = mode
        _selectedProviderId.value = providerId
        _selectedModel.value = model
        val pid = _activeProjectId.value
        if (pid.isNotBlank()) {
            viewModelScope.launch {
                firestoreRepo.updateProjectStatus(
                    projectId = pid,
                    routingMode = mode.name,
                    selectedProviderId = providerId,
                    selectedModel = model
                )
            }
        }
    }

    fun runPrompt(promptText: String) {
        val clean = promptText.trim()
        if (clean.isBlank() || _isOrchestrating.value) return

        activeOrchestrationJob = viewModelScope.launch {
            var project = activeProject.value
            if (project == null) {
                val autoName = clean.split(Regex("\\s+")).take(3).joinToString(" ").take(36).ifBlank { "Studio App" }
                val newId = firestoreRepo.createProject(
                    StudioProject(
                        name = autoName,
                        description = clean,
                        targetType = TargetType.WEB.name,
                        framework = "HTML + Tailwind + JS",
                        routingMode = _selectedRoutingMode.value.name,
                        selectedProviderId = _selectedProviderId.value,
                        selectedModel = _selectedModel.value
                    )
                ).getOrElse { err ->
                    _bannerMessage.value = "Could not initialize project: ${err.message}"
                    return@launch
                }
                _activeProjectId.value = newId
                project = StudioProject(
                    id = newId,
                    userId = currentUserId,
                    name = autoName,
                    description = clean,
                    targetType = TargetType.WEB.name,
                    framework = "HTML + Tailwind + JS"
                )
            }

            _isOrchestrating.value = true
            appendChatMessage("You", clean, isUser = true)

            val result = orchestrator.orchestratePrompt(
                project = project,
                userPrompt = clean,
                existingFiles = projectFiles.value,
                existingMemory = projectMemory.value,
                routingMode = _selectedRoutingMode.value,
                preferredProviderId = _selectedProviderId.value,
                preferredModel = _selectedModel.value,
                onAgentMessage = { role, text ->
                    appendChatMessage(role, text, isUser = false)
                }
            )
            result.onSuccess { summary ->
                appendChatMessage("Master Orchestrator", "Run finished: $summary", isUser = false)
                _previewNonce.value += 1
                _snapshots.value = workspaceManager.listSnapshots(project.id)
            }.onFailure { err ->
                if (err !is CancellationException) {
                    appendChatMessage("Master Orchestrator", "Stopped with error: ${err.message}", isUser = false)
                    _bannerMessage.value = err.message ?: "Orchestration failed"
                }
            }
            _isOrchestrating.value = false
        }
    }

    fun stopOrchestration() {
        activeOrchestrationJob?.cancel()
        activeOrchestrationJob = null
        _isOrchestrating.value = false
        appendChatMessage("Master Orchestrator", "Execution stopped by user.", isUser = false)
    }

    fun repairPreviewErrors() {
        val project = activeProject.value ?: return
        val errs = _previewConsole.value.filter { it.level == "ERROR" }.joinToString("\n") { it.message }
            .ifBlank { projectMemory.value?.knownErrors.orEmpty() }
            .ifBlank { "Verify workspace files and repair any runtime/syntax issues." }
        if (_isOrchestrating.value) return
        viewModelScope.launch {
            _isOrchestrating.value = true
            appendChatMessage("Repair Agent", "Inspecting errors:\n$errs", isUser = false)
            val res = orchestrator.runRepairPass(
                project = project,
                errorLogs = errs,
                files = projectFiles.value,
                routingMode = _selectedRoutingMode.value,
                preferredProviderId = _selectedProviderId.value,
                preferredModel = _selectedModel.value
            )
            res.onSuccess { msg ->
                appendChatMessage("Repair Agent", msg, isUser = false)
                _previewNonce.value += 1
            }.onFailure { err ->
                appendChatMessage("Repair Agent", "Repair failed: ${err.message}", isUser = false)
            }
            _isOrchestrating.value = false
        }
    }

    private fun appendChatMessage(sender: String, text: String, isUser: Boolean) {
        _chatMessages.value = (_chatMessages.value + AgentChatMessage(
            id = "${System.currentTimeMillis()}_${_chatMessages.value.size}",
            sender = sender,
            text = text,
            isUser = isUser
        )).takeLast(80)
    }

    // --- Workspace File Operations ---

    fun getProjectSandboxDir(): File? {
        val pid = activeProject.value?.id?.takeIf { it.isNotBlank() } ?: return null
        return workspaceManager.projectDir(pid)
    }

    fun saveFileContent(path: String, content: String) {
        val pid = activeProject.value?.id ?: return
        viewModelScope.launch {
            val lang = LocalWorkspaceManager.inferLanguage(path)
            val ver = workspaceManager.writeFileWithHistory(pid, path, content, "USER")
            firestoreRepo.upsertWorkspaceFile(pid, path, lang, content, ver.toLong(), "USER")
            firestoreRepo.updateProjectStatus(pid, fileCount = projectFiles.value.size.toLong().coerceAtLeast(1L))
            _previewNonce.value += 1
            _bannerMessage.value = "Saved $path (v$ver)"
        }
    }

    fun createNewFile(path: String, initialContent: String = "") {
        val clean = path.trim().trimStart('/')
        if (clean.isBlank() || clean.contains("..")) return
        saveFileContent(clean, initialContent)
    }

    fun deleteFile(path: String) {
        val pid = activeProject.value?.id ?: return
        viewModelScope.launch {
            workspaceManager.deleteFile(pid, path)
            firestoreRepo.deleteWorkspaceFile(pid, path)
            val remaining = projectFiles.value.count { it.path != path }.toLong()
            firestoreRepo.updateProjectStatus(pid, fileCount = remaining)
            _previewNonce.value += 1
            _bannerMessage.value = "Deleted $path"
        }
    }

    fun renameFile(oldPath: String, newPath: String) {
        val pid = activeProject.value?.id ?: return
        val existing = projectFiles.value.firstOrNull { it.path == oldPath } ?: return
        val cleanNew = newPath.trim().trimStart('/')
        if (cleanNew.isBlank() || cleanNew.contains("..")) return
        viewModelScope.launch {
            workspaceManager.renameFile(pid, oldPath, cleanNew)
            firestoreRepo.deleteWorkspaceFile(pid, oldPath)
            val lang = LocalWorkspaceManager.inferLanguage(cleanNew)
            val ver = workspaceManager.writeFileWithHistory(pid, cleanNew, existing.content, "USER")
            firestoreRepo.upsertWorkspaceFile(pid, cleanNew, lang, existing.content, ver.toLong(), "USER")
            _previewNonce.value += 1
        }
    }

    fun canUndo(path: String): Boolean = activeProject.value?.id?.let { workspaceManager.canUndo(it, path) } == true
    fun canRedo(path: String): Boolean = activeProject.value?.id?.let { workspaceManager.canRedo(it, path) } == true

    fun undoFile(path: String): String? {
        val pid = activeProject.value?.id ?: return null
        val prev = workspaceManager.undo(pid, path) ?: return null
        saveFileContent(path, prev)
        return prev
    }

    fun redoFile(path: String): String? {
        val pid = activeProject.value?.id ?: return null
        val next = workspaceManager.redo(pid, path) ?: return null
        saveFileContent(path, next)
        return next
    }

    fun getFileRevisions(path: String): List<FileRevision> {
        val pid = activeProject.value?.id ?: return emptyList()
        return workspaceManager.getRevisions(pid, path)
    }

    fun createSnapshot(label: String) {
        val pid = activeProject.value?.id ?: return
        workspaceManager.createSnapshot(pid, label.ifBlank { "Manual Snapshot" }, projectFiles.value)
        _snapshots.value = workspaceManager.listSnapshots(pid)
        _bannerMessage.value = "Snapshot saved"
    }

    fun restoreSnapshot(snapshotId: String) {
        val pid = activeProject.value?.id ?: return
        val restored = workspaceManager.readSnapshotFiles(pid, snapshotId)
        if (restored.isEmpty()) return
        viewModelScope.launch {
            restored.forEach { (path, content) ->
                val lang = LocalWorkspaceManager.inferLanguage(path)
                val ver = workspaceManager.writeFileWithHistory(pid, path, content, "SNAPSHOT_RESTORE")
                firestoreRepo.upsertWorkspaceFile(pid, path, lang, content, ver.toLong(), "SNAPSHOT_RESTORE")
            }
            _previewNonce.value += 1
            _bannerMessage.value = "Restored ${restored.size} files from snapshot"
        }
    }

    // --- Export / Import ---

    fun exportProjectToOutputStream(output: OutputStream): Boolean {
        val proj = activeProject.value ?: return false
        return try {
            workspaceManager.writeProjectZipToStream(
                project = proj,
                files = projectFiles.value,
                memory = projectMemory.value,
                logs = buildLogs.value,
                knownSecrets = providerRepo.getAllStoredSecrets(),
                output = output
            )
            viewModelScope.launch {
                firestoreRepo.appendAuditLog("EXPORT_ZIP", proj.id, "Exported ${projectFiles.value.size} files")
            }
            true
        } catch (e: Exception) {
            _bannerMessage.value = "ZIP export failed: ${e.message}"
            false
        }
    }

    fun exportProjectZipFile(): File? {
        val proj = activeProject.value ?: return null
        return workspaceManager.exportProjectZipToFile(
            project = proj,
            files = projectFiles.value,
            memory = projectMemory.value,
            logs = buildLogs.value,
            knownSecrets = providerRepo.getAllStoredSecrets()
        )
    }

    fun importZipFromUri(uri: Uri) {
        viewModelScope.launch {
            try {
                val input = app.contentResolver.openInputStream(uri) ?: return@launch
                val files = input.use { workspaceManager.importZipFiles(it) }
                if (files.isEmpty()) {
                    _bannerMessage.value = "No valid text source files found in ZIP"
                    return@launch
                }
                val newId = firestoreRepo.createProject(
                    StudioProject(
                        name = "Imported Project",
                        description = "Imported from ZIP (${files.size} files)",
                        targetType = if (files.any { it.first.endsWith(".kt") || it.first.endsWith("build.gradle.kts") }) TargetType.ANDROID.name else TargetType.WEB.name,
                        framework = "Imported Archive",
                        fileCount = files.size.toLong()
                    )
                ).getOrElse { err ->
                    _bannerMessage.value = "Import failed: ${err.message}"
                    return@launch
                }
                files.forEach { (path, content) ->
                    val lang = LocalWorkspaceManager.inferLanguage(path)
                    val ver = workspaceManager.writeFileWithHistory(newId, path, content, "ZIP_IMPORT", recordUndo = false)
                    firestoreRepo.upsertWorkspaceFile(newId, path, lang, content, ver.toLong(), "ZIP_IMPORT")
                }
                _activeProjectId.value = newId
                _previewNonce.value += 1
                firestoreRepo.appendAuditLog("IMPORT_ZIP", newId, "Imported ${files.size} files")
                _bannerMessage.value = "Imported ${files.size} files"
            } catch (e: Exception) {
                _bannerMessage.value = "ZIP import error: ${e.message}"
            }
        }
    }

    // --- Preview Sandbox ---

    fun appendPreviewConsole(level: String, message: String) {
        _previewConsole.value = (_previewConsole.value + ConsoleEntry(level, message)).takeLast(120)
    }

    fun clearPreviewConsole() {
        _previewConsole.value = emptyList()
    }

    fun reloadPreview() {
        _previewNonce.value += 1
    }

    // --- Provider Gateway Configuration ---

    fun saveProviderConfig(config: ProviderConfig, newApiKey: String?) {
        providerRepo.saveProvider(config, newApiKey)
        viewModelScope.launch {
            firestoreRepo.appendAuditLog("PROVIDER_UPDATED", config.id, "Updated ${config.name} (enabled=${config.enabled})")
        }
        _bannerMessage.value = "Saved ${config.name}"
    }

    fun addCustomProvider(
        name: String,
        type: AiProviderType,
        baseUrl: String,
        accountId: String,
        defaultModel: String,
        apiKey: String,
        priority: Int,
        enabled: Boolean,
        fallbackEligible: Boolean
    ) {
        val created = providerRepo.addCustomProvider(
            name, type, baseUrl, accountId, defaultModel, apiKey, priority, enabled, fallbackEligible
        )
        viewModelScope.launch {
            firestoreRepo.appendAuditLog("PROVIDER_ADDED", created.id, "Added ${created.name} (${created.type.name})")
        }
        _bannerMessage.value = "Added ${created.name}"
    }

    fun toggleProvider(providerId: String, enabled: Boolean) {
        providerRepo.toggleProvider(providerId, enabled)
    }

    fun deleteProvider(providerId: String) {
        providerRepo.deleteProvider(providerId)
        _bannerMessage.value = "Provider removed"
    }

    fun clearProviderKey(providerId: String) {
        providerRepo.clearApiKey(providerId)
        _bannerMessage.value = "API key cleared"
    }

    fun testProvider(providerId: String) {
        viewModelScope.launch {
            _testingProviderId.value = providerId
            val res = providerRepo.testProviderConnection(providerId)
            _providerTestResults.value = _providerTestResults.value + (providerId to res)
            _testingProviderId.value = null
            firestoreRepo.appendAuditLog("PROVIDER_TESTED", providerId, if (res.success) "Success (${res.latencyMs}ms)" else "Failed: ${res.message}")
        }
    }

    // --- Android APK Build Pipeline ---

    fun saveRemoteRunner(url: String, token: String?) {
        providerRepo.saveRemoteRunnerConfig(url, token)
        _bannerMessage.value = "Saved build runner configuration"
    }

    fun hasRemoteRunnerToken(): Boolean = providerRepo.hasRemoteRunnerToken()

    fun triggerApkBuild(buildMode: String) {
        val proj = activeProject.value ?: return
        viewModelScope.launch {
            _apkBuildStage.value = ApkPipelineStage.VALIDATING_PROJECT
            val res = apkPipeline.runApkBuild(
                project = proj,
                files = projectFiles.value,
                runnerUrl = providerRepo.remoteRunnerUrl.value,
                runnerToken = providerRepo.getRemoteRunnerToken(),
                buildMode = buildMode,
                knownSecrets = providerRepo.getAllStoredSecrets(),
                onProgress = { stage, _ -> _apkBuildStage.value = stage }
            )
            _apkBuildStage.value = res.stage
            _apkBuildResult.value = res
        }
    }

    companion object {
        private const val TAG = "StudioViewModel"
    }
}
