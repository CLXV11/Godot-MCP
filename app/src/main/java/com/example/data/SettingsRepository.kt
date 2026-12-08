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
import com.example.model.AppLanguage
import com.example.model.LlmProviderType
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
        val PROVIDER_TYPE = stringPreferencesKey("provider_type")
        val LLM_BASE_URL = stringPreferencesKey("llm_base_url")
        val API_KEY = stringPreferencesKey("api_key")
        val MODEL_NAME = stringPreferencesKey("model_name")
        val USER_AGENT = stringPreferencesKey("user_agent")
        val MAX_STEPS = intPreferencesKey("max_steps")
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
            val providerName = prefs[Keys.PROVIDER_TYPE]
            val provider = LlmProviderType.entries.firstOrNull { it.name == providerName }
                ?: LlmProviderType.OPENAI_COMPATIBLE
            val langCode = prefs[Keys.LANGUAGE]
            val language = AppLanguage.entries.firstOrNull { it.code == langCode }
                ?: AppLanguage.ENGLISH
            AgentSettings(
                mcpUrl = prefs[Keys.MCP_URL]?.ifBlank { AgentSettings.DEFAULT_MCP_URL }
                    ?: AgentSettings.DEFAULT_MCP_URL,
                providerType = provider,
                llmBaseUrl = prefs[Keys.LLM_BASE_URL]?.ifBlank { AgentSettings.DEFAULT_LLM_BASE_URL }
                    ?: AgentSettings.DEFAULT_LLM_BASE_URL,
                apiKey = prefs[Keys.API_KEY] ?: "",
                modelName = prefs[Keys.MODEL_NAME]?.ifBlank { AgentSettings.DEFAULT_MODEL_NAME }
                    ?: AgentSettings.DEFAULT_MODEL_NAME,
                userAgent = prefs[Keys.USER_AGENT]?.ifBlank { AgentSettings.DEFAULT_USER_AGENT }
                    ?: AgentSettings.DEFAULT_USER_AGENT,
                maxSteps = (prefs[Keys.MAX_STEPS] ?: AgentSettings.DEFAULT_MAX_STEPS)
                    .coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT),
                language = language
            )
        }

    suspend fun saveSettings(settings: AgentSettings) {
        context.settingsDataStore.edit { prefs ->
            prefs[Keys.MCP_URL] = settings.mcpUrl.trim().ifBlank { AgentSettings.DEFAULT_MCP_URL }
            prefs[Keys.PROVIDER_TYPE] = settings.providerType.name
            prefs[Keys.LLM_BASE_URL] = settings.llmBaseUrl.trim().ifBlank { AgentSettings.DEFAULT_LLM_BASE_URL }
            prefs[Keys.API_KEY] = settings.apiKey.trim()
            prefs[Keys.MODEL_NAME] = settings.modelName.trim().ifBlank { AgentSettings.DEFAULT_MODEL_NAME }
            prefs[Keys.USER_AGENT] = settings.userAgent.trim().ifBlank { AgentSettings.DEFAULT_USER_AGENT }
            prefs[Keys.MAX_STEPS] = settings.maxSteps.coerceIn(
                AgentSettings.MIN_STEPS,
                AgentSettings.MAX_STEPS_LIMIT
            )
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
