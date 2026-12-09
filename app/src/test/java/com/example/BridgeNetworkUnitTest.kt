package com.example

import com.example.model.AgentSettings
import com.example.model.ApiKeyDetector
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
import com.example.model.LlmProviderPreset
import com.example.model.TokenUsage
import com.example.network.AnthropicLlmClient
import com.example.network.HttpClients
import com.example.network.OpenAiLlmClient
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

        assertTrue(en.samplePrompts.none { arabicCharRegex.containsMatchIn(it) })
        assertFalse(arabicCharRegex.containsMatchIn(en.settingsTitle))
        assertFalse(arabicCharRegex.containsMatchIn(en.verifyKeyAndModels))
        assertTrue(ar.samplePrompts.all { arabicCharRegex.containsMatchIn(it) })
        assertTrue(arabicCharRegex.containsMatchIn(ar.settingsTitle))
        assertTrue(arabicCharRegex.containsMatchIn(ar.verifyKeyAndModels))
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
        val tc = com.example.network.OpenAiToolCall(
            id = "call_1",
            name = "get_scene",
            argumentsJson = "{}",
            rawToolCallJson = raw
        )
        assertTrue(tc.rawToolCallJson?.contains("thought_signature") == true)
    }
}
