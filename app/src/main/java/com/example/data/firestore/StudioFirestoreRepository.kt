package com.example.data.firestore

import android.content.Context
import com.example.R
import com.example.data.model.AgentTask
import com.example.data.model.AuditLogEntry
import com.example.data.model.BuildLogEntry
import com.example.data.model.ProjectMemory
import com.example.data.model.StudioProject
import com.example.data.model.WorkspaceFile
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.UUID

class StudioFirestoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
    }

    private fun sanitizeDocId(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(120)
        return cleaned.ifBlank { "doc_${UUID.randomUUID().toString().replace("-", "").take(12)}" }
    }

    private fun fileDocIdForPath(path: String): String {
        val hash = path.hashCode().toUInt().toString(16)
        val slug = path.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").take(80)
        return sanitizeDocId("file_${slug}_$hash")
    }

    private fun <T> Flow<T>.wrapFirestoreErrors(
        uid: String,
        operationType: OperationType,
        path: String
    ): Flow<T> = catch { error ->
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) throw error
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == uid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    fun observeProjects(userId: String): Flow<List<StudioProject>> = flow {
        require(userId.isNotBlank()) { "User ID must not be blank" }
        val path = "users/$userId/projects"
        emitAll(
            db.collection("users").document(userId).collection("projects")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        StudioProject::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .wrapFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeProjectFiles(userId: String, projectId: String): Flow<List<WorkspaceFile>> = flow {
        require(userId.isNotBlank() && projectId.isNotBlank())
        val path = "users/$userId/projects/$projectId/files"
        emitAll(
            db.collection("users").document(userId)
                .collection("projects").document(projectId)
                .collection("files")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WorkspaceFile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedBy { it.path }
                }
                .wrapFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeProjectTasks(userId: String, projectId: String): Flow<List<AgentTask>> = flow {
        require(userId.isNotBlank() && projectId.isNotBlank())
        val path = "users/$userId/projects/$projectId/tasks"
        emitAll(
            db.collection("users").document(userId)
                .collection("projects").document(projectId)
                .collection("tasks")
                .orderBy("createdAt", Query.Direction.ASCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AgentTask::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .wrapFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeProjectMemory(userId: String, projectId: String): Flow<ProjectMemory?> = flow {
        require(userId.isNotBlank() && projectId.isNotBlank())
        val path = "users/$userId/projects/$projectId/memories/state"
        emitAll(
            db.collection("users").document(userId)
                .collection("projects").document(projectId)
                .collection("memories").document("state")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            ProjectMemory::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .wrapFirestoreErrors(userId, OperationType.GET, path)
        )
    }

    fun observeBuildLogs(userId: String, projectId: String): Flow<List<BuildLogEntry>> = flow {
        require(userId.isNotBlank() && projectId.isNotBlank())
        val path = "users/$userId/projects/$projectId/buildLogs"
        emitAll(
            db.collection("users").document(userId)
                .collection("projects").document(projectId)
                .collection("buildLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(100)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BuildLogEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .wrapFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    fun observeAuditLogs(userId: String): Flow<List<AuditLogEntry>> = flow {
        require(userId.isNotBlank())
        val path = "users/$userId/auditLogs"
        emitAll(
            db.collection("users").document(userId).collection("auditLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AuditLogEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .wrapFirestoreErrors(userId, OperationType.LIST, path)
        )
    }

    suspend fun createProject(project: StudioProject): Result<String> {
        var docPath = "users/unauthenticated/projects"
        return try {
            val uid = requireUserId()
            val docId = if (project.id.isNotBlank()) sanitizeDocId(project.id)
            else sanitizeDocId("proj_${UUID.randomUUID().toString().replace("-", "").take(12)}")
            val docRef = db.collection("users").document(uid).collection("projects").document(docId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "name" to project.name.trim().take(100).ifBlank { "Untitled App" },
                "description" to project.description.trim().take(2000),
                "targetType" to project.targetType,
                "framework" to project.framework.trim().take(60).ifBlank { "HTML + Tailwind + JS" },
                "previewStatus" to project.previewStatus,
                "routingMode" to project.routingMode,
                "selectedProviderId" to project.selectedProviderId.take(100),
                "selectedModel" to project.selectedModel.take(120),
                "lastBuildStatus" to project.lastBuildStatus,
                "lastBuildSummary" to project.lastBuildSummary.take(2000),
                "fileCount" to project.fileCount.coerceIn(0, 5000),
                "taskCount" to project.taskCount.coerceIn(0, 500),
                "completedTaskCount" to project.completedTaskCount.coerceIn(0, 500),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateProjectStatus(
        projectId: String,
        previewStatus: String? = null,
        lastBuildStatus: String? = null,
        lastBuildSummary: String? = null,
        routingMode: String? = null,
        selectedProviderId: String? = null,
        selectedModel: String? = null,
        fileCount: Long? = null,
        taskCount: Long? = null,
        completedTaskCount: Long? = null
    ): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(projectId)
            val docRef = db.collection("users").document(uid).collection("projects").document(safeProjId)
            docPath = docRef.path
            val updates = mutableMapOf<String, Any>("updatedAt" to FieldValue.serverTimestamp())
            previewStatus?.let { updates["previewStatus"] = it }
            lastBuildStatus?.let { updates["lastBuildStatus"] = it }
            lastBuildSummary?.let { updates["lastBuildSummary"] = it.take(2000) }
            routingMode?.let { updates["routingMode"] = it }
            selectedProviderId?.let { updates["selectedProviderId"] = it.take(100) }
            selectedModel?.let { updates["selectedModel"] = it.take(120) }
            fileCount?.let { updates["fileCount"] = it.coerceIn(0, 5000) }
            taskCount?.let { updates["taskCount"] = it.coerceIn(0, 500) }
            completedTaskCount?.let { updates["completedTaskCount"] = it.coerceIn(0, 500) }
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteProject(projectId: String): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId"
        return try {
            val uid = requireUserId()
            val docRef = db.collection("users").document(uid).collection("projects").document(sanitizeDocId(projectId))
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertWorkspaceFile(
        projectId: String,
        path: String,
        language: String,
        content: String,
        version: Long,
        agentName: String
    ): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/files"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(projectId)
            val fileId = fileDocIdForPath(path)
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(safeProjId)
                .collection("files").document(fileId)
            docPath = docRef.path

            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "path" to path.take(300),
                        "language" to language.take(40).ifBlank { "text" },
                        "content" to content.take(250000),
                        "version" to version.coerceIn(1, 10000),
                        "lastModifiedByAgent" to agentName.take(60).ifBlank { "FRONTEND" },
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "projectId" to safeProjId,
                        "path" to path.take(300),
                        "language" to language.take(40).ifBlank { "text" },
                        "content" to content.take(250000),
                        "version" to version.coerceIn(1, 10000),
                        "lastModifiedByAgent" to agentName.take(60).ifBlank { "FRONTEND" },
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteWorkspaceFile(projectId: String, path: String): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/files"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(projectId)
            val fileId = fileDocIdForPath(path)
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(safeProjId)
                .collection("files").document(fileId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createTask(task: AgentTask): Result<String> {
        var docPath = "users/unauthenticated/projects/${task.projectId}/tasks"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(task.projectId)
            val taskId = if (task.id.isNotBlank()) sanitizeDocId(task.id)
            else sanitizeDocId("task_${UUID.randomUUID().toString().replace("-", "").take(12)}")
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(safeProjId)
                .collection("tasks").document(taskId)
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "projectId" to safeProjId,
                "title" to task.title.take(140).ifBlank { "Task" },
                "agentRole" to task.agentRole.take(50),
                "status" to task.status,
                "dependencies" to task.dependencies.take(20),
                "lockedFiles" to task.lockedFiles.take(30),
                "inputContext" to task.inputContext.take(4000),
                "outputSummary" to task.outputSummary.take(4000),
                "validationResult" to task.validationResult.take(1000),
                "retryCount" to task.retryCount.coerceIn(0, 10),
                "providerUsed" to task.providerUsed.take(100),
                "modelUsed" to task.modelUsed.take(120),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(taskId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateTask(
        projectId: String,
        taskId: String,
        status: String,
        outputSummary: String,
        validationResult: String,
        retryCount: Long,
        providerUsed: String,
        modelUsed: String,
        lockedFiles: List<String>
    ): Result<Unit> {
        var docPath = "users/unauthenticated/projects/$projectId/tasks/$taskId"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(projectId)
            val safeTaskId = sanitizeDocId(taskId)
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(safeProjId)
                .collection("tasks").document(safeTaskId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "status" to status,
                    "outputSummary" to outputSummary.take(4000),
                    "validationResult" to validationResult.take(1000),
                    "retryCount" to retryCount.coerceIn(0, 10),
                    "providerUsed" to providerUsed.take(100),
                    "modelUsed" to modelUsed.take(120),
                    "lockedFiles" to lockedFiles.take(30),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun upsertProjectMemory(memory: ProjectMemory): Result<Unit> {
        var docPath = "users/unauthenticated/projects/${memory.projectId}/memories/state"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(memory.projectId)
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(safeProjId)
                .collection("memories").document("state")
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "originalPrompt" to memory.originalPrompt.take(4000),
                        "architectureDoc" to memory.architectureDoc.take(25000),
                        "currentPlan" to memory.currentPlan.take(12000),
                        "dependencyState" to memory.dependencyState.take(4000),
                        "knownErrors" to memory.knownErrors.take(8000),
                        "lastSuccessfulBuild" to memory.lastSuccessfulBuild.take(2000),
                        "acceptanceCriteria" to memory.acceptanceCriteria.take(4000),
                        "handoffCount" to memory.handoffCount.coerceIn(0, 1000),
                        "lastProviderId" to memory.lastProviderId.take(100),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "projectId" to safeProjId,
                        "originalPrompt" to memory.originalPrompt.take(4000),
                        "architectureDoc" to memory.architectureDoc.take(25000),
                        "currentPlan" to memory.currentPlan.take(12000),
                        "dependencyState" to memory.dependencyState.take(4000),
                        "knownErrors" to memory.knownErrors.take(8000),
                        "lastSuccessfulBuild" to memory.lastSuccessfulBuild.take(2000),
                        "acceptanceCriteria" to memory.acceptanceCriteria.take(4000),
                        "handoffCount" to memory.handoffCount.coerceIn(0, 1000),
                        "lastProviderId" to memory.lastProviderId.take(100),
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendBuildLog(entry: BuildLogEntry): Result<Unit> {
        var docPath = "users/unauthenticated/projects/${entry.projectId}/buildLogs"
        return try {
            val uid = requireUserId()
            val safeProjId = sanitizeDocId(entry.projectId)
            val logId = sanitizeDocId("log_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}")
            val docRef = db.collection("users").document(uid)
                .collection("projects").document(safeProjId)
                .collection("buildLogs").document(logId)
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "projectId" to safeProjId,
                    "category" to entry.category.take(40).ifBlank { "SYSTEM" },
                    "level" to entry.level,
                    "message" to entry.message.take(4000).ifBlank { "(empty)" },
                    "providerUsed" to entry.providerUsed.take(100),
                    "modelUsed" to entry.modelUsed.take(120),
                    "latencyMs" to entry.latencyMs.coerceIn(0, 600000),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendAuditLog(action: String, target: String, detail: String): Result<Unit> {
        var docPath = "users/unauthenticated/auditLogs"
        return try {
            val uid = requireUserId()
            val logId = sanitizeDocId("audit_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}")
            val docRef = db.collection("users").document(uid).collection("auditLogs").document(logId)
            docPath = docRef.path
            docRef.set(
                mapOf(
                    "userId" to uid,
                    "action" to action.take(80).ifBlank { "ACTION" },
                    "target" to target.take(200),
                    "detail" to detail.take(1000),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }
}
