package com.example.network

import com.example.model.AgentSettings
import com.example.model.McpTool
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
    val argumentsJson: String
)

data class OpenAiChatTurnResult(
    val assistantText: String,
    val reasoningText: String?,
    val toolCalls: List<OpenAiToolCall>,
    val finishReason: String?
)

sealed interface OpenAiMessage {
    data class System(val content: String) : OpenAiMessage
    data class User(val content: String) : OpenAiMessage
    data class Assistant(
        val content: String?,
        val toolCalls: List<OpenAiToolCall> = emptyList()
    ) : OpenAiMessage

    data class ToolResult(
        val toolCallId: String,
        val name: String,
        val content: String
    ) : OpenAiMessage
}

class OpenAiLlmClient(
    private val client: OkHttpClient = HttpClients.sharedClient
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun testConnection(settings: AgentSettings): String = withContext(Dispatchers.IO) {
        val modelsUrl = resolveModelsUrl(settings.llmBaseUrl)
        try {
            val requestBuilder = Request.Builder()
                .url(modelsUrl)
                .get()
                .header("User-Agent", settings.userAgent.ifBlank { AgentSettings.DEFAULT_USER_AGENT })
                .header("Accept", "application/json")

            if (settings.apiKey.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${settings.apiKey.trim()}")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val body = response.body?.string().orEmpty()
                when {
                    response.isSuccessful -> {
                        val count = runCatching {
                            JSONObject(body).optJSONArray("data")?.length()
                        }.getOrNull()
                        if (count != null) {
                            "Connected ($count models listed)"
                        } else {
                            "Endpoint reachable (HTTP ${response.code})"
                        }
                    }
                    response.code == 401 || response.code == 403 ->
                        throw LlmApiException("Authentication failed (HTTP ${response.code}). Verify your API key.")
                    response.code == 404 || response.code == 405 -> {
                        // Some OpenAI-compatible proxies expose only /chat/completions without /models
                        "Server reachable at ${resolveChatCompletionsUrl(settings.llmBaseUrl)} (/models returned HTTP ${response.code})"
                    }
                    else -> {
                        val errMsg = extractApiError(body) ?: response.message
                        throw LlmApiException("LLM HTTP ${response.code}: $errMsg")
                    }
                }
            }
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException(HttpClients.friendlyNetworkError(modelsUrl, e), e)
        }
    }

    suspend fun createChatCompletion(
        settings: AgentSettings,
        messages: List<OpenAiMessage>,
        tools: List<McpTool>
    ): OpenAiChatTurnResult = withContext(Dispatchers.IO) {
        val endpoint = resolveChatCompletionsUrl(settings.llmBaseUrl)
        val payload = JSONObject().apply {
            put("model", settings.modelName.trim().ifBlank { AgentSettings.DEFAULT_MODEL_NAME })
            put("messages", buildMessagesArray(messages))
            if (tools.isNotEmpty()) {
                put("tools", buildToolsArray(tools))
                put("tool_choice", "auto")
            }
        }

        val rawBody = try {
            val requestBuilder = Request.Builder()
                .url(endpoint)
                .post(payload.toString().toRequestBody(jsonMediaType))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", settings.userAgent.ifBlank { AgentSettings.DEFAULT_USER_AGENT })

            if (settings.apiKey.isNotBlank()) {
                requestBuilder.header("Authorization", "Bearer ${settings.apiKey.trim()}")
            }

            client.newCall(requestBuilder.build()).execute().use { response ->
                val text = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = extractApiError(text) ?: text.take(400).ifBlank { response.message }
                    throw LlmApiException("LLM HTTP ${response.code}: $detail")
                }
                text
            }
        } catch (e: LlmApiException) {
            throw e
        } catch (e: Exception) {
            throw LlmApiException(HttpClients.friendlyNetworkError(endpoint, e), e)
        }

        parseChatCompletionResponse(rawBody)
    }

    private fun buildMessagesArray(messages: List<OpenAiMessage>): JSONArray {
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
                    obj.put("content", msg.content)
                }
                is OpenAiMessage.Assistant -> {
                    obj.put("role", "assistant")
                    if (msg.content != null) {
                        obj.put("content", msg.content)
                    } else {
                        obj.put("content", JSONObject.NULL)
                    }
                    if (msg.toolCalls.isNotEmpty()) {
                        val callsArr = JSONArray()
                        for (tc in msg.toolCalls) {
                            callsArr.put(
                                JSONObject().apply {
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
                            )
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

    private fun parseChatCompletionResponse(rawBody: String): OpenAiChatTurnResult {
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
                        argumentsJson = rawArgs
                    )
                )
            }
        }

        return OpenAiChatTurnResult(
            assistantText = content,
            reasoningText = reasoning,
            toolCalls = toolCalls,
            finishReason = finishReason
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
