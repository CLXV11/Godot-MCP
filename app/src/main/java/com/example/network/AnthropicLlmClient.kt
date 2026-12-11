package com.example.network

import com.example.data.AttachmentProcessor
import com.example.model.AgentSettings
import com.example.model.ChatAttachment
import com.example.model.DiscoveredModel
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

data class AnthropicToolUse(
    val id: String,
    val name: String,
    val argumentsJson: String
)

data class AnthropicToolResultItem(
    val toolUseId: String,
    val content: String,
    val isError: Boolean
)

sealed interface AnthropicMessage {
    data class UserText(
        val text: String,
        val attachments: List<ChatAttachment> = emptyList()
    ) : AnthropicMessage
    data class AssistantTurn(
        val text: String?,
        val toolUses: List<AnthropicToolUse> = emptyList(),
        val rawThinkingBlocksJson: List<String> = emptyList()
    ) : AnthropicMessage

    data class UserToolResults(val results: List<AnthropicToolResultItem>) : AnthropicMessage
}

data class AnthropicChatTurnResult(
    val assistantText: String,
    val reasoningText: String?,
    val toolUses: List<AnthropicToolUse>,
    val stopReason: String?,
    val usage: TokenUsage?,
    val rateLimit: RateLimitInfo?,
    val rawThinkingBlocksJson: List<String> = emptyList()
)

class AnthropicLlmClient(
    private val clientProvider: () -> OkHttpClient = { HttpClients.sharedClient }
) {
    constructor(client: OkHttpClient) : this({ client })

    private val client: OkHttpClient by lazy { clientProvider() }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun fetchModels(
        baseUrl: String,
        apiKey: String,
        userAgent: String,
        startingKeyIndex: Int = 0,
        onKeyRotated: (Int) -> Unit = {}
    ): OpenAiLlmClient.ModelsFetchOutcome = withContext(Dispatchers.IO) {
        val keys = apiKey.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.distinct().toList()
        if (keys.isEmpty()) {
            throw LlmApiException("Anthropic API key is required.")
        }
        val modelsUrl = resolveModelsUrl(baseUrl)
        try {
            var latestRateLimit: RateLimitInfo? = null
            val callResult = HttpClients.executeWithKeyRotationAndRetry(
                client = client,
                apiKeys = keys,
                startingKeyIndex = startingKeyIndex,
                onKeyRotated = onKeyRotated,
                requestBuilder = { activeKey ->
                    Request.Builder()
                        .url(modelsUrl)
                        .get()
                        .header("x-api-key", activeKey)
                        .header("anthropic-version", ANTHROPIC_API_VERSION)
                        .header("User-Agent", userAgent.ifBlank { AgentSettings.DEFAULT_USER_AGENT })
                        .header("Accept", "application/json")
                        .build()
                },
                onRateLimitHeaders = { response ->
                    latestRateLimit = parseAnthropicRateLimit(response) ?: latestRateLimit
                }
            )

            when {
                callResult.isSuccessful -> {
                    val models = parseAnthropicModels(callResult.body)
                    OpenAiLlmClient.ModelsFetchOutcome(
                        models = models,
                        rateLimit = latestRateLimit,
                        modelsListSupported = true
                    )
                }
                callResult.code == 401 || callResult.code == 403 ->
                    throw LlmApiException("Anthropic authentication failed (HTTP ${callResult.code}).")
                callResult.code == 404 || callResult.code == 405 ->
                    OpenAiLlmClient.ModelsFetchOutcome(
                        models = emptyList(),
                        rateLimit = latestRateLimit,
                        modelsListSupported = false
                    )
                callResult.code == 429 -> {
                    val hint = callResult.retryAfterHeader?.let { " Retry after ${it}s." }.orEmpty()
                    throw LlmApiException("Anthropic rate limit exceeded (HTTP 429).$hint")
                }
                else -> {
                    val errMsg = extractAnthropicError(callResult.body) ?: callResult.message
                    throw LlmApiException("Anthropic HTTP ${callResult.code}: $errMsg")
                }
            }
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException(HttpClients.friendlyNetworkError(modelsUrl, e), e)
        }
    }

    suspend fun createMessageTurn(
        settings: AgentSettings,
        systemPrompt: String,
        messages: List<AnthropicMessage>,
        tools: List<McpTool>,
        maxTokens: Int = DEFAULT_MAX_TOKENS,
        startingKeyIndex: Int = 0,
        onKeyRotated: (Int) -> Unit = {}
    ): AnthropicChatTurnResult = withContext(Dispatchers.IO) {
        val keys = settings.parsedApiKeys()
        if (keys.isEmpty()) {
            throw LlmApiException("Anthropic API key is required.")
        }
        val endpoint = resolveMessagesUrl(settings.llmBaseUrl)
        val modelId = settings.modelName.trim().ifBlank { LlmProviderPreset.ANTHROPIC.defaultModel }
        val caps = ModelCapabilityInspector.inspect(settings.providerPreset, modelId)

        val thinkingBudget = when {
            !caps.supportsAnthropicThinking -> null
            settings.reasoningEffort == ReasoningEffort.LOW -> 2048
            settings.reasoningEffort == ReasoningEffort.MEDIUM -> 6144
            settings.reasoningEffort == ReasoningEffort.HIGH -> 12288
            else -> null
        }
        val effectiveMaxTokens = if (thinkingBudget != null) {
            maxOf(maxTokens, thinkingBudget + 4096)
        } else {
            maxTokens
        }

        val payload = JSONObject().apply {
            put("model", modelId)
            put("max_tokens", effectiveMaxTokens)
            if (systemPrompt.isNotBlank()) {
                put("system", systemPrompt)
            }
            if (caps.supportsAnthropicThinking && settings.reasoningEffort != ReasoningEffort.AUTO) {
                if (settings.reasoningEffort == ReasoningEffort.NONE) {
                    put("thinking", JSONObject().put("type", "disabled"))
                } else if (thinkingBudget != null) {
                    put(
                        "thinking",
                        JSONObject().apply {
                            put("type", "enabled")
                            put("budget_tokens", thinkingBudget)
                        }
                    )
                }
            }
            put("messages", buildMessagesArray(messages))
            if (tools.isNotEmpty()) {
                put("tools", buildToolsArray(tools))
            }
        }
        val payloadJson = payload.toString()
        var latestRateLimit: RateLimitInfo? = null

        val callResult = try {
            HttpClients.executeWithKeyRotationAndRetry(
                client = client,
                apiKeys = keys,
                startingKeyIndex = startingKeyIndex,
                onKeyRotated = onKeyRotated,
                requestBuilder = { activeKey ->
                    Request.Builder()
                        .url(endpoint)
                        .post(payloadJson.toRequestBody(jsonMediaType))
                        .header("Content-Type", "application/json")
                        .header("Accept", "application/json")
                        .header("x-api-key", activeKey)
                        .header("anthropic-version", ANTHROPIC_API_VERSION)
                        .header("User-Agent", settings.userAgent.ifBlank { AgentSettings.DEFAULT_USER_AGENT })
                        .build()
                },
                onRateLimitHeaders = { response ->
                    latestRateLimit = parseAnthropicRateLimit(response) ?: latestRateLimit
                }
            )
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException(HttpClients.friendlyNetworkError(endpoint, e), e)
        }

        if (!callResult.isSuccessful) {
            val retryAfter = callResult.retryAfterHeader?.let { " (Retry-After: ${it}s)" }.orEmpty()
            val detail = extractAnthropicError(callResult.body)
                ?: callResult.body.take(400).ifBlank { callResult.message }
            throw LlmApiException("Anthropic HTTP ${callResult.code}$retryAfter: $detail")
        }

        parseMessagesResponse(callResult.body, latestRateLimit)
    }

    private fun buildMessagesArray(messages: List<AnthropicMessage>): JSONArray {
        val array = JSONArray()
        for (msg in messages) {
            val obj = JSONObject()
            when (msg) {
                is AnthropicMessage.UserText -> {
                    obj.put("role", "user")
                    val filesContext = AttachmentProcessor.buildFilesPromptContext(msg.attachments)
                    val fullText = if (filesContext.isNotEmpty()) {
                        "${msg.text}\n$filesContext".trim()
                    } else {
                        msg.text
                    }
                    val imageAttachments = msg.attachments.filter { it.isImage }
                    if (imageAttachments.isEmpty()) {
                        obj.put("content", fullText)
                    } else {
                        val blocks = JSONArray()
                        for (img in imageAttachments) {
                            val b64 = AttachmentProcessor.encodeImageBase64Jpeg(img.localPath)
                            if (!b64.isNullOrBlank()) {
                                blocks.put(
                                    JSONObject().apply {
                                        put("type", "image")
                                        put(
                                            "source",
                                            JSONObject().apply {
                                                put("type", "base64")
                                                put("media_type", "image/jpeg")
                                                put("data", b64)
                                            }
                                        )
                                    }
                                )
                            }
                        }
                        blocks.put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", fullText.ifBlank { "Please inspect the attached images." })
                            }
                        )
                        obj.put("content", blocks)
                    }
                }
                is AnthropicMessage.AssistantTurn -> {
                    obj.put("role", "assistant")
                    val blocks = JSONArray()
                    for (rawThinking in msg.rawThinkingBlocksJson) {
                        runCatching { JSONObject(rawThinking) }.getOrNull()?.let { thinkingObj ->
                            blocks.put(thinkingObj)
                        }
                    }
                    if (!msg.text.isNullOrBlank()) {
                        blocks.put(
                            JSONObject().apply {
                                put("type", "text")
                                put("text", msg.text)
                            }
                        )
                    }
                    for (toolUse in msg.toolUses) {
                        val inputObj = runCatching { JSONObject(toolUse.argumentsJson) }.getOrElse { JSONObject() }
                        blocks.put(
                            JSONObject().apply {
                                put("type", "tool_use")
                                put("id", toolUse.id)
                                put("name", toolUse.name)
                                put("input", inputObj)
                            }
                        )
                    }
                    obj.put("content", blocks)
                }
                is AnthropicMessage.UserToolResults -> {
                    obj.put("role", "user")
                    val blocks = JSONArray()
                    for (item in msg.results) {
                        blocks.put(
                            JSONObject().apply {
                                put("type", "tool_result")
                                put("tool_use_id", item.toolUseId)
                                put("content", item.content)
                                if (item.isError) {
                                    put("is_error", true)
                                }
                            }
                        )
                    }
                    obj.put("content", blocks)
                }
            }
            array.put(obj)
        }
        return array
    }

    private fun buildToolsArray(tools: List<McpTool>): JSONArray {
        val array = JSONArray()
        for (tool in tools) {
            val schema = runCatching { JSONObject(tool.inputSchemaJson) }.getOrElse {
                JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject())
                }
            }
            array.put(
                JSONObject().apply {
                    put("name", tool.name)
                    if (tool.description.isNotBlank()) {
                        put("description", tool.description)
                    }
                    put("input_schema", schema)
                }
            )
        }
        return array
    }

    internal fun parseMessagesResponse(rawBody: String, rateLimit: RateLimitInfo?): AnthropicChatTurnResult {
        val root = try {
            JSONObject(rawBody)
        } catch (e: Exception) {
            throw LlmApiException("Failed to parse Anthropic JSON response: ${e.localizedMessage}", e)
        }

        if (root.optString("type") == "error" || (root.has("error") && !root.isNull("error"))) {
            val detail = extractAnthropicError(rawBody) ?: root.optString("error")
            throw LlmApiException("Anthropic API error: $detail")
        }

        val textParts = mutableListOf<String>()
        val reasoningParts = mutableListOf<String>()
        val rawThinkingBlocks = mutableListOf<String>()
        val toolUses = mutableListOf<AnthropicToolUse>()

        val contentArr = root.optJSONArray("content")
        if (contentArr != null) {
            for (i in 0 until contentArr.length()) {
                val block = contentArr.optJSONObject(i) ?: continue
                when (block.optString("type")) {
                    "text" -> {
                        val t = block.optString("text", "")
                        if (t.isNotEmpty()) textParts.add(t)
                    }
                    "thinking" -> {
                        rawThinkingBlocks.add(block.toString())
                        val t = block.optString("thinking", "")
                        if (t.isNotEmpty()) reasoningParts.add(t)
                    }
                    "redacted_thinking" -> {
                        rawThinkingBlocks.add(block.toString())
                    }
                    "tool_use" -> {
                        val id = block.optString("id", "toolu_$i")
                        val name = block.optString("name").trim()
                        if (name.isNotEmpty()) {
                            val inputObj = block.optJSONObject("input") ?: JSONObject()
                            toolUses.add(
                                AnthropicToolUse(
                                    id = id,
                                    name = name,
                                    argumentsJson = inputObj.toString()
                                )
                            )
                        }
                    }
                }
            }
        }

        val stopReason = root.optString("stop_reason", "").takeIf { it.isNotBlank() }
        val usageObj = root.optJSONObject("usage")
        val usage = usageObj?.let {
            val input = it.optInt("input_tokens", 0)
            val output = it.optInt("output_tokens", 0)
            TokenUsage(
                inputTokens = input,
                outputTokens = output,
                totalTokens = input + output
            )
        }

        return AnthropicChatTurnResult(
            assistantText = textParts.joinToString("\n").trim(),
            reasoningText = reasoningParts.joinToString("\n").trim().ifBlank { null },
            toolUses = toolUses,
            stopReason = stopReason,
            usage = usage,
            rateLimit = rateLimit,
            rawThinkingBlocksJson = rawThinkingBlocks
        )
    }

    private fun parseAnthropicModels(body: String): List<DiscoveredModel> {
        val root = runCatching { JSONObject(body) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: return emptyList()
        val list = mutableListOf<DiscoveredModel>()
        for (i in 0 until data.length()) {
            val item = data.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            if (id.isEmpty()) continue
            val displayName = item.optString("display_name").trim().ifBlank { id }
            val ctx = listOf(
                item.optInt("max_input_tokens", 0),
                item.optInt("context_window", 0),
                item.optInt("input_token_limit", 0)
            ).firstOrNull { it > 0 }
            list.add(
                DiscoveredModel(
                    id = id,
                    displayName = displayName,
                    contextWindowTokens = ctx,
                    ownedBy = "anthropic"
                )
            )
        }
        return list.distinctBy { it.id }
    }

    private fun parseAnthropicRateLimit(response: okhttp3.Response): RateLimitInfo? {
        val remReq = response.header("anthropic-ratelimit-requests-remaining")?.toIntOrNull()
        val remTok = response.header("anthropic-ratelimit-tokens-remaining")?.toIntOrNull()
        val reset = response.header("anthropic-ratelimit-requests-reset")
            ?: response.header("retry-after")
        if (remReq == null && remTok == null && reset == null) return null
        return RateLimitInfo(
            remainingRequests = remReq,
            remainingTokens = remTok,
            resetWindow = reset
        )
    }

    private fun extractAnthropicError(body: String): String? {
        return try {
            val root = JSONObject(body)
            val errObj = root.optJSONObject("error")
            errObj?.optString("message")?.takeIf { it.isNotBlank() }
                ?: root.optString("message").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    internal fun resolveMessagesUrl(baseUrl: String): String {
        val clean = normalizeBase(baseUrl)
        return when {
            clean.endsWith("/messages") -> clean
            clean.endsWith("/models") -> clean.removeSuffix("/models") + "/messages"
            else -> "$clean/messages"
        }
    }

    internal fun resolveModelsUrl(baseUrl: String): String {
        val clean = normalizeBase(baseUrl)
        return when {
            clean.endsWith("/models") -> clean
            clean.endsWith("/messages") -> clean.removeSuffix("/messages") + "/models"
            else -> "$clean/models"
        }
    }

    private fun normalizeBase(raw: String): String {
        val trimmed = raw.trim().ifBlank { LlmProviderPreset.ANTHROPIC.defaultBaseUrl }.trimEnd('/')
        return if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            trimmed
        } else {
            "https://$trimmed"
        }
    }

    companion object {
        const val ANTHROPIC_API_VERSION = "2023-06-01"
        const val DEFAULT_MAX_TOKENS = 8192
    }
}
