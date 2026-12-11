package com.example.network

import com.example.data.AttachmentProcessor
import com.example.model.AgentSettings
import com.example.model.ApiKeyDetector
import com.example.model.ApiProtocol
import com.example.model.ChatAttachment
import com.example.model.DiscoveredModel
import com.example.model.KeyVerificationResult
import com.example.model.LlmProviderPreset
import com.example.model.McpTool
import com.example.model.ModelCapabilityInspector
import com.example.model.RateLimitInfo
import com.example.model.ReasoningEffort
import com.example.model.TokenUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

class LlmApiException(message: String, cause: Throwable? = null) : Exception(message, cause)

data class OpenAiToolCall(
    val id: String,
    val name: String,
    val argumentsJson: String,
    val rawToolCallJson: String? = null
)

data class OpenAiChatTurnResult(
    val assistantText: String,
    val reasoningText: String?,
    val toolCalls: List<OpenAiToolCall>,
    val finishReason: String?,
    val usage: TokenUsage? = null,
    val rateLimit: RateLimitInfo? = null,
    val extraContentJson: String? = null
)

sealed interface OpenAiMessage {
    data class System(val content: String) : OpenAiMessage
    data class User(
        val content: String,
        val attachments: List<ChatAttachment> = emptyList()
    ) : OpenAiMessage
    data class Assistant(
        val content: String?,
        val toolCalls: List<OpenAiToolCall> = emptyList(),
        val extraContentJson: String? = null
    ) : OpenAiMessage

    data class ToolResult(
        val toolCallId: String,
        val name: String,
        val content: String
    ) : OpenAiMessage
}

class OpenAiLlmClient(
    private val clientProvider: () -> OkHttpClient = { HttpClients.sharedClient }
) {
    constructor(client: OkHttpClient) : this({ client })

    private val client: OkHttpClient by lazy { clientProvider() }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    data class ModelsFetchOutcome(
        val models: List<DiscoveredModel>,
        val rateLimit: RateLimitInfo?,
        val modelsListSupported: Boolean
    )

    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String,
        userAgent: String,
        startingKeyIndex: Int = 0,
        onKeyRotated: (Int) -> Unit = {}
    ): ModelsFetchOutcome = withContext(Dispatchers.IO) {
        val modelsUrl = resolveModelsUrl(baseUrl)
        val keys = apiKey.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        try {
            var latestRateLimit: RateLimitInfo? = null
            val result = HttpClients.executeWithKeyRotationAndRetry(
                client = client,
                apiKeys = keys,
                startingKeyIndex = startingKeyIndex,
                onKeyRotated = onKeyRotated,
                requestBuilder = { activeKey ->
                    val requestBuilder = Request.Builder()
                        .url(modelsUrl)
                        .get()
                        .header("User-Agent", userAgent.ifBlank { AgentSettings.DEFAULT_USER_AGENT })
                        .header("Accept", "application/json")

                    if (activeKey.isNotBlank()) {
                        requestBuilder.header("Authorization", "Bearer $activeKey")
                    }
                    requestBuilder.build()
                },
                onRateLimitHeaders = { response ->
                    latestRateLimit = parseOpenAiRateLimit(response) ?: latestRateLimit
                }
            )

            when {
                result.isSuccessful -> {
                    val models = parseModelsResponse(result.body)
                    ModelsFetchOutcome(
                        models = models,
                        rateLimit = latestRateLimit,
                        modelsListSupported = true
                    )
                }
                result.code == 401 || result.code == 403 ->
                    throw LlmApiException("Authentication failed (HTTP ${result.code}). Verify your API key.")
                result.code == 404 || result.code == 405 ->
                    ModelsFetchOutcome(
                        models = emptyList(),
                        rateLimit = latestRateLimit,
                        modelsListSupported = false
                    )
                result.code == 429 -> {
                    val hint = result.retryAfterHeader?.let { " Retry after ${it}s." }.orEmpty()
                    throw LlmApiException("Rate limit exceeded (HTTP 429).$hint")
                }
                else -> {
                    val errMsg = extractApiError(result.body) ?: result.message
                    throw LlmApiException("HTTP ${result.code}: $errMsg")
                }
            }
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException(HttpClients.friendlyNetworkError(modelsUrl, e), e)
        }
    }

    /**
     * Verifies API key(s) (or custom local server) against live /models endpoints.
     * Supports multi-line keys (rotates on HTTP 429 automatically).
     */
    suspend fun verifyKeyAndDiscoverModels(
        apiKey: String,
        preferredPreset: LlmProviderPreset,
        customBaseUrl: String,
        userAgent: String,
        anthropicClient: AnthropicLlmClient,
        onKeyRotated: (Int) -> Unit = {}
    ): KeyVerificationResult = withContext(Dispatchers.IO) {
        val cleanKey = ApiKeyDetector.firstKeyFromInput(apiKey)
        val allKeysRaw = apiKey.trim()
        val cleanBase = customBaseUrl.trim()

        if (cleanKey.isEmpty()) {
            if (preferredPreset == LlmProviderPreset.CUSTOM || !preferredPreset.requiresApiKey) {
                val targetUrl = cleanBase.ifBlank { preferredPreset.defaultBaseUrl }
                if (targetUrl.isBlank()) {
                    return@withContext KeyVerificationResult(
                        isSuccess = false,
                        matchedPreset = preferredPreset,
                        resolvedBaseUrl = "",
                        message = "Base URL is required for custom endpoint."
                    )
                }
                return@withContext try {
                    val outcome = fetchModels(targetUrl, "", userAgent)
                    KeyVerificationResult(
                        isSuccess = true,
                        matchedPreset = preferredPreset,
                        resolvedBaseUrl = targetUrl,
                        models = outcome.models,
                        rateLimit = outcome.rateLimit,
                        modelsListSupported = outcome.modelsListSupported,
                        message = if (outcome.modelsListSupported) {
                            "${preferredPreset.displayName}: ${outcome.models.size} models available"
                        } else {
                            "${preferredPreset.displayName}: endpoint reachable (/models not exposed)"
                        }
                    )
                } catch (e: Exception) {
                    KeyVerificationResult(
                        isSuccess = false,
                        matchedPreset = preferredPreset,
                        resolvedBaseUrl = targetUrl,
                        message = e.localizedMessage ?: "Failed to connect to $targetUrl"
                    )
                }
            }
            return@withContext KeyVerificationResult(
                isSuccess = false,
                matchedPreset = preferredPreset,
                resolvedBaseUrl = cleanBase.ifBlank { preferredPreset.defaultBaseUrl },
                message = "API key is empty."
            )
        }

        val exactPreset = ApiKeyDetector.detectExactPreset(allKeysRaw)
        if (preferredPreset == LlmProviderPreset.CUSTOM && exactPreset == null && cleanBase.isNotBlank()) {
            try {
                val outcome = fetchModels(cleanBase, allKeysRaw, userAgent, onKeyRotated = onKeyRotated)
                return@withContext KeyVerificationResult(
                    isSuccess = true,
                    matchedPreset = LlmProviderPreset.CUSTOM,
                    resolvedBaseUrl = cleanBase,
                    models = outcome.models,
                    rateLimit = outcome.rateLimit,
                    modelsListSupported = outcome.modelsListSupported,
                    message = if (outcome.modelsListSupported) {
                        "Custom endpoint verified (${outcome.models.size} models)"
                    } else {
                        "Custom endpoint reachable (/models not supported)"
                    }
                )
            } catch (_: Exception) {
                // Fall through to standard candidate probing
            }
        }

        val candidates = ApiKeyDetector.candidatePresetsForProbe(allKeysRaw, preferredPreset)
        val probeErrors = mutableListOf<String>()

        for (preset in candidates) {
            val urlsToTry = buildList {
                if (preset == preferredPreset && cleanBase.isNotBlank()) {
                    add(cleanBase)
                }
                if (preset.defaultBaseUrl.isNotBlank()) {
                    add(preset.defaultBaseUrl)
                }
                addAll(preset.mirrorBaseUrls)
            }.distinct()

            for (url in urlsToTry) {
                try {
                    val outcome = if (preset.protocol == ApiProtocol.ANTHROPIC_MESSAGES) {
                        anthropicClient.fetchModels(url, allKeysRaw, userAgent, onKeyRotated = onKeyRotated)
                    } else {
                        fetchModels(url, allKeysRaw, userAgent, onKeyRotated = onKeyRotated)
                    }

                    val singleTarget = candidates.size == 1 && url == cleanBase
                    if (outcome.modelsListSupported || singleTarget) {
                        return@withContext KeyVerificationResult(
                            isSuccess = true,
                            matchedPreset = preset,
                            resolvedBaseUrl = url,
                            models = outcome.models,
                            rateLimit = outcome.rateLimit,
                            modelsListSupported = outcome.modelsListSupported,
                            message = if (outcome.modelsListSupported) {
                                "${preset.displayName} verified (${outcome.models.size} models)"
                            } else {
                                "${preset.displayName} reachable (/models not supported)"
                            }
                        )
                    } else {
                        probeErrors.add("${preset.displayName}: /models unsupported")
                    }
                } catch (e: Exception) {
                    val shortMsg = e.localizedMessage?.take(90) ?: "Failed"
                    probeErrors.add("${preset.displayName}: $shortMsg")
                }
            }
        }

        val fallbackPreset = exactPreset ?: preferredPreset
        KeyVerificationResult(
            isSuccess = false,
            matchedPreset = fallbackPreset,
            resolvedBaseUrl = cleanBase.ifBlank { fallbackPreset.defaultBaseUrl },
            message = probeErrors.firstOrNull() ?: "Key verification failed across known providers."
        )
    }

    suspend fun createChatCompletion(
        settings: AgentSettings,
        messages: List<OpenAiMessage>,
        tools: List<McpTool>,
        startingKeyIndex: Int = 0,
        onKeyRotated: (Int) -> Unit = {}
    ): OpenAiChatTurnResult = withContext(Dispatchers.IO) {
        val endpoint = resolveChatCompletionsUrl(settings.llmBaseUrl)
        val modelId = settings.modelName.trim().ifBlank { AgentSettings.DEFAULT_MODEL_NAME }
        val caps = ModelCapabilityInspector.inspect(settings.providerPreset, modelId)

        val payload = JSONObject().apply {
            put("model", modelId)
            put("messages", buildMessagesArray(messages))
            if (tools.isNotEmpty()) {
                put("tools", buildToolsArray(tools))
                put("tool_choice", "auto")
            }
            if (caps.supportsReasoningEffort && settings.reasoningEffort != ReasoningEffort.AUTO) {
                val effortVal = if (settings.reasoningEffort == ReasoningEffort.NONE && !caps.supportsDisableThinking) {
                    ReasoningEffort.LOW.apiValue
                } else {
                    settings.reasoningEffort.apiValue
                }
                if (effortVal != null) {
                    put("reasoning_effort", effortVal)
                }
            }
        }

        val payloadJson = payload.toString()
        val keys = settings.parsedApiKeys()
        var latestRateLimit: RateLimitInfo? = null

        val callResult = try {
            HttpClients.executeWithKeyRotationAndRetry(
                client = client,
                apiKeys = keys,
                startingKeyIndex = startingKeyIndex,
                onKeyRotated = onKeyRotated,
                requestBuilder = { activeKey ->
                    val requestBuilder = Request.Builder()
                        .url(endpoint)
                        .post(payloadJson.toRequestBody(jsonMediaType))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .header("User-Agent", settings.userAgent.ifBlank { AgentSettings.DEFAULT_USER_AGENT })

                    if (activeKey.isNotBlank()) {
                        requestBuilder.header("Authorization", "Bearer $activeKey")
                    }
                    requestBuilder.build()
                },
                onRateLimitHeaders = { response ->
                    latestRateLimit = parseOpenAiRateLimit(response) ?: latestRateLimit
                }
            )
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException(HttpClients.friendlyNetworkError(endpoint, e), e)
        }

        if (!callResult.isSuccessful) {
            val retryAfter = callResult.retryAfterHeader?.let { " (Retry-After: ${it}s)" }.orEmpty()
            val detail = extractApiError(callResult.body)
                ?: callResult.body.take(400).ifBlank { callResult.message }
            throw LlmApiException("LLM HTTP ${callResult.code}$retryAfter: $detail")
        }

        parseChatCompletionResponse(callResult.body, latestRateLimit)
    }

    internal fun buildMessagesArray(messages: List<OpenAiMessage>): JSONArray {
        val array = JSONArray()
        for (msg in messages) {
            val obj = JSONObject()
            when (msg) {
                is OpenAiMessage.System -> {
                    obj.put("role", "system")
                    obj.put("content", msg.content)
                }
                is OpenAiMessage.User -> {
                    obj.put("role", "user")
                    val filesContext = AttachmentProcessor.buildFilesPromptContext(msg.attachments)
                    val fullText = if (filesContext.isNotEmpty()) {
                        "${msg.content}\n$filesContext".trim()
                    } else {
                        msg.content
                    }
                    val imageAttachments = msg.attachments.filter { it.isImage }
                    if (imageAttachments.isEmpty()) {
                        obj.put("content", fullText)
                    } else {
                        val contentParts = JSONArray()
                        contentParts.put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", fullText.ifBlank { "Please inspect the attached images." })
                            }
                        )
                        for (img in imageAttachments) {
                            val b64 = AttachmentProcessor.encodeImageBase64Jpeg(img.localPath)
                            if (!b64.isNullOrBlank()) {
                                contentParts.put(
                                    JSONObject().apply {
                                        put("type", "image_url")
                                        put(
                                            "image_url",
                                            JSONObject().put("url", "data:image/jpeg;base64,$b64")
                                        )
                                    }
                                )
                            }
                        }
                        obj.put("content", contentParts)
                    }
                }
                is OpenAiMessage.Assistant -> {
                    obj.put("role", "assistant")
                    if (msg.content != null) {
                        obj.put("content", msg.content)
                    } else {
                        obj.put("content", JSONObject.NULL)
                    }
                    if (!msg.extraContentJson.isNullOrBlank()) {
                        runCatching { JSONObject(msg.extraContentJson) }.getOrNull()?.let { extra ->
                            obj.put("extra_content", extra)
                        }
                    }
                    if (msg.toolCalls.isNotEmpty()) {
                        val callsArr = JSONArray()
                        for (tc in msg.toolCalls) {
                            callsArr.put(serializeToolCallPreservingMetadata(tc))
                        }
                        obj.put("tool_calls", callsArr)
                    }
                }
                is OpenAiMessage.ToolResult -> {
                    obj.put("role", "tool")
                    obj.put("tool_call_id", msg.toolCallId)
                    obj.put("name", msg.name)
                    obj.put("content", msg.content)
                }
            }
            array.put(obj)
        }
        return array
    }

    internal fun serializeToolCallPreservingMetadata(tc: OpenAiToolCall): JSONObject {
        val preserved = if (!tc.rawToolCallJson.isNullOrBlank()) {
            runCatching { JSONObject(tc.rawToolCallJson) }.getOrNull()
        } else {
            null
        }
        if (preserved != null) {
            preserved.put("id", tc.id)
            if (!preserved.has("type") || preserved.isNull("type")) {
                preserved.put("type", "function")
            }
            val existingFn = preserved.optJSONObject("function") ?: JSONObject()
            existingFn.put("name", tc.name)
            existingFn.put("arguments", tc.argumentsJson)
            preserved.put("function", existingFn)
            return preserved
        }

        return JSONObject().apply {
            put("id", tc.id)
            put("type", "function")
            put(
                "function",
                JSONObject().apply {
                    put("name", tc.name)
                    put("arguments", tc.argumentsJson)
                }
            )
        }
    }

    private fun buildToolsArray(tools: List<McpTool>): JSONArray {
        val array = JSONArray()
        for (tool in tools) {
            val parametersSchema = runCatching {
                JSONObject(tool.inputSchemaJson)
            }.getOrElse {
                JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject())
                }
            }
            array.put(
                JSONObject().apply {
                    put("type", "function")
                    put(
                        "function",
                        JSONObject().apply {
                            put("name", tool.name)
                            if (tool.description.isNotBlank()) {
                                put("description", tool.description)
                            }
                            put("parameters", parametersSchema)
                        }
                    )
                }
            )
        }
        return array
    }

    private fun parseModelsResponse(body: String): List<DiscoveredModel> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: root.optJSONArray("models") ?: return emptyList()
        val list = mutableListOf<DiscoveredModel>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val rawId = item.optString("id").trim().ifBlank { item.optString("name").trim() }
            val id = rawId.removePrefix("models/")
            if (id.isEmpty()) continue
            val displayName = item.optString("name").trim()
                .takeIf { it.isNotBlank() && !it.startsWith("models/") }
                ?: id
            val topProvider = item.optJSONObject("top_provider")
            val ctx = listOf(
                item.optInt("context_length", 0),
                item.optInt("context_window", 0),
                item.optInt("max_model_len", 0),
                item.optInt("input_token_limit", 0),
                topProvider?.optInt("context_length", 0) ?: 0
            ).firstOrNull { it > 0 }
            val ownedBy = item.optString("owned_by").trim().ifBlank { null }
            list.add(
                DiscoveredModel(
                    id = id,
                    displayName = displayName,
                    contextWindowTokens = ctx,
                    ownedBy = ownedBy
                )
            )
        }
        return list.distinctBy { it.id }.sortedBy { it.id.lowercase() }
    }

    private fun parseOpenAiRateLimit(response: okhttp3.Response): RateLimitInfo? {
        val remReq = response.header("x-ratelimit-remaining-requests")?.toIntOrNull()
            ?: response.header("x-ratelimit-remaining-requests-day")?.toIntOrNull()
        val remTok = response.header("x-ratelimit-remaining-tokens")?.toIntOrNull()
        val reset = response.header("x-ratelimit-reset-requests")
            ?: response.header("retry-after")
        if (remReq == null && remTok == null && reset == null) return null
        return RateLimitInfo(
            remainingRequests = remReq,
            remainingTokens = remTok,
            resetWindow = reset
        )
    }

    internal fun parseChatCompletionResponse(
        rawBody: String,
        rateLimit: RateLimitInfo?
    ): OpenAiChatTurnResult {
        val root = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            throw LlmApiException("Failed to parse LLM JSON response: ${e.localizedMessage}", e)
        }

        if (root.has("error") && !root.isNull("error")) {
            val detail = extractApiError(rawBody) ?: root.optString("error")
            throw LlmApiException("LLM API error: $detail")
        }

        val choices = root.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            throw LlmApiException("LLM response contained no choices.")
        }

        val firstChoice = choices.getJSONObject(0)
        val finishReason = firstChoice.optString("finish_reason", "").takeIf { it.isNotBlank() }
        val messageObj = firstChoice.optJSONObject("message")
            ?: throw LlmApiException("LLM choice missing 'message' object.")

        val content = if (messageObj.isNull("content")) "" else messageObj.optString("content", "")
        val reasoning = when {
            messageObj.has("reasoning_content") && !messageObj.isNull("reasoning_content") ->
                messageObj.optString("reasoning_content").takeIf { it.isNotBlank() }
            messageObj.has("reasoning") && !messageObj.isNull("reasoning") ->
                messageObj.optString("reasoning").takeIf { it.isNotBlank() }
            else -> null
        }

        val messageExtraContent = if (messageObj.has("extra_content") && !messageObj.isNull("extra_content")) {
            messageObj.optJSONObject("extra_content")?.toString()
        } else {
            null
        }

        val toolCalls = mutableListOf<OpenAiToolCall>()
        val toolCallsArr = messageObj.optJSONArray("tool_calls")
        if (toolCallsArr != null) {
            for (i in 0 until toolCallsArr.length()) {
                val tcObj = toolCallsArr.optJSONObject(i) ?: continue
                val id = tcObj.optString("id", "call_$i")
                val fnObj = tcObj.optJSONObject("function") ?: continue
                val name = fnObj.optString("name").trim()
                if (name.isEmpty()) continue
                val rawArgs = fnObj.optString("arguments", "{}").ifBlank { "{}" }
                toolCalls.add(
                    OpenAiToolCall(
                        id = id,
                        name = name,
                        argumentsJson = rawArgs,
                        rawToolCallJson = tcObj.toString()
                    )
                )
            }
        }

        val usageObj = root.optJSONObject("usage")
        val usage = usageObj?.let {
            val input = it.optInt("prompt_tokens", it.optInt("input_tokens", 0))
            val output = it.optInt("completion_tokens", it.optInt("output_tokens", 0))
            val total = it.optInt("total_tokens", input + output)
            TokenUsage(
                inputTokens = input,
                outputTokens = output,
                totalTokens = total
            )
        }

        return OpenAiChatTurnResult(
            assistantText = content,
            reasoningText = reasoning,
            toolCalls = toolCalls,
            finishReason = finishReason,
            usage = usage,
            rateLimit = rateLimit,
            extraContentJson = messageExtraContent
        )
    }

    private fun extractApiError(body: String): String? {
        return try {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    internal fun resolveChatCompletionsUrl(baseUrl: String): String {
        val clean = normalizeBase(baseUrl)
        return when {
            clean.endsWith("/chat/completions") -> clean
            clean.endsWith("/models") -> clean.removeSuffix("/models") + "/chat/completions"
            else -> "$clean/chat/completions"
        }
    }

    internal fun resolveModelsUrl(baseUrl: String): String {
        val clean = normalizeBase(baseUrl)
        return when {
            clean.endsWith("/chat/completions") -> clean.removeSuffix("/chat/completions") + "/models"
            clean.endsWith("/models") -> clean
            else -> "$clean/models"
        }
    }

    private fun normalizeBase(raw: String): String {
        val trimmed = raw.trim().ifBlank { AgentSettings.DEFAULT_LLM_BASE_URL }.trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }
}
