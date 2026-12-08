package com.example.ai.gateway

import com.example.security.EncryptedKeyVault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException

/**
 * Adapter for OpenAI-compatible providers: Groq, OpenRouter, Cloudflare Workers AI,
 * NVIDIA NIM, and custom OpenAI-compatible endpoints.
 */
class OpenAiCompatibleAdapter : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun supports(type: AiProviderType): Boolean = when (type) {
        AiProviderType.GROQ,
        AiProviderType.OPENROUTER,
        AiProviderType.CLOUDFLARE_AI,
        AiProviderType.NVIDIA_NIM,
        AiProviderType.OPENAI_COMPATIBLE -> true
        else -> false
    }

    private fun resolveBaseUrl(config: ProviderConfig): String {
        val validated = EncryptedKeyVault.validateExternalHttpsUrl(config.baseUrl)
            .getOrElse { throw ProviderCallException(it.message ?: "Blocked endpoint URL", retryable = false) }
        return if (config.type == AiProviderType.CLOUDFLARE_AI && !validated.contains("/accounts/")) {
            val acct = config.accountId.trim()
            if (acct.isBlank()) throw ProviderCallException("Cloudflare Account ID is required", isAuthError = true)
            "$validated/accounts/$acct/ai/v1"
        } else {
            validated
        }
    }

    override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ProviderTestResult =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            if (apiKey.isNullOrBlank()) {
                return@withContext ProviderTestResult(false, 0L, message = "API key is missing")
            }
            try {
                val base = resolveBaseUrl(config)
                val discovered = if (config.type.supportsModelDiscovery) {
                    discoverModelsInternal(base, config, apiKey).getOrDefault(emptyList())
                } else {
                    emptyList()
                }
                val model = config.defaultModel.ifBlank { discovered.firstOrNull().orEmpty() }
                val testReq = AiRequest(
                    taskType = AiTaskType.SUMMARIZATION,
                    systemPrompt = "You are a connectivity probe.",
                    userPrompt = "Reply with OK.",
                    modelOverride = model,
                    maxTokens = 32,
                    temperature = 0.0
                )
                val response = generateCompletion(config, apiKey, testReq)
                val latency = System.currentTimeMillis() - started
                ProviderTestResult(
                    success = true,
                    latencyMs = latency,
                    discoveredModels = if (discovered.isNotEmpty()) discovered else config.availableModels,
                    quotaInfo = response.observedQuotaRemaining ?: "Verified",
                    message = "Connected (${response.modelUsed}) in ${latency}ms"
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val latency = System.currentTimeMillis() - started
                ProviderTestResult(
                    success = false,
                    latencyMs = latency,
                    message = e.message ?: "Connection failed"
                )
            }
        }

    override suspend fun discoverModels(config: ProviderConfig, apiKey: String?): Result<List<String>> =
        withContext(Dispatchers.IO) {
            if (apiKey.isNullOrBlank()) return@withContext Result.failure(IllegalStateException("API key missing"))
            val base = try {
                resolveBaseUrl(config)
            } catch (e: Exception) {
                return@withContext Result.failure(e)
            }
            discoverModelsInternal(base, config, apiKey)
        }

    private suspend fun discoverModelsInternal(base: String, config: ProviderConfig, apiKey: String): Result<List<String>> {
        return try {
            val reqBuilder = Request.Builder()
                .url("$base/models")
                .addHeader("Authorization", "Bearer $apiKey")
                .get()
            if (config.type == AiProviderType.OPENROUTER) {
                reqBuilder.addHeader("HTTP-Referer", "https://forgestudio.local")
                reqBuilder.addHeader("X-Title", "Forge Studio")
            }
            GatewayHttpClient.client.newCall(reqBuilder.build()).executeCancellable().use { resp ->
                if (!resp.isSuccessful) {
                    return Result.failure(IllegalStateException("HTTP ${resp.code} discovering models"))
                }
                val body = resp.body?.string().orEmpty()
                val root = JSONObject(body)
                val data = root.optJSONArray("data") ?: JSONArray()
                val models = buildList {
                    for (i in 0 until data.length()) {
                        val id = data.optJSONObject(i)?.optString("id").orEmpty()
                        if (id.isNotBlank()) add(id)
                    }
                }.distinct().take(60)
                if (models.isEmpty()) Result.failure(IllegalStateException("No models returned"))
                else Result.success(models)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    override suspend fun generateCompletion(
        config: ProviderConfig,
        apiKey: String?,
        request: AiRequest
    ): AiResponse = withContext(Dispatchers.IO) {
        if (apiKey.isNullOrBlank()) {
            throw ProviderCallException("${config.name} API key is not configured", isAuthError = true)
        }
        val base = resolveBaseUrl(config)
        val model = request.modelOverride?.takeIf { it.isNotBlank() } ?: config.defaultModel

        try {
            executeChatCall(base, config, apiKey, model, request, includeJsonFormat = request.expectJson && config.type != AiProviderType.CLOUDFLARE_AI)
        } catch (e: ProviderCallException) {
            if (e.statusCode == 400 && request.expectJson && e.message.orEmpty().contains("response_format", ignoreCase = true)) {
                executeChatCall(base, config, apiKey, model, request, includeJsonFormat = false)
            } else {
                throw e
            }
        }
    }

    private suspend fun executeChatCall(
        base: String,
        config: ProviderConfig,
        apiKey: String,
        model: String,
        request: AiRequest,
        includeJsonFormat: Boolean
    ): AiResponse {
        val started = System.currentTimeMillis()
        val messages = JSONArray().apply {
            if (request.systemPrompt.isNotBlank()) {
                put(JSONObject().apply {
                    put("role", "system")
                    put("content", request.systemPrompt)
                })
            }
            put(JSONObject().apply {
                put("role", "user")
                put("content", request.userPrompt)
            })
        }

        val payload = JSONObject().apply {
            put("model", model)
            put("messages", messages)
            put("temperature", request.temperature)
            put("max_tokens", request.maxTokens)
            if (includeJsonFormat) {
                put("response_format", JSONObject().apply { put("type", "json_object") })
            }
        }

        val httpRequest = Request.Builder()
            .url("$base/chat/completions")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .apply {
                if (config.type == AiProviderType.OPENROUTER) {
                    addHeader("HTTP-Referer", "https://forgestudio.local")
                    addHeader("X-Title", "Forge Studio")
                }
            }
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            GatewayHttpClient.client.newCall(httpRequest).executeCancellable().use { resp ->
                val latency = System.currentTimeMillis() - started
                val remainingReq = resp.header("x-ratelimit-remaining-requests")
                    ?: resp.header("x-ratelimit-remaining-tokens")
                val resetHeader = resp.header("x-ratelimit-reset-requests")
                    ?: resp.header("retry-after")
                val retryAfterSec = resp.header("retry-after")?.toLongOrNull()
                val bodyStr = resp.body?.string().orEmpty()

                if (!resp.isSuccessful) {
                    val code = resp.code
                    val retryable = code == 429 || code in 500..599
                    val authErr = code == 401 || code == 403
                    val errMsg = extractErrorMessage(bodyStr).ifBlank { "HTTP $code from ${config.name}" }
                    throw ProviderCallException(
                        message = errMsg,
                        statusCode = code,
                        retryable = retryable,
                        retryAfterSeconds = retryAfterSec,
                        isAuthError = authErr,
                        quotaInfo = remainingReq
                    )
                }

                val json = JSONObject(bodyStr)
                val choices = json.optJSONArray("choices")
                val content = choices?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    .orEmpty()
                if (content.isBlank()) {
                    throw ProviderCallException("${config.name} returned an empty completion", retryable = true)
                }
                val usage = json.optJSONObject("usage")
                return AiResponse(
                    text = content,
                    providerId = config.id,
                    providerName = config.name,
                    modelUsed = json.optString("model").ifBlank { model },
                    latencyMs = latency,
                    promptTokens = usage?.optInt("prompt_tokens") ?: 0,
                    completionTokens = usage?.optInt("completion_tokens") ?: 0,
                    observedQuotaRemaining = remainingReq?.let { "Remaining: $it" },
                    observedRateLimitReset = resetHeader
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderCallException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ProviderCallException("${config.name} timed out", statusCode = 504, retryable = true, cause = e)
        } catch (e: IOException) {
            throw ProviderCallException("${config.name} network failure: ${e.message}", retryable = true, cause = e)
        }
    }

    private fun extractErrorMessage(body: String): String {
        return try {
            val obj = JSONObject(body)
            obj.optJSONObject("error")?.optString("message")
                ?: obj.optString("message")
        } catch (_: Exception) {
            body.take(240)
        }
    }
}
