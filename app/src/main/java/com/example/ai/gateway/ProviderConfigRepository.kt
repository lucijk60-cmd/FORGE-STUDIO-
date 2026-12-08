package com.example.ai.gateway

import android.content.Context
import com.example.security.EncryptedKeyVault
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

class ProviderConfigRepository(
    context: Context,
    private val userId: String,
    private val vault: EncryptedKeyVault = EncryptedKeyVault(context),
    private val adapters: List<ProviderAdapter> = listOf(
        FirebaseAiLogicAdapter(),
        GeminiRestAdapter(),
        OpenAiCompatibleAdapter(),
        CohereAdapter()
    )
) {
    private val configDir = File(context.applicationContext.filesDir, "vault").apply { mkdirs() }
    private val safeUser = userId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
    private val configFile = File(configDir, "providers_$safeUser.json")
    private val runnerFile = File(configDir, "build_runner_$safeUser.json")

    private val _providers = MutableStateFlow<List<ProviderConfig>>(emptyList())
    val providers: StateFlow<List<ProviderConfig>> = _providers.asStateFlow()

    private val _remoteRunnerUrl = MutableStateFlow("")
    val remoteRunnerUrl: StateFlow<String> = _remoteRunnerUrl.asStateFlow()

    init {
        loadProviders()
        loadRunnerConfig()
    }

    private fun secretKeyFor(providerId: String) = "${safeUser}_prov_$providerId"
    private fun runnerSecretKey() = "${safeUser}_runner_token"

    fun adapterFor(type: AiProviderType): ProviderAdapter =
        adapters.first { it.supports(type) }

    fun getApiKey(providerId: String): String? = vault.getSecret(secretKeyFor(providerId))

    fun getAllStoredSecrets(): List<String> {
        val list = _providers.value.mapNotNull { getApiKey(it.id) }.toMutableList()
        vault.getSecret(runnerSecretKey())?.let { list.add(it) }
        return list
    }

    fun getRemoteRunnerToken(): String? = vault.getSecret(runnerSecretKey())

    fun saveRemoteRunnerConfig(url: String, token: String?) {
        val cleanUrl = url.trim().trimEnd('/')
        val json = JSONObject().apply { put("url", cleanUrl) }
        runnerFile.writeText(json.toString(), Charsets.UTF_8)
        if (!token.isNullOrBlank()) {
            vault.saveSecret(runnerSecretKey(), token.trim())
        }
        _remoteRunnerUrl.value = cleanUrl
    }

    fun hasRemoteRunnerToken(): Boolean = vault.hasSecret(runnerSecretKey())

    private fun loadRunnerConfig() {
        if (!runnerFile.exists()) return
        try {
            val json = JSONObject(runnerFile.readText(Charsets.UTF_8))
            _remoteRunnerUrl.value = json.optString("url")
        } catch (_: Exception) {
        }
    }

    private fun loadProviders() {
        val loaded = if (configFile.exists()) {
            parseConfigs(configFile.readText(Charsets.UTF_8))
        } else {
            defaultSeedProviders().also { saveConfigs(it) }
        }
        _providers.value = refreshSecretMasks(loaded).sortedBy { it.priority }
    }

    private fun refreshSecretMasks(list: List<ProviderConfig>): List<ProviderConfig> = list.map { p ->
        val hasKey = !p.type.requiresApiKey || vault.hasSecret(secretKeyFor(p.id))
        val masked = if (p.type.requiresApiKey) vault.getMaskedSecret(secretKeyFor(p.id)) else "App Check Attestation"
        p.copy(hasStoredKey = hasKey, maskedKey = masked)
    }

    fun saveProvider(config: ProviderConfig, newApiKey: String?) {
        if (!newApiKey.isNullOrBlank()) {
            vault.saveSecret(secretKeyFor(config.id), newApiKey)
        }
        val current = _providers.value.toMutableList()
        val idx = current.indexOfFirst { it.id == config.id }
        val updated = if (idx >= 0) {
            current[idx] = config
            current
        } else {
            current.add(config)
            current
        }
        val refreshed = refreshSecretMasks(updated).sortedBy { it.priority }
        _providers.value = refreshed
        saveConfigs(refreshed)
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
    ): ProviderConfig {
        val id = "prov_${type.name.lowercase()}_${UUID.randomUUID().toString().take(6)}"
        val models = (listOf(defaultModel) + type.defaultModels).filter { it.isNotBlank() }.distinct()
        val config = ProviderConfig(
            id = id,
            name = name.trim().ifBlank { type.displayName },
            type = type,
            baseUrl = baseUrl.trim().ifBlank { type.defaultBaseUrl },
            accountId = accountId.trim(),
            defaultModel = defaultModel.trim().ifBlank { type.defaultModels.firstOrNull().orEmpty() },
            availableModels = models,
            enabled = enabled,
            fallbackEligible = fallbackEligible,
            priority = priority
        )
        saveProvider(config, apiKey)
        return _providers.value.first { it.id == id }
    }

    fun toggleProvider(providerId: String, enabled: Boolean) {
        val updated = _providers.value.map {
            if (it.id == providerId) it.copy(enabled = enabled, cooldownUntilMs = 0L) else it
        }
        _providers.value = updated
        saveConfigs(updated)
    }

    fun deleteProvider(providerId: String) {
        if (providerId == "firebase_ai_logic") return
        vault.deleteSecret(secretKeyFor(providerId))
        val updated = _providers.value.filterNot { it.id == providerId }
        _providers.value = updated
        saveConfigs(updated)
    }

    fun clearApiKey(providerId: String) {
        vault.deleteSecret(secretKeyFor(providerId))
        val updated = refreshSecretMasks(_providers.value.map {
            if (it.id == providerId) it.copy(enabled = false) else it
        })
        _providers.value = updated
        saveConfigs(updated)
    }

    suspend fun testProviderConnection(providerId: String): ProviderTestResult {
        val config = _providers.value.firstOrNull { it.id == providerId }
            ?: return ProviderTestResult(false, 0L, message = "Provider not found")
        val apiKey = getApiKey(providerId)
        val result = adapterFor(config.type).testConnection(config, apiKey)
        val updated = _providers.value.map { p ->
            if (p.id == providerId) {
                p.copy(
                    lastLatencyMs = if (result.success) result.latencyMs else p.lastLatencyMs,
                    availableModels = if (result.discoveredModels.isNotEmpty()) result.discoveredModels else p.availableModels,
                    observedQuotaRemaining = result.quotaInfo.ifBlank { p.observedQuotaRemaining },
                    lastError = if (result.success) "" else result.message,
                    cooldownUntilMs = if (result.success) 0L else p.cooldownUntilMs
                )
            } else p
        }
        _providers.value = updated
        saveConfigs(updated)
        return result
    }

    fun recordTelemetry(
        providerId: String,
        success: Boolean,
        latencyMs: Long,
        quotaRemaining: String? = null,
        rateReset: String? = null,
        errorMsg: String? = null,
        cooldownUntilMs: Long = 0L
    ) {
        val updated = _providers.value.map { p ->
            if (p.id != providerId) p
            else {
                val newLatency = if (success && latencyMs > 0) {
                    if (p.lastLatencyMs == 0L) latencyMs else (p.lastLatencyMs * 2 + latencyMs) / 3
                } else p.lastLatencyMs
                p.copy(
                    lastLatencyMs = newLatency,
                    requestCount = p.requestCount + 1,
                    errorCount = if (success) p.errorCount else p.errorCount + 1,
                    observedQuotaRemaining = quotaRemaining ?: p.observedQuotaRemaining,
                    observedRateLimitReset = rateReset ?: p.observedRateLimitReset,
                    lastError = if (success) "" else (errorMsg ?: p.lastError),
                    cooldownUntilMs = if (success) 0L else maxOf(p.cooldownUntilMs, cooldownUntilMs)
                )
            }
        }
        _providers.value = updated
        saveConfigs(updated)
    }

    private fun saveConfigs(list: List<ProviderConfig>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(JSONObject().apply {
                put("id", p.id)
                put("name", p.name)
                put("type", p.type.name)
                put("baseUrl", p.baseUrl)
                put("accountId", p.accountId)
                put("defaultModel", p.defaultModel)
                put("availableModels", JSONArray(p.availableModels))
                put("enabled", p.enabled)
                put("fallbackEligible", p.fallbackEligible)
                put("priority", p.priority)
                put("isLowCost", p.isLowCost)
                put("contextWindowTokens", p.contextWindowTokens)
                put("lastLatencyMs", p.lastLatencyMs)
                put("observedQuotaRemaining", p.observedQuotaRemaining)
                put("observedRateLimitReset", p.observedRateLimitReset)
                put("cooldownUntilMs", p.cooldownUntilMs)
                put("lastError", p.lastError)
                put("requestCount", p.requestCount)
                put("errorCount", p.errorCount)
            })
        }
        configFile.writeText(arr.toString(), Charsets.UTF_8)
    }

    private fun parseConfigs(raw: String): List<ProviderConfig> {
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val type = AiProviderType.fromRaw(o.optString("type"))
                    val modelsArr = o.optJSONArray("availableModels")
                    val models = if (modelsArr != null) {
                        (0 until modelsArr.length()).mapNotNull { modelsArr.optString(it).takeIf { s -> s.isNotBlank() } }
                    } else type.defaultModels
                    add(
                        ProviderConfig(
                            id = o.optString("id"),
                            name = o.optString("name"),
                            type = type,
                            baseUrl = o.optString("baseUrl").ifBlank { type.defaultBaseUrl },
                            accountId = o.optString("accountId"),
                            defaultModel = o.optString("defaultModel"),
                            availableModels = models.ifEmpty { type.defaultModels },
                            enabled = o.optBoolean("enabled", false),
                            fallbackEligible = o.optBoolean("fallbackEligible", true),
                            priority = o.optInt("priority", 5),
                            isLowCost = o.optBoolean("isLowCost", type.isLowCostTier),
                            contextWindowTokens = o.optInt("contextWindowTokens", type.defaultContextWindow),
                            lastLatencyMs = o.optLong("lastLatencyMs", 0L),
                            observedQuotaRemaining = o.optString("observedQuotaRemaining").ifBlank { "Unknown" },
                            observedRateLimitReset = o.optString("observedRateLimitReset"),
                            cooldownUntilMs = o.optLong("cooldownUntilMs", 0L),
                            lastError = o.optString("lastError"),
                            requestCount = o.optLong("requestCount", 0L),
                            errorCount = o.optLong("errorCount", 0L)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            defaultSeedProviders()
        }
    }

    private fun defaultSeedProviders(): List<ProviderConfig> = listOf(
        ProviderConfig(
            id = "firebase_ai_logic",
            name = "Gemini (Built-in AI Logic)",
            type = AiProviderType.FIREBASE_AI_LOGIC,
            baseUrl = AiProviderType.FIREBASE_AI_LOGIC.defaultBaseUrl,
            defaultModel = "gemini-4-hydrogen",
            availableModels = AiProviderType.FIREBASE_AI_LOGIC.defaultModels,
            enabled = true,
            fallbackEligible = true,
            priority = 1,
            isLowCost = true,
            contextWindowTokens = 1_000_000,
            observedQuotaRemaining = "App Check Managed"
        ),
        ProviderConfig(
            id = "groq_default",
            name = "Groq Cloud",
            type = AiProviderType.GROQ,
            baseUrl = AiProviderType.GROQ.defaultBaseUrl,
            defaultModel = "llama-3.3-70b-versatile",
            availableModels = AiProviderType.GROQ.defaultModels,
            enabled = false,
            fallbackEligible = true,
            priority = 2,
            isLowCost = true,
            contextWindowTokens = 131_072
        ),
        ProviderConfig(
            id = "openrouter_default",
            name = "OpenRouter",
            type = AiProviderType.OPENROUTER,
            baseUrl = AiProviderType.OPENROUTER.defaultBaseUrl,
            defaultModel = "meta-llama/llama-3.3-70b-instruct:free",
            availableModels = AiProviderType.OPENROUTER.defaultModels,
            enabled = false,
            fallbackEligible = true,
            priority = 3,
            isLowCost = true,
            contextWindowTokens = 128_000
        ),
        ProviderConfig(
            id = "gemini_rest_byok",
            name = "Google Gemini API (Custom Key)",
            type = AiProviderType.GEMINI_REST,
            baseUrl = AiProviderType.GEMINI_REST.defaultBaseUrl,
            defaultModel = "gemini-2.5-flash",
            availableModels = AiProviderType.GEMINI_REST.defaultModels,
            enabled = false,
            fallbackEligible = true,
            priority = 4,
            isLowCost = true,
            contextWindowTokens = 1_000_000
        ),
        ProviderConfig(
            id = "nvidia_nim_default",
            name = "NVIDIA NIM",
            type = AiProviderType.NVIDIA_NIM,
            baseUrl = AiProviderType.NVIDIA_NIM.defaultBaseUrl,
            defaultModel = "qwen/qwen2.5-coder-32b-instruct",
            availableModels = AiProviderType.NVIDIA_NIM.defaultModels,
            enabled = false,
            fallbackEligible = true,
            priority = 5,
            isLowCost = true,
            contextWindowTokens = 128_000
        ),
        ProviderConfig(
            id = "cloudflare_ai_default",
            name = "Cloudflare Workers AI",
            type = AiProviderType.CLOUDFLARE_AI,
            baseUrl = AiProviderType.CLOUDFLARE_AI.defaultBaseUrl,
            defaultModel = "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
            availableModels = AiProviderType.CLOUDFLARE_AI.defaultModels,
            enabled = false,
            fallbackEligible = true,
            priority = 6,
            isLowCost = true,
            contextWindowTokens = 32_768
        ),
        ProviderConfig(
            id = "cohere_default",
            name = "Cohere",
            type = AiProviderType.COHERE,
            baseUrl = AiProviderType.COHERE.defaultBaseUrl,
            defaultModel = "command-r-plus-08-2024",
            availableModels = AiProviderType.COHERE.defaultModels,
            enabled = false,
            fallbackEligible = true,
            priority = 7,
            isLowCost = false,
            contextWindowTokens = 128_000
        )
    )
}
