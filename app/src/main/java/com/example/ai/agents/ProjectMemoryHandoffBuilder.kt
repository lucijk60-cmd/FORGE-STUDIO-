package com.example.ai.agents

import com.example.data.model.AgentTask
import com.example.data.model.ProjectMemory
import com.example.data.model.StudioProject
import com.example.data.model.TaskStatus
import com.example.data.model.WorkspaceFile

object ProjectMemoryHandoffBuilder {

    /**
     * Generates the 11-section structured handoff document when a provider fails or reaches quota,
     * allowing any subsequent provider/agent to continue seamlessly without conversation memory.
     */
    fun buildStructuredHandoff(
        project: StudioProject,
        memory: ProjectMemory?,
        tasks: List<AgentTask>,
        files: List<WorkspaceFile>,
        workspacePath: String,
        failedProvider: String,
        failureReason: String,
        nextProvider: String,
        recentErrorLogs: List<String>
    ): String {
        val completed = tasks.filter { it.status == TaskStatus.COMPLETED.name || it.status == TaskStatus.REPAIRED.name }
        val remaining = tasks.filter { it.status == TaskStatus.PENDING.name || it.status == TaskStatus.RUNNING.name || it.status == TaskStatus.FAILED.name }

        val fileManifest = files.joinToString("\n") { f ->
            "- `${f.path}` (${f.language}, v${f.version}, ${f.content.length} chars, last agent: ${f.lastModifiedByAgent})"
        }.ifBlank { "(No files created yet)" }

        val codeExcerpts = files.take(5).joinToString("\n\n") { f ->
            val snippet = f.content.take(900)
            "### ${f.path}\n```${f.language}\n$snippet\n```"
        }.ifBlank { "(None)" }

        return buildString {
            appendLine("=== STRUCTURED MULTI-PROVIDER HANDOFF ($failedProvider -> $nextProvider) ===")
            appendLine("Failover Reason: $failureReason")
            appendLine()
            appendLine("1. ORIGINAL USER REQUEST:")
            appendLine(memory?.originalPrompt?.ifBlank { project.description } ?: project.description)
            appendLine()
            appendLine("2. CURRENT ARCHITECTURE (${project.targetType} / ${project.framework}):")
            appendLine(memory?.architectureDoc?.ifBlank { "Pending architecture synthesis" } ?: "Pending")
            appendLine()
            appendLine("3. TASK GRAPH & COMPLETED TASKS:")
            appendLine("Completed (${completed.size}/${tasks.size}):")
            completed.forEach { appendLine("- [${it.agentRole}] ${it.title}: ${it.outputSummary.take(180)}") }
            appendLine()
            appendLine("4. EXACT WORKSPACE LOCATION:")
            appendLine(workspacePath)
            appendLine()
            appendLine("5. EXISTING FILES AND PURPOSES:")
            appendLine(fileManifest)
            appendLine()
            appendLine("6. CURRENT DEPENDENCY STATE:")
            appendLine(memory?.dependencyState?.ifBlank { "Zero-build / standard template" } ?: "Standard")
            appendLine()
            appendLine("7. RELEVANT CODE EXCERPTS:")
            appendLine(codeExcerpts)
            appendLine()
            appendLine("8. LAST SUCCESSFUL BUILD:")
            appendLine(memory?.lastSuccessfulBuild?.ifBlank { project.lastBuildSummary } ?: "None yet")
            appendLine()
            appendLine("9. CURRENT ERROR LOGS:")
            appendLine((recentErrorLogs + listOfNotNull(memory?.knownErrors?.takeIf { it.isNotBlank() })).joinToString("\n").ifBlank { "None" })
            appendLine()
            appendLine("10. REMAINING WORK:")
            if (remaining.isEmpty()) appendLine("- Finalize verification and build")
            else remaining.forEach { appendLine("- [${it.agentRole}] ${it.title} (status=${it.status})") }
            appendLine()
            appendLine("11. ACCEPTANCE CRITERIA:")
            appendLine(memory?.acceptanceCriteria?.ifBlank { "Clean syntax, responsive layout, zero console errors, functional navigation/forms." } ?: "Clean build")
            appendLine("=== END HANDOFF ===")
        }
    }
}
