package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.AgentSettings
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
import com.example.model.LlmProviderPreset
import com.example.model.ReasoningEffort
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "godot_mcp_agent_settings"
)

class SettingsRepository(private val context: Context) {

    private object Keys {
        val MCP_URL = stringPreferencesKey("mcp_url")
        val PROVIDER_PRESET_ID = stringPreferencesKey("provider_preset_id")
        val LEGACY_PROVIDER_TYPE = stringPreferencesKey("provider_type")
        val LLM_BASE_URL = stringPreferencesKey("llm_base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val USER_AGENT = stringPreferencesKey("user_agent")
        val MAX_STEPS = intPreferencesKey("max_steps")
        val CONTEXT_WINDOW_TURNS = intPreferencesKey("context_window_turns")
        val MAX_TOOL_OUTPUT_CHARS = intPreferencesKey("max_tool_output_chars")
        val REASONING_EFFORT = stringPreferencesKey("reasoning_effort")
        val LANGUAGE = stringPreferencesKey("app_language")
    }

    val settingsFlow: Flow<AgentSettings> = context.settingsDataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            val presetId = prefs[Keys.PROVIDER_PRESET_ID]
            val legacyProviderType = prefs[Keys.LEGACY_PROVIDER_TYPE]
            val preset = when {
                presetId != null -> LlmProviderPreset.fromId(presetId)
                legacyProviderType == "GEMINI_HIGH_THINKING" -> LlmProviderPreset.GEMINI_HIGH_THINKING
                else -> LlmProviderPreset.OPENAI
            }

            val langCode = prefs[Keys.LANGUAGE]
            val language = AppLanguage.entries.firstOrNull { it.code == langCode }
                ?: AppLanguage.ENGLISH

            val storedBaseUrl = prefs[Keys.LLM_BASE_URL].orEmpty()
            val resolvedBaseUrl = if (preset.protocol == ApiProtocol.GEMINI_HIGH_THINKING) {
                storedBaseUrl
            } else {
                storedBaseUrl.ifBlank { preset.defaultBaseUrl }
            }

            val resolvedModel = prefs[Keys.MODEL_NAME]?.ifBlank { preset.defaultModel }
                ?: preset.defaultModel

            AgentSettings(
                mcpUrl = prefs[Keys.MCP_URL]?.ifBlank { AgentSettings.DEFAULT_MCP_URL }
                    ?: AgentSettings.DEFAULT_MCP_URL,
                providerPreset = preset,
                llmBaseUrl = resolvedBaseUrl,
                apiKey = prefs[Keys.API_KEY] ?: "",
                modelName = resolvedModel,
                userAgent = prefs[Keys.USER_AGENT]?.ifBlank { AgentSettings.DEFAULT_USER_AGENT }
                    ?: AgentSettings.DEFAULT_USER_AGENT,
                maxSteps = (prefs[Keys.MAX_STEPS] ?: AgentSettings.DEFAULT_MAX_STEPS)
                    .coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT),
                contextWindowTurns = (prefs[Keys.CONTEXT_WINDOW_TURNS] ?: AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS)
                    .coerceIn(AgentSettings.MIN_CONTEXT_TURNS, AgentSettings.MAX_CONTEXT_TURNS),
                maxToolOutputChars = (prefs[Keys.MAX_TOOL_OUTPUT_CHARS] ?: AgentSettings.DEFAULT_MAX_TOOL_OUTPUT_CHARS)
                    .coerceIn(AgentSettings.MIN_TOOL_OUTPUT_CHARS, AgentSettings.MAX_TOOL_OUTPUT_CHARS_LIMIT),
                reasoningEffort = ReasoningEffort.fromId(prefs[Keys.REASONING_EFFORT]),
                language = language
            )
        }

    suspend fun saveSettings(settings: AgentSettings) {
        val preset = settings.providerPreset
        val cleanBaseUrl = settings.llmBaseUrl.trim().let { url ->
            if (preset.protocol == ApiProtocol.GEMINI_HIGH_THINKING) url
            else url.ifBlank { preset.defaultBaseUrl }
        }
        val cleanModel = settings.modelName.trim().ifBlank { preset.defaultModel }
        val normalizedKeys = settings.apiKey
            .lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .joinToString("\n")

        context.settingsDataStore.edit { prefs ->
            prefs[Keys.MCP_URL] = settings.mcpUrl.trim().ifBlank { AgentSettings.DEFAULT_MCP_URL }
            prefs[Keys.PROVIDER_PRESET_ID] = preset.id
            prefs[Keys.LLM_BASE_URL] = cleanBaseUrl
            prefs[Keys.API_KEY] = normalizedKeys
            prefs[Keys.MODEL_NAME] = cleanModel
            prefs[Keys.USER_AGENT] = settings.userAgent.trim().ifBlank { AgentSettings.DEFAULT_USER_AGENT }
            prefs[Keys.MAX_STEPS] = settings.maxSteps.coerceIn(
                AgentSettings.MIN_STEPS,
                AgentSettings.MAX_STEPS_LIMIT
            )
            prefs[Keys.CONTEXT_WINDOW_TURNS] = settings.contextWindowTurns.coerceIn(
                AgentSettings.MIN_CONTEXT_TURNS,
                AgentSettings.MAX_CONTEXT_TURNS
            )
            prefs[Keys.MAX_TOOL_OUTPUT_CHARS] = settings.maxToolOutputChars.coerceIn(
                AgentSettings.MIN_TOOL_OUTPUT_CHARS,
                AgentSettings.MAX_TOOL_OUTPUT_CHARS_LIMIT
            )
            prefs[Keys.REASONING_EFFORT] = settings.reasoningEffort.id
            prefs[Keys.LANGUAGE] = settings.language.code
        }
    }

    suspend fun setLanguage(language: AppLanguage) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.LANGUAGE] = language.code
        }
    }

    suspend fun resetDefaults() {
        saveSettings(AgentSettings())
    }
}
