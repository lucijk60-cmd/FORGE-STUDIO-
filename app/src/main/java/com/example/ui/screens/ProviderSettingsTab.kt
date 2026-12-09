package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.ai.gateway.AiProviderType
import com.example.ai.gateway.ProviderConfig
import com.example.ai.gateway.ProviderTestResult
import com.example.data.model.AuditLogEntry
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalStudioColors

@Composable
fun ProviderSettingsTab(
    providers: List<ProviderConfig>,
    testResults: Map<String, ProviderTestResult>,
    testingProviderId: String?,
    auditLogs: List<AuditLogEntry>,
    onToggleProvider: (String, Boolean) -> Unit,
    onTestProvider: (String) -> Unit,
    onSaveProvider: (ProviderConfig, String?) -> Unit,
    onAddCustomProvider: (
        name: String,
        type: AiProviderType,
        baseUrl: String,
        accountId: String,
        defaultModel: String,
        apiKey: String,
        priority: Int,
        enabled: Boolean,
        fallbackEligible: Boolean
    ) -> Unit,
    onDeleteProvider: (String) -> Unit,
    onClearKey: (String) -> Unit
) {
    val studioColors = LocalStudioColors.current
    var editingProvider by remember { mutableStateOf<ProviderConfig?>(null) }
    var deletingProvider by remember { mutableStateOf<ProviderConfig?>(null) }
    var showAddDialog by remember { mutableStateOf(false) }

    val readyCount = providers.count { it.isReadyToUse() }
    val totalRequests = providers.sumOf { it.requestCount }
    val totalErrors = providers.sumOf { it.errorCount }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Spacer(Modifier.height(4.dp)) }

        // Usage & Health Dashboard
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.VerifiedUser, null, tint = studioColors.success)
                            Text(
                                text = "Provider Gateway & Usage",
                                style = MaterialTheme.typography.titleMedium,
                                color = studioColors.textPrimary
                            )
                        }
                        Button(
                            onClick = { showAddDialog = true },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier.testTag("add_provider_button")
                        ) {
                            Icon(Icons.Rounded.Add, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Add")
                        }
                    }
                    Text(
                        text = "API keys stay encrypted on-device with Android Keystore AES-256-GCM and are never persisted to Firestore or exported ZIP archives.",
                        style = MaterialTheme.typography.bodySmall,
                        color = studioColors.textSecondary
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StatTile("Ready", "$readyCount/${providers.size}", studioColors.success, Modifier.weight(1f))
                        StatTile("Requests", "$totalRequests", studioColors.accent, Modifier.weight(1f))
                        StatTile(
                            label = "Errors",
                            value = "$totalErrors",
                            color = if (totalErrors > 0) studioColors.warning else studioColors.success,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Provider Cards
        items(providers, key = { it.id }) { provider ->
            val testRes = testResults[provider.id]
            val isTesting = testingProviderId == provider.id
            val status = provider.statusLabel()
            val statusColor = when (status) {
                "Ready" -> studioColors.success
                "Disabled" -> studioColors.textMuted
                "Degraded" -> studioColors.danger
                else -> studioColors.warning
            }

            Surface(
                color = studioColors.surface,
                border = BorderStroke(1.dp, studioColors.border),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.testTag("provider_card_${provider.id}")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = provider.name,
                                style = MaterialTheme.typography.titleSmall,
                                color = studioColors.textPrimary
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(statusColor)
                                )
                                Text(
                                    text = "${provider.type.displayName} · P${provider.priority} · $status",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = statusColor
                                )
                            }
                        }
                        Switch(
                            checked = provider.enabled,
                            onCheckedChange = { onToggleProvider(provider.id, it) },
                            modifier = Modifier.testTag("toggle_provider_${provider.id}")
                        )
                    }

                    Text(
                        text = "Model: ${provider.defaultModel} (${provider.availableModels.size}) · Key: ${provider.maskedKey.ifBlank { "Not set" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = studioColors.textSecondary
                    )
                    Text(
                        text = "Latency: ${if (provider.lastLatencyMs > 0) "${provider.lastLatencyMs}ms" else "—"} · Quota: ${provider.observedQuotaRemaining} · Fallback: ${if (provider.fallbackEligible) "Yes" else "No"}",
                        style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = studioColors.accent
                    )

                    if (provider.lastError.isNotBlank()) {
                        Text(
                            text = "Last error: ${provider.lastError}",
                            style = MaterialTheme.typography.labelSmall,
                            color = studioColors.danger
                        )
                    }

                    if (testRes != null) {
                        Text(
                            text = testRes.message,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (testRes.success) studioColors.success else studioColors.danger
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { editingProvider = provider },
                            modifier = Modifier.testTag("configure_provider_${provider.id}")
                        ) {
                            Icon(Icons.Rounded.Tune, null, Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Configure")
                        }
                        OutlinedButton(
                            onClick = { onTestProvider(provider.id) },
                            enabled = !isTesting,
                            modifier = Modifier.testTag("test_provider_${provider.id}")
                        ) {
                            if (isTesting) {
                                CircularProgressIndicator(Modifier.size(15.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Rounded.Speed, null, Modifier.size(15.dp))
                            }
                            Spacer(Modifier.width(4.dp))
                            Text("Test")
                        }
                        if (provider.id != "firebase_ai_logic") {
                            IconButton(onClick = { deletingProvider = provider }) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "Delete provider",
                                    tint = studioColors.danger
                                )
                            }
                        }
                    }
                }
            }
        }

        // Security Audit Log
        if (auditLogs.isNotEmpty()) {
            item {
                Text(
                    text = "Security & Audit Log",
                    style = MaterialTheme.typography.titleMedium,
                    color = studioColors.textPrimary
                )
            }
            items(auditLogs.take(15), key = { it.id }) { log ->
                Surface(
                    color = studioColors.surfaceElevated,
                    border = BorderStroke(1.dp, studioColors.border),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                        Text(
                            text = "${log.action} · ${log.target}",
                            style = MaterialTheme.typography.labelMedium,
                            color = studioColors.accent
                        )
                        Text(
                            text = log.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = studioColors.textPrimary
                        )
                    }
                }
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }

    editingProvider?.let { prov ->
        ConfigureProviderDialog(
            provider = prov,
            onDismiss = { editingProvider = null },
            onSave = { updated, newKey ->
                onSaveProvider(updated, newKey)
                editingProvider = null
            },
            onClearKey = {
                onClearKey(prov.id)
                editingProvider = null
            }
        )
    }

    deletingProvider?.let { prov ->
        AlertDialog(
            onDismissRequest = { deletingProvider = null },
            title = { Text("Remove ${prov.name}?") },
            text = { Text("Remove this provider configuration and revoke its locally stored key?") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteProvider(prov.id)
                        deletingProvider = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = studioColors.danger)
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { deletingProvider = null }) { Text("Cancel") }
            }
        )
    }

    if (showAddDialog) {
        AddCustomProviderDialog(
            nextPriority = (providers.maxOfOrNull { it.priority } ?: 0) + 1,
            onDismiss = { showAddDialog = false },
            onAdd = { name, type, url, acct, model, key, prio, en, fb ->
                onAddCustomProvider(name, type, url, acct, model, key, prio, en, fb)
                showAddDialog = false
            }
        )
    }
}

@Composable
private fun StatTile(label: String, value: String, color: Color, modifier: Modifier) {
    val studioColors = LocalStudioColors.current
    Surface(
        modifier = modifier,
        color = studioColors.surfaceElevated,
        border = BorderStroke(1.dp, studioColors.border),
        shape = RoundedCornerShape(10.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = studioColors.textSecondary)
            Text(value, style = MaterialTheme.typography.titleMedium, color = color)
        }
    }
}

@Composable
private fun ConfigureProviderDialog(
    provider: ProviderConfig,
    onDismiss: () -> Unit,
    onSave: (ProviderConfig, String?) -> Unit,
    onClearKey: () -> Unit
) {
    val studioColors = LocalStudioColors.current
    var name by remember { mutableStateOf(provider.name) }
    var baseUrl by remember { mutableStateOf(provider.baseUrl) }
    var accountId by remember { mutableStateOf(provider.accountId) }
    var defaultModel by remember { mutableStateOf(provider.defaultModel) }
    var priorityStr by remember { mutableStateOf(provider.priority.toString()) }
    var apiKeyInput by remember { mutableStateOf("") }
    var fallbackEligible by remember { mutableStateOf(provider.fallbackEligible) }
    var enabled by remember { mutableStateOf(provider.enabled) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Configure ${provider.name}") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name") }, singleLine = true)
                if (provider.type != AiProviderType.FIREBASE_AI_LOGIC) {
                    OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("API Base URL (HTTPS)") }, singleLine = true)
                }
                if (provider.type.requiresAccountId) {
                    OutlinedTextField(value = accountId, onValueChange = { accountId = it }, label = { Text("Cloudflare Account ID") }, singleLine = true)
                }
                OutlinedTextField(value = defaultModel, onValueChange = { defaultModel = it }, label = { Text("Default Model ID") }, singleLine = true)
                if (provider.availableModels.isNotEmpty()) {
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        provider.availableModels.take(6).forEach { candidate ->
                            FilterChip(
                                selected = defaultModel == candidate,
                                onClick = { defaultModel = candidate },
                                label = { Text(candidate, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
                if (provider.type.requiresApiKey) {
                    OutlinedTextField(
                        value = apiKeyInput,
                        onValueChange = { apiKeyInput = it },
                        label = { Text(if (provider.hasStoredKey) "New API Key (blank keeps existing)" else "API Key") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.testTag("provider_api_key_input")
                    )
                }
                OutlinedTextField(value = priorityStr, onValueChange = { priorityStr = it }, label = { Text("Priority (1 = highest)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Enabled", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = enabled, onCheckedChange = { enabled = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    Text("Fallback Eligible", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = fallbackEligible, onCheckedChange = { fallbackEligible = it })
                }
                if (provider.type.requiresApiKey && provider.hasStoredKey) {
                    TextButton(onClick = onClearKey) {
                        Text("Revoke Stored Key", color = studioColors.danger)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val models = (listOf(defaultModel.trim()) + provider.availableModels).filter { it.isNotBlank() }.distinct()
                    onSave(
                        provider.copy(
                            name = name.trim().ifBlank { provider.name },
                            baseUrl = baseUrl.trim().ifBlank { provider.baseUrl },
                            accountId = accountId.trim(),
                            defaultModel = defaultModel.trim().ifBlank { provider.defaultModel },
                            availableModels = models,
                            priority = priorityStr.toIntOrNull()?.coerceIn(1, 99) ?: provider.priority,
                            enabled = enabled,
                            fallbackEligible = fallbackEligible
                        ),
                        apiKeyInput.takeIf { it.isNotBlank() }
                    )
                },
                modifier = Modifier.testTag("save_provider_button")
            ) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@Composable
private fun AddCustomProviderDialog(
    nextPriority: Int,
    onDismiss: () -> Unit,
    onAdd: (String, AiProviderType, String, String, String, String, Int, Boolean, Boolean) -> Unit
) {
    var selectedType by remember { mutableStateOf(AiProviderType.GROQ) }
    var name by remember { mutableStateOf(selectedType.displayName) }
    var baseUrl by remember { mutableStateOf(selectedType.defaultBaseUrl) }
    var accountId by remember { mutableStateOf("") }
    var defaultModel by remember { mutableStateOf(selectedType.defaultModels.firstOrNull().orEmpty()) }
    var apiKey by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add AI Provider") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    AiProviderType.entries.filter { it != AiProviderType.FIREBASE_AI_LOGIC }.forEach { t ->
                        FilterChip(
                            selected = selectedType == t,
                            onClick = {
                                selectedType = t
                                name = t.displayName
                                baseUrl = t.defaultBaseUrl
                                defaultModel = t.defaultModels.firstOrNull().orEmpty()
                            },
                            label = { Text(t.displayName) }
                        )
                    }
                }
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Provider Name") }, singleLine = true)
                OutlinedTextField(value = baseUrl, onValueChange = { baseUrl = it }, label = { Text("Base URL (HTTPS)") }, singleLine = true)
                if (selectedType.requiresAccountId) {
                    OutlinedTextField(value = accountId, onValueChange = { accountId = it }, label = { Text("Account ID") }, singleLine = true)
                }
                OutlinedTextField(value = defaultModel, onValueChange = { defaultModel = it }, label = { Text("Default Model") }, singleLine = true)
                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("API Key") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onAdd(name, selectedType, baseUrl, accountId, defaultModel, apiKey, nextPriority, true, true)
                },
                enabled = apiKey.isNotBlank() && defaultModel.isNotBlank()
            ) { Text("Add Provider") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
