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

class CohereAdapter : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun supports(type: AiProviderType): Boolean = type == AiProviderType.COHERE

    override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ProviderTestResult =
        withContext(Dispatchers.IO) {
            val started = System.currentTimeMillis()
            if (apiKey.isNullOrBlank()) {
                return@withContext ProviderTestResult(false, 0L, message = "API key is missing")
            }
            try {
                val models = discoverModels(config, apiKey).getOrDefault(emptyList())
                val probe = generateCompletion(
                    config,
                    apiKey,
                    AiRequest(
                        taskType = AiTaskType.SUMMARIZATION,
                        systemPrompt = "Probe",
                        userPrompt = "Reply with OK.",
                        modelOverride = models.firstOrNull() ?: config.defaultModel,
                        maxTokens = 32,
                        temperature = 0.0
                    )
                )
                val latency = System.currentTimeMillis() - started
                ProviderTestResult(
                    success = true,
                    latencyMs = latency,
                    discoveredModels = if (models.isNotEmpty()) models else config.availableModels,
                    quotaInfo = probe.observedQuotaRemaining ?: "Verified",
                    message = "Connected (${probe.modelUsed}) in ${latency}ms"
                )
            } catch (e: Exception) {
                ProviderTestResult(
                    success = false,
                    latencyMs = System.currentTimeMillis() - started,
                    message = e.message ?: "Connection failed"
                )
            }
        }

    override suspend fun discoverModels(config: ProviderConfig, apiKey: String?): Result<List<String>> =
        withContext(Dispatchers.IO) {
            if (apiKey.isNullOrBlank()) return@withContext Result.failure(IllegalStateException("API key missing"))
            val base = EncryptedKeyVault.validateExternalHttpsUrl(config.baseUrl)
                .getOrElse { return@withContext Result.failure(it) }
            try {
                val req = Request.Builder()
                    .url("$base/v1/models")
                    .addHeader("Authorization", "Bearer $apiKey")
                    .get()
                    .build()
                GatewayHttpClient.client.newCall(req).executeCancellable().use { resp ->
                    if (!resp.isSuccessful) return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                    val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("models") ?: JSONArray()
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val name = arr.optJSONObject(i)?.optString("name").orEmpty()
                            if (name.isNotBlank()) add(name)
                        }
                    }.take(30)
                    if (list.isEmpty()) Result.failure(IllegalStateException("No models returned"))
                    else Result.success(list)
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
            throw ProviderCallException("Cohere API key is missing", isAuthError = true)
        }
        val base = EncryptedKeyVault.validateExternalHttpsUrl(config.baseUrl)
            .getOrElse { throw ProviderCallException(it.message ?: "Invalid URL") }
        val model = request.modelOverride?.takeIf { it.isNotBlank() } ?: config.defaultModel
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
            put("max_tokens", request.maxTokens)
            put("temperature", request.temperature)
            if (request.expectJson) {
                put("response_format", JSONObject().apply { put("type", "json_object") })
            }
        }

        val httpRequest = Request.Builder()
            .url("$base/v2/chat")
            .addHeader("Authorization", "Bearer $apiKey")
            .addHeader("Content-Type", "application/json")
            .post(payload.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            GatewayHttpClient.client.newCall(httpRequest).executeCancellable().use { resp ->
                val latency = System.currentTimeMillis() - started
                val rawBody = resp.body?.string().orEmpty()
                val retryAfter = resp.header("retry-after")?.toLongOrNull()
                if (!resp.isSuccessful) {
                    val code = resp.code
                    val err = try {
                        JSONObject(rawBody).optString("message").ifBlank { "HTTP $code from Cohere" }
                    } catch (_: Exception) {
                        "HTTP $code from Cohere"
                    }
                    throw ProviderCallException(
                        message = err,
                        statusCode = code,
                        retryable = code == 429 || code in 500..599,
                        retryAfterSeconds = retryAfter,
                        isAuthError = code == 401 || code == 403
                    )
                }

                val root = JSONObject(rawBody)
                val contentArr = root.optJSONObject("message")?.optJSONArray("content")
                val text = buildString {
                    if (contentArr != null) {
                        for (i in 0 until contentArr.length()) {
                            append(contentArr.optJSONObject(i)?.optString("text").orEmpty())
                        }
                    }
                }
                if (text.isBlank()) {
                    throw ProviderCallException("Cohere returned empty response", retryable = true)
                }
                AiResponse(
                    text = text,
                    providerId = config.id,
                    providerName = config.name,
                    modelUsed = model,
                    latencyMs = latency
                )
            }
        } catch (e: ProviderCallException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ProviderCallException("Cohere timed out", statusCode = 504, retryable = true, cause = e)
        } catch (e: IOException) {
            throw ProviderCallException("Cohere network error: ${e.message}", retryable = true, cause = e)
        }
    }
}
