package com.example.ai.gateway

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface ProviderAdapter {
    fun supports(type: AiProviderType): Boolean
    suspend fun testConnection(config: ProviderConfig, apiKey: String?): ProviderTestResult
    suspend fun discoverModels(config: ProviderConfig, apiKey: String?): Result<List<String>>
    suspend fun generateCompletion(config: ProviderConfig, apiKey: String?, request: AiRequest): AiResponse
}

object GatewayHttpClient {
    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(55, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .callTimeout(60, TimeUnit.SECONDS)
            .build()
    }
}

suspend fun Call.executeCancellable(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation {
        try {
            cancel()
        } catch (_: Exception) {
        }
    }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) {
                cont.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            if (cont.isCancelled) {
                response.close()
            } else {
                cont.resume(response)
            }
        }
    })
}
