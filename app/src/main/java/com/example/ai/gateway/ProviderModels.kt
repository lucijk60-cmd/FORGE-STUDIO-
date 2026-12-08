package com.example.ai.gateway

enum class AiProviderType(
    val displayName: String,
    val defaultBaseUrl: String,
    val requiresApiKey: Boolean,
    val requiresAccountId: Boolean = false,
    val supportsModelDiscovery: Boolean = true,
    val defaultModels: List<String> = emptyList(),
    val isLowCostTier: Boolean = false,
    val defaultContextWindow: Int = 128_000
) {
    FIREBASE_AI_LOGIC(
        displayName = "Gemini (Built-in AI Logic)",
        defaultBaseUrl = "firebase://ai-logic",
        requiresApiKey = false,
        supportsModelDiscovery = false,
        defaultModels = listOf("gemini-4-hydrogen", "gemini-3.5-flash-lite", "gemini-3.8-flash", "gemini-4-argon"),
        isLowCostTier = true,
        defaultContextWindow = 1_000_000
    ),
    GEMINI_REST(
        displayName = "Google Gemini API (Key)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta",
        requiresApiKey = true,
        supportsModelDiscovery = true,
        defaultModels = listOf("gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash"),
        isLowCostTier = true,
        defaultContextWindow = 1_000_000
    ),
    GROQ(
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        requiresApiKey = true,
        supportsModelDiscovery = true,
        defaultModels = listOf("llama-3.3-70b-versatile", "llama-3.1-8b-instant", "qwen-qwq-32b"),
        isLowCostTier = true,
        defaultContextWindow = 131_072
    ),
    OPENROUTER(
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        requiresApiKey = true,
        supportsModelDiscovery = true,
        defaultModels = listOf(
            "meta-llama/llama-3.3-70b-instruct:free",
            "qwen/qwen-2.5-coder-32b-instruct",
            "anthropic/claude-3.5-sonnet"
        ),
        isLowCostTier = true,
        defaultContextWindow = 128_000
    ),
    CLOUDFLARE_AI(
        displayName = "Cloudflare Workers AI",
        defaultBaseUrl = "https://api.cloudflare.com/client/v4",
        requiresApiKey = true,
        requiresAccountId = true,
        supportsModelDiscovery = false,
        defaultModels = listOf(
            "@cf/meta/llama-3.3-70b-instruct-fp8-fast",
            "@cf/qwen/qwen2.5-coder-32b-instruct"
        ),
        isLowCostTier = true,
        defaultContextWindow = 32_768
    ),
    NVIDIA_NIM(
        displayName = "NVIDIA NIM",
        defaultBaseUrl = "https://integrate.api.nvidia.com/v1",
        requiresApiKey = true,
        supportsModelDiscovery = true,
        defaultModels = listOf(
            "meta/llama-3.1-70b-instruct",
            "qwen/qwen2.5-coder-32b-instruct",
            "deepseek-ai/deepseek-r1"
        ),
        isLowCostTier = true,
        defaultContextWindow = 128_000
    ),
    COHERE(
        displayName = "Cohere",
        defaultBaseUrl = "https://api.cohere.com",
        requiresApiKey = true,
        supportsModelDiscovery = true,
        defaultModels = listOf("command-r-plus-08-2024", "command-r-08-2024", "command-a-03-2025"),
        isLowCostTier = false,
        defaultContextWindow = 128_000
    ),
    OPENAI_COMPATIBLE(
        displayName = "OpenAI-Compatible",
        defaultBaseUrl = "https://api.openai.com/v1",
        requiresApiKey = true,
        supportsModelDiscovery = true,
        defaultModels = listOf("gpt-4o-mini", "gpt-4o"),
        isLowCostTier = false,
        defaultContextWindow = 128_000
    );

    companion object {
        fun fromRaw(raw: String?): AiProviderType =
            entries.firstOrNull { it.name == raw } ?: OPENAI_COMPATIBLE
    }
}

enum class AiTaskType(val label: String) {
    PLANNING("Planning"),
    ARCHITECTURE("Architecture"),
    CODING("Coding"),
    UI_DESIGN("UI/UX Design"),
    DEBUGGING("Debugging"),
    REVIEW("Security & QA Review"),
    SUMMARIZATION("Summarization")
}

data class ProviderConfig(
    val id: String,
    val name: String,
    val type: AiProviderType,
    val baseUrl: String,
    val accountId: String = "",
    val defaultModel: String,
    val availableModels: List<String>,
    val enabled: Boolean = false,
    val fallbackEligible: Boolean = true,
    val priority: Int = 5,
    val isLowCost: Boolean = type.isLowCostTier,
    val contextWindowTokens: Int = type.defaultContextWindow,
    val hasStoredKey: Boolean = false,
    val maskedKey: String = "",
    val lastLatencyMs: Long = 0L,
    val observedQuotaRemaining: String = "Unknown",
    val observedRateLimitReset: String = "",
    val cooldownUntilMs: Long = 0L,
    val lastError: String = "",
    val requestCount: Long = 0L,
    val errorCount: Long = 0L
) {
    fun isReadyToUse(nowMs: Long = System.currentTimeMillis()): Boolean {
        if (!enabled) return false
        if (type.requiresApiKey && !hasStoredKey) return false
        if (type.requiresAccountId && accountId.isBlank()) return false
        if (cooldownUntilMs > nowMs) return false
        return true
    }

    fun statusLabel(nowMs: Long = System.currentTimeMillis()): String = when {
        !enabled -> "Disabled"
        type.requiresApiKey && !hasStoredKey -> "Key Missing"
        type.requiresAccountId && accountId.isBlank() -> "Account ID Missing"
        cooldownUntilMs > nowMs -> "Cooldown (${((cooldownUntilMs - nowMs) / 1000).coerceAtLeast(1)}s)"
        lastError.isNotBlank() && errorCount > 0 && lastLatencyMs == 0L -> "Degraded"
        else -> "Ready"
    }
}

data class AiRequest(
    val taskType: AiTaskType,
    val systemPrompt: String,
    val userPrompt: String,
    val modelOverride: String? = null,
    val expectJson: Boolean = false,
    val maxTokens: Int = 4096,
    val temperature: Double = 0.25
)

data class AiResponse(
    val text: String,
    val providerId: String,
    val providerName: String,
    val modelUsed: String,
    val latencyMs: Long,
    val promptTokens: Int = 0,
    val completionTokens: Int = 0,
    val observedQuotaRemaining: String? = null,
    val observedRateLimitReset: String? = null
)

data class ProviderTestResult(
    val success: Boolean,
    val latencyMs: Long,
    val discoveredModels: List<String> = emptyList(),
    val quotaInfo: String = "",
    val message: String
)

class ProviderCallException(
    message: String,
    val statusCode: Int? = null,
    val retryable: Boolean = false,
    val retryAfterSeconds: Long? = null,
    val isAuthError: Boolean = false,
    val quotaInfo: String? = null,
    cause: Throwable? = null
) : Exception(message, cause)
