package com.example

import com.example.model.AgentSettings
import com.example.model.ApiKeyDetector
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
import com.example.model.LlmProviderPreset
import com.example.model.ModelCapabilityInspector
import com.example.model.TokenUsage
import com.example.model.ToolFailureTracker
import com.example.network.AnthropicLlmClient
import com.example.network.AnthropicMessage
import com.example.network.AnthropicToolResultItem
import com.example.network.AnthropicToolUse
import com.example.network.ContextBudgetManager
import com.example.network.HttpClients
import com.example.network.OpenAiLlmClient
import com.example.network.OpenAiMessage
import com.example.network.OpenAiToolCall
import com.example.ui.i18n.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException

class BridgeNetworkUnitTest {

    @Test
    fun `openai and anthropic clients resolve endpoints and models urls cleanly`() {
        val openAi = OpenAiLlmClient()
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            openAi.resolveChatCompletionsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            openAi.resolveChatCompletionsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            openAi.resolveChatCompletionsUrl("http://127.0.0.1:11434/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            openAi.resolveModelsUrl("https://api.openai.com/v1/chat/completions")
        )

        val anthropic = AnthropicLlmClient()
        assertEquals(
            "https://api.anthropic.com/v1/messages",
            anthropic.resolveMessagesUrl("https://api.anthropic.com/v1")
        )
        assertEquals(
            "https://api.anthropic.com/v1/models",
            anthropic.resolveModelsUrl("https://api.anthropic.com/v1/messages")
        )
    }

    @Test
    fun `api key detector recognizes distinct provider formats and orders ambiguous sk keys`() {
        assertEquals(
            LlmProviderPreset.ANTHROPIC,
            ApiKeyDetector.detectExactPreset("sk-ant-api03-abcdef1234567890")
        )
        assertEquals(
            LlmProviderPreset.GROQ,
            ApiKeyDetector.detectExactPreset("gsk_1234567890abcdef")
        )
        assertEquals(
            LlmProviderPreset.OPENROUTER,
            ApiKeyDetector.detectExactPreset("sk-or-v1-1234567890abcdef")
        )
        assertEquals(
            LlmProviderPreset.XAI,
            ApiKeyDetector.detectExactPreset("xai-1234567890abcdef")
        )
        assertEquals(
            LlmProviderPreset.GEMINI_BYOK,
            ApiKeyDetector.detectExactPreset("AIzaSyDummyKeyValue123456789")
        )
        assertEquals(
            LlmProviderPreset.OPENAI,
            ApiKeyDetector.detectExactPreset("sk-proj-1234567890abcdef")
        )
        assertEquals(
            LlmProviderPreset.GLM,
            ApiKeyDetector.detectExactPreset("1234567890abcdef1234567890abcdef.AbCdEf123456")
        )

        // Generic sk- keys are shared across OpenAI, DeepSeek, Kimi, Qwen, Mistral -> must probe live
        assertNull(ApiKeyDetector.detectExactPreset("sk-generic1234567890abcdef"))
        val candidates = ApiKeyDetector.candidatePresetsForProbe(
            rawKey = "sk-generic1234567890abcdef",
            currentPreset = LlmProviderPreset.DEEPSEEK
        )
        assertEquals(LlmProviderPreset.DEEPSEEK, candidates.first())
        assertTrue(candidates.containsAll(listOf(
            LlmProviderPreset.OPENAI,
            LlmProviderPreset.DEEPSEEK,
            LlmProviderPreset.KIMI,
            LlmProviderPreset.QWEN,
            LlmProviderPreset.MISTRAL
        )))
    }

    @Test
    fun `provider catalog covers requested providers with valid protocols and urls`() {
        val ids = LlmProviderPreset.entries.map { it.id }.toSet()
        assertTrue(ids.containsAll(listOf(
            "openai", "anthropic", "groq", "deepseek", "qwen",
            "glm", "kimi", "openrouter", "mistral", "xai",
            "gemini_byok", "gemini_high_thinking", "custom"
        )))
        assertEquals(ApiProtocol.ANTHROPIC_MESSAGES, LlmProviderPreset.ANTHROPIC.protocol)
        assertEquals(ApiProtocol.GEMINI_HIGH_THINKING, LlmProviderPreset.GEMINI_HIGH_THINKING.protocol)
        assertFalse(LlmProviderPreset.GEMINI_HIGH_THINKING.requiresApiKey)
        assertEquals(
            listOf("https://dashscope.aliyuncs.com/compatible-mode/v1"),
            LlmProviderPreset.QWEN.mirrorBaseUrls
        )
        assertEquals(
            listOf("https://api.moonshot.cn/v1"),
            LlmProviderPreset.KIMI.mirrorBaseUrls
        )
    }

    @Test
    fun `token usage accumulates input output and total counts accurately`() {
        val first = TokenUsage(inputTokens = 120, outputTokens = 45, totalTokens = 165)
        val second = TokenUsage(inputTokens = 300, outputTokens = 80, totalTokens = 380)
        val sum = first + second
        assertEquals(420, sum.inputTokens)
        assertEquals(125, sum.outputTokens)
        assertEquals(545, sum.totalTokens)
    }

    @Test
    fun `default agent settings match godot 4 mcp bridge defaults`() {
        val defaults = AgentSettings()
        assertEquals("http://127.0.0.1:8765", defaults.mcpUrl)
        assertEquals(LlmProviderPreset.OPENAI, defaults.providerPreset)
        assertEquals("https://api.openai.com/v1", defaults.llmBaseUrl)
        assertEquals("gpt-4o-mini", defaults.modelName)
        assertEquals("GodotMCP-Android/1.0", defaults.userAgent)
        assertEquals(10, defaults.maxSteps)
        assertEquals(AppLanguage.ENGLISH, defaults.language)
    }

    @Test
    fun `language dictionaries separate english and arabic strings cleanly`() {
        val arabicCharRegex = Regex("[\\u0600-\\u06FF]")
        val en = stringsFor(AppLanguage.ENGLISH)
        val ar = stringsFor(AppLanguage.ARABIC)

        assertFalse(arabicCharRegex.containsMatchIn(en.settingsTitle))
        assertFalse(arabicCharRegex.containsMatchIn(en.verifyKeyAndModels))
        assertFalse(arabicCharRegex.containsMatchIn(en.reasoningSupportedHint))
        assertTrue(arabicCharRegex.containsMatchIn(ar.settingsTitle))
        assertTrue(arabicCharRegex.containsMatchIn(ar.verifyKeyAndModels))
        assertTrue(arabicCharRegex.containsMatchIn(ar.reasoningSupportedHint))
    }

    @Test
    fun `friendly network error surfaces actionable diagnostics`() {
        val refused = HttpClients.friendlyNetworkError(
            "http://127.0.0.1:8765",
            ConnectException("Connection refused")
        )
        assertTrue(refused.contains("127.0.0.1:8765"))
        assertTrue(refused.contains("adb reverse"))

        val timeout = HttpClients.friendlyNetworkError(
            "https://api.openai.com/v1",
            SocketTimeoutException("timeout")
        )
        assertTrue(timeout.contains("timed out"))
    }

    @Test
    fun `rate limit retry delay respects retry-after header and body hints`() {
        assertEquals(3000L, HttpClients.parseRetryDelayMs("3", "", attempt = 0))
        assertEquals(4500L, HttpClients.parseRetryDelayMs(null, """{"retryDelay":"4.5s"}""", attempt = 0))
        assertEquals(2500L, HttpClients.parseRetryDelayMs(null, "Rate limited. Please retry in 2.5s.", attempt = 0))
        assertEquals(2000L, HttpClients.parseRetryDelayMs(null, "", attempt = 0))
        assertEquals(4000L, HttpClients.parseRetryDelayMs(null, "", attempt = 1))
        assertEquals(8000L, HttpClients.parseRetryDelayMs(null, "", attempt = 2))
        assertEquals(30_000L, HttpClients.parseRetryDelayMs("120", "", attempt = 0))
    }

    @Test
    fun `openai tool call retains raw provider metadata such as gemini thought signature`() {
        val raw = """{"id":"call_1","type":"function","function":{"name":"get_scene","arguments":"{}"},"extra_content":{"google":{"thought_signature":"sig_xyz"}}}"""
        val tc = OpenAiToolCall(
            id = "call_1",
            name = "get_scene",
            argumentsJson = "{}",
            rawToolCallJson = raw
        )
        assertTrue(tc.rawToolCallJson?.contains("thought_signature") == true)
    }

    @Test
    fun `tool output minifier strips json whitespace and truncates beyond limit`() {
        val prettyJson = """
            {
              "scene" : "res://main.tscn",
              "node_label" : "Player Character 2D",
              "children" : [ "Sprite2D", "CollisionShape2D" ]
            }
        """.trimIndent()
        val compacted = ContextBudgetManager.minifyAndTruncateToolOutput(prettyJson, maxChars = 2000)
        assertEquals(
            """{"scene":"res://main.tscn","node_label":"Player Character 2D","children":["Sprite2D","CollisionShape2D"]}""",
            compacted
        )

        val oversized = "{\"blob\":\"" + "x".repeat(3500) + "\"}"
        val truncated = ContextBudgetManager.minifyAndTruncateToolOutput(oversized, maxChars = 2000)
        assertTrue(truncated.length <= 2000)
        assertTrue(truncated.endsWith("[truncated]"))
    }

    @Test
    fun `sliding window preserves system and user task plus only recent turns`() {
        val messages = mutableListOf<OpenAiMessage>(
            OpenAiMessage.System("System rules"),
            OpenAiMessage.User("Initial task")
        )
        for (turn in 1..7) {
            val callId = "call_$turn"
            messages.add(
                OpenAiMessage.Assistant(
                    content = null,
                    toolCalls = listOf(OpenAiToolCall(id = callId, name = "tool_$turn", argumentsJson = "{}"))
                )
            )
            messages.add(
                OpenAiMessage.ToolResult(
                    toolCallId = callId,
                    name = "tool_$turn",
                    content = "result_$turn"
                )
            )
        }

        val windowed = ContextBudgetManager.applyOpenAiSlidingWindow(messages, maxRecentTurns = 4)
        // Expected: System + User + 4 * (Assistant + ToolResult) = 10 items
        assertEquals(10, windowed.size)
        assertEquals("System rules", (windowed[0] as OpenAiMessage.System).content)
        assertEquals("Initial task", (windowed[1] as OpenAiMessage.User).content)
        assertEquals("tool_4", (windowed[2] as OpenAiMessage.Assistant).toolCalls.first().name)
        assertEquals("result_7", (windowed.last() as OpenAiMessage.ToolResult).content)

        val anthropicMsgs = mutableListOf<AnthropicMessage>(AnthropicMessage.UserText("Initial task"))
        for (turn in 1..6) {
            anthropicMsgs.add(
                AnthropicMessage.AssistantTurn(
                    text = null,
                    toolUses = listOf(AnthropicToolUse("tu_$turn", "tool_$turn", "{}"))
                )
            )
            anthropicMsgs.add(
                AnthropicMessage.UserToolResults(
                    listOf(AnthropicToolResultItem("tu_$turn", "res_$turn", false))
                )
            )
        }
        val anthWindowed = ContextBudgetManager.applyAnthropicSlidingWindow(anthropicMsgs, maxRecentTurns = 4)
        // Expected: UserText + 4 * (AssistantTurn + UserToolResults) = 9 items
        assertEquals(9, anthWindowed.size)
        assertEquals("Initial task", (anthWindowed[0] as AnthropicMessage.UserText).text)
        assertEquals("tool_3", (anthWindowed[1] as AnthropicMessage.AssistantTurn).toolUses.first().name)
    }

    @Test
    fun `multi-line api keys parse cleanly and model capabilities detect reasoning support accurately`() {
        val settings = AgentSettings(
            apiKey = "  sk-key-one  \n\nsk-key-two\nsk-key-one\n  sk-key-three  "
        )
        assertEquals(listOf("sk-key-one", "sk-key-two", "sk-key-three"), settings.parsedApiKeys())
        assertEquals("sk-key-one", settings.primaryApiKey())

        assertTrue(
            ModelCapabilityInspector.inspect(LlmProviderPreset.ANTHROPIC, "claude-sonnet-4-20250514")
                .supportsAnthropicThinking
        )
        assertTrue(
            ModelCapabilityInspector.inspect(LlmProviderPreset.OPENAI, "o3-mini")
                .supportsReasoningEffort
        )
        assertTrue(
            ModelCapabilityInspector.inspect(LlmProviderPreset.GEMINI_BYOK, "gemini-2.5-flash")
                .hasAdjustableThinkingOrEffort
        )
        assertTrue(
            ModelCapabilityInspector.inspect(LlmProviderPreset.GEMINI_HIGH_THINKING, "gemini-4-carbon")
                .supportsGeminiThinkingLevel
        )
        assertFalse(
            ModelCapabilityInspector.inspect(LlmProviderPreset.OPENAI, "gpt-4o-mini")
                .hasAdjustableThinkingOrEffort
        )
        assertFalse(
            ModelCapabilityInspector.inspect(LlmProviderPreset.GROQ, "llama-3.3-70b-versatile")
                .hasAdjustableThinkingOrEffort
        )
    }

    @Test
    fun `anthropic assistant turn retains raw thinking block signatures alongside tool_use`() {
        val rawThinking = """{"type":"thinking","thinking":"Inspect scene first","signature":"sig_abc123"}"""
        val turn = AnthropicMessage.AssistantTurn(
            text = null,
            toolUses = listOf(AnthropicToolUse(id = "toolu_01", name = "get_scene_tree", argumentsJson = "{}")),
            rawThinkingBlocksJson = listOf(rawThinking)
        )
        assertEquals(1, turn.rawThinkingBlocksJson.size)
        assertTrue(turn.rawThinkingBlocksJson.first().contains("sig_abc123"))
        assertEquals("get_scene_tree", turn.toolUses.first().name)
    }

    @Test
    fun `tool failure tracker allows one retry then trips on two consecutive errors`() {
        val tracker = ToolFailureTracker()

        val first = tracker.recordResult(
            toolName = "read_file",
            argumentsJson = """{ "path": "res://missing.gd" }""",
            isError = true,
            errorDetail = "File not found: res://missing.gd"
        )
        assertFalse(first.shouldAbort)
        assertEquals(1, first.consecutiveErrors)

        val second = tracker.recordResult(
            toolName = "list_dir",
            argumentsJson = """{ "path": "res://unknown" }""",
            isError = true,
            errorDetail = "Directory does not exist"
        )
        assertTrue(second.shouldAbort)
        assertEquals("list_dir", second.failedToolName)
        assertEquals("Directory does not exist", second.exactError)
        assertEquals(2, second.consecutiveErrors)
        assertEquals(2, second.totalErrors)
    }

    @Test
    fun `tool failure tracker resets consecutive streak on success but aborts repeated failing approach`() {
        val tracker = ToolFailureTracker()

        val firstFail = tracker.recordResult(
            toolName = "parse_scene",
            argumentsJson = """{"scene":"res://player.tscn"}""",
            isError = true,
            errorDetail = "Parse error at line 12"
        )
        assertFalse(firstFail.shouldAbort)

        val success = tracker.recordResult(
            toolName = "get_scene_tree",
            argumentsJson = "{}",
            isError = false,
            errorDetail = ""
        )
        assertFalse(success.shouldAbort)
        assertEquals(0, success.consecutiveErrors)

        val repeatedFail = tracker.recordResult(
            toolName = "parse_scene",
            argumentsJson = "{ \"scene\" : \"res://player.tscn\" }",
            isError = true,
            errorDetail = "Parse error at line 12"
        )
        assertTrue(repeatedFail.shouldAbort)
        assertEquals("parse_scene", repeatedFail.failedToolName)
        assertEquals(1, repeatedFail.consecutiveErrors)
        assertEquals(2, repeatedFail.totalErrors)
    }

    @Test
    fun `abort and background notification strings preserve english and arabic separation`() {
        val arabicCharRegex = Regex("[\\u0600-\\u06FF]")
        val en = stringsFor(AppLanguage.ENGLISH)
        val ar = stringsFor(AppLanguage.ARABIC)

        val enAbort = en.toolFailureAbortMessage("read_file", "File not found", 2)
        val arAbort = ar.toolFailureAbortMessage("read_file", "File not found", 2)
        assertFalse(arabicCharRegex.containsMatchIn(enAbort))
        assertTrue(enAbort.contains("read_file") && enAbort.contains("File not found"))
        assertTrue(arabicCharRegex.containsMatchIn(arAbort))
        assertTrue(arAbort.contains("read_file") && arAbort.contains("File not found"))

        assertFalse(arabicCharRegex.containsMatchIn(en.backgroundNotifTitle))
        assertFalse(arabicCharRegex.containsMatchIn(en.backgroundNotifRunning(2, 10, "edit_node")))
        assertTrue(arabicCharRegex.containsMatchIn(ar.backgroundNotifTitle))
        assertTrue(arabicCharRegex.containsMatchIn(ar.backgroundNotifRunning(2, 10, "edit_node")))
    }
}
