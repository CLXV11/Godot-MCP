package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.SettingsRepository
import com.example.model.AgentSettings
import com.example.model.LlmProviderPreset
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// API 36 Robolectric requires Java 21; CI uses JDK 17, so run host tests on API 35.
@Config(sdk = [35])
class ExampleRobolectricTest {

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Godot MCP", appName)
    }

    @Test
    fun `settings repository persists and restores configuration`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val repo = SettingsRepository(context)
        val custom = AgentSettings(
            mcpUrl = "http://127.0.0.1:9001",
            providerPreset = LlmProviderPreset.ANTHROPIC,
            llmBaseUrl = "https://openrouter.ai/api/v1",
            apiKey = "sk-test-123",
            modelName = "deepseek/deepseek-chat",
            userAgent = "GodotBridge/2.0",
            maxSteps = 15
        )
        repo.saveSettings(custom)
        val loaded = repo.settingsFlow.first()
        assertEquals(custom, loaded)
    }
}
