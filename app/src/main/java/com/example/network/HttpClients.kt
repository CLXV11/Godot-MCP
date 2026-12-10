package com.example.network

import kotlinx.coroutines.delay
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONObject
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.math.roundToLong

object HttpClients {
    private const val MAX_RATE_LIMIT_RETRIES = 3
    private const val MIN_RETRY_DELAY_MS = 500L
    private const val MAX_RETRY_DELAY_MS = 30_000L

    private val retryInSecondsRegex = Regex("""retry\s+(?:in|after)\s+(\d+(?:\.\d+)?)\s*s""", RegexOption.IGNORE_CASE)
    private val jsonRetryDelayRegex = Regex(""""retryDelay"\s*:\s*"(\d+(?:\.\d+)?)s"""", RegexOption.IGNORE_CASE)

    val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    suspend fun executeWithRateLimitRetry(
        client: OkHttpClient,
        requestBuilder: () -> Request,
        onRateLimitHeaders: (Response) -> Unit = {}
    ): HttpCallResult = executeWithKeyRotationAndRetry(
        client = client,
        apiKeys = emptyList(),
        startingKeyIndex = 0,
        onKeyRotated = {},
        requestBuilder = { requestBuilder() },
        onRateLimitHeaders = onRateLimitHeaders
    )

    /**
     * Executes an HTTP request with:
     * 1) Immediate rotation across [apiKeys] when HTTP 429 quota exceeded occurs.
     * 2) Cancellable exponential backoff retries with Retry-After support once keys are exhausted.
     */
    suspend fun executeWithKeyRotationAndRetry(
        client: OkHttpClient,
        apiKeys: List<String>,
        startingKeyIndex: Int = 0,
        onKeyRotated: (Int) -> Unit = {},
        requestBuilder: (apiKey: String) -> Request,
        onRateLimitHeaders: (Response) -> Unit = {}
    ): HttpCallResult {
        val effectiveKeys = if (apiKeys.isEmpty()) listOf("") else apiKeys
        var currentKeyIdx = startingKeyIndex.coerceIn(0, effectiveKeys.lastIndex)
        var rotationsInRequest = 0
        var backoffAttempt = 0

        while (true) {
            val activeKey = effectiveKeys[currentKeyIdx]
            val request = requestBuilder(activeKey)
            val response = client.newCall(request).execute()
            val code = response.code
            val message = response.message
            val retryAfterHeader = response.header("retry-after")
            val bodyText = response.use { res ->
                onRateLimitHeaders(res)
                res.body?.string().orEmpty()
            }

            if (code == 429) {
                if (effectiveKeys.size > 1 && rotationsInRequest < effectiveKeys.size - 1) {
                    currentKeyIdx = (currentKeyIdx + 1) % effectiveKeys.size
                    rotationsInRequest++
                    onKeyRotated(currentKeyIdx)
                    continue
                }
                if (backoffAttempt < MAX_RATE_LIMIT_RETRIES) {
                    val waitMs = parseRetryDelayMs(retryAfterHeader, bodyText, backoffAttempt)
                    delay(waitMs)
                    backoffAttempt++
                    if (effectiveKeys.size > 1) {
                        currentKeyIdx = (currentKeyIdx + 1) % effectiveKeys.size
                        onKeyRotated(currentKeyIdx)
                    }
                    continue
                }
            }

            return HttpCallResult(
                code = code,
                message = message,
                body = bodyText,
                retryAfterHeader = retryAfterHeader,
                usedKeyIndex = currentKeyIdx
            )
        }
    }

    internal fun parseRetryDelayMs(
        retryAfterHeader: String?,
        body: String,
        attempt: Int
    ): Long {
        val headerSeconds = retryAfterHeader?.trim()?.toDoubleOrNull()
        if (headerSeconds != null && headerSeconds > 0.0) {
            return (headerSeconds * 1000.0).roundToLong()
                .coerceIn(MIN_RETRY_DELAY_MS, MAX_RETRY_DELAY_MS)
        }

        val jsonDelaySeconds = jsonRetryDelayRegex.find(body)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        if (jsonDelaySeconds != null && jsonDelaySeconds > 0.0) {
            return (jsonDelaySeconds * 1000.0).roundToLong()
                .coerceIn(MIN_RETRY_DELAY_MS, MAX_RETRY_DELAY_MS)
        }

        val textDelaySeconds = retryInSecondsRegex.find(body)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        if (textDelaySeconds != null && textDelaySeconds > 0.0) {
            return (textDelaySeconds * 1000.0).roundToLong()
                .coerceIn(MIN_RETRY_DELAY_MS, MAX_RETRY_DELAY_MS)
        }

        val backoff = 2_000L shl attempt.coerceIn(0, 3)
        return backoff.coerceIn(MIN_RETRY_DELAY_MS, MAX_RETRY_DELAY_MS)
    }

    fun prettyJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> raw
            }
        } catch (_: Exception) {
            raw
        }
    }

    fun friendlyNetworkError(endpoint: String, error: Throwable): String {
        return when (error) {
            is ConnectException ->
                "Connection refused by $endpoint. Verify the server is running and reachable from this device (e.g., use adb reverse tcp:8765 tcp:8765 for localhost Godot)."
            is SocketTimeoutException ->
                "Request to $endpoint timed out. Check server load or network latency."
            is UnknownHostException ->
                "Could not resolve host for $endpoint. Check the URL and network connection."
            else -> error.localizedMessage ?: "Unexpected network error communicating with $endpoint."
        }
    }
}

data class HttpCallResult(
    val code: Int,
    val message: String,
    val body: String,
    val retryAfterHeader: String?,
    val usedKeyIndex: Int = 0
) {
    val isSuccessful: Boolean get() = code in 200..299
}
