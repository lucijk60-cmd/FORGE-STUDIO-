package com.example.ai.gateway

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withTimeout

private const val TAG = "FirebaseAiAdapter"
private const val STREAM_TIMEOUT_MS = 45_000L

class FirebaseAiLogicAdapter : ProviderAdapter {

    override fun supports(type: AiProviderType): Boolean = type == AiProviderType.FIREBASE_AI_LOGIC

    private fun resolveThinkingLevel(modelName: String): ThinkingLevel = when {
        modelName.contains("flash-lite", ignoreCase = true) -> ThinkingLevel.MINIMAL
        else -> ThinkingLevel.LOW
    }

    private fun buildModel(
        modelName: String,
        systemPrompt: String?,
        expectJson: Boolean,
        maxTokens: Int
    ): GenerativeModel {
        val level = resolveThinkingLevel(modelName)
        return Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                if (expectJson) {
                    responseMimeType = "application/json"
                }
                maxOutputTokens = maxTokens.coerceIn(512, 8192)
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = systemPrompt?.takeIf { it.isNotBlank() }?.let {
                content { text(it) }
            }
        )
    }

    override suspend fun testConnection(config: ProviderConfig, apiKey: String?): ProviderTestResult {
        val started = System.currentTimeMillis()
        return try {
            val modelName = config.defaultModel.ifBlank { "gemini-3.5-flash-lite" }
            val model = buildModel(modelName, null, false, 512)
            val text = withTimeout(25_000L) {
                val sb = StringBuilder()
                model.generateContentStream("Reply with OK").collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString().trim()
            }
            val latency = System.currentTimeMillis() - started
            if (text.isNotBlank()) {
                ProviderTestResult(
                    success = true,
                    latencyMs = latency,
                    discoveredModels = config.availableModels,
                    quotaInfo = "Managed by Firebase AI Logic",
                    message = "Connected to Firebase AI Logic ($modelName) in ${latency}ms"
                )
            } else {
                ProviderTestResult(false, latency, message = "Model returned an empty response.")
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val latency = System.currentTimeMillis() - started
            Log.e(TAG, "Firebase AI Logic test failed", e)
            ProviderTestResult(false, latency, message = e.localizedMessage ?: "Connection failed")
        }
    }

    override suspend fun discoverModels(config: ProviderConfig, apiKey: String?): Result<List<String>> {
        return Result.success(AiProviderType.FIREBASE_AI_LOGIC.defaultModels)
    }

    override suspend fun generateCompletion(
        config: ProviderConfig,
        apiKey: String?,
        request: AiRequest
    ): AiResponse {
        val modelName = (request.modelOverride?.takeIf { it.isNotBlank() } ?: config.defaultModel)
            .ifBlank { "gemini-4-hydrogen" }
        val started = System.currentTimeMillis()
        try {
            val model = buildModel(
                modelName = modelName,
                systemPrompt = request.systemPrompt,
                expectJson = request.expectJson,
                maxTokens = request.maxTokens
            )
            val resultText = withTimeout(STREAM_TIMEOUT_MS) {
                val sb = StringBuilder()
                model.generateContentStream(request.userPrompt).collect { chunk ->
                    chunk.text?.let { sb.append(it) }
                }
                sb.toString()
            }
            if (resultText.isBlank()) {
                throw ProviderCallException("Firebase AI Logic returned empty response", retryable = true)
            }
            val latency = System.currentTimeMillis() - started
            return AiResponse(
                text = resultText,
                providerId = config.id,
                providerName = config.name,
                modelUsed = modelName,
                latencyMs = latency,
                observedQuotaRemaining = "Firebase App Check Active"
            )
        } catch (e: TimeoutCancellationException) {
            throw ProviderCallException(
                "Firebase AI Logic timed out after ${STREAM_TIMEOUT_MS}ms",
                statusCode = 504,
                retryable = true,
                cause = e
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: QuotaExceededException) {
            throw ProviderCallException(
                "Firebase AI Logic quota exceeded (429): ${e.localizedMessage}",
                statusCode = 429,
                retryable = true,
                retryAfterSeconds = 15L,
                cause = e
            )
        } catch (e: RequestTimeoutException) {
            throw ProviderCallException(
                "Firebase AI Logic request timeout: ${e.localizedMessage}",
                statusCode = 504,
                retryable = true,
                cause = e
            )
        } catch (e: ServerException) {
            val msg = e.message.orEmpty().lowercase()
            val isAppCheckOrAuth = "app check" in msg || "403" in msg || "401" in msg || "400" in msg
            val isTransient = !isAppCheckOrAuth && (
                "429" in msg || "503" in msg || "504" in msg ||
                    "quota" in msg || "overloaded" in msg || "unavailable" in msg || "high demand" in msg
                )
            throw ProviderCallException(
                "Firebase AI Logic error: ${e.localizedMessage}",
                statusCode = if ("429" in msg) 429 else if ("403" in msg) 403 else 503,
                retryable = isTransient,
                isAuthError = "403" in msg || "app check" in msg,
                cause = e
            )
        } catch (e: Exception) {
            throw ProviderCallException(
                "Firebase AI Logic failure: ${e.localizedMessage ?: e.javaClass.simpleName}",
                retryable = false,
                cause = e
            )
        }
    }
}
