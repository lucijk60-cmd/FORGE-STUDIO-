package com.example.workspace

import android.content.Context
import com.example.data.model.BuildLogEntry
import com.example.data.model.ProjectMemory
import com.example.data.model.StudioProject
import com.example.data.model.WorkspaceFile
import com.example.security.EncryptedKeyVault
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class FileRevision(
    val version: Int,
    val timestampMs: Long,
    val agentName: String,
    val content: String
)

data class DiffLine(
    val type: DiffType,
    val lineNumberOld: Int?,
    val lineNumberNew: Int?,
    val text: String
)

enum class DiffType { CONTEXT, ADDED, REMOVED }

data class ProjectSnapshot(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val fileCount: Int
)

class LocalWorkspaceManager(
    context: Context,
    private val userId: String
) {
    private val appContext = context.applicationContext
    private val safeUser = userId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
    private val rootDir = File(appContext.filesDir, "workspaces/$safeUser").apply { mkdirs() }
    val exportsDir = File(appContext.filesDir, "exports/$safeUser").apply { mkdirs() }

    private val undoStacks = mutableMapOf<String, ArrayDeque<String>>()
    private val redoStacks = mutableMapOf<String, ArrayDeque<String>>()

    fun projectDir(projectId: String): File {
        val safeProj = projectId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        return File(rootDir, safeProj).apply { mkdirs() }
    }

    fun resolveSafeFile(projectId: String, relativePath: String): File {
        val base = projectDir(projectId).canonicalFile
        val cleanRel = relativePath.trim().trimStart('/').replace('\\', '/')
        require(cleanRel.isNotBlank() && !cleanRel.contains("..")) {
            "Unsafe workspace path rejected: $relativePath"
        }
        val target = File(base, cleanRel).canonicalFile
        require(target.path.startsWith(base.path + File.separator) || target.path == base.path) {
            "Path traversal blocked: $relativePath"
        }
        return target
    }

    fun syncFilesToDisk(projectId: String, files: List<WorkspaceFile>) {
        files.forEach { wf ->
            val target = resolveSafeFile(projectId, wf.path)
            target.parentFile?.mkdirs()
            if (!target.exists() || target.readText(Charsets.UTF_8) != wf.content) {
                target.writeText(wf.content, Charsets.UTF_8)
            }
        }
    }

    fun writeFileWithHistory(
        projectId: String,
        relativePath: String,
        newContent: String,
        agentName: String,
        recordUndo: Boolean = true
    ): Int {
        val file = resolveSafeFile(projectId, relativePath)
        file.parentFile?.mkdirs()
        val key = "$projectId::$relativePath"
        if (recordUndo && file.exists()) {
            val prev = file.readText(Charsets.UTF_8)
            if (prev != newContent) {
                val undo = undoStacks.getOrPut(key) { ArrayDeque() }
                if (undo.size >= 25) undo.removeFirst()
                undo.addLast(prev)
                redoStacks[key]?.clear()
            }
        }
        file.writeText(newContent, Charsets.UTF_8)
        return appendRevision(projectId, relativePath, newContent, agentName)
    }

    fun canUndo(projectId: String, relativePath: String): Boolean =
        undoStacks["$projectId::$relativePath"]?.isNotEmpty() == true

    fun canRedo(projectId: String, relativePath: String): Boolean =
        redoStacks["$projectId::$relativePath"]?.isNotEmpty() == true

    fun undo(projectId: String, relativePath: String): String? {
        val key = "$projectId::$relativePath"
        val undo = undoStacks[key] ?: return null
        if (undo.isEmpty()) return null
        val file = resolveSafeFile(projectId, relativePath)
        val current = if (file.exists()) file.readText(Charsets.UTF_8) else ""
        val redo = redoStacks.getOrPut(key) { ArrayDeque() }
        redo.addLast(current)
        val previous = undo.removeLast()
        file.writeText(previous, Charsets.UTF_8)
        return previous
    }

    fun redo(projectId: String, relativePath: String): String? {
        val key = "$projectId::$relativePath"
        val redo = redoStacks[key] ?: return null
        if (redo.isEmpty()) return null
        val file = resolveSafeFile(projectId, relativePath)
        val current = if (file.exists()) file.readText(Charsets.UTF_8) else ""
        val undo = undoStacks.getOrPut(key) { ArrayDeque() }
        undo.addLast(current)
        val next = redo.removeLast()
        file.writeText(next, Charsets.UTF_8)
        return next
    }

    fun deleteFile(projectId: String, relativePath: String): Boolean {
        val file = resolveSafeFile(projectId, relativePath)
        return if (file.exists()) file.delete() else false
    }

    fun renameFile(projectId: String, oldPath: String, newPath: String): Boolean {
        val src = resolveSafeFile(projectId, oldPath)
        val dst = resolveSafeFile(projectId, newPath)
        if (!src.exists()) return false
        dst.parentFile?.mkdirs()
        return src.renameTo(dst)
    }

    private fun historyFile(projectId: String, relativePath: String): File {
        val histDir = File(projectDir(projectId), ".forge_history").apply { mkdirs() }
        val hash = relativePath.hashCode().toUInt().toString(16)
        return File(histDir, "rev_$hash.json")
    }

    private fun appendRevision(projectId: String, relativePath: String, content: String, agentName: String): Int {
        val hf = historyFile(projectId, relativePath)
        val existing = getRevisions(projectId, relativePath)
        if (existing.lastOrNull()?.content == content) {
            return existing.last().version
        }
        val nextVer = (existing.lastOrNull()?.version ?: 0) + 1
        val arr = JSONArray()
        existing.takeLast(15).forEach { r ->
            arr.put(JSONObject().apply {
                put("version", r.version)
                put("timestampMs", r.timestampMs)
                put("agentName", r.agentName)
                put("content", r.content)
            })
        }
        arr.put(JSONObject().apply {
            put("version", nextVer)
            put("timestampMs", System.currentTimeMillis())
            put("agentName", agentName)
            put("content", content)
        })
        hf.writeText(arr.toString(), Charsets.UTF_8)
        return nextVer
    }

    fun getRevisions(projectId: String, relativePath: String): List<FileRevision> {
        val hf = historyFile(projectId, relativePath)
        if (!hf.exists()) return emptyList()
        return try {
            val arr = JSONArray(hf.readText(Charsets.UTF_8))
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        FileRevision(
                            version = o.optInt("version", i + 1),
                            timestampMs = o.optLong("timestampMs", 0L),
                            agentName = o.optString("agentName", "USER"),
                            content = o.optString("content", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun createSnapshot(projectId: String, label: String, files: List<WorkspaceFile>): ProjectSnapshot {
        val snapRoot = File(projectDir(projectId), ".forge_snapshots").apply { mkdirs() }
        val id = "snap_${System.currentTimeMillis()}"
        val payload = JSONObject().apply {
            put("id", id)
            put("label", label)
            put("timestampMs", System.currentTimeMillis())
            put("files", JSONArray().apply {
                files.forEach { f ->
                    put(JSONObject().apply {
                        put("path", f.path)
                        put("language", f.language)
                        put("content", f.content)
                    })
                }
            })
        }
        File(snapRoot, "$id.json").writeText(payload.toString(), Charsets.UTF_8)
        return ProjectSnapshot(id, label, payload.getLong("timestampMs"), files.size)
    }

    fun listSnapshots(projectId: String): List<ProjectSnapshot> {
        val snapRoot = File(projectDir(projectId), ".forge_snapshots")
        if (!snapRoot.exists()) return emptyList()
        return snapRoot.listFiles { f -> f.extension == "json" }
            ?.mapNotNull { file ->
                try {
                    val o = JSONObject(file.readText(Charsets.UTF_8))
                    ProjectSnapshot(
                        id = o.getString("id"),
                        label = o.getString("label"),
                        timestampMs = o.getLong("timestampMs"),
                        fileCount = o.getJSONArray("files").length()
                    )
                } catch (_: Exception) {
                    null
                }
            }
            ?.sortedByDescending { it.timestampMs }
            ?: emptyList()
    }

    fun readSnapshotFiles(projectId: String, snapshotId: String): List<Pair<String, String>> {
        val snapFile = File(projectDir(projectId), ".forge_snapshots/$snapshotId.json")
        if (!snapFile.exists()) return emptyList()
        val arr = JSONObject(snapFile.readText(Charsets.UTF_8)).getJSONArray("files")
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(o.getString("path") to o.getString("content"))
            }
        }
    }

    /**
     * Exports a reproducible ZIP archive containing source files, project manifest,
     * architecture doc, and sanitized build logs. Never includes secrets or private keys.
     */
    fun writeProjectZipToStream(
        project: StudioProject,
        files: List<WorkspaceFile>,
        memory: ProjectMemory?,
        logs: List<BuildLogEntry>,
        knownSecrets: Collection<String>,
        output: OutputStream
    ) {
        ZipOutputStream(output).use { zos ->
            files.filter { f -> !isSensitiveSecretFile(f.path) }.forEach { f ->
                val cleanPath = f.path.trimStart('/')
                val sanitizedContent = EncryptedKeyVault.sanitizeForExportOrLogs(f.content, knownSecrets)
                zos.putNextEntry(ZipEntry(cleanPath))
                zos.write(sanitizedContent.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val manifestJson = JSONObject().apply {
                put("projectId", project.id)
                put("name", project.name)
                put("targetType", project.targetType)
                put("framework", project.framework)
                put("routingMode", project.routingMode)
                put("lastBuildStatus", project.lastBuildStatus)
                put("exportedAtMs", System.currentTimeMillis())
                put("files", JSONArray(files.map { it.path }))
            }.toString(2)
            zos.putNextEntry(ZipEntry("FORGE_MANIFEST.json"))
            zos.write(manifestJson.toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            if (memory != null) {
                val memDoc = buildString {
                    appendLine("# ${project.name} - Architecture & Project Memory")
                    appendLine()
                    appendLine("## Original Prompt")
                    appendLine(memory.originalPrompt)
                    appendLine()
                    appendLine("## Architecture")
                    appendLine(memory.architectureDoc)
                    appendLine()
                    appendLine("## Plan")
                    appendLine(memory.currentPlan)
                    appendLine()
                    appendLine("## Dependencies")
                    appendLine(memory.dependencyState)
                    appendLine()
                    appendLine("## Acceptance Criteria")
                    appendLine(memory.acceptanceCriteria)
                }
                zos.putNextEntry(ZipEntry("ARCHITECTURE.md"))
                zos.write(EncryptedKeyVault.sanitizeForExportOrLogs(memDoc, knownSecrets).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            if (logs.isNotEmpty()) {
                val logsText = logs.joinToString("\n") {
                    "[${it.level}] [${it.category}] (${it.providerUsed}/${it.modelUsed} ${it.latencyMs}ms) ${it.message}"
                }
                zos.putNextEntry(ZipEntry("BUILD_LOGS.txt"))
                zos.write(EncryptedKeyVault.sanitizeForExportOrLogs(logsText, knownSecrets).toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
    }

    fun exportProjectZipBytes(
        project: StudioProject,
        files: List<WorkspaceFile>,
        memory: ProjectMemory?,
        logs: List<BuildLogEntry>,
        knownSecrets: Collection<String>
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        writeProjectZipToStream(project, files, memory, logs, knownSecrets, baos)
        return baos.toByteArray()
    }

    fun exportProjectZipToFile(
        project: StudioProject,
        files: List<WorkspaceFile>,
        memory: ProjectMemory?,
        logs: List<BuildLogEntry>,
        knownSecrets: Collection<String>
    ): File {
        val slug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "project" }
        val outFile = File(exportsDir, "$slug-source.zip")
        outFile.outputStream().use { writeProjectZipToStream(project, files, memory, logs, knownSecrets, it) }
        return outFile
    }

    fun importZipFiles(input: InputStream): List<Pair<String, String>> {
        val imported = mutableListOf<Pair<String, String>>()
        ZipInputStream(input).use { zis ->
            var entry = zis.nextEntry
            var totalBytes = 0L
            while (entry != null) {
                val name = entry.name.replace('\\', '/').trimStart('/')
                if (!entry.isDirectory &&
                    name.isNotBlank() &&
                    !name.contains("..") &&
                    !name.startsWith(".git/") &&
                    !name.startsWith("node_modules/") &&
                    !isSensitiveSecretFile(name) &&
                    imported.size < 100
                ) {
                    val buf = ByteArrayOutputStream()
                    val chunk = ByteArray(4096)
                    var n = zis.read(chunk)
                    while (n > 0 && totalBytes < 5_000_000L) {
                        buf.write(chunk, 0, n)
                        totalBytes += n
                        n = zis.read(chunk)
                    }
                    val text = buf.toString(Charsets.UTF_8.name())
                    if (!text.contains('\u0000')) {
                        imported.add(name to text)
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return imported
    }

    private fun isSensitiveSecretFile(path: String): Boolean {
        val lower = path.lowercase()
        return lower == ".env" || lower.endsWith("/.env") ||
            lower.endsWith(".jks") || lower.endsWith(".keystore") ||
            lower.endsWith(".pem") || lower.endsWith(".p12")
    }

    companion object {
        fun inferLanguage(path: String): String = when (path.substringAfterLast('.', "").lowercase()) {
            "html", "htm" -> "html"
            "css" -> "css"
            "js", "mjs" -> "javascript"
            "ts" -> "typescript"
            "tsx" -> "tsx"
            "jsx" -> "jsx"
            "kt", "kts" -> "kotlin"
            "java" -> "java"
            "json" -> "json"
            "xml" -> "xml"
            "md" -> "markdown"
            "yml", "yaml" -> "yaml"
            else -> "text"
        }

        fun computeLineDiff(oldText: String, newText: String): List<DiffLine> {
            val oldLines = if (oldText.isEmpty()) emptyList() else oldText.lines()
            val newLines = if (newText.isEmpty()) emptyList() else newText.lines()
            val m = oldLines.size
            val n = newLines.size
            if (m * n > 200_000) {
                return buildList {
                    oldLines.forEachIndexed { i, l -> add(DiffLine(DiffType.REMOVED, i + 1, null, l)) }
                    newLines.forEachIndexed { i, l -> add(DiffLine(DiffType.ADDED, null, i + 1, l)) }
                }
            }
            val dp = Array(m + 1) { IntArray(n + 1) }
            for (i in m - 1 downTo 0) {
                for (j in n - 1 downTo 0) {
                    dp[i][j] = if (oldLines[i] == newLines[j]) {
                        dp[i + 1][j + 1] + 1
                    } else {
                        maxOf(dp[i + 1][j], dp[i][j + 1])
                    }
                }
            }
            val result = mutableListOf<DiffLine>()
            var i = 0
            var j = 0
            while (i < m && j < n) {
                when {
                    oldLines[i] == newLines[j] -> {
                        result.add(DiffLine(DiffType.CONTEXT, i + 1, j + 1, oldLines[i]))
                        i++; j++
                    }
                    dp[i + 1][j] >= dp[i][j + 1] -> {
                        result.add(DiffLine(DiffType.REMOVED, i + 1, null, oldLines[i]))
                        i++
                    }
                    else -> {
                        result.add(DiffLine(DiffType.ADDED, null, j + 1, newLines[j]))
                        j++
                    }
                }
            }
            while (i < m) {
                result.add(DiffLine(DiffType.REMOVED, i + 1, null, oldLines[i]))
                i++
            }
            while (j < n) {
                result.add(DiffLine(DiffType.ADDED, null, j + 1, newLines[j]))
                j++
            }
            return result
        }
    }
}
