package com.example.service

import android.content.Context
import android.net.Uri
import android.util.Log
import com.example.ai.GeminiThinkingClient
import com.example.data.AttachmentProcessor
import com.example.data.ChatHistoryRepository
import com.example.data.SettingsRepository
import com.example.model.AgentConsoleUiState
import com.example.model.AgentRunStatus
import com.example.model.AgentSettings
import com.example.model.AgentStep
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
import com.example.model.ChatAttachment
import com.example.model.ChatSession
import com.example.model.ConnectionState
import com.example.model.DiscoveredModel
import com.example.model.LlmProviderPreset
import com.example.model.ServiceStatus
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.model.TestDiagnostics
import com.example.model.TokenUsage
import com.example.network.AnthropicLlmClient
import com.example.network.LlmApiException
import com.example.network.McpJsonRpcClient
import com.example.network.OpenAiLlmClient
import com.example.ui.i18n.localizedMcpSummary
import com.example.ui.i18n.stringsFor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private const val ENGINE_TAG = "AgentEngine"

class AgentEngine private constructor(
    private val appContext: Context
) : AgentLoopHost {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val settingsRepository = SettingsRepository(appContext)
    private val historyRepository = ChatHistoryRepository(appContext)
    private val mcpClient = McpJsonRpcClient()
    private val openAiClient = OpenAiLlmClient()
    private val anthropicClient = AnthropicLlmClient()
    private val geminiThinkingClient = GeminiThinkingClient()
    private val loopRunner = AgentLoopRunner(
        mcpClient = mcpClient,
        openAiClient = openAiClient,
        anthropicClient = anthropicClient,
        geminiThinkingClient = geminiThinkingClient,
        host = this
    )

    private val _uiState = MutableStateFlow(AgentConsoleUiState())
    val uiState: StateFlow<AgentConsoleUiState> = _uiState.asStateFlow()

    private var activeAgentJob: Job? = null
    private var activeVerifyJob: Job? = null
    @Volatile
    private var activeRunToken: String? = null
    @Volatile
    private var activeRunSessionId: String? = null

    init {
        engineScope.launch {
            settingsRepository.settingsFlow.collect { loaded ->
                _uiState.update { state ->
                    val strings = stringsFor(loaded.language)
                    val updatedLlmStatus = if (state.llmStatus.state == ConnectionState.UNKNOWN) {
                        state.llmStatus.copy(summary = formatLlmSummary(loaded))
                    } else {
                        state.llmStatus
                    }
                    val updatedMcpStatus = state.mcpStatus.copy(
                        summary = strings.localizedMcpSummary(
                            state = state.mcpStatus.state,
                            toolsCount = state.availableTools.size,
                            rawSummary = state.mcpStatus.summary
                        )
                    )
                    state.copy(
                        settings = loaded,
                        llmStatus = updatedLlmStatus,
                        mcpStatus = updatedMcpStatus
                    )
                }
            }
        }

        engineScope.launch {
            val snapshot = historyRepository.load()
            if (snapshot.sessions.isNotEmpty()) {
                val chosen = snapshot.sessions.firstOrNull { it.id == snapshot.activeSessionId }
                    ?: snapshot.sessions.first()
                _uiState.update { state ->
                    if (state.steps.isNotEmpty() || state.runStatus == AgentRunStatus.RUNNING) {
                        state.copy(sessions = snapshot.sessions)
                    } else {
                        state.copy(
                            sessions = snapshot.sessions,
                            activeSessionId = chosen.id,
                            steps = chosen.steps,
                            sessionTokenUsage = chosen.tokenUsage
                        )
                    }
                }
            }
        }
    }

    override fun currentState(): AgentConsoleUiState = _uiState.value

    override fun updateState(transform: (AgentConsoleUiState) -> AgentConsoleUiState) {
        _uiState.update(transform)
    }

    override fun appendStep(sessionId: String, step: AgentStep) {
        val now = System.currentTimeMillis()
        _uiState.update { state ->
            val updatedSessions = state.sessions.map { session ->
                if (session.id == sessionId) {
                    session.copy(
                        steps = session.steps + step,
                        updatedAtMs = now,
                        tokenUsage = if (sessionId == state.activeSessionId) state.sessionTokenUsage else session.tokenUsage
                    )
                } else {
                    session
                }
            }
            val updatedSteps = if (state.activeSessionId == sessionId) state.steps + step else state.steps
            state.copy(steps = updatedSteps, sessions = updatedSessions)
        }
    }

    override fun updateStep(sessionId: String, stepId: String, transform: (AgentStep) -> AgentStep) {
        val now = System.currentTimeMillis()
        _uiState.update { state ->
            val updatedSessions = state.sessions.map { session ->
                if (session.id == sessionId) {
                    session.copy(
                        steps = session.steps.map { if (it.id == stepId) transform(it) else it },
                        updatedAtMs = now
                    )
                } else {
                    session
                }
            }
            val updatedSteps = if (state.activeSessionId == sessionId) {
                state.steps.map { if (it.id == stepId) transform(it) else it }
            } else {
                state.steps
            }
            state.copy(steps = updatedSteps, sessions = updatedSessions)
        }
    }

    override fun markSessionStatus(sessionId: String, status: AgentRunStatus) {
        _uiState.update { state ->
            val updatedSessions = state.sessions.map { session ->
                if (session.id == sessionId) {
                    session.copy(tokenUsage = state.sessionTokenUsage, updatedAtMs = System.currentTimeMillis())
                } else {
                    session
                }
            }
            state.copy(
                sessions = updatedSessions,
                runStatus = if (state.activeSessionId == sessionId || activeRunSessionId == sessionId) {
                    status
                } else {
                    state.runStatus
                }
            )
        }
        persistHistoryAsync()
    }

    override fun formatLlmSummary(settings: AgentSettings): String {
        val strings = stringsFor(settings.language)
        return when (settings.providerPreset.protocol) {
            ApiProtocol.GEMINI_HIGH_THINKING -> strings.providerGeminiHigh
            ApiProtocol.OPENAI_COMPATIBLE,
            ApiProtocol.ANTHROPIC_MESSAGES ->
                settings.modelName.ifBlank { settings.providerPreset.displayName }
        }
    }

    override fun notifyBackgroundProgress(
        step: Int,
        maxSteps: Int,
        toolName: String?,
        language: AppLanguage
    ) {
        AgentBackgroundService.startOrUpdate(
            context = appContext,
            step = step,
            maxSteps = maxSteps,
            toolName = toolName,
            language = language
        )
    }

    fun toggleDeepThinkingPlan(enabled: Boolean) {
        _uiState.update { it.copy(useDeepThinkingBeforeRun = enabled) }
    }

    fun setLanguage(language: AppLanguage) {
        _uiState.update { state ->
            val strings = stringsFor(language)
            val updatedSettings = state.settings.copy(language = language)
            val updatedLlmStatus = when {
                state.llmStatus.state == ConnectionState.UNKNOWN ||
                    updatedSettings.providerPreset.protocol == ApiProtocol.GEMINI_HIGH_THINKING ->
                    state.llmStatus.copy(summary = formatLlmSummary(updatedSettings))
                state.llmStatus.state == ConnectionState.ERROR ->
                    state.llmStatus.copy(summary = strings.llmError)
                else -> state.llmStatus
            }
            val updatedMcpStatus = state.mcpStatus.copy(
                summary = strings.localizedMcpSummary(
                    state = state.mcpStatus.state,
                    toolsCount = state.availableTools.size,
                    rawSummary = state.mcpStatus.summary
                )
            )
            state.copy(
                settings = updatedSettings,
                llmStatus = updatedLlmStatus,
                mcpStatus = updatedMcpStatus
            )
        }
        engineScope.launch {
            settingsRepository.setLanguage(language)
        }
    }

    fun saveSettings(newSettings: AgentSettings) {
        _uiState.update { state ->
            val strings = stringsFor(newSettings.language)
            val providerChanged = newSettings.providerPreset != state.settings.providerPreset
            val keyChanged = newSettings.apiKey.trim() != state.settings.apiKey.trim()
            state.copy(
                settings = newSettings,
                llmStatus = ServiceStatus(ConnectionState.UNKNOWN, formatLlmSummary(newSettings)),
                mcpStatus = if (newSettings.mcpUrl != state.settings.mcpUrl) {
                    ServiceStatus(ConnectionState.UNKNOWN, strings.mcpIdle)
                } else {
                    state.mcpStatus
                },
                discoveredModels = if (providerChanged || keyChanged) emptyList() else state.discoveredModels,
                keyVerificationStatus = if (providerChanged || keyChanged) null else state.keyVerificationStatus,
                activeKeyIndex = if (keyChanged) 0 else state.activeKeyIndex
            )
        }
        engineScope.launch {
            settingsRepository.saveSettings(newSettings)
        }
    }

    fun resetSettings() {
        val defaults = AgentSettings()
        _uiState.update {
            it.copy(
                settings = defaults,
                llmStatus = ServiceStatus(ConnectionState.UNKNOWN, formatLlmSummary(defaults)),
                mcpStatus = ServiceStatus(ConnectionState.UNKNOWN, stringsFor(defaults.language).mcpIdle),
                discoveredModels = emptyList(),
                keyVerificationStatus = null,
                latestRateLimit = null,
                activeKeyIndex = 0
            )
        }
        engineScope.launch {
            settingsRepository.resetDefaults()
        }
    }

    fun verifyKeyAndDiscoverModels(
        draftSettings: AgentSettings,
        onResolvedSettings: ((AgentSettings) -> Unit)? = null
    ) {
        activeVerifyJob?.cancel()
        val strings = stringsFor(draftSettings.language)

        activeVerifyJob = engineScope.launch {
            _uiState.update {
                it.copy(
                    isVerifyingKey = true,
                    keyVerificationStatus = null,
                    activeKeyIndex = 0,
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.verifyingKeyLabel)
                )
            }

            if (draftSettings.providerPreset.protocol == ApiProtocol.GEMINI_HIGH_THINKING &&
                draftSettings.primaryApiKey().isBlank()
            ) {
                val testOutcome = runCatching { geminiThinkingClient.testConnection() }
                testOutcome.fold(
                    onSuccess = { msg ->
                        settingsRepository.saveSettings(draftSettings)
                        val modelList = listOf(
                            DiscoveredModel(
                                id = LlmProviderPreset.GEMINI_HIGH_THINKING.defaultModel,
                                displayName = "Gemini 4 Carbon (High Thinking)",
                                ownedBy = "firebase-ai-logic"
                            )
                        )
                        _uiState.update {
                            it.copy(
                                isVerifyingKey = false,
                                discoveredModels = modelList,
                                llmStatus = ServiceStatus(
                                    ConnectionState.CONNECTED,
                                    strings.providerGeminiHigh,
                                    msg
                                )
                            )
                        }
                    },
                    onFailure = { err ->
                        val msg = err.localizedMessage ?: strings.statusFailed
                        _uiState.update {
                            it.copy(
                                isVerifyingKey = false,
                                discoveredModels = emptyList(),
                                llmStatus = ServiceStatus(ConnectionState.ERROR, strings.llmError, msg)
                            )
                        }
                    }
                )
                return@launch
            }

            val result = openAiClient.verifyKeyAndDiscoverModels(
                apiKey = draftSettings.apiKey,
                preferredPreset = draftSettings.providerPreset,
                customBaseUrl = draftSettings.llmBaseUrl,
                userAgent = draftSettings.userAgent,
                anthropicClient = anthropicClient,
                onKeyRotated = { nextIdx ->
                    _uiState.update { it.copy(activeKeyIndex = nextIdx) }
                }
            )

            if (result.isSuccess) {
                val chosenModel = selectBestModelId(
                    currentModel = draftSettings.modelName,
                    preset = result.matchedPreset,
                    discovered = result.models
                )
                val resolvedSettings = draftSettings.copy(
                    providerPreset = result.matchedPreset,
                    llmBaseUrl = result.resolvedBaseUrl.ifBlank { result.matchedPreset.defaultBaseUrl },
                    modelName = chosenModel
                )
                settingsRepository.saveSettings(resolvedSettings)
                onResolvedSettings?.invoke(resolvedSettings)

                _uiState.update { state ->
                    state.copy(
                        isVerifyingKey = false,
                        discoveredModels = result.models,
                        keyVerificationStatus = result,
                        latestRateLimit = result.rateLimit ?: state.latestRateLimit,
                        llmStatus = ServiceStatus(
                            state = ConnectionState.CONNECTED,
                            summary = chosenModel.ifBlank { result.matchedPreset.displayName },
                            detail = result.message
                        )
                    )
                }
            } else {
                _uiState.update { state ->
                    state.copy(
                        isVerifyingKey = false,
                        discoveredModels = emptyList(),
                        keyVerificationStatus = result,
                        llmStatus = ServiceStatus(
                            state = ConnectionState.ERROR,
                            summary = strings.llmError,
                            detail = result.message
                        )
                    )
                }
            }
        }
    }

    private fun selectBestModelId(
        currentModel: String,
        preset: LlmProviderPreset,
        discovered: List<DiscoveredModel>
    ): String {
        if (discovered.isEmpty()) {
            return currentModel.trim().ifBlank { preset.defaultModel }
        }
        val cleanCurrent = currentModel.trim()
        if (cleanCurrent.isNotEmpty() && discovered.any { it.id == cleanCurrent }) {
            return cleanCurrent
        }
        if (discovered.any { it.id == preset.defaultModel }) {
            return preset.defaultModel
        }
        return discovered.first().id
    }

    fun refreshTools() {
        val currentSettings = _uiState.value.settings
        val strings = stringsFor(currentSettings.language)
        engineScope.launch {
            _uiState.update {
                it.copy(
                    isFetchingTools = true,
                    toolsError = null,
                    mcpStatus = ServiceStatus(ConnectionState.CHECKING, strings.mcpSyncing)
                )
            }
            try {
                val tools = mcpClient.listTools(
                    mcpUrl = currentSettings.mcpUrl,
                    userAgent = currentSettings.userAgent
                )
                _uiState.update {
                    it.copy(
                        availableTools = tools,
                        isFetchingTools = false,
                        toolsError = null,
                        mcpStatus = ServiceStatus(
                            state = ConnectionState.CONNECTED,
                            summary = strings.mcpToolsCount(tools.size),
                            detail = currentSettings.mcpUrl
                        )
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(ENGINE_TAG, "Failed to fetch MCP tools", e)
                val msg = e.localizedMessage ?: strings.mcpUnreachableTitle
                _uiState.update {
                    it.copy(
                        isFetchingTools = false,
                        toolsError = msg,
                        mcpStatus = ServiceStatus(
                            state = ConnectionState.ERROR,
                            summary = strings.mcpOffline,
                            detail = msg
                        )
                    )
                }
            }
        }
    }

    fun testConnections() {
        val currentSettings = _uiState.value.settings
        val strings = stringsFor(currentSettings.language)
        engineScope.launch {
            _uiState.update {
                it.copy(
                    isTestingConnection = true,
                    mcpStatus = ServiceStatus(ConnectionState.CHECKING, strings.mcpTesting),
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.llmTesting)
                )
            }

            val mcpDeferred = async {
                runCatching {
                    mcpClient.testConnection(
                        mcpUrl = currentSettings.mcpUrl,
                        userAgent = currentSettings.userAgent
                    )
                }
            }

            val llmDeferred = async {
                runCatching {
                    when (currentSettings.providerPreset.protocol) {
                        ApiProtocol.OPENAI_COMPATIBLE ->
                            openAiClient.fetchModels(
                                baseUrl = currentSettings.llmBaseUrl,
                                apiKey = currentSettings.apiKey,
                                userAgent = currentSettings.userAgent,
                                startingKeyIndex = _uiState.value.activeKeyIndex,
                                onKeyRotated = { nextIdx ->
                                    _uiState.update { it.copy(activeKeyIndex = nextIdx) }
                                }
                            )
                        ApiProtocol.ANTHROPIC_MESSAGES ->
                            anthropicClient.fetchModels(
                                baseUrl = currentSettings.llmBaseUrl,
                                apiKey = currentSettings.apiKey,
                                userAgent = currentSettings.userAgent,
                                startingKeyIndex = _uiState.value.activeKeyIndex,
                                onKeyRotated = { nextIdx ->
                                    _uiState.update { it.copy(activeKeyIndex = nextIdx) }
                                }
                            )
                        ApiProtocol.GEMINI_HIGH_THINKING -> {
                            val msg = geminiThinkingClient.testConnection()
                            OpenAiLlmClient.ModelsFetchOutcome(
                                models = listOf(
                                    DiscoveredModel(
                                        id = LlmProviderPreset.GEMINI_HIGH_THINKING.defaultModel,
                                        displayName = msg
                                    )
                                ),
                                rateLimit = null,
                                modelsListSupported = true
                            )
                        }
                    }
                }
            }

            val mcpResult = mcpDeferred.await()
            val llmResult = llmDeferred.await()

            val mcpStatus = mcpResult.fold(
                onSuccess = { tools ->
                    ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = strings.mcpToolsCount(tools.size),
                        detail = "${currentSettings.mcpUrl} (${tools.size})"
                    )
                },
                onFailure = { err ->
                    ServiceStatus(
                        state = ConnectionState.ERROR,
                        summary = strings.mcpError,
                        detail = err.localizedMessage ?: strings.mcpUnreachableTitle
                    )
                }
            )

            val llmShort = formatLlmSummary(currentSettings)
            val llmOutcome = llmResult.getOrNull()
            val llmStatus = llmResult.fold(
                onSuccess = { outcome ->
                    val detail = when {
                        currentSettings.providerPreset.protocol == ApiProtocol.GEMINI_HIGH_THINKING ->
                            outcome.models.firstOrNull()?.displayName ?: strings.providerGeminiHigh
                        outcome.modelsListSupported ->
                            strings.llmModelsLoadedDetail(currentSettings.providerPreset.displayName, outcome.models.size)
                        else ->
                            strings.llmReachableDetail(currentSettings.providerPreset.displayName)
                    }
                    ServiceStatus(ConnectionState.CONNECTED, llmShort, detail)
                },
                onFailure = { err ->
                    ServiceStatus(
                        state = ConnectionState.ERROR,
                        summary = strings.llmError,
                        detail = err.localizedMessage ?: strings.statusFailed
                    )
                }
            )

            val discoveredTools = mcpResult.getOrNull()
            _uiState.update { state ->
                state.copy(
                    isTestingConnection = false,
                    mcpStatus = mcpStatus,
                    llmStatus = llmStatus,
                    availableTools = discoveredTools ?: state.availableTools,
                    toolsError = mcpResult.exceptionOrNull()?.localizedMessage,
                    discoveredModels = llmOutcome?.models ?: state.discoveredModels,
                    latestRateLimit = llmOutcome?.rateLimit ?: state.latestRateLimit,
                    lastDiagnostics = TestDiagnostics(
                        mcpStatus = mcpStatus,
                        llmStatus = llmStatus,
                        discoveredToolsCount = discoveredTools?.size ?: state.availableTools.size
                    )
                )
            }
        }
    }

    // --- Attachments Staging ---

    fun addAttachments(uris: List<Uri>, expectImagesOnly: Boolean) {
        if (uris.isEmpty()) return
        val strings = stringsFor(_uiState.value.settings.language)
        engineScope.launch {
            _uiState.update { it.copy(isProcessingAttachments = true, attachmentNotice = null) }
            val result = AttachmentProcessor.stageUris(
                context = appContext,
                uris = uris,
                expectImagesOnly = expectImagesOnly,
                existingAttachments = _uiState.value.draftAttachments,
                strings = strings
            )
            _uiState.update { state ->
                state.copy(
                    isProcessingAttachments = false,
                    draftAttachments = state.draftAttachments + result.added,
                    attachmentNotice = result.warningMessage
                )
            }
        }
    }

    fun removeDraftAttachment(attachmentId: String) {
        _uiState.update { state ->
            state.copy(
                draftAttachments = state.draftAttachments.filterNot { it.id == attachmentId },
                attachmentNotice = null
            )
        }
    }

    fun dismissAttachmentNotice() {
        _uiState.update { it.copy(attachmentNotice = null) }
    }

    // --- Chat History Sessions ---

    fun createNewChat() {
        if (_uiState.value.runStatus == AgentRunStatus.RUNNING) {
            stopAgent()
        }
        val newId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        val newSession = ChatSession(
            id = newId,
            title = stringsFor(_uiState.value.settings.language).newChatLabel,
            createdAtMs = now,
            updatedAtMs = now
        )
        _uiState.update { state ->
            state.copy(
                activeSessionId = newId,
                sessions = listOf(newSession) + state.sessions.filterNot { it.steps.isEmpty() },
                steps = emptyList(),
                runStatus = AgentRunStatus.IDLE,
                currentStepIndex = 0,
                sessionTokenUsage = TokenUsage(),
                draftAttachments = emptyList(),
                attachmentNotice = null
            )
        }
        persistHistoryAsync()
    }

    fun selectSession(sessionId: String) {
        if (sessionId == _uiState.value.activeSessionId) return
        if (_uiState.value.runStatus == AgentRunStatus.RUNNING) {
            stopAgent()
        }
        val target = _uiState.value.sessions.firstOrNull { it.id == sessionId } ?: return
        _uiState.update { state ->
            state.copy(
                activeSessionId = target.id,
                steps = target.steps,
                runStatus = AgentRunStatus.IDLE,
                currentStepIndex = 0,
                sessionTokenUsage = target.tokenUsage,
                draftAttachments = emptyList(),
                attachmentNotice = null
            )
        }
        persistHistoryAsync()
    }

    fun deleteSession(sessionId: String) {
        if (sessionId == activeRunSessionId && _uiState.value.runStatus == AgentRunStatus.RUNNING) {
            stopAgent()
        }
        _uiState.update { state ->
            val remaining = state.sessions.filterNot { it.id == sessionId }
            val deletedActive = state.activeSessionId == sessionId
            val nextActive = if (deletedActive) remaining.firstOrNull() else remaining.firstOrNull { it.id == state.activeSessionId }
            state.copy(
                sessions = remaining,
                activeSessionId = nextActive?.id.orEmpty(),
                steps = if (deletedActive) nextActive?.steps.orEmpty() else state.steps,
                sessionTokenUsage = if (deletedActive) nextActive?.tokenUsage ?: TokenUsage() else state.sessionTokenUsage,
                runStatus = if (deletedActive) AgentRunStatus.IDLE else state.runStatus
            )
        }
        persistHistoryAsync()
        cleanupOrphanAttachmentsAsync()
    }

    fun clearConsole() {
        if (_uiState.value.runStatus == AgentRunStatus.RUNNING) return
        val activeId = _uiState.value.activeSessionId
        _uiState.update { state ->
            val updatedSessions = state.sessions.filterNot { it.id == activeId }
            state.copy(
                sessions = updatedSessions,
                activeSessionId = "",
                steps = emptyList(),
                runStatus = AgentRunStatus.IDLE,
                currentStepIndex = 0,
                sessionTokenUsage = TokenUsage()
            )
        }
        persistHistoryAsync()
        cleanupOrphanAttachmentsAsync()
    }

    fun editAndResendPrompt(stepId: String, updatedText: String) {
        val cleanText = updatedText.trim()
        if (cleanText.isEmpty()) return
        if (_uiState.value.runStatus == AgentRunStatus.RUNNING) {
            stopAgent()
        }

        val stateSnapshot = _uiState.value
        val targetIndex = stateSnapshot.steps.indexOfFirst { it.id == stepId && it.type == StepType.USER_PROMPT }
        if (targetIndex < 0) return

        val originalAttachments = stateSnapshot.steps[targetIndex].attachments
        val preservedPriorSteps = stateSnapshot.steps.subList(0, targetIndex)
        val sessionId = stateSnapshot.activeSessionId.ifBlank { ensureActiveSessionForPrompt(cleanText, originalAttachments) }

        _uiState.update { state ->
            val updatedSessions = state.sessions.map { s ->
                if (s.id == sessionId) {
                    val refreshedTitle = if (targetIndex == 0) {
                        ChatHistoryRepository.deriveTitle(cleanText, originalAttachments)
                    } else {
                        s.title
                    }
                    s.copy(steps = preservedPriorSteps, title = refreshedTitle, updatedAtMs = System.currentTimeMillis())
                } else {
                    s
                }
            }
            state.copy(
                sessions = updatedSessions,
                steps = preservedPriorSteps
            )
        }

        launchAgentExecution(
            sessionId = sessionId,
            prompt = cleanText,
            attachments = originalAttachments,
            priorStepsForMemory = preservedPriorSteps
        )
    }

    fun stopAgent() {
        val targetSessionId = activeRunSessionId
        activeRunToken = null
        activeRunSessionId = null
        activeAgentJob?.cancel()
        activeAgentJob = null
        AgentBackgroundService.stop(appContext)
        val stoppedText = stringsFor(_uiState.value.settings.language).statusStopped
        _uiState.update { state ->
            val fixStep: (AgentStep) -> AgentStep = { step ->
                if (step.status == StepStatus.RUNNING) step.copy(status = StepStatus.ERROR, errorDetail = stoppedText) else step
            }
            state.copy(
                steps = state.steps.map(fixStep),
                sessions = state.sessions.map { s ->
                    if (s.id == targetSessionId) s.copy(steps = s.steps.map(fixStep)) else s
                },
                runStatus = if (state.runStatus == AgentRunStatus.RUNNING) AgentRunStatus.STOPPED else state.runStatus
            )
        }
        persistHistoryAsync()
    }

    fun runAgent(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        val stagedAttachments = _uiState.value.draftAttachments
        if (prompt.isEmpty() && stagedAttachments.isEmpty()) return

        val effectivePrompt = prompt.ifBlank { "Please inspect the attached media/files." }
        val sessionId = ensureActiveSessionForPrompt(effectivePrompt, stagedAttachments)
        val priorSteps = _uiState.value.sessions.firstOrNull { it.id == sessionId }?.steps.orEmpty()

        _uiState.update { it.copy(draftAttachments = emptyList(), attachmentNotice = null) }
        launchAgentExecution(
            sessionId = sessionId,
            prompt = effectivePrompt,
            attachments = stagedAttachments,
            priorStepsForMemory = priorSteps
        )
    }

    private fun ensureActiveSessionForPrompt(
        prompt: String,
        attachments: List<ChatAttachment>
    ): String {
        val currentState = _uiState.value
        val existing = currentState.sessions.firstOrNull { it.id == currentState.activeSessionId }
        val now = System.currentTimeMillis()
        val derivedTitle = ChatHistoryRepository.deriveTitle(prompt, attachments)

        if (existing != null) {
            if (existing.steps.isEmpty()) {
                _uiState.update { state ->
                    state.copy(
                        sessions = state.sessions.map {
                            if (it.id == existing.id) it.copy(title = derivedTitle, updatedAtMs = now) else it
                        }
                    )
                }
            }
            return existing.id
        }

        val newId = UUID.randomUUID().toString()
        val newSession = ChatSession(
            id = newId,
            title = derivedTitle,
            createdAtMs = now,
            updatedAtMs = now
        )
        _uiState.update { state ->
            state.copy(
                activeSessionId = newId,
                sessions = listOf(newSession) + state.sessions
            )
        }
        return newId
    }

    private fun launchAgentExecution(
        sessionId: String,
        prompt: String,
        attachments: List<ChatAttachment>,
        priorStepsForMemory: List<AgentStep>
    ) {
        activeAgentJob?.cancel()
        val settings = _uiState.value.settings
        val strings = stringsFor(settings.language)
        val usePlan = _uiState.value.useDeepThinkingBeforeRun
        val runToken = UUID.randomUUID().toString()
        activeRunToken = runToken
        activeRunSessionId = sessionId

        AgentBackgroundService.startOrUpdate(
            context = appContext,
            step = 0,
            maxSteps = settings.maxSteps,
            toolName = null,
            language = settings.language
        )

        activeAgentJob = engineScope.launch {
            _uiState.update { state ->
                state.copy(
                    runStatus = AgentRunStatus.RUNNING,
                    currentStepIndex = 0
                )
            }

            appendStep(
                sessionId,
                AgentStep(
                    id = UUID.randomUUID().toString(),
                    stepNumber = 0,
                    type = StepType.USER_PROMPT,
                    title = strings.userPromptTitle,
                    body = prompt,
                    status = StepStatus.SUCCESS,
                    attachments = attachments
                )
            )
            persistHistoryAsync()

            try {
                if (settings.providerPreset.requiresApiKey && settings.primaryApiKey().isBlank()) {
                    throw LlmApiException(strings.apiKeyRequiredError(settings.providerPreset.displayName))
                }
                loopRunner.runFullSession(
                    sessionId = sessionId,
                    settings = settings,
                    prompt = prompt,
                    attachments = attachments,
                    priorSteps = priorStepsForMemory,
                    usePlan = usePlan
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(ENGINE_TAG, "Agent execution failed", e)
                val errorText = e.localizedMessage ?: strings.statusFailed
                if (e is LlmApiException) {
                    _uiState.update {
                        it.copy(llmStatus = ServiceStatus(ConnectionState.ERROR, strings.llmError, errorText))
                    }
                }
                appendStep(
                    sessionId,
                    AgentStep(
                        id = UUID.randomUUID().toString(),
                        stepNumber = _uiState.value.currentStepIndex,
                        type = StepType.ERROR,
                        title = strings.agentErrorTitle,
                        body = errorText,
                        status = StepStatus.ERROR,
                        errorDetail = errorText
                    )
                )
                markSessionStatus(sessionId, AgentRunStatus.ERROR)
            } finally {
                withContext(NonCancellable) {
                    persistHistoryAsync()
                    if (activeRunToken == runToken) {
                        activeRunToken = null
                        activeRunSessionId = null
                        AgentBackgroundService.stop(appContext)
                    }
                }
            }
        }
    }

    private fun persistHistoryAsync() {
        val snap = _uiState.value
        val activeId = snap.activeSessionId
        val sessions = snap.sessions
        engineScope.launch {
            historyRepository.save(activeId, sessions)
        }
    }

    private fun cleanupOrphanAttachmentsAsync() {
        val snap = _uiState.value
        val referenced = buildSet {
            snap.draftAttachments.forEach { add(it.localPath) }
            snap.sessions.forEach { s -> s.steps.forEach { st -> st.attachments.forEach { add(it.localPath) } } }
        }
        engineScope.launch(Dispatchers.IO) {
            AttachmentProcessor.cleanupUnreferencedFiles(appContext, referenced)
        }
    }

    companion object {
        @Volatile
        private var instance: AgentEngine? = null

        fun getInstance(context: Context): AgentEngine {
            return instance ?: synchronized(this) {
                instance ?: AgentEngine(context.applicationContext).also { instance = it }
            }
        }
    }
}
