package com.example.ai.agents

import com.example.ai.gateway.AiRequest
import com.example.ai.gateway.AiTaskType
import com.example.ai.router.IntelligentModelRouter
import com.example.data.firestore.StudioFirestoreRepository
import com.example.data.model.AgentRole
import com.example.data.model.AgentTask
import com.example.data.model.BuildLogEntry
import com.example.data.model.BuildStatus
import com.example.data.model.LogLevel
import com.example.data.model.PreviewStatus
import com.example.data.model.ProjectMemory
import com.example.data.model.RoutingMode
import com.example.data.model.StudioProject
import com.example.data.model.TargetType
import com.example.data.model.TaskStatus
import com.example.data.model.WorkspaceFile
import com.example.workspace.LocalWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

data class PlannedTaskSpec(
    val id: String,
    val title: String,
    val agentRole: AgentRole,
    val dependencies: List<String>,
    val targetFiles: List<String>,
    val instructions: String
)

data class GeneratedFilePatch(
    val path: String,
    val content: String,
    val summary: String
)

data class ValidationIssue(
    val filePath: String,
    val severity: String,
    val message: String
)

class FileLockManager {
    private val locks = ConcurrentHashMap<String, Mutex>()
    suspend fun <T> withFileLocks(paths: List<String>, block: suspend () -> T): T {
        val sorted = paths.map { it.trim().trimStart('/') }.distinct().sorted()
        return acquireRecursive(sorted, 0, block)
    }

    private suspend fun <T> acquireRecursive(paths: List<String>, idx: Int, block: suspend () -> T): T {
        if (idx >= paths.size) return block()
        val mutex = locks.computeIfAbsent(paths[idx]) { Mutex() }
        return mutex.withLock { acquireRecursive(paths, idx + 1, block) }
    }
}

class MasterOrchestrator(
    private val router: IntelligentModelRouter,
    private val firestoreRepo: StudioFirestoreRepository,
    private val workspaceManager: LocalWorkspaceManager
) {
    private val fileLocks = FileLockManager()

    suspend fun orchestratePrompt(
        project: StudioProject,
        userPrompt: String,
        existingFiles: List<WorkspaceFile>,
        existingMemory: ProjectMemory?,
        routingMode: RoutingMode,
        preferredProviderId: String?,
        preferredModel: String?,
        maxRepairAttempts: Int = 3,
        onAgentMessage: (role: String, text: String) -> Unit
    ): Result<String> {
        val projectId = project.id
        val workspacePath = workspaceManager.projectDir(projectId).absolutePath
        val recentErrors = mutableListOf<String>()

        suspend fun logEvent(level: LogLevel, category: String, msg: String, provider: String = "", model: String = "", latency: Long = 0L) {
            firestoreRepo.appendBuildLog(
                BuildLogEntry(
                    projectId = projectId,
                    category = category,
                    level = level.name,
                    message = msg,
                    providerUsed = provider,
                    modelUsed = model,
                    latencyMs = latency
                )
            )
        }

        return try {
            firestoreRepo.updateProjectStatus(
                projectId = projectId,
                previewStatus = PreviewStatus.BUILDING.name,
                lastBuildStatus = BuildStatus.NONE.name,
                lastBuildSummary = "Orchestrating agents..."
            )
            logEvent(LogLevel.INFO, "ORCHESTRATOR", "Starting multi-agent run for: ${userPrompt.take(140)}")
            onAgentMessage("Master Orchestrator", "Decomposing prompt into dependency-aware agent task graph...")

            // Step 1: Product Planner + Architecture Agent produce structured plan JSON
            val planResult = router.executeWithFailover(
                taskType = AiTaskType.PLANNING,
                routingMode = routingMode,
                preferredProviderId = preferredProviderId,
                preferredModel = preferredModel,
                request = buildPlanningRequest(project, userPrompt, existingFiles, existingMemory),
                buildHandoffPrompt = { failed, reason, next ->
                    ProjectMemoryHandoffBuilder.buildStructuredHandoff(
                        project, existingMemory, emptyList(), existingFiles, workspacePath, failed, reason, next, recentErrors
                    )
                },
                onRoutingEvent = { lvl, msg, prov, mod ->
                    logEvent(LogLevel.fromRaw(lvl), "ROUTER", msg, prov, mod)
                }
            )

            val planRouted = planResult.getOrElse { err ->
                logEvent(LogLevel.ERROR, "ORCHESTRATOR", "Planning failed: ${err.message}")
                firestoreRepo.updateProjectStatus(
                    projectId = projectId,
                    previewStatus = PreviewStatus.ERROR.name,
                    lastBuildStatus = BuildStatus.FAILED.name,
                    lastBuildSummary = err.message ?: "Planning failed"
                )
                return Result.failure(err)
            }

            val planJson = extractJsonObject(planRouted.response.text)
            val architectureDoc = planJson.optString("architectureMarkdown")
                .ifBlank { "# Architecture\nTarget: ${project.targetType}\nFramework: ${project.framework}" }
            val dependencyState = planJson.optString("dependencyState").ifBlank { "Standard runtime dependencies" }
            val acceptanceCriteria = planJson.optString("acceptanceCriteria").ifBlank { "All files valid, responsive layout, clean preview." }
            val plannedTasks = parseTaskSpecs(planJson, project)

            var memory = ProjectMemory(
                id = "state",
                projectId = projectId,
                originalPrompt = existingMemory?.originalPrompt?.ifBlank { userPrompt } ?: userPrompt,
                architectureDoc = architectureDoc,
                currentPlan = plannedTasks.joinToString("\n") { "- [${it.agentRole.displayName}] ${it.title} -> ${it.targetFiles.joinToString()}" },
                dependencyState = dependencyState,
                knownErrors = "",
                lastSuccessfulBuild = existingMemory?.lastSuccessfulBuild ?: "",
                acceptanceCriteria = acceptanceCriteria,
                handoffCount = (existingMemory?.handoffCount ?: 0L) + if (planRouted.failoverOccurred) 1L else 0L,
                lastProviderId = planRouted.response.providerId
            )
            firestoreRepo.upsertProjectMemory(memory)

            onAgentMessage(
                "Product Planner & Architect",
                "Created ${plannedTasks.size} tasks via ${planRouted.response.providerName} (${planRouted.response.modelUsed}, ${planRouted.response.latencyMs}ms)."
            )

            // Persist all planned tasks in Firestore
            val taskIdMap = mutableMapOf<String, String>()
            plannedTasks.forEach { spec ->
                val createdId = firestoreRepo.createTask(
                    AgentTask(
                        projectId = projectId,
                        title = spec.title,
                        agentRole = spec.agentRole.name,
                        status = TaskStatus.PENDING.name,
                        dependencies = spec.dependencies,
                        lockedFiles = spec.targetFiles,
                        inputContext = spec.instructions,
                        providerUsed = "",
                        modelUsed = ""
                    )
                ).getOrNull() ?: spec.id
                taskIdMap[spec.id] = createdId
            }

            firestoreRepo.updateProjectStatus(
                projectId = projectId,
                taskCount = plannedTasks.size.toLong(),
                completedTaskCount = 0L
            )

            // Step 2: Dependency-aware concurrent execution with FileLockManager
            val completedIds = ConcurrentHashMap.newKeySet<String>()
            val remainingSpecs = plannedTasks.toMutableList()
            val currentWorkspaceFiles = ConcurrentHashMap<String, WorkspaceFile>().apply {
                existingFiles.forEach { put(it.path, it) }
            }
            var completedCount = 0L

            while (remainingSpecs.isNotEmpty()) {
                val readyBatch = remainingSpecs.filter { spec ->
                    spec.dependencies.all { dep -> dep in completedIds }
                }
                val batch = if (readyBatch.isNotEmpty()) readyBatch else listOf(remainingSpecs.first())
                remainingSpecs.removeAll(batch.toSet())

                val batchResults = coroutineScope {
                    batch.map { spec ->
                        async {
                            val firestoreTaskId = taskIdMap[spec.id] ?: spec.id
                            firestoreRepo.updateTask(
                                projectId = projectId,
                                taskId = firestoreTaskId,
                                status = TaskStatus.RUNNING.name,
                                outputSummary = "Executing ${spec.agentRole.displayName}...",
                                validationResult = "In progress",
                                retryCount = 0L,
                                providerUsed = "",
                                modelUsed = "",
                                lockedFiles = spec.targetFiles
                            )

                            val taskType = mapRoleToTaskType(spec.agentRole)
                            val workerReq = buildWorkerRequest(
                                project = project,
                                spec = spec,
                                memory = memory,
                                currentFiles = currentWorkspaceFiles.values.toList()
                            )

                            val execResult = router.executeWithFailover(
                                taskType = taskType,
                                routingMode = routingMode,
                                preferredProviderId = preferredProviderId,
                                preferredModel = preferredModel,
                                request = workerReq,
                                buildHandoffPrompt = { failed, reason, next ->
                                    ProjectMemoryHandoffBuilder.buildStructuredHandoff(
                                        project, memory, emptyList(), currentWorkspaceFiles.values.toList(),
                                        workspacePath, failed, reason, next, recentErrors
                                    )
                                },
                                onRoutingEvent = { lvl, msg, prov, mod ->
                                    logEvent(LogLevel.fromRaw(lvl), "ROUTER", msg, prov, mod)
                                }
                            )

                            execResult.onSuccess { routed ->
                                val patches = parseGeneratedFiles(routed.response.text, spec)
                                fileLocks.withFileLocks(patches.map { it.path }) {
                                    patches.forEach { patch ->
                                        val lang = LocalWorkspaceManager.inferLanguage(patch.path)
                                        val ver = workspaceManager.writeFileWithHistory(
                                            projectId = projectId,
                                            relativePath = patch.path,
                                            newContent = patch.content,
                                            agentName = spec.agentRole.name
                                        )
                                        val wf = WorkspaceFile(
                                            projectId = projectId,
                                            path = patch.path,
                                            language = lang,
                                            content = patch.content,
                                            version = ver.toLong(),
                                            lastModifiedByAgent = spec.agentRole.name
                                        )
                                        currentWorkspaceFiles[patch.path] = wf
                                        firestoreRepo.upsertWorkspaceFile(
                                            projectId = projectId,
                                            path = patch.path,
                                            language = lang,
                                            content = patch.content,
                                            version = ver.toLong(),
                                            agentName = spec.agentRole.name
                                        )
                                    }
                                }
                                val summary = "Generated/updated ${patches.joinToString { it.path }}"
                                firestoreRepo.updateTask(
                                    projectId = projectId,
                                    taskId = firestoreTaskId,
                                    status = TaskStatus.COMPLETED.name,
                                    outputSummary = summary,
                                    validationResult = "Files written",
                                    retryCount = if (routed.failoverOccurred) 1L else 0L,
                                    providerUsed = routed.response.providerName,
                                    modelUsed = routed.response.modelUsed,
                                    lockedFiles = patches.map { it.path }
                                )
                                logEvent(
                                    LogLevel.SUCCESS,
                                    spec.agentRole.name,
                                    summary,
                                    routed.response.providerName,
                                    routed.response.modelUsed,
                                    routed.response.latencyMs
                                )
                                onAgentMessage(
                                    spec.agentRole.displayName,
                                    "$summary (${routed.response.providerName} · ${routed.response.latencyMs}ms)"
                                )
                            }.onFailure { err ->
                                recentErrors.add("${spec.agentRole.displayName}: ${err.message}")
                                firestoreRepo.updateTask(
                                    projectId = projectId,
                                    taskId = firestoreTaskId,
                                    status = TaskStatus.FAILED.name,
                                    outputSummary = err.message ?: "Worker failed",
                                    validationResult = "Error",
                                    retryCount = 1L,
                                    providerUsed = "",
                                    modelUsed = "",
                                    lockedFiles = spec.targetFiles
                                )
                                logEvent(LogLevel.ERROR, spec.agentRole.name, err.message ?: "Task failed")
                                onAgentMessage(spec.agentRole.displayName, "Failed: ${err.message}")
                            }
                            execResult.isSuccess
                        }
                    }.awaitAll()
                }

                completedIds.addAll(batch.map { it.id })
                completedCount += batchResults.count { it }.toLong()
                firestoreRepo.updateProjectStatus(
                    projectId = projectId,
                    fileCount = currentWorkspaceFiles.size.toLong(),
                    completedTaskCount = completedCount
                )
            }

            // Step 3: Build Verification & Autonomous Repair Loop
            var issues = validateWorkspace(project, currentWorkspaceFiles.values.toList())
            var repairAttempt = 0
            while (issues.isNotEmpty() && repairAttempt < maxRepairAttempts) {
                repairAttempt++
                firestoreRepo.updateProjectStatus(
                    projectId = projectId,
                    lastBuildStatus = BuildStatus.REPAIRING.name,
                    lastBuildSummary = "Repair attempt $repairAttempt/$maxRepairAttempts (${issues.size} issues)"
                )
                val issueReport = issues.joinToString("\n") { "[${it.severity}] ${it.filePath}: ${it.message}" }
                logEvent(LogLevel.WARN, "REPAIR", "Validation found ${issues.size} issue(s); starting Repair Agent #$repairAttempt:\n$issueReport")
                onAgentMessage("Repair Agent", "Detected ${issues.size} build issue(s). Running autonomous repair #$repairAttempt...")

                val repairResult = router.executeWithFailover(
                    taskType = AiTaskType.DEBUGGING,
                    routingMode = routingMode,
                    preferredProviderId = preferredProviderId,
                    preferredModel = preferredModel,
                    request = buildRepairRequest(project, issueReport, currentWorkspaceFiles.values.toList())
                )

                val routed = repairResult.getOrNull() ?: break
                val patches = parseGeneratedFiles(routed.response.text, null)
                patches.forEach { patch ->
                    val lang = LocalWorkspaceManager.inferLanguage(patch.path)
                    val ver = workspaceManager.writeFileWithHistory(projectId, patch.path, patch.content, AgentRole.REPAIR.name)
                    currentWorkspaceFiles[patch.path] = WorkspaceFile(
                        projectId = projectId,
                        path = patch.path,
                        language = lang,
                        content = patch.content,
                        version = ver.toLong(),
                        lastModifiedByAgent = AgentRole.REPAIR.name
                    )
                    firestoreRepo.upsertWorkspaceFile(projectId, patch.path, lang, patch.content, ver.toLong(), AgentRole.REPAIR.name)
                }
                issues = validateWorkspace(project, currentWorkspaceFiles.values.toList())
            }

            val finalBuildStatus = if (issues.isEmpty()) BuildStatus.SUCCESS else BuildStatus.FAILED
            val finalPreviewStatus = if (issues.isEmpty()) PreviewStatus.READY else PreviewStatus.ERROR
            val summaryText = if (issues.isEmpty()) {
                "Verified ${currentWorkspaceFiles.size} workspace files (${project.framework})"
            } else {
                "Completed with ${issues.size} remaining issue(s) after $repairAttempt repair attempts: ${issues.first().message}"
            }

            memory = memory.copy(
                knownErrors = issues.joinToString("\n") { "${it.filePath}: ${it.message}" },
                lastSuccessfulBuild = if (issues.isEmpty()) "Verified ${currentWorkspaceFiles.size} files at ${System.currentTimeMillis()}" else memory.lastSuccessfulBuild
            )
            firestoreRepo.upsertProjectMemory(memory)
            firestoreRepo.updateProjectStatus(
                projectId = projectId,
                previewStatus = finalPreviewStatus.name,
                lastBuildStatus = finalBuildStatus.name,
                lastBuildSummary = summaryText,
                fileCount = currentWorkspaceFiles.size.toLong()
            )
            workspaceManager.createSnapshot(projectId, "Build ${finalBuildStatus.name}", currentWorkspaceFiles.values.toList())
            logEvent(
                if (issues.isEmpty()) LogLevel.SUCCESS else LogLevel.WARN,
                "BUILD",
                summaryText
            )
            Result.success(summaryText)
        } catch (e: CancellationException) {
            withContext(NonCancellable) {
                firestoreRepo.updateProjectStatus(
                    projectId = projectId,
                    previewStatus = PreviewStatus.IDLE.name,
                    lastBuildSummary = "Stopped by user"
                )
            }
            throw e
        } catch (e: Exception) {
            logEvent(LogLevel.ERROR, "ORCHESTRATOR", e.localizedMessage ?: "Orchestration error")
            firestoreRepo.updateProjectStatus(
                projectId = projectId,
                previewStatus = PreviewStatus.ERROR.name,
                lastBuildStatus = BuildStatus.FAILED.name,
                lastBuildSummary = e.localizedMessage ?: "Orchestration failed"
            )
            Result.failure(e)
        }
    }

    suspend fun runRepairPass(
        project: StudioProject,
        errorLogs: String,
        files: List<WorkspaceFile>,
        routingMode: RoutingMode,
        preferredProviderId: String?,
        preferredModel: String?
    ): Result<String> {
        val result = router.executeWithFailover(
            taskType = AiTaskType.DEBUGGING,
            routingMode = routingMode,
            preferredProviderId = preferredProviderId,
            preferredModel = preferredModel,
            request = buildRepairRequest(project, errorLogs, files)
        )
        return result.map { routed ->
            val patches = parseGeneratedFiles(routed.response.text, null)
            patches.forEach { patch ->
                val lang = LocalWorkspaceManager.inferLanguage(patch.path)
                val ver = workspaceManager.writeFileWithHistory(project.id, patch.path, patch.content, AgentRole.REPAIR.name)
                firestoreRepo.upsertWorkspaceFile(project.id, patch.path, lang, patch.content, ver.toLong(), AgentRole.REPAIR.name)
            }
            val msg = "Repair Agent (${routed.response.providerName}) patched ${patches.joinToString { it.path }}"
            firestoreRepo.appendBuildLog(
                BuildLogEntry(
                    projectId = project.id,
                    category = "REPAIR",
                    level = LogLevel.SUCCESS.name,
                    message = msg,
                    providerUsed = routed.response.providerName,
                    modelUsed = routed.response.modelUsed,
                    latencyMs = routed.response.latencyMs
                )
            )
            msg
        }
    }

    fun validateWorkspace(project: StudioProject, files: List<WorkspaceFile>): List<ValidationIssue> =
        validateWorkspaceFiles(project, files)

    private fun mapRoleToTaskType(role: AgentRole): AiTaskType = when (role) {
        AgentRole.PRODUCT_PLANNER -> AiTaskType.PLANNING
        AgentRole.ARCHITECTURE -> AiTaskType.ARCHITECTURE
        AgentRole.UI_UX -> AiTaskType.UI_DESIGN
        AgentRole.SECURITY_REVIEW, AgentRole.TESTING -> AiTaskType.REVIEW
        AgentRole.REPAIR -> AiTaskType.DEBUGGING
        else -> AiTaskType.CODING
    }

    private fun buildPlanningRequest(
        project: StudioProject,
        userPrompt: String,
        existingFiles: List<WorkspaceFile>,
        memory: ProjectMemory?
    ): AiRequest {
        val existingSummary = if (existingFiles.isEmpty()) "New empty workspace"
        else existingFiles.joinToString(", ") { it.path }
        val system = """
            You are the Master Orchestrator (Product Planner + Architecture Agent) of Forge Studio.
            Respond ONLY with valid JSON matching this schema:
            {
              "architectureMarkdown": "detailed markdown architecture",
              "dependencyState": "summary of libraries/CDNs/packages",
              "acceptanceCriteria": "verifiable criteria",
              "tasks": [
                {
                  "id": "t1",
                  "title": "short title",
                  "agentRole": "UI_UX|FRONTEND|BACKEND|DATABASE|AUTHENTICATION|INTEGRATION|TESTING|SECURITY_REVIEW",
                  "dependencies": [],
                  "targetFiles": ["index.html", "styles.css"],
                  "instructions": "exact files and features to implement"
                }
              ]
            }
            Keep tasks between 2 and 4 focused tasks with non-overlapping targetFiles so independent tasks can run in parallel.
            For WEB projects, ensure index.html is completely runnable in a modern browser sandbox (using clean inline or local styles.css / app.js, or Tailwind CDN if needed, with zero broken relative imports).
            For ANDROID projects, include AndroidManifest.xml, app/build.gradle.kts, settings.gradle.kts, and MainActivity.kt.
        """.trimIndent()

        val user = """
            Project Name: ${project.name}
            Target Type: ${project.targetType}
            Framework: ${project.framework}
            Existing Files: $existingSummary
            Previous Plan: ${memory?.currentPlan.orEmpty()}
            User Request: $userPrompt
        """.trimIndent()

        return AiRequest(
            taskType = AiTaskType.PLANNING,
            systemPrompt = system,
            userPrompt = user,
            expectJson = true,
            maxTokens = 4096
        )
    }

    private fun buildWorkerRequest(
        project: StudioProject,
        spec: PlannedTaskSpec,
        memory: ProjectMemory,
        currentFiles: List<WorkspaceFile>
    ): AiRequest {
        val contextSnippets = currentFiles.take(4).joinToString("\n\n") { f ->
            "// FILE: ${f.path}\n${f.content.take(1500)}"
        }
        val system = """
            You are the ${spec.agentRole.displayName} in Forge Studio.
            Generate complete, production-quality source files—never placeholders, TODO stubs, or truncated code.
            Respond ONLY with valid JSON matching:
            {
              "files": [
                {
                  "path": "relative/path.ext",
                  "content": "full file content",
                  "summary": "what this file implements"
                }
              ]
            }
            CRITICAL FOR WEB PROJECTS:
            - Make sure index.html, styles.css, and app.js work directly when opened in a browser WebView sandbox without requiring a Node build step (use standard ESM/vanilla JS or React UMD/Babel if React, plus responsive CSS / Tailwind CDN).
            - Ensure working forms, interactive navigation, real state updates, and crisp responsive dark/light styling.
        """.trimIndent()

        val user = """
            Project: ${project.name} (${project.targetType} / ${project.framework})
            Task: ${spec.title}
            Target Files: ${spec.targetFiles.joinToString(", ")}
            Instructions: ${spec.instructions}
            Architecture Context:
            ${memory.architectureDoc.take(2000)}
            Existing Workspace Context:
            $contextSnippets
        """.trimIndent()

        return AiRequest(
            taskType = mapRoleToTaskType(spec.agentRole),
            systemPrompt = system,
            userPrompt = user,
            expectJson = true,
            maxTokens = 8192
        )
    }

    private fun buildRepairRequest(
        project: StudioProject,
        errorLogs: String,
        files: List<WorkspaceFile>
    ): AiRequest {
        val snapshot = files.take(6).joinToString("\n\n") { f ->
            "=== ${f.path} ===\n${f.content.take(2500)}"
        }
        val system = """
            You are the Autonomous Repair Agent. Diagnose the build/validation errors and emit minimal corrected file contents.
            Respond ONLY with valid JSON:
            {
              "files": [
                {
                  "path": "path/to/fixed_file",
                  "content": "complete corrected file content",
                  "summary": "fix explanation"
                }
              ]
            }
        """.trimIndent()
        val user = """
            Project: ${project.name} (${project.targetType})
            Errors:
            $errorLogs
            Current Files:
            $snapshot
        """.trimIndent()
        return AiRequest(
            taskType = AiTaskType.DEBUGGING,
            systemPrompt = system,
            userPrompt = user,
            expectJson = true,
            maxTokens = 8192
        )
    }

    private fun extractJsonObject(raw: String): JSONObject {
        val cleaned = raw.trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        return try {
            JSONObject(cleaned)
        } catch (_: Exception) {
            val start = cleaned.indexOf('{')
            val end = cleaned.lastIndexOf('}')
            if (start >= 0 && end > start) {
                try {
                    JSONObject(cleaned.substring(start, end + 1))
                } catch (_: Exception) {
                    JSONObject()
                }
            } else {
                JSONObject()
            }
        }
    }

    private fun parseTaskSpecs(planJson: JSONObject, project: StudioProject): List<PlannedTaskSpec> {
        val arr = planJson.optJSONArray("tasks")
        if (arr != null && arr.length() > 0) {
            val parsed = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val id = o.optString("id").ifBlank { "t${i + 1}" }
                    val title = o.optString("title").ifBlank { "Build module ${i + 1}" }
                    val role = AgentRole.fromRaw(o.optString("agentRole"))
                    val depsArr = o.optJSONArray("dependencies") ?: JSONArray()
                    val deps = (0 until depsArr.length()).mapNotNull { depsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                    val filesArr = o.optJSONArray("targetFiles") ?: JSONArray()
                    val files = (0 until filesArr.length()).mapNotNull { filesArr.optString(it).takeIf { s -> s.isNotBlank() } }
                    val instr = o.optString("instructions").ifBlank { title }
                    add(PlannedTaskSpec(id, title, role, deps, files, instr))
                }
            }
            if (parsed.isNotEmpty()) return parsed
        }
        // Fallback deterministic task graph if model returned non-standard plan JSON
        return if (project.targetType == TargetType.ANDROID.name) {
            listOf(
                PlannedTaskSpec("t1", "Generate Android Manifest & Gradle Config", AgentRole.ARCHITECTURE, emptyList(), listOf("AndroidManifest.xml", "app/build.gradle.kts", "settings.gradle.kts"), project.description),
                PlannedTaskSpec("t2", "Implement Compose UI & MainActivity", AgentRole.FRONTEND, listOf("t1"), listOf("app/src/main/java/com/generated/MainActivity.kt"), project.description)
            )
        } else {
            listOf(
                PlannedTaskSpec("t1", "Design UI Layout & Styles", AgentRole.UI_UX, emptyList(), listOf("index.html", "styles.css"), project.description),
                PlannedTaskSpec("t2", "Implement Interactive App Logic", AgentRole.FRONTEND, listOf("t1"), listOf("app.js"), project.description)
            )
        }
    }

    private fun parseGeneratedFiles(raw: String, spec: PlannedTaskSpec?): List<GeneratedFilePatch> {
        val json = extractJsonObject(raw)
        val arr = json.optJSONArray("files")
        if (arr != null && arr.length() > 0) {
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val path = o.optString("path").trim().trimStart('/')
                    val content = o.optString("content")
                    val summary = o.optString("summary")
                    if (path.isNotBlank() && content.isNotBlank() && !path.contains("..")) {
                        add(GeneratedFilePatch(path, content, summary))
                    }
                }
            }
            if (list.isNotEmpty()) return list
        }
        val fallbackPath = spec?.targetFiles?.firstOrNull() ?: "output.txt"
        return listOf(GeneratedFilePatch(fallbackPath, raw, "Generated raw output"))
    }

    companion object {
        fun validateWorkspaceFiles(project: StudioProject, files: List<WorkspaceFile>): List<ValidationIssue> {
            val issues = mutableListOf<ValidationIssue>()
            if (files.isEmpty()) {
                issues.add(ValidationIssue("workspace", "ERROR", "No files were generated in workspace."))
                return issues
            }

            val target = TargetType.fromRaw(project.targetType)
            if (target == TargetType.WEB || target == TargetType.FULLSTACK) {
                val indexHtml = files.firstOrNull { it.path.equals("index.html", ignoreCase = true) }
                if (indexHtml == null) {
                    issues.add(ValidationIssue("index.html", "ERROR", "Missing entry index.html for web preview."))
                } else {
                    if (!indexHtml.content.contains("<html", ignoreCase = true) || !indexHtml.content.contains("<body", ignoreCase = true)) {
                        issues.add(ValidationIssue("index.html", "ERROR", "index.html is missing <html> or <body> tags."))
                    }
                }
            }

            if (target == TargetType.ANDROID) {
                if (files.none { it.path.endsWith("AndroidManifest.xml") }) {
                    issues.add(ValidationIssue("AndroidManifest.xml", "ERROR", "Missing AndroidManifest.xml."))
                }
                if (files.none { it.path.endsWith("build.gradle.kts") || it.path.endsWith("build.gradle") }) {
                    issues.add(ValidationIssue("build.gradle.kts", "ERROR", "Missing Gradle build script."))
                }
            }

            val secretLeakRegex = Regex("(AIzaSy[0-9A-Za-z_-]{20,}|sk-[0-9A-Za-z_-]{20,}|gsk_[0-9A-Za-z]{20,}|nvapi-[0-9A-Za-z_-]{20,}|-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----)")
            files.forEach { file ->
                if (secretLeakRegex.containsMatchIn(file.content)) {
                    issues.add(ValidationIssue(file.path, "ERROR", "Potential hardcoded API secret detected."))
                }
                if (file.language == "json") {
                    try {
                        val trimmed = file.content.trim()
                        if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed)
                    } catch (e: Exception) {
                        issues.add(ValidationIssue(file.path, "ERROR", "Invalid JSON syntax: ${e.message}"))
                    }
                }
            }
            return issues
        }
    }
}
