package com.example.viewmodel

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import com.example.model.AgentConsoleUiState
import com.example.model.AgentSettings
import com.example.model.AppLanguage
import com.example.service.AgentEngine
import kotlinx.coroutines.flow.StateFlow

class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val engine: AgentEngine = AgentEngine.getInstance(application)

    val uiState: StateFlow<AgentConsoleUiState> = engine.uiState

    fun toggleDeepThinkingPlan(enabled: Boolean) = engine.toggleDeepThinkingPlan(enabled)

    fun setLanguage(language: AppLanguage) = engine.setLanguage(language)

    fun saveSettings(newSettings: AgentSettings) = engine.saveSettings(newSettings)

    fun resetSettings() = engine.resetSettings()

    fun verifyKeyAndDiscoverModels(
        draftSettings: AgentSettings,
        onResolvedSettings: ((AgentSettings) -> Unit)? = null
    ) = engine.verifyKeyAndDiscoverModels(draftSettings, onResolvedSettings)

    fun refreshTools() = engine.refreshTools()

    fun testConnections() = engine.testConnections()

    fun clearConsole() = engine.clearConsole()

    fun stopAgent() = engine.stopAgent()

    fun runAgent(rawPrompt: String) = engine.runAgent(rawPrompt)

    fun addImageAttachments(uris: List<Uri>) = engine.addAttachments(uris, expectImagesOnly = true)

    fun addFileAttachments(uris: List<Uri>) = engine.addAttachments(uris, expectImagesOnly = false)

    fun removeDraftAttachment(attachmentId: String) = engine.removeDraftAttachment(attachmentId)

    fun dismissAttachmentNotice() = engine.dismissAttachmentNotice()

    fun createNewChat() = engine.createNewChat()

    fun selectSession(sessionId: String) = engine.selectSession(sessionId)

    fun deleteSession(sessionId: String) = engine.deleteSession(sessionId)

    fun editAndResendPrompt(stepId: String, updatedText: String) =
        engine.editAndResendPrompt(stepId, updatedText)
}
