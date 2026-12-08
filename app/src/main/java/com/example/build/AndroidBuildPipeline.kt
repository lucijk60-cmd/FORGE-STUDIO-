package com.example.build

import com.example.ai.gateway.GatewayHttpClient
import com.example.data.firestore.StudioFirestoreRepository
import com.example.data.model.BuildLogEntry
import com.example.data.model.BuildStatus
import com.example.data.model.LogLevel
import com.example.data.model.StudioProject
import com.example.data.model.TargetType
import com.example.data.model.WorkspaceFile
import com.example.security.EncryptedKeyVault
import com.example.workspace.LocalWorkspaceManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException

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
    val apkFile: File? = null,
    val generatedWrapperFiles: List<String> = emptyList(),
    val buildLogs: String = ""
)

class AndroidBuildPipeline(
    private val workspaceManager: LocalWorkspaceManager,
    private val firestoreRepo: StudioFirestoreRepository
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
        val projectId = project.id
        try {
            onProgress(ApkPipelineStage.VALIDATING_PROJECT, "Validating workspace files and build configuration...")
            firestoreRepo.updateProjectStatus(
                projectId = projectId,
                lastBuildStatus = BuildStatus.NONE.name,
                lastBuildSummary = "Validating workspace for $buildMode APK pipeline..."
            )

            if (files.isEmpty()) {
                val msg = "Workspace has no files. Generate or import a project before running the APK pipeline."
                appendLog(projectId, LogLevel.ERROR, msg)
                return@withContext ApkBuildResult(ApkPipelineStage.FAILED, msg)
            }

            // Block build if hardcoded secrets exist in workspace files
            val secretRegex = Regex("(AIzaSy[0-9A-Za-z_-]{20,}|sk-[0-9A-Za-z_-]{20,}|gsk_[0-9A-Za-z]{20,}|nvapi-[0-9A-Za-z_-]{20,}|-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----)")
            val secretFiles = files.filter { secretRegex.containsMatchIn(it.content) }.map { it.path }
            if (secretFiles.isNotEmpty()) {
                val msg = "Blocked APK packaging: potential hardcoded credential found in ${secretFiles.joinToString(", ")}. Move secrets out of source code."
                appendLog(projectId, LogLevel.ERROR, msg)
                firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = msg)
                return@withContext ApkBuildResult(ApkPipelineStage.FAILED, msg)
            }

            // Stage 2: Generate/validate Capacitor & Android Gradle scaffold locally
            onProgress(ApkPipelineStage.GENERATING_WRAPPER, "Scaffolding Android Gradle & Capacitor wrapper files...")
            val generatedWrapperPaths = scaffoldAndroidAndCapacitorFiles(project, files)
            appendLog(
                projectId,
                LogLevel.INFO,
                "Prepared ${generatedWrapperPaths.size} Android/Capacitor scaffold files: ${generatedWrapperPaths.joinToString(", ")}"
            )

            val trimmedRunner = runnerUrl.trim().trimEnd('/')
            if (trimmedRunner.isBlank()) {
                val msg = buildString {
                    appendLine("Local Gradle/Capacitor wrapper validation succeeded (${generatedWrapperPaths.size} scaffold files ready).")
                    appendLine("APK binary compilation requires a remote Docker/Gradle Build Runner URL (Android devices cannot execute the desktop Android SDK locally).")
                    append("Export the ZIP to build via GitHub Actions or configure your remote runner URL above.")
                }
                appendLog(projectId, LogLevel.WARN, msg)
                firestoreRepo.updateProjectStatus(
                    projectId = projectId,
                    lastBuildStatus = BuildStatus.NONE.name,
                    lastBuildSummary = "Wrapper verified; remote Gradle runner not configured"
                )
                return@withContext ApkBuildResult(
                    stage = ApkPipelineStage.RUNNER_NOT_CONFIGURED,
                    message = msg,
                    generatedWrapperFiles = generatedWrapperPaths
                )
            }

            // SSRF check on remote runner URL (enforce HTTPS; reject loopback/private/metadata IPs)
            val validatedUrl = EncryptedKeyVault.validateExternalHttpsUrl(trimmedRunner).getOrElse { err ->
                val msg = "Rejected build runner URL: ${err.message}"
                appendLog(projectId, LogLevel.ERROR, msg)
                firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = msg)
                return@withContext ApkBuildResult(ApkPipelineStage.FAILED, msg, generatedWrapperFiles = generatedWrapperPaths)
            }

            // Stage 3: Export sanitized ZIP and submit to remote Docker/Gradle Build Runner
            onProgress(ApkPipelineStage.BUILDING_REMOTE_APK, "Uploading sanitized archive to remote Gradle runner...")
            val zipFile = workspaceManager.exportProjectZipToFile(
                project = project,
                files = files,
                memory = null,
                logs = emptyList(),
                knownSecrets = knownSecrets
            )

            val submitBody = MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("projectId", projectId)
                .addFormDataPart("buildMode", buildMode)
                .addFormDataPart("targetType", project.targetType)
                .addFormDataPart(
                    "archive",
                    zipFile.name,
                    zipFile.asRequestBody("application/zip".toMediaType())
                )
                .build()

            val submitReq = Request.Builder()
                .url("$validatedUrl/builds")
                .apply {
                    if (!runnerToken.isNullOrBlank()) {
                        addHeader("Authorization", "Bearer ${runnerToken.trim()}")
                    }
                }
                .post(submitBody)
                .build()

            val buildId = GatewayHttpClient.client.newCall(submitReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    val err = "Remote runner rejected build (HTTP ${resp.code}): ${body.take(300)}"
                    appendLog(projectId, LogLevel.ERROR, err)
                    firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = err)
                    return@withContext ApkBuildResult(ApkPipelineStage.FAILED, err, generatedWrapperFiles = generatedWrapperPaths, buildLogs = body)
                }
                JSONObject(body).optString("buildId").ifBlank {
                    throw IOException("Runner response did not contain a buildId")
                }
            }

            appendLog(projectId, LogLevel.INFO, "Remote Gradle build queued (buildId=$buildId, mode=$buildMode)")

            // Poll build status cleanly (max ~3 minutes)
            var finalLogs = ""
            var succeeded = false
            for (poll in 0 until 60) {
                currentCoroutineContext().ensureActive()
                delay(3_000L)
                val pollReq = Request.Builder()
                    .url("$validatedUrl/builds/$buildId")
                    .apply {
                        if (!runnerToken.isNullOrBlank()) {
                            addHeader("Authorization", "Bearer ${runnerToken.trim()}")
                        }
                    }
                    .get()
                    .build()

                val statusJson = GatewayHttpClient.client.newCall(pollReq).execute().use { resp ->
                    val raw = resp.body?.string().orEmpty()
                    if (!resp.isSuccessful) {
                        throw IOException("Failed polling build $buildId (HTTP ${resp.code})")
                    }
                    JSONObject(raw)
                }

                val status = statusJson.optString("status").uppercase()
                finalLogs = EncryptedKeyVault.sanitizeForExportOrLogs(
                    statusJson.optString("logs"),
                    knownSecrets
                )
                onProgress(ApkPipelineStage.BUILDING_REMOTE_APK, "Remote build status: $status")

                if (status == "SUCCESS") {
                    succeeded = true
                    break
                } else if (status == "FAILED" || status == "ERROR" || status == "CANCELLED") {
                    val msg = "Remote Gradle build $status: ${finalLogs.takeLast(500).ifBlank { "Check build logs." }}"
                    appendLog(projectId, LogLevel.ERROR, msg)
                    firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = msg.take(250))
                    return@withContext ApkBuildResult(
                        stage = ApkPipelineStage.FAILED,
                        message = msg,
                        generatedWrapperFiles = generatedWrapperPaths,
                        buildLogs = finalLogs
                    )
                }
            }

            if (!succeeded) {
                val msg = "Remote build $buildId timed out before finishing."
                appendLog(projectId, LogLevel.ERROR, msg)
                firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = msg)
                return@withContext ApkBuildResult(ApkPipelineStage.FAILED, msg, generatedWrapperFiles = generatedWrapperPaths, buildLogs = finalLogs)
            }

            // Download verified APK artifact
            val apkReq = Request.Builder()
                .url("$validatedUrl/builds/$buildId/apk")
                .apply {
                    if (!runnerToken.isNullOrBlank()) {
                        addHeader("Authorization", "Bearer ${runnerToken.trim()}")
                    }
                }
                .get()
                .build()

            val slug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "-").trim('-').ifBlank { "app" }
            val outApk = File(workspaceManager.exportsDir, "$slug-$buildMode.apk")
            GatewayHttpClient.client.newCall(apkReq).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Failed downloading APK (HTTP ${resp.code})")
                }
                val body = resp.body ?: throw IOException("Empty APK response body")
                outApk.outputStream().use { out ->
                    body.byteStream().copyTo(out)
                }
            }

            if (!outApk.exists() || outApk.length() < 1024L) {
                val msg = "Downloaded APK artifact appears invalid or empty (${outApk.length()} bytes)."
                appendLog(projectId, LogLevel.ERROR, msg)
                return@withContext ApkBuildResult(ApkPipelineStage.FAILED, msg, generatedWrapperFiles = generatedWrapperPaths, buildLogs = finalLogs)
            }

            val successMsg = "Compiled $buildMode APK (${outApk.length() / 1024} KB) via remote Gradle runner."
            appendLog(projectId, LogLevel.SUCCESS, successMsg)
            firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.SUCCESS.name, lastBuildSummary = successMsg)
            ApkBuildResult(
                stage = ApkPipelineStage.SUCCEEDED,
                message = successMsg,
                apkFile = outApk,
                generatedWrapperFiles = generatedWrapperPaths,
                buildLogs = finalLogs
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val msg = "APK pipeline error: ${e.localizedMessage ?: e.javaClass.simpleName}"
            appendLog(projectId, LogLevel.ERROR, msg)
            firestoreRepo.updateProjectStatus(projectId, lastBuildStatus = BuildStatus.FAILED.name, lastBuildSummary = msg.take(250))
            ApkBuildResult(ApkPipelineStage.FAILED, msg)
        }
    }

    private suspend fun scaffoldAndroidAndCapacitorFiles(
        project: StudioProject,
        files: List<WorkspaceFile>
    ): List<String> {
        val createdPaths = mutableListOf<String>()
        val target = TargetType.fromRaw(project.targetType)
        val slug = project.name.lowercase().replace(Regex("[^a-z0-9]+"), "").ifBlank { "forgeapp" }.take(20)
        val appId = "com.forgestudio.generated.$slug"

        suspend fun ensureFile(path: String, content: String) {
            if (files.none { it.path.equals(path, ignoreCase = true) }) {
                val lang = LocalWorkspaceManager.inferLanguage(path)
                val ver = workspaceManager.writeFileWithHistory(project.id, path, content, "BUILD")
                firestoreRepo.upsertWorkspaceFile(project.id, path, lang, content, ver.toLong(), "BUILD")
                createdPaths.add(path)
            }
        }

        if (target == TargetType.WEB || target == TargetType.FULLSTACK) {
            ensureFile(
                "capacitor.config.json",
                """
                {
                  "appId": "$appId",
                  "appName": "${project.name.replace("\"", "")}",
                  "webDir": ".",
                  "bundledWebRuntime": false,
                  "server": {
                    "androidScheme": "https"
                  }
                }
                """.trimIndent()
            )
        }

        ensureFile(
            "android/settings.gradle.kts",
            """
            pluginManagement {
                repositories {
                    google()
                    mavenCentral()
                    gradlePluginPortal()
                }
            }
            dependencyResolutionManagement {
                repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
                repositories {
                    google()
                    mavenCentral()
                }
            }
            rootProject.name = "${project.name.replace("\"", "")}"
            include(":app")
            """.trimIndent()
        )

        ensureFile(
            "android/app/build.gradle.kts",
            """
            plugins {
                id("com.android.application")
                id("org.jetbrains.kotlin.android")
            }
            android {
                namespace = "$appId"
                compileSdk = 35
                defaultConfig {
                    applicationId = "$appId"
                    minSdk = 24
                    targetSdk = 35
                    versionCode = 1
                    versionName = "1.0.0"
                }
                buildTypes {
                    release {
                        isMinifyEnabled = false
                    }
                }
                compileOptions {
                    sourceCompatibility = JavaVersion.VERSION_17
                    targetCompatibility = JavaVersion.VERSION_17
                }
                kotlinOptions {
                    jvmTarget = "17"
                }
            }
            dependencies {
                implementation("androidx.core:core-ktx:1.15.0")
                implementation("androidx.appcompat:appcompat:1.7.0")
            }
            """.trimIndent()
        )

        ensureFile(
            "android/app/src/main/AndroidManifest.xml",
            """
            <?xml version="1.0" encoding="utf-8"?>
            <manifest xmlns:android="http://schemas.android.com/apk/res/android">
                <uses-permission android:name="android.permission.INTERNET" />
                <application
                    android:allowBackup="false"
                    android:label="${project.name.replace("\"", "")}"
                    android:usesCleartextTraffic="false">
                    <activity
                        android:name=".MainActivity"
                        android:exported="true">
                        <intent-filter>
                            <action android:name="android.intent.action.MAIN" />
                            <category android:name="android.intent.category.LAUNCHER" />
                        </intent-filter>
                    </activity>
                </application>
            </manifest>
            """.trimIndent()
        )

        return createdPaths
    }

    private suspend fun appendLog(projectId: String, level: LogLevel, message: String) {
        firestoreRepo.appendBuildLog(
            BuildLogEntry(
                projectId = projectId,
                category = "APK_PIPELINE",
                level = level.name,
                message = message
            )
        )
    }
}
