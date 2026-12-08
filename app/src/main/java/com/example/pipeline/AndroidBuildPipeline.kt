package com.example.pipeline

import com.example.ai.agents.MasterOrchestrator
import com.example.data.firestore.StudioFirestoreRepository
import com.example.data.model.BuildLogEntry
import com.example.data.model.BuildStatus
import com.example.data.model.LogLevel
import com.example.data.model.StudioProject
import com.example.data.model.TargetType
import com.example.data.model.WorkspaceFile
import com.example.security.EncryptedKeyVault
import com.example.workspace.LocalWorkspaceManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

enum class ApkPipelineStage {
    IDLE,
    VALIDATING_PROJECT,
    GENERATING_WRAPPER,
    BUILDING_REMOTE_APK,
    SUCCEEDED,
    RUNNER_NOT_CONFIGURED,
    FAILED
}

data class ApkBuildResult(
    val stage: ApkPipelineStage,
    val message: String,
    val apkFile: File? = null
)

class AndroidBuildPipeline(
    private val workspaceManager: LocalWorkspaceManager,
    private val firestoreRepo: StudioFirestoreRepository,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()
) {
    suspend fun runApkBuild(
        project: StudioProject,
        files: List<WorkspaceFile>,
        runnerUrl: String,
        runnerToken: String?,
        buildMode: String,
        knownSecrets: Collection<String>,
        onProgress: (ApkPipelineStage, String) -> Unit
    ): ApkBuildResult = withContext(Dispatchers.IO) {
        try {
            onProgress(ApkPipelineStage.VALIDATING_PROJECT, "Validating project files and checking for secret leaks...")
            val issues = MasterOrchestrator.validateWorkspaceFiles(project, files)
            if (issues.isNotEmpty()) {
                val summary = issues.joinToString("\n") { "- ${it.filePath}: ${it.message}" }
                logBuild(project.id, LogLevel.ERROR.name, "Validation failed:\n$summary")
                firestoreRepo.updateProjectStatus(project.id, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = summary)
                return@withContext ApkBuildResult(
                    stage = ApkPipelineStage.FAILED,
                    message = "Project validation failed (${issues.size} issue(s)):\n$summary"
                )
            }

            onProgress(ApkPipelineStage.GENERATING_WRAPPER, "Scaffolding Android Gradle / Capacitor wrapper & packaging archive...")
            val augmentedFiles = scaffoldAndroidWrapperIfNeeded(project, files)
            workspaceManager.syncFilesToDisk(project.id, augmentedFiles)
            val bundleZip = workspaceManager.exportProjectZipToFile(
                project = project,
                files = augmentedFiles,
                memory = null,
                logs = emptyList(),
                knownSecrets = knownSecrets
            )

            if (runnerUrl.isBlank()) {
                val msg = "Sanitized Gradle/Capacitor bundle staged (${bundleZip.name}, ${bundleZip.length() / 1024} KB). Configure an HTTPS Remote Gradle Runner URL to compile an installable APK, or use GitHub Actions CI."
                logBuild(project.id, LogLevel.WARN.name, msg)
                return@withContext ApkBuildResult(
                    stage = ApkPipelineStage.RUNNER_NOT_CONFIGURED,
                    message = msg
                )
            }

            val validatedUrl = EncryptedKeyVault.validateExternalHttpsUrl(runnerUrl).getOrElse { err ->
                val msg = "Invalid Remote Gradle Runner URL: ${err.message}"
                logBuild(project.id, LogLevel.ERROR.name, msg)
                return@withContext ApkBuildResult(
                    stage = ApkPipelineStage.FAILED,
                    message = msg
                )
            }

            onProgress(ApkPipelineStage.BUILDING_REMOTE_APK, "Submitting sanitized build archive to remote Gradle runner ($buildMode)...")
            val mode = if (buildMode.equals("release", ignoreCase = true)) "release" else "debug"
            val body = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("projectId", project.id)
                .addFormDataPart("projectName", project.name)
                .addFormDataPart("buildMode", mode)
                .addFormDataPart(
                    "archive",
                    bundleZip.name,
                    bundleZip.asRequestBody("application/zip".toMediaType())
                )
                .build()

            val requestBuilder = Request.Builder()
                .url("$validatedUrl/api/v1/android/build")
                .post(body)
            if (!runnerToken.isNullOrBlank()) {
                requestBuilder.addHeader("Authorization", "Bearer $runnerToken")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val contentType = response.header("Content-Type").orEmpty().lowercase()
                if (!response.isSuccessful) {
                    val errText = response.body?.string().orEmpty().take(1500)
                    val safeErr = EncryptedKeyVault.sanitizeForExportOrLogs(errText, knownSecrets)
                    val msg = "Remote runner returned HTTP ${response.code}: ${safeErr.ifBlank { response.message }}"
                    logBuild(project.id, LogLevel.ERROR.name, msg)
                    firestoreRepo.updateProjectStatus(project.id, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = msg)
                    return@withContext ApkBuildResult(
                        stage = ApkPipelineStage.FAILED,
                        message = msg
                    )
                }

                if (contentType.contains("application/vnd.android.package-archive") || contentType.contains("application/octet-stream")) {
                    val slug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "app" }
                    val outApk = File(workspaceManager.exportsDir, "$slug-$mode.apk")
                    response.body?.byteStream()?.use { input ->
                        outApk.outputStream().use { output -> input.copyTo(output) }
                    }
                    val okMsg = "Remote $mode APK built successfully (${outApk.length() / 1024} KB)."
                    logBuild(project.id, LogLevel.SUCCESS.name, okMsg)
                    firestoreRepo.updateProjectStatus(project.id, lastBuildStatus = BuildStatus.SUCCESS.name, lastBuildSummary = okMsg)
                    firestoreRepo.appendAuditLog("APK_BUILD_SUCCEEDED", project.id, okMsg)
                    return@withContext ApkBuildResult(
                        stage = ApkPipelineStage.SUCCEEDED,
                        message = okMsg,
                        apkFile = outApk
                    )
                }

                val bodyText = response.body?.string().orEmpty()
                val safeBody = EncryptedKeyVault.sanitizeForExportOrLogs(bodyText, knownSecrets)
                val parsed = runCatching { JSONObject(safeBody) }.getOrNull()
                val msg = parsed?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: "Remote build queued/responded cleanly: ${safeBody.take(400)}"
                logBuild(project.id, LogLevel.INFO.name, msg)
                return@withContext ApkBuildResult(
                    stage = ApkPipelineStage.SUCCEEDED,
                    message = msg
                )
            }
        } catch (e: Exception) {
            val safeErr = EncryptedKeyVault.sanitizeForExportOrLogs(e.message ?: e.javaClass.simpleName, knownSecrets)
            val msg = "APK build pipeline error: $safeErr"
            logBuild(project.id, LogLevel.ERROR.name, msg)
            return@withContext ApkBuildResult(
                stage = ApkPipelineStage.FAILED,
                message = msg
            )
        }
    }

    private fun scaffoldAndroidWrapperIfNeeded(
        project: StudioProject,
        files: List<WorkspaceFile>
    ): List<WorkspaceFile> {
        val target = TargetType.fromRaw(project.targetType)
        if (target == TargetType.ANDROID) return files
        val out = files.toMutableList()
        val slug = project.name.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "studioapp" }.take(20)
        if (out.none { it.path == "capacitor.config.json" }) {
            out.add(
                WorkspaceFile(
                    id = "scaffold_cap_cfg",
                    projectId = project.id,
                    path = "capacitor.config.json",
                    language = "json",
                    content = JSONObject().apply {
                        put("appId", "com.forgestudio.generated.$slug")
                        put("appName", project.name.ifBlank { "ForgeApp" })
                        put("webDir", ".")
                    }.toString(2),
                    lastModifiedByAgent = "ANDROID_PIPELINE"
                )
            )
        }
        return out
    }

    private suspend fun logBuild(projectId: String, level: String, message: String) {
        firestoreRepo.appendBuildLog(
            BuildLogEntry(
                projectId = projectId,
                category = "APK_PIPELINE",
                level = level,
                message = message,
                providerUsed = "ForgePipeline",
                modelUsed = "Gradle"
            )
        )
    }
}
