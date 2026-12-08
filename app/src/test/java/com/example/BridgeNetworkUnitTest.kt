package com.example

import com.example.model.AgentSettings
import com.example.model.AppLanguage
import com.example.model.LlmProviderType
import com.example.network.HttpClients
import com.example.network.OpenAiLlmClient
import com.example.ui.i18n.stringsFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.ConnectException
import java.net.SocketTimeoutException

class BridgeNetworkUnitTest {

    @Test
    fun `openai client resolves chat completions and models urls cleanly`() {
        val client = OpenAiLlmClient()
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            client.resolveChatCompletionsUrl("https://api.openai.com/v1")
        )
        assertEquals(
            "https://api.openai.com/v1/chat/completions",
            client.resolveChatCompletionsUrl("https://api.openai.com/v1/")
        )
        assertEquals(
            "http://127.0.0.1:11434/v1/chat/completions",
            client.resolveChatCompletionsUrl("http://127.0.0.1:11434/v1/chat/completions")
        )
        assertEquals(
            "https://api.openai.com/v1/models",
            client.resolveModelsUrl("https://api.openai.com/v1/chat/completions")
        )
    }

    @Test
    fun `default agent settings match godot 4 mcp bridge defaults`() {
        val defaults = AgentSettings()
        assertEquals("http://127.0.0.1:8765", defaults.mcpUrl)
        assertEquals(LlmProviderType.OPENAI_COMPATIBLE, defaults.providerType)
        assertEquals("https://api.openai.com/v1", defaults.llmBaseUrl)
        assertEquals("gpt-4o-mini", defaults.modelName)
        assertEquals("GodotMCP-Android/1.0", defaults.userAgent)
        assertEquals(10, defaults.maxSteps)
        assertEquals(AppLanguage.ENGLISH, defaults.language)
    }

    @Test
    fun `language dictionaries separate english and arabic prompts cleanly`() {
        val arabicCharRegex = Regex("[\\u0600-\\u06FF]")
        val en = stringsFor(AppLanguage.ENGLISH)
        val ar = stringsFor(AppLanguage.ARABIC)

        assertTrue(en.samplePrompts.none { arabicCharRegex.containsMatchIn(it) })
        assertFalse(arabicCharRegex.containsMatchIn(en.settingsTitle))
        assertTrue(ar.samplePrompts.all { arabicCharRegex.containsMatchIn(it) })
        assertTrue(arabicCharRegex.containsMatchIn(ar.settingsTitle))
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
}
