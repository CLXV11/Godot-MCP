package com.example.ai

import android.util.Log
import com.example.data.AttachmentProcessor
import com.example.model.AppLanguage
import com.example.model.ChatAttachment
import com.example.model.LanguageDetection
import com.example.model.McpTool
import com.example.model.ReasoningEffort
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
        reasoningEffort: ReasoningEffort = ReasoningEffort.HIGH,
        attachments: List<ChatAttachment> = emptyList(),
        onStreamChunk: (String) -> Unit
    ): String {
        val toolListSummary = if (tools.isEmpty()) {
            "No MCP tools currently fetched from Godot."
        } else {
            tools.joinToString("\n") { tool ->
                "- ${tool.name}: ${tool.description.ifBlank { "No description" }}"
            }
        }

        val respondInArabic = language == AppLanguage.ARABIC || LanguageDetection.containsArabic(userPrompt)
        val languageRule = if (respondInArabic) {
            "Respond exclusively in clear, grammatically accurate Arabic while keeping Godot/MCP technical identifiers (node types, tool names, file paths, GDScript identifiers) exact."
        } else {
            "Respond exclusively in clear, concise English."
        }

        val filesContext = AttachmentProcessor.buildFilesPromptContext(attachments)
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
            if (filesContext.isNotEmpty()) {
                appendLine(filesContext)
            }
        }

        val messageContent = buildMultimodalContent(prompt, attachments)
        val planModel = thinkingModelForEffort(reasoningEffort)
        return runWithFallback(preferredModel = planModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(messageContent).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    onStreamChunk(buffer.toString())
                }
            }
            buffer.toString().trim()
        }
    }

    private fun thinkingModelForEffort(effort: ReasoningEffort): GenerativeModel {
        val level = when (effort) {
            ReasoningEffort.NONE -> ThinkingLevel.MINIMAL
            ReasoningEffort.LOW -> ThinkingLevel.LOW
            ReasoningEffort.MEDIUM -> ThinkingLevel.MEDIUM
            ReasoningEffort.HIGH,
            ReasoningEffort.AUTO -> ThinkingLevel.HIGH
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
        reasoningEffort: ReasoningEffort = ReasoningEffort.HIGH,
        attachments: List<ChatAttachment> = emptyList(),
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

        val respondInArabic = language == AppLanguage.ARABIC || LanguageDetection.containsArabic(latestMessage)
        val answerLanguage = if (respondInArabic) {
            "clear, grammatically accurate Arabic (preserving exact technical node/tool/file names)"
        } else {
            "English"
        }

        val filesContext = AttachmentProcessor.buildFilesPromptContext(attachments)
        val turnPrompt = buildString {
            appendLine("You are an autonomous Godot 4 MCP Agent (step $stepIndex of $maxSteps).")
            appendLine("Return ONLY a single valid JSON object (no markdown fences) using one of these shapes:")
            appendLine("""1) To call Godot MCP tools: {"thought":"brief reasoning in $answerLanguage","tool_calls":[{"name":"tool_name","arguments":{...}}]}""")
            appendLine("""2) When finished: {"thought":"brief reasoning in $answerLanguage","final_answer":"complete report or summary in $answerLanguage"}""")
            appendLine("Diagnostic & Error Inspection Rule:")
            appendLine("- Match the exact tool names and parameter keys declared in each tool's inputSchema without inventing extra properties.")
            appendLine("- When the user asks to inspect, check, or report errors/issues, actively invoke the relevant inspection/log/validation/script/scene tools and compile a detailed report of ALL errors, warnings, paths, lines, and fixes found.")
            appendLine("- Remember prior conversation turns and findings provided in history.")
            appendLine("- If a specific tool fails due to missing file/path or invalid args, never guess paths or repeat the exact same failing call; inspect an authoritative listing tool once or finish by reporting what was checked and the exact error encountered.")
            appendLine()
            appendLine("Available Godot MCP tools JSON:")
            appendLine(toolCatalog.toString())
            appendLine()
            appendLine("Current input / tool feedback:")
            appendLine(latestMessage)
            if (filesContext.isNotEmpty()) {
                appendLine(filesContext)
            }
        }

        val messageContent = buildMultimodalContent(turnPrompt, attachments)
        val modelForTurn = thinkingModelForEffort(reasoningEffort)
        val rawResponse = runWithFallback(preferredModel = modelForTurn) { model ->
            val chat = model.startChat(history = history)
            val buffer = StringBuilder()
            chat.sendMessageStream(messageContent).collect { chunk ->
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

    private fun buildMultimodalContent(
        textPrompt: String,
        attachments: List<ChatAttachment>
    ): Content = content("user") {
        text(textPrompt)
        for (att in attachments) {
            if (att.isImage) {
                AttachmentProcessor.decodeSampledBitmap(att.localPath, 1280)?.let { bmp ->
                    image(bmp)
                }
            } else if (att.mimeType.equals("application/pdf", ignoreCase = true)) {
                AttachmentProcessor.readSmallBinaryBytes(att.localPath)?.let { bytes ->
                    inlineData(bytes, "application/pdf")
                }
            }
        }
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

    internal fun parseAgentDecision(raw: String): GeminiAgentDecision {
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
            val finalAnswer = listOf("final_answer", "finalAnswer", "answer", "response", "summary")
                .firstNotNullOfOrNull { key -> obj.optString(key, "").takeIf { it.isNotBlank() } }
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
            val effectiveFinal = if (calls.isEmpty()) {
                finalAnswer ?: thought ?: raw.ifBlank { null }
            } else {
                finalAnswer
            }
            GeminiAgentDecision(
                thought = thought,
                toolCalls = calls,
                finalAnswer = effectiveFinal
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
