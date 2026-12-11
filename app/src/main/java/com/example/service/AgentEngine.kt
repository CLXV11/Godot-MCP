package com.example.service

import android.content.Context
import android.util.Log
import com.example.ai.GeminiThinkingClient
import com.example.data.SettingsRepository
import com.example.model.AgentConsoleUiState
import com.example.model.AgentRunStatus
import com.example.model.AgentSettings
import com.example.model.AgentStep
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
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

    init {
        engineScope.launch {
            settingsRepository.settingsFlow.collect { loaded ->
                _uiState.update { state ->
                    val updatedLlmStatus = if (state.llmStatus.state == ConnectionState.UNKNOWN) {
                        state.llmStatus.copy(summary = formatLlmSummary(loaded))
                    } else {
                        state.llmStatus
                    }
                    state.copy(
                        settings = loaded,
                        llmStatus = updatedLlmStatus
                    )
                }
            }
        }
    }

    override fun currentState(): AgentConsoleUiState = _uiState.value

    override fun updateState(transform: (AgentConsoleUiState) -> AgentConsoleUiState) {
        _uiState.update(transform)
    }

    override fun appendStep(step: AgentStep) {
        _uiState.update { it.copy(steps = it.steps + step) }
    }

    override fun updateStep(stepId: String, transform: (AgentStep) -> AgentStep) {
        _uiState.update { state ->
            state.copy(steps = state.steps.map { if (it.id == stepId) transform(it) else it })
        }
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
            val updatedSettings = state.settings.copy(language = language)
            val updatedLlmStatus = if (state.llmStatus.state == ConnectionState.UNKNOWN ||
                updatedSettings.providerPreset.protocol == ApiProtocol.GEMINI_HIGH_THINKING
            ) {
                state.llmStatus.copy(summary = formatLlmSummary(updatedSettings))
            } else {
                state.llmStatus
            }
            state.copy(
                settings = updatedSettings,
                llmStatus = updatedLlmStatus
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
                            "${currentSettings.providerPreset.displayName} (${outcome.models.size} models)"
                        else ->
                            "${currentSettings.providerPreset.displayName} reachable"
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

    fun clearConsole() {
        if (_uiState.value.runStatus == AgentRunStatus.RUNNING) return
        _uiState.update {
            it.copy(
                steps = emptyList(),
                runStatus = AgentRunStatus.IDLE,
                currentStepIndex = 0,
                sessionTokenUsage = TokenUsage()
            )
        }
    }

    fun stopAgent() {
        activeRunToken = null
        activeAgentJob?.cancel()
        activeAgentJob = null
        AgentBackgroundService.stop(appContext)
        val stoppedText = stringsFor(_uiState.value.settings.language).statusStopped
        _uiState.update { state ->
            val updatedSteps = state.steps.map { step ->
                if (step.status == StepStatus.RUNNING) {
                    step.copy(status = StepStatus.ERROR, errorDetail = stoppedText)
                } else {
                    step
                }
            }
            state.copy(
                steps = updatedSteps,
                runStatus = if (state.runStatus == AgentRunStatus.RUNNING) {
                    AgentRunStatus.STOPPED
                } else {
                    state.runStatus
                }
            )
        }
    }

    fun runAgent(rawPrompt: String) {
        val prompt = rawPrompt.trim()
        if (prompt.isEmpty()) return

        activeAgentJob?.cancel()
        val settings = _uiState.value.settings
        val strings = stringsFor(settings.language)
        val usePlan = _uiState.value.useDeepThinkingBeforeRun
        val runToken = UUID.randomUUID().toString()
        activeRunToken = runToken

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
                    currentStepIndex = 0,
                    sessionTokenUsage = TokenUsage()
                )
            }

            appendStep(
                AgentStep(
                    id = UUID.randomUUID().toString(),
                    stepNumber = 0,
                    type = StepType.USER_PROMPT,
                    title = strings.userPromptTitle,
                    body = prompt,
                    status = StepStatus.SUCCESS
                )
            )

            try {
                if (settings.providerPreset.requiresApiKey && settings.primaryApiKey().isBlank()) {
                    throw LlmApiException(strings.apiKeyRequiredError(settings.providerPreset.displayName))
                }
                loopRunner.runFullSession(
                    settings = settings,
                    prompt = prompt,
                    usePlan = usePlan
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(ENGINE_TAG, "Agent execution failed", e)
                val errorText = e.localizedMessage ?: strings.statusFailed
                if (e is LlmApiException) {
                    _uiState.update {
                        it.copy(
                            llmStatus = ServiceStatus(ConnectionState.ERROR, strings.llmError, errorText)
                        )
                    }
                }
                appendStep(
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
                _uiState.update { it.copy(runStatus = AgentRunStatus.ERROR) }
            } finally {
                withContext(NonCancellable) {
                    if (activeRunToken == runToken) {
                        activeRunToken = null
                        AgentBackgroundService.stop(appContext)
                    }
                }
            }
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
