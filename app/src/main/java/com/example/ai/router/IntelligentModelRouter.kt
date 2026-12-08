package com.example.ai.router

import com.example.ai.gateway.AiProviderType
import com.example.ai.gateway.AiRequest
import com.example.ai.gateway.AiResponse
import com.example.ai.gateway.AiTaskType
import com.example.ai.gateway.ProviderCallException
import com.example.ai.gateway.ProviderConfig
import com.example.ai.gateway.ProviderConfigRepository
import com.example.data.model.RoutingMode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.min
import kotlin.math.pow

data class RoutingDecision(
    val selectedProvider: ProviderConfig,
    val selectedModel: String,
    val reason: String,
    val candidateOrder: List<String>
)

data class RoutedExecutionResult(
    val response: AiResponse,
    val decision: RoutingDecision,
    val failoverOccurred: Boolean,
    val attemptedProviders: List<String>,
    val handoffNote: String? = null
)

class IntelligentModelRouter(
    private val providerRepo: ProviderConfigRepository
) {
    /**
     * Computes ranked candidate providers for a given task and routing policy.
     */
    fun planRoute(
        taskType: AiTaskType,
        routingMode: RoutingMode,
        preferredProviderId: String?,
        preferredModel: String?
    ): List<RoutingDecision> {
        val now = System.currentTimeMillis()
        val allProviders = providerRepo.providers.value
        val ready = allProviders.filter { it.isReadyToUse(now) }

        if (routingMode == RoutingMode.MANUAL && !preferredProviderId.isNullOrBlank()) {
            val manual = ready.firstOrNull { it.id == preferredProviderId }
            val fallbacks = if (manual != null) {
                ready.filter { it.id != manual.id && it.fallbackEligible }.sortedBy { scoreProvider(it, taskType) }
            } else {
                ready.sortedBy { scoreProvider(it, taskType) }
            }
            val ordered = listOfNotNull(manual) + fallbacks
            val names = ordered.map { it.name }
            return ordered.mapIndexed { idx, p ->
                val model = if (idx == 0 && !preferredModel.isNullOrBlank() && p.availableModels.contains(preferredModel)) {
                    preferredModel
                } else {
                    pickBestModelForTask(p, taskType)
                }
                RoutingDecision(
                    selectedProvider = p,
                    selectedModel = model,
                    reason = if (idx == 0 && manual != null) "Manual selection ($model)" else "Manual fallback to ${p.name}",
                    candidateOrder = names
                )
            }
        }

        val scored = ready.sortedBy { scoreProvider(it, taskType) }
        val names = scored.map { it.name }
        return scored.map { p ->
            val model = pickBestModelForTask(p, taskType)
            RoutingDecision(
                selectedProvider = p,
                selectedModel = model,
                reason = "Auto-routed for ${taskType.label}: priority=${p.priority}, lowCost=${p.isLowCost}, latency=${p.lastLatencyMs}ms",
                candidateOrder = names
            )
        }
    }

    /**
     * Lower score = higher preference.
     */
    internal fun scoreProvider(p: ProviderConfig, taskType: AiTaskType): Double {
        var score = p.priority * 10.0
        if (p.isLowCost) score -= 8.0
        if (p.lastLatencyMs > 0L) {
            score += min(p.lastLatencyMs / 400.0, 15.0)
        }
        val errorRate = if (p.requestCount > 0) p.errorCount.toDouble() / p.requestCount else 0.0
        score += errorRate * 25.0

        // Task affinity bonuses
        when (taskType) {
            AiTaskType.PLANNING, AiTaskType.ARCHITECTURE, AiTaskType.REVIEW -> {
                if (p.contextWindowTokens >= 128_000) score -= 5.0
                if (p.type == AiProviderType.FIREBASE_AI_LOGIC || p.type == AiProviderType.GEMINI_REST) score -= 4.0
            }
            AiTaskType.CODING, AiTaskType.DEBUGGING -> {
                if (p.availableModels.any { it.contains("coder", true) || it.contains("hydrogen", true) || it.contains("sonnet", true) || it.contains("70b", true) }) {
                    score -= 6.0
                }
            }
            AiTaskType.SUMMARIZATION, AiTaskType.UI_DESIGN -> {
                if (p.type == AiProviderType.GROQ || p.type == AiProviderType.FIREBASE_AI_LOGIC) score -= 4.0
            }
        }
        return score
    }

    private fun pickBestModelForTask(provider: ProviderConfig, taskType: AiTaskType): String {
        val models = provider.availableModels
        if (provider.type == AiProviderType.FIREBASE_AI_LOGIC) {
            return when (taskType) {
                AiTaskType.SUMMARIZATION -> models.firstOrNull { it.contains("flash-lite") } ?: provider.defaultModel
                else -> models.firstOrNull { it.contains("hydrogen") } ?: provider.defaultModel
            }
        }
        if (taskType == AiTaskType.CODING || taskType == AiTaskType.DEBUGGING) {
            models.firstOrNull { it.contains("coder", true) }?.let { return it }
        }
        return provider.defaultModel.ifBlank { models.firstOrNull().orEmpty() }
    }

    /**
     * Executes an AI request with bounded retries, exponential backoff, Retry-After support,
     * and automatic multi-provider failover with structured project memory handoff.
     */
    suspend fun executeWithFailover(
        taskType: AiTaskType,
        routingMode: RoutingMode,
        preferredProviderId: String?,
        preferredModel: String?,
        request: AiRequest,
        buildHandoffPrompt: ((failedProvider: String, failureReason: String, nextProvider: String) -> String)? = null,
        onRoutingEvent: (suspend (level: String, message: String, providerId: String, model: String) -> Unit)? = null
    ): Result<RoutedExecutionResult> {
        val candidates = planRoute(taskType, routingMode, preferredProviderId, preferredModel)
        if (candidates.isEmpty()) {
            return Result.failure(
                IllegalStateException("No enabled AI providers are ready. Enable or configure a provider in Provider Settings.")
            )
        }

        val attempted = mutableListOf<String>()
        var lastError: Throwable? = null
        var currentRequest = request
        var handoffNote: String? = null

        val maxProviders = min(candidates.size, 4)
        for (idx in 0 until maxProviders) {
            val decision = candidates[idx]
            val provider = decision.selectedProvider
            val adapter = providerRepo.adapterFor(provider.type)
            val apiKey = providerRepo.getApiKey(provider.id)
            attempted.add("${provider.name} (${decision.selectedModel})")

            onRoutingEvent?.invoke(
                "INFO",
                "Routing ${taskType.label} -> ${provider.name} [${decision.selectedModel}]",
                provider.id,
                decision.selectedModel
            )

            // Up to 2 attempts on the same provider only for short transient network/429 glitches
            var providerSucceeded: AiResponse? = null
            var providerFailure: ProviderCallException? = null

            for (attempt in 0..1) {
                try {
                    val response = adapter.generateCompletion(
                        config = provider,
                        apiKey = apiKey,
                        request = currentRequest.copy(modelOverride = decision.selectedModel)
                    )
                    providerRepo.recordTelemetry(
                        providerId = provider.id,
                        success = true,
                        latencyMs = response.latencyMs,
                        quotaRemaining = response.observedQuotaRemaining,
                        rateReset = response.observedRateLimitReset
                    )
                    providerSucceeded = response
                    break
                } catch (e: CancellationException) {
                    throw e
                } catch (e: ProviderCallException) {
                    providerFailure = e
                    val backoffMs = computeBackoffMs(attempt, e.retryAfterSeconds)
                    val cooldownUntil = if (e.statusCode == 429 || e.statusCode in 500..599) {
                        System.currentTimeMillis() + ((e.retryAfterSeconds ?: 20L).coerceIn(5L, 120L) * 1000L)
                    } else 0L

                    providerRepo.recordTelemetry(
                        providerId = provider.id,
                        success = false,
                        latencyMs = 0L,
                        quotaRemaining = e.quotaInfo,
                        errorMsg = e.message,
                        cooldownUntilMs = cooldownUntil
                    )

                    if (e.isAuthError || !e.retryable || attempt == 1 || (e.retryAfterSeconds ?: 0L) > 8L) {
                        break
                    }
                    onRoutingEvent?.invoke(
                        "WARN",
                        "${provider.name} transient failure (${e.statusCode ?: "ERR"}): retrying in ${backoffMs}ms",
                        provider.id,
                        decision.selectedModel
                    )
                    delay(backoffMs)
                } catch (e: Exception) {
                    providerFailure = ProviderCallException(e.message ?: "Unexpected error", cause = e)
                    providerRepo.recordTelemetry(provider.id, success = false, latencyMs = 0L, errorMsg = e.message)
                    break
                }
            }

            if (providerSucceeded != null) {
                return Result.success(
                    RoutedExecutionResult(
                        response = providerSucceeded,
                        decision = decision,
                        failoverOccurred = idx > 0,
                        attemptedProviders = attempted,
                        handoffNote = handoffNote
                    )
                )
            }

            lastError = providerFailure
            val nextCandidate = candidates.getOrNull(idx + 1)
            if (nextCandidate != null && idx + 1 < maxProviders) {
                val reason = providerFailure?.message ?: "Provider unavailable"
                onRoutingEvent?.invoke(
                    "WARN",
                    "Failover triggered: ${provider.name} failed ($reason). Handing off to ${nextCandidate.selectedProvider.name}.",
                    provider.id,
                    decision.selectedModel
                )
                if (buildHandoffPrompt != null) {
                    val handoffContext = buildHandoffPrompt(provider.name, reason, nextCandidate.selectedProvider.name)
                    handoffNote = "Handoff from ${provider.name} to ${nextCandidate.selectedProvider.name} due to: $reason"
                    currentRequest = request.copy(
                        userPrompt = "$handoffContext\n\n---\nORIGINAL TASK:\n${request.userPrompt}"
                    )
                }
            }
        }

        return Result.failure(
            lastError ?: IllegalStateException("All configured providers failed: ${attempted.joinToString(", ")}")
        )
    }

    private fun computeBackoffMs(attempt: Int, retryAfterSeconds: Long?): Long {
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            return (retryAfterSeconds * 1000L).coerceAtMost(8_000L)
        }
        return (800.0 * 2.0.pow(attempt)).toLong().coerceAtMost(5_000L)
    }
}
