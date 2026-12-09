package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.pipeline.ApkBuildResult
import com.example.pipeline.ApkPipelineStage
import com.example.data.model.BuildLogEntry
import com.example.data.model.StudioProject
import com.example.data.model.WorkspaceFile
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStudioColors
import java.io.File

@Composable
fun BuildExportTab(
    project: StudioProject?,
    files: List<WorkspaceFile>,
    buildLogs: List<BuildLogEntry>,
    remoteRunnerUrl: String,
    hasRunnerToken: Boolean,
    apkStage: ApkPipelineStage,
    apkResult: ApkBuildResult?,
    onExportZipSaf: () -> Unit,
    onShareZip: () -> Unit,
    onSaveRunner: (url: String, token: String?) -> Unit,
    onBuildApk: (buildMode: String) -> Unit,
    onRepairBuild: () -> Unit,
    onShareApkFile: (File) -> Unit
) {
    val studioColors = LocalStudioColors.current
    var buildMode by rememberSaveable { mutableStateOf("debug") }
    var runnerUrlInput by remember(remoteRunnerUrl) { mutableStateOf(remoteRunnerUrl) }
    var runnerTokenInput by remember { mutableStateOf("") }

    val isBuilding = apkStage == ApkPipelineStage.VALIDATING_PROJECT ||
        apkStage == ApkPipelineStage.GENERATING_WRAPPER ||
        apkStage == ApkPipelineStage.BUILDING_REMOTE_APK

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Source & Manifest ZIP Export
        item {
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Inventory2, contentDescription = null, tint = studioColors.accent)
                        Text(
                            text = "Source & Manifest Export",
                            style = MaterialTheme.typography.titleMedium,
                            color = studioColors.textPrimary
                        )
                    }
                    Text(
                        text = "Packages all ${files.size} workspace files, FORGE_MANIFEST.json, ARCHITECTURE.md, and redacted BUILD_LOGS.txt. Stored API keys and tokens are stripped automatically.",
                        style = MaterialTheme.typography.bodySmall,
                        color = studioColors.textSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onExportZipSaf,
                            enabled = project != null && files.isNotEmpty(),
                            modifier = Modifier.weight(1f).testTag("export_zip_button"),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Save ZIP")
                        }
                        OutlinedButton(
                            onClick = onShareZip,
                            enabled = project != null && files.isNotEmpty(),
                            modifier = Modifier.weight(1f).testTag("share_zip_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share ZIP")
                        }
                    }
                }
            }
        }

        // Android APK Build Pipeline Card
        item {
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Android, contentDescription = null, tint = studioColors.success)
                        Text(
                            text = "Android APK Build Pipeline",
                            style = MaterialTheme.typography.titleMedium,
                            color = studioColors.textPrimary
                        )
                    }

                    Text(
                        text = "Validates files for secret leaks, scaffolds Capacitor & Android Gradle config locally, and submits a sanitized archive to your configured HTTPS Gradle runner.",
                        style = MaterialTheme.typography.bodySmall,
                        color = studioColors.textSecondary
                    )

                    PipelineStageStepper(apkStage)

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = buildMode == "debug",
                            onClick = { buildMode = "debug" },
                            label = { Text("Debug APK") }
                        )
                        FilterChip(
                            selected = buildMode == "release",
                            onClick = { buildMode = "release" },
                            label = { Text("Signed Release APK") }
                        )
                    }

                    if (buildMode == "release") {
                        Text(
                            text = "Release signing uses the upload keystore provisioned on your remote Gradle runner or CI workflow. Private signing keys never enter this client.",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioColors.warning
                        )
                    }

                    OutlinedTextField(
                        value = runnerUrlInput,
                        onValueChange = { runnerUrlInput = it },
                        label = { Text("Remote Gradle Runner URL (HTTPS)") },
                        placeholder = { Text("https://runner.yourdomain.com") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("runner_url_input")
                    )

                    OutlinedTextField(
                        value = runnerTokenInput,
                        onValueChange = { runnerTokenInput = it },
                        label = {
                            Text(if (hasRunnerToken) "Runner Bearer Token (stored in Keystore)" else "Runner Bearer Token")
                        },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        OutlinedButton(
                            onClick = {
                                onSaveRunner(runnerUrlInput, runnerTokenInput.takeIf { it.isNotBlank() })
                                runnerTokenInput = ""
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("Save Runner")
                        }
                        Button(
                            onClick = { onBuildApk(buildMode) },
                            enabled = project != null && files.isNotEmpty() && !isBuilding,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = studioColors.success,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier.weight(1f).testTag("build_apk_button")
                        ) {
                            Icon(Icons.Rounded.RocketLaunch, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Build APK")
                        }
                    }

                    if (isBuilding) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                            color = studioColors.success,
                            trackColor = studioColors.surfaceElevated
                        )
                        Text(
                            text = "Active stage: ${apkStage.name}",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioColors.accent
                        )
                    }

                    if (apkResult != null) {
                        val color = when (apkResult.stage) {
                            ApkPipelineStage.SUCCEEDED -> studioColors.success
                            ApkPipelineStage.RUNNER_NOT_CONFIGURED -> studioColors.warning
                            else -> studioColors.danger
                        }
                        Surface(
                            color = color.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, color.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = apkResult.stage.name,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = color,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = apkResult.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = studioColors.textPrimary
                                )

                                if (apkResult.apkFile != null) {
                                    Button(
                                        onClick = { onShareApkFile(apkResult.apkFile) },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = studioColors.success,
                                            contentColor = MaterialTheme.colorScheme.onSecondary
                                        )
                                    ) {
                                        Icon(Icons.Rounded.InstallMobile, null, Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Install / Share APK")
                                    }
                                } else if (apkResult.stage == ApkPipelineStage.FAILED) {
                                    OutlinedButton(onClick = onRepairBuild) {
                                        Text("Send Error to Repair Agent")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Build Logs
        item {
            Text(
                text = "Build & Pipeline Logs (${buildLogs.size})",
                style = MaterialTheme.typography.titleMedium,
                color = studioColors.textPrimary
            )
        }
        items(buildLogs.take(30), key = { it.id }) { log ->
            val col = when (log.level) {
                "ERROR" -> studioColors.danger
                "WARN" -> studioColors.warning
                "SUCCESS" -> studioColors.success
                else -> studioColors.accent
            }
            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(10.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = "[${log.level}] ${log.category} · ${log.providerUsed} ${log.modelUsed}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = col
                    )
                    Text(
                        text = log.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = studioColors.textPrimary
                    )
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun PipelineStageStepper(stage: ApkPipelineStage) {
    val studioColors = LocalStudioColors.current
    val currentStep = when (stage) {
        ApkPipelineStage.IDLE -> 0
        ApkPipelineStage.VALIDATING_PROJECT -> 1
        ApkPipelineStage.GENERATING_WRAPPER -> 2
        ApkPipelineStage.BUILDING_REMOTE_APK -> 3
        ApkPipelineStage.SUCCEEDED -> 4
        ApkPipelineStage.RUNNER_NOT_CONFIGURED -> 2
        ApkPipelineStage.FAILED -> 1
    }
    val labels = listOf("Validate", "Scaffold", "Compile", "Package")

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        labels.forEachIndexed { idx, label ->
            val stepNum = idx + 1
            val reached = currentStep >= stepNum
            val dotColor = when {
                stage == ApkPipelineStage.FAILED && stepNum == currentStep -> studioColors.danger
                stage == ApkPipelineStage.RUNNER_NOT_CONFIGURED && stepNum == 3 -> studioColors.warning
                reached -> studioColors.success
                else -> studioColors.border
            }
            Surface(
                modifier = Modifier.weight(1f),
                color = studioColors.surfaceElevated,
                border = BorderStroke(1.dp, if (reached) dotColor.copy(alpha = 0.5f) else studioColors.border),
                shape = RoundedCornerShape(8.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(dotColor)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (reached) studioColors.textPrimary else studioColors.textMuted
                    )
                }
            }
        }
    }
}
