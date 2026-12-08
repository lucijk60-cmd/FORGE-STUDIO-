package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class TargetType {
    WEB, ANDROID, FULLSTACK;
    companion object {
        fun fromRaw(raw: String?): TargetType =
            entries.firstOrNull { it.name == raw } ?: WEB
    }
}

enum class PreviewStatus {
    IDLE, BUILDING, READY, ERROR;
    companion object {
        fun fromRaw(raw: String?): PreviewStatus =
            entries.firstOrNull { it.name == raw } ?: IDLE
    }
}

enum class RoutingMode {
    AUTO, MANUAL;
    companion object {
        fun fromRaw(raw: String?): RoutingMode =
            entries.firstOrNull { it.name == raw } ?: AUTO
    }
}

enum class BuildStatus {
    NONE, SUCCESS, FAILED, REPAIRING;
    companion object {
        fun fromRaw(raw: String?): BuildStatus =
            entries.firstOrNull { it.name == raw } ?: NONE
    }
}

enum class AgentRole(val displayName: String) {
    PRODUCT_PLANNER("Product Planner"),
    ARCHITECTURE("Architecture Agent"),
    UI_UX("UI/UX Agent"),
    FRONTEND("Frontend Agent"),
    BACKEND("Backend Agent"),
    DATABASE("Database Agent"),
    AUTHENTICATION("Authentication Agent"),
    TESTING("Testing Agent"),
    SECURITY_REVIEW("Security Review Agent"),
    INTEGRATION("Integration Agent"),
    BUILD("Build Agent"),
    REPAIR("Repair Agent");

    companion object {
        fun fromRaw(raw: String?): AgentRole =
            entries.firstOrNull { it.name == raw } ?: FRONTEND
    }
}

enum class TaskStatus {
    PENDING, RUNNING, COMPLETED, FAILED, REPAIRED;
    companion object {
        fun fromRaw(raw: String?): TaskStatus =
            entries.firstOrNull { it.name == raw } ?: PENDING
    }
}

enum class LogLevel {
    INFO, WARN, ERROR, SUCCESS;
    companion object {
        fun fromRaw(raw: String?): LogLevel =
            entries.firstOrNull { it.name == raw } ?: INFO
    }
}

@Keep
@IgnoreExtraProperties
data class StudioProject(
    @DocumentId val id: String = "",
    val userId: String = "",
    val name: String = "",
    val description: String = "",
    val targetType: String = TargetType.WEB.name,
    val framework: String = "HTML + Tailwind + JS",
    val previewStatus: String = PreviewStatus.IDLE.name,
    val routingMode: String = RoutingMode.AUTO.name,
    val selectedProviderId: String = "firebase_ai_logic",
    val selectedModel: String = "gemini-4-hydrogen",
    val lastBuildStatus: String = BuildStatus.NONE.name,
    val lastBuildSummary: String = "",
    val fileCount: Long = 0L,
    val taskCount: Long = 0L,
    val completedTaskCount: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WorkspaceFile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val path: String = "",
    val language: String = "text",
    val content: String = "",
    val version: Long = 1L,
    val lastModifiedByAgent: String = AgentRole.FRONTEND.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AgentTask(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val title: String = "",
    val agentRole: String = AgentRole.PRODUCT_PLANNER.name,
    val status: String = TaskStatus.PENDING.name,
    val dependencies: List<String> = emptyList(),
    val lockedFiles: List<String> = emptyList(),
    val inputContext: String = "",
    val outputSummary: String = "",
    val validationResult: String = "",
    val retryCount: Long = 0L,
    val providerUsed: String = "",
    val modelUsed: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class ProjectMemory(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val originalPrompt: String = "",
    val architectureDoc: String = "",
    val currentPlan: String = "",
    val dependencyState: String = "",
    val knownErrors: String = "",
    val lastSuccessfulBuild: String = "",
    val acceptanceCriteria: String = "",
    val handoffCount: Long = 0L,
    val lastProviderId: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class BuildLogEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val projectId: String = "",
    val category: String = "SYSTEM",
    val level: String = LogLevel.INFO.name,
    val message: String = "",
    val providerUsed: String = "",
    val modelUsed: String = "",
    val latencyMs: Long = 0L,
    @ServerTimestamp val createdAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val action: String = "",
    val target: String = "",
    val detail: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null
)
