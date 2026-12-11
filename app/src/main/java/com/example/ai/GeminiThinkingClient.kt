package com.example.ai

import android.util.Log
import com.example.model.AppLanguage
import com.example.model.McpTool
import com.example.network.OpenAiToolCall
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "GeminiThinkingClient"
private const val GEMINI_THINKING_MODEL = "gemini-4-carbon"
private const val GEMINI_FALLBACK_MODEL = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 50_000L
private const val FALLBACK_TIMEOUT_MS = 30_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

data class GeminiAgentDecision(
    val thought: String?,
    val toolCalls: List<OpenAiToolCall>,
    val finalAnswer: String?
)

class GeminiThinkingClient {

    private val primaryThinkingModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = GEMINI_THINKING_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.HIGH
                }
            }
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = GEMINI_FALLBACK_MODEL,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = ThinkingLevel.MINIMAL
                }
            }
        )
    }

    suspend fun generateThinkingPlan(
        userPrompt: String,
        tools: List<McpTool>,
        language: AppLanguage,
        reasoningEffort: com.example.model.ReasoningEffort = com.example.model.ReasoningEffort.HIGH,
        onStreamChunk: (String) -> Unit
    ): String {
        val toolListSummary = if (tools.isEmpty()) {
            "No MCP tools currently fetched from Godot."
        } else {
            tools.joinToString("\n") { tool ->
                "- ${tool.name}: ${tool.description.ifBlank { "No description" }}"
            }
        }

        val languageRule = when (language) {
            AppLanguage.ARABIC ->
                "Respond exclusively in clear, natural Arabic while keeping Godot/MCP technical identifiers (such as node types, tool names, and GDScript terms) accurate."
            AppLanguage.ENGLISH ->
                "Respond exclusively in clear, concise English."
        }

        val prompt = buildString {
            appendLine("You are an expert Godot 4 architect and MCP agent planner.")
            appendLine("Analyze the user's request carefully and produce a crisp, actionable step-by-step execution plan.")
            appendLine(languageRule)
            appendLine()
            appendLine("Available Godot MCP Tools:")
            appendLine(toolListSummary)
            appendLine()
            appendLine("User Request:")
            appendLine(userPrompt)
        }

        val planModel = thinkingModelForEffort(reasoningEffort)
        return runWithFallback(preferredModel = planModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString().trim()
        }
    }

    private fun thinkingModelForEffort(effort: com.example.model.ReasoningEffort): GenerativeModel {
        val level = when (effort) {
            com.example.model.ReasoningEffort.NONE -> ThinkingLevel.MINIMAL
            com.example.model.ReasoningEffort.LOW -> ThinkingLevel.LOW
            com.example.model.ReasoningEffort.MEDIUM -> ThinkingLevel.MEDIUM
            com.example.model.ReasoningEffort.HIGH,
            com.example.model.ReasoningEffort.AUTO -> ThinkingLevel.HIGH
        }
        return if (level == ThinkingLevel.HIGH) {
            primaryThinkingModel
        } else {
            Firebase.ai.generativeModel(
                modelName = GEMINI_THINKING_MODEL,
                generationConfig = generationConfig {
                    thinkingConfig = thinkingConfig {
                        thinkingLevel = level
                    }
                }
            )
        }
    }

    suspend fun runAgentTurn(
        history: List<Content>,
        latestMessage: String,
        tools: List<McpTool>,
        stepIndex: Int,
        maxSteps: Int,
        language: AppLanguage,
        reasoningEffort: com.example.model.ReasoningEffort = com.example.model.ReasoningEffort.HIGH,
        onStreamChunk: (String) -> Unit
    ): GeminiAgentDecision {
        val toolCatalog = JSONArray().apply {
            tools.forEach { tool ->
                put(
                    JSONObject().apply {
                        put("name", tool.name)
                        put("description", tool.description)
                        val schema = runCatching { JSONObject(tool.inputSchemaJson) }.getOrNull()
                        if (schema != null) {
                            put("inputSchema", schema)
                        }
                    }
                )
            }
        }

        val answerLanguage = when (language) {
            AppLanguage.ARABIC -> "Arabic (preserving exact technical node/tool names)"
            AppLanguage.ENGLISH -> "English"
        }

        val turnPrompt = buildString {
            appendLine("You are an autonomous Godot 4 MCP Agent (step $stepIndex of $maxSteps).")
            appendLine("Return ONLY a single valid JSON object (no markdown fences) using one of these shapes:")
            appendLine("""1) To call Godot MCP tools: {"thought":"brief reasoning in $answerLanguage","tool_calls":[{"name":"tool_name","arguments":{...}}]}""")
            appendLine("""2) When finished: {"thought":"brief reasoning in $answerLanguage","final_answer":"clear summary in $answerLanguage"}""")
            appendLine("Error-handling rule: If any MCP tool returns an error (file not found, parse error, invalid args, or tool failure), do NOT guess file/node paths or retry the failing call in a loop.")
            appendLine("At most check an authoritative listing/tree tool once if needed; otherwise stop calling tools immediately and return final_answer stating clearly that the task could not be completed and quoting the exact error.")
            appendLine()
            appendLine("Available Godot MCP tools JSON:")
            appendLine(toolCatalog.toString())
            appendLine()
            appendLine("Current input / tool feedback:")
            appendLine(latestMessage)
        }

        val modelForTurn = thinkingModelForEffort(reasoningEffort)
        val rawResponse = runWithFallback(preferredModel = modelForTurn) { model ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(turnPrompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString().trim()
        }

        return parseAgentDecision(rawResponse)
    }

    suspend fun testConnection(): String {
        val response = runWithFallback { model ->
            model.generateContent(
                content {
                    text("Reply with OK.")
                }
            )
        }
        val text = response.text?.trim().orEmpty()
        return if (text.isNotEmpty()) {
            "Gemini High-Thinking ready ($GEMINI_THINKING_MODEL)"
        } else {
            throw IllegalStateException("Gemini returned an empty diagnostic response.")
        }
    }

    private fun parseAgentDecision(raw: String): GeminiAgentDecision {
        val cleaned = extractJsonObject(raw)
        if (cleaned == null) {
            return GeminiAgentDecision(
                thought = null,
                toolCalls = emptyList(),
                finalAnswer = raw.ifBlank { "Completed." }
            )
        }

        return try {
            val obj = JSONObject(cleaned)
            val thought = obj.optString("thought", "").takeIf { it.isNotBlank() }
            val finalAnswer = obj.optString("final_answer", "").takeIf { it.isNotBlank() }
            val calls = mutableListOf<OpenAiToolCall>()
            val callsArr = obj.optJSONArray("tool_calls")
            if (callsArr != null) {
                for (i in 0 until callsArr.length()) {
                    val item = callsArr.optJSONObject(i) ?: continue
                    val name = item.optString("name").trim()
                    if (name.isEmpty()) continue
                    val argsObj = item.optJSONObject("arguments") ?: JSONObject()
                    calls.add(
                        OpenAiToolCall(
                            id = "gemini_call_${System.currentTimeMillis()}_$i",
                            name = name,
                            argumentsJson = argsObj.toString()
                        )
                    )
                }
            }
            GeminiAgentDecision(
                thought = thought,
                toolCalls = calls,
                finalAnswer = finalAnswer
            )
        } catch (e: Exception) {
            Log.w(TAG, "Falling back to plain text response after JSON parse miss", e)
            GeminiAgentDecision(
                thought = null,
                toolCalls = emptyList(),
                finalAnswer = raw
            )
        }
    }

    private fun extractJsonObject(raw: String): String? {
        val trimmed = raw.trim()
        val unfenced = if (trimmed.startsWith("```")) {
            trimmed.removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
        } else {
            trimmed
        }
        val start = unfenced.indexOf('{')
        val end = unfenced.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return unfenced.substring(start, end + 1)
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        preferredModel: GenerativeModel = primaryThinkingModel,
        block: suspend (GenerativeModel) -> T
    ): T {
        com.example.firebase.awaitAppCheckReady()
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(preferredModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary Gemini thinking model timed out; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary Gemini model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }
}
