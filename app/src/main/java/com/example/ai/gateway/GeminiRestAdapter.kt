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

class GeminiRestAdapter : ProviderAdapter {

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override fun supports(type: AiProviderType): Boolean = type == AiProviderType.GEMINI_REST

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
                        modelOverride = models.firstOrNull { it.contains("flash") } ?: config.defaultModel,
                        maxTokens = 32,
                        temperature = 0.0
                    )
                )
                val latency = System.currentTimeMillis() - started
                ProviderTestResult(
                    success = true,
                    latencyMs = latency,
                    discoveredModels = if (models.isNotEmpty()) models else config.availableModels,
                    quotaInfo = "Google Gemini API Ready",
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
                    .url("$base/models")
                    .addHeader("x-goog-api-key", apiKey)
                    .get()
                    .build()
                GatewayHttpClient.client.newCall(req).executeCancellable().use { resp ->
                    if (!resp.isSuccessful) {
                        return@withContext Result.failure(IllegalStateException("HTTP ${resp.code}"))
                    }
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val arr = root.optJSONArray("models") ?: JSONArray()
                    val names = buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val methods = obj.optJSONArray("supportedGenerationMethods")?.toString().orEmpty()
                            if (methods.contains("generateContent")) {
                                val rawName = obj.optString("name").removePrefix("models/")
                                if (rawName.isNotBlank()) add(rawName)
                            }
                        }
                    }.take(40)
                    if (names.isEmpty()) Result.failure(IllegalStateException("No models found"))
                    else Result.success(names)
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
            throw ProviderCallException("Gemini API key is missing", isAuthError = true)
        }
        val base = EncryptedKeyVault.validateExternalHttpsUrl(config.baseUrl)
            .getOrElse { throw ProviderCallException(it.message ?: "Invalid URL") }
        val model = (request.modelOverride?.takeIf { it.isNotBlank() } ?: config.defaultModel)
            .removePrefix("models/")
        val started = System.currentTimeMillis()

        val bodyJson = JSONObject().apply {
            if (request.systemPrompt.isNotBlank()) {
                put("systemInstruction", JSONObject().apply {
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", request.systemPrompt) })
                    })
                })
            }
            put("contents", JSONArray().apply {
                put(JSONObject().apply {
                    put("role", "user")
                    put("parts", JSONArray().apply {
                        put(JSONObject().apply { put("text", request.userPrompt) })
                    })
                })
            })
            put("generationConfig", JSONObject().apply {
                put("temperature", request.temperature)
                put("maxOutputTokens", request.maxTokens)
                if (request.expectJson) {
                    put("responseMimeType", "application/json")
                }
            })
        }

        val httpRequest = Request.Builder()
            .url("$base/models/$model:generateContent")
            .addHeader("x-goog-api-key", apiKey)
            .addHeader("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody(jsonMediaType))
            .build()

        try {
            GatewayHttpClient.client.newCall(httpRequest).executeCancellable().use { resp ->
                val latency = System.currentTimeMillis() - started
                val rawBody = resp.body?.string().orEmpty()
                val retryAfter = resp.header("retry-after")?.toLongOrNull()
                if (!resp.isSuccessful) {
                    val code = resp.code
                    val errText = try {
                        JSONObject(rawBody).optJSONObject("error")?.optString("message").orEmpty()
                    } catch (_: Exception) {
                        rawBody.take(200)
                    }
                    throw ProviderCallException(
                        message = errText.ifBlank { "HTTP $code from Gemini REST" },
                        statusCode = code,
                        retryable = code == 429 || code in 500..599,
                        retryAfterSeconds = retryAfter,
                        isAuthError = code == 400 || code == 401 || code == 403
                    )
                }

                val root = JSONObject(rawBody)
                val text = root.optJSONArray("candidates")
                    ?.optJSONObject(0)
                    ?.optJSONObject("content")
                    ?.optJSONArray("parts")
                    ?.optJSONObject(0)
                    ?.optString("text")
                    .orEmpty()
                if (text.isBlank()) {
                    throw ProviderCallException("Gemini REST returned empty content", retryable = true)
                }
                val usage = root.optJSONObject("usageMetadata")
                AiResponse(
                    text = text,
                    providerId = config.id,
                    providerName = config.name,
                    modelUsed = model,
                    latencyMs = latency,
                    promptTokens = usage?.optInt("promptTokenCount") ?: 0,
                    completionTokens = usage?.optInt("candidatesTokenCount") ?: 0
                )
            }
        } catch (e: ProviderCallException) {
            throw e
        } catch (e: SocketTimeoutException) {
            throw ProviderCallException("Gemini REST timed out", statusCode = 504, retryable = true, cause = e)
        } catch (e: IOException) {
            throw ProviderCallException("Gemini REST network error: ${e.message}", retryable = true, cause = e)
        }
    }
}
