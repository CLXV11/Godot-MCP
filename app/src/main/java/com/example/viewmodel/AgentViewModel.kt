package com.example.viewmodel

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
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
import com.example.model.McpTool
import com.example.model.ServiceStatus
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.model.TestDiagnostics
import com.example.model.TokenUsage
import com.example.network.AnthropicLlmClient
import com.example.network.AnthropicMessage
import com.example.network.AnthropicToolResultItem
import com.example.network.ContextBudgetManager
import com.example.network.HttpClients
import com.example.network.LlmApiException
import com.example.network.McpBridgeException
import com.example.network.McpJsonRpcClient
import com.example.network.OpenAiLlmClient
import com.example.network.OpenAiMessage
import com.example.ui.i18n.stringsFor
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val TAG = "AgentViewModel"
private const val MAX_UI_RESULT_CHARS = 40_000

class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application.applicationContext)
    private val mcpClient = McpJsonRpcClient()
    private val openAiClient = OpenAiLlmClient()
    private val anthropicClient = AnthropicLlmClient()
    private val geminiThinkingClient = GeminiThinkingClient()

    private val _uiState = MutableStateFlow(AgentConsoleUiState())
    val uiState: StateFlow<AgentConsoleUiState> = _uiState.asStateFlow()

    private var activeAgentJob: Job? = null
    private var activeVerifyJob: Job? = null

    init {
        viewModelScope.launch {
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

    private fun formatLlmSummary(settings: AgentSettings): String {
        val strings = stringsFor(settings.language)
        return when (settings.providerPreset.protocol) {
            ApiProtocol.GEMINI_HIGH_THINKING -> strings.providerGeminiHigh
            ApiProtocol.OPENAI_COMPATIBLE,
            ApiProtocol.ANTHROPIC_MESSAGES ->
                settings.modelName.ifBlank { settings.providerPreset.displayName }
        }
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
        viewModelScope.launch {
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
        viewModelScope.launch {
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
        viewModelScope.launch {
            settingsRepository.resetDefaults()
        }
    }

    fun verifyKeyAndDiscoverModels(
        draftSettings: AgentSettings,
        onResolvedSettings: ((AgentSettings) -> Unit)? = null
    ) {
        activeVerifyJob?.cancel()
        val strings = stringsFor(draftSettings.language)

        activeVerifyJob = viewModelScope.launch {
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
        viewModelScope.launch {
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
                Log.e(TAG, "Failed to fetch MCP tools", e)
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
        viewModelScope.launch {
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
                    ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = llmShort,
                        detail = detail
                    )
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
        activeAgentJob?.cancel()
        activeAgentJob = null
        val stoppedText = stringsFor(_uiState.value.settings.language).statusStopped
        _uiState.update { state ->
            val updatedSteps = state.steps.map { step ->
                if (step.status == StepStatus.RUNNING) {
                    step.copy(
                        status = StepStatus.ERROR,
                        errorDetail = stoppedText
                    )
                } else {
                    step
                }
            }
            state.copy(
                steps = updatedSteps,
                runStatus = AgentRunStatus.STOPPED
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

        activeAgentJob = viewModelScope.launch {
            _uiState.update { state ->
                state.copy(
                    runStatus = AgentRunStatus.RUNNING,
                    currentStepIndex = 0,
                    sessionTokenUsage = TokenUsage()
                )
            }

            appendStep(
                AgentStep(
                    id = newId(),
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

                // 1. Ensure we have fresh Godot MCP tools before invoking the agent
                val tools = ensureToolsLoaded(settings)

                // 2. Optional Gemini 4 Carbon High-Thinking pre-execution planning step
                var deepPlanContext: String? = null
                if (usePlan) {
                    deepPlanContext = executeDeepThinkingPlan(settings, prompt, tools)
                }

                // 3. Execute Autonomous Multi-Step Agent Loop using the selected real protocol
                when (settings.providerPreset.protocol) {
                    ApiProtocol.OPENAI_COMPATIBLE ->
                        executeOpenAiAgentLoop(settings, prompt, tools, deepPlanContext)
                    ApiProtocol.ANTHROPIC_MESSAGES ->
                        executeAnthropicAgentLoop(settings, prompt, tools, deepPlanContext)
                    ApiProtocol.GEMINI_HIGH_THINKING ->
                        executeGeminiAgentLoop(settings, prompt, tools, deepPlanContext)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Agent execution failed", e)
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
                        id = newId(),
                        stepNumber = _uiState.value.currentStepIndex,
                        type = StepType.ERROR,
                        title = strings.agentErrorTitle,
                        body = errorText,
                        status = StepStatus.ERROR,
                        errorDetail = errorText
                    )
                )
                _uiState.update { it.copy(runStatus = AgentRunStatus.ERROR) }
            }
        }
    }

    private suspend fun ensureToolsLoaded(settings: AgentSettings): List<McpTool> {
        val strings = stringsFor(settings.language)
        _uiState.update {
            it.copy(
                isFetchingTools = true,
                mcpStatus = ServiceStatus(ConnectionState.CHECKING, strings.mcpSyncing)
            )
        }
        return try {
            val tools = mcpClient.listTools(settings.mcpUrl, settings.userAgent)
            _uiState.update {
                it.copy(
                    availableTools = tools,
                    isFetchingTools = false,
                    toolsError = null,
                    mcpStatus = ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = strings.mcpToolsCount(tools.size),
                        detail = settings.mcpUrl
                    )
                )
            }
            tools
        } catch (e: CancellationException) {
            throw e
        } catch (e: McpBridgeException) {
            _uiState.update {
                it.copy(
                    isFetchingTools = false,
                    toolsError = e.message,
                    mcpStatus = ServiceStatus(
                        state = ConnectionState.ERROR,
                        summary = strings.mcpOffline,
                        detail = e.message
                    )
                )
            }
            throw e
        }
    }

    private suspend fun executeDeepThinkingPlan(
        settings: AgentSettings,
        prompt: String,
        tools: List<McpTool>
    ): String {
        val strings = stringsFor(settings.language)
        val planStepId = newId()
        val started = System.currentTimeMillis()
        appendStep(
            AgentStep(
                id = planStepId,
                stepNumber = 0,
                type = StepType.THINKING_PLAN,
                title = strings.highThinkingPlanTitle,
                body = strings.testingLabel,
                status = StepStatus.RUNNING
            )
        )

        return try {
            val planText = geminiThinkingClient.generateThinkingPlan(
                userPrompt = prompt,
                tools = tools,
                language = settings.language,
                reasoningEffort = settings.reasoningEffort,
                onStreamChunk = { partial ->
                    updateStep(planStepId) { step ->
                        step.copy(body = partial)
                    }
                }
            )
            val elapsed = System.currentTimeMillis() - started
            updateStep(planStepId) { step ->
                step.copy(
                    body = planText.ifBlank { strings.statusDone },
                    status = StepStatus.SUCCESS,
                    durationMs = elapsed
                )
            }
            planText
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "High thinking plan step failed", e)
            val err = e.localizedMessage ?: strings.statusFailed
            updateStep(planStepId) { step ->
                step.copy(
                    status = StepStatus.ERROR,
                    errorDetail = err,
                    durationMs = System.currentTimeMillis() - started
                )
            }
            ""
        }
    }

    private fun buildAgentSystemPrompt(
        language: AppLanguage,
        deepPlanContext: String?
    ): String {
        val languageInstruction = when (language) {
            AppLanguage.ARABIC ->
                "Respond exclusively in clear, natural Arabic while keeping Godot/MCP technical terms (node types, GDScript identifiers, tool names) accurate."
            AppLanguage.ENGLISH ->
                "Respond exclusively in clear, concise English."
        }
        return buildString {
            appendLine("You are an autonomous Godot 4 AI Agent connected to a live Godot 4 editor via MCP tools.")
            appendLine("Inspect available tools carefully, execute only valid tool names with valid JSON arguments, verify changes, and provide a concise final summary.")
            appendLine(languageInstruction)
            if (!deepPlanContext.isNullOrBlank()) {
                appendLine()
                appendLine("High-Thinking Execution Plan:")
                appendLine(deepPlanContext)
            }
        }
    }

    private suspend fun executeOpenAiAgentLoop(
        settings: AgentSettings,
        userPrompt: String,
        tools: List<McpTool>,
        deepPlanContext: String?
    ) {
        val strings = stringsFor(settings.language)
        if (settings.llmBaseUrl.isBlank()) {
            throw LlmApiException("LLM Base URL is empty.")
        }

        val systemContent = buildAgentSystemPrompt(settings.language, deepPlanContext)
        val messages = mutableListOf<OpenAiMessage>(
            OpenAiMessage.System(systemContent),
            OpenAiMessage.User(userPrompt)
        )

        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)
        for (step in 1..maxSteps) {
            val windowedMessages = ContextBudgetManager.applyOpenAiSlidingWindow(
                messages = messages,
                maxRecentTurns = settings.contextWindowTurns
            )

            _uiState.update {
                it.copy(
                    currentStepIndex = step,
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.stepCounterLabel(step, maxSteps))
                )
            }

            val llmStarted = System.currentTimeMillis()
            val turnResult = openAiClient.createChatCompletion(
                settings = settings,
                messages = windowedMessages,
                tools = tools,
                startingKeyIndex = _uiState.value.activeKeyIndex,
                onKeyRotated = { nextIdx ->
                    _uiState.update { it.copy(activeKeyIndex = nextIdx) }
                }
            )
            val llmElapsed = System.currentTimeMillis() - llmStarted

            _uiState.update { state ->
                state.copy(
                    llmStatus = ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = formatLlmSummary(settings)
                    ),
                    sessionTokenUsage = turnResult.usage?.let { state.sessionTokenUsage + it }
                        ?: state.sessionTokenUsage,
                    latestRateLimit = turnResult.rateLimit ?: state.latestRateLimit
                )
            }

            if (!turnResult.reasoningText.isNullOrBlank()) {
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.REASONING,
                        title = strings.reasoningTitle(step),
                        body = turnResult.reasoningText,
                        status = StepStatus.SUCCESS,
                        durationMs = llmElapsed
                    )
                )
            }

            if (turnResult.toolCalls.isEmpty()) {
                val baseText = turnResult.assistantText.ifBlank { strings.statusDone }
                val finalBody = if (turnResult.finishReason == "length") {
                    "$baseText\n\n[${strings.truncatedOutputNotice}]"
                } else {
                    baseText
                }
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.ASSISTANT_FINAL,
                        title = strings.finalResponseTitle(step),
                        body = finalBody,
                        status = StepStatus.SUCCESS,
                        durationMs = llmElapsed
                    )
                )
                _uiState.update { it.copy(runStatus = AgentRunStatus.COMPLETED) }
                return
            }

            if (turnResult.assistantText.isNotBlank()) {
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.REASONING,
                        title = strings.reasoningTitle(step),
                        body = turnResult.assistantText,
                        status = StepStatus.SUCCESS
                    )
                )
            }

            messages.add(
                OpenAiMessage.Assistant(
                    content = turnResult.assistantText.ifBlank { null },
                    toolCalls = turnResult.toolCalls,
                    extraContentJson = turnResult.extraContentJson
                )
            )

            for (call in turnResult.toolCalls) {
                val execution = executeValidatedToolCall(
                    settings = settings,
                    availableTools = tools,
                    stepNumber = step,
                    toolName = call.name,
                    argumentsJson = call.argumentsJson
                )
                messages.add(
                    OpenAiMessage.ToolResult(
                        toolCallId = call.id,
                        name = call.name,
                        content = execution.modelFeedback
                    )
                )
            }
        }

        appendStep(
            AgentStep(
                id = newId(),
                stepNumber = maxSteps,
                type = StepType.ERROR,
                title = strings.maxStepsReachedTitle(maxSteps),
                body = strings.maxStepsReachedBody(maxSteps),
                status = StepStatus.ERROR,
                errorDetail = strings.maxStepsReachedBody(maxSteps)
            )
        )
        _uiState.update { it.copy(runStatus = AgentRunStatus.MAX_STEPS_REACHED) }
    }

    private suspend fun executeAnthropicAgentLoop(
        settings: AgentSettings,
        userPrompt: String,
        tools: List<McpTool>,
        deepPlanContext: String?
    ) {
        val strings = stringsFor(settings.language)
        if (settings.llmBaseUrl.isBlank()) {
            throw LlmApiException("Anthropic Base URL is empty.")
        }

        val systemPrompt = buildAgentSystemPrompt(settings.language, deepPlanContext)
        val messages = mutableListOf<AnthropicMessage>(
            AnthropicMessage.UserText(userPrompt)
        )

        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)
        for (step in 1..maxSteps) {
            val windowedMessages = ContextBudgetManager.applyAnthropicSlidingWindow(
                messages = messages,
                maxRecentTurns = settings.contextWindowTurns
            )

            _uiState.update {
                it.copy(
                    currentStepIndex = step,
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.stepCounterLabel(step, maxSteps))
                )
            }

            val llmStarted = System.currentTimeMillis()
            val turnResult = anthropicClient.createMessageTurn(
                settings = settings,
                systemPrompt = systemPrompt,
                messages = windowedMessages,
                tools = tools,
                startingKeyIndex = _uiState.value.activeKeyIndex,
                onKeyRotated = { nextIdx ->
                    _uiState.update { it.copy(activeKeyIndex = nextIdx) }
                }
            )
            val llmElapsed = System.currentTimeMillis() - llmStarted

            _uiState.update { state ->
                state.copy(
                    llmStatus = ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = formatLlmSummary(settings)
                    ),
                    sessionTokenUsage = turnResult.usage?.let { state.sessionTokenUsage + it }
                        ?: state.sessionTokenUsage,
                    latestRateLimit = turnResult.rateLimit ?: state.latestRateLimit
                )
            }

            if (!turnResult.reasoningText.isNullOrBlank()) {
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.REASONING,
                        title = strings.reasoningTitle(step),
                        body = turnResult.reasoningText,
                        status = StepStatus.SUCCESS,
                        durationMs = llmElapsed
                    )
                )
            }

            if (turnResult.toolUses.isEmpty()) {
                val baseText = turnResult.assistantText.ifBlank { strings.statusDone }
                val finalBody = if (turnResult.stopReason == "max_tokens") {
                    "$baseText\n\n[${strings.truncatedOutputNotice}]"
                } else {
                    baseText
                }
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.ASSISTANT_FINAL,
                        title = strings.finalResponseTitle(step),
                        body = finalBody,
                        status = StepStatus.SUCCESS,
                        durationMs = llmElapsed
                    )
                )
                _uiState.update { it.copy(runStatus = AgentRunStatus.COMPLETED) }
                return
            }

            if (turnResult.assistantText.isNotBlank()) {
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.REASONING,
                        title = strings.reasoningTitle(step),
                        body = turnResult.assistantText,
                        status = StepStatus.SUCCESS
                    )
                )
            }

            messages.add(
                AnthropicMessage.AssistantTurn(
                    text = turnResult.assistantText.ifBlank { null },
                    toolUses = turnResult.toolUses,
                    rawThinkingBlocksJson = turnResult.rawThinkingBlocksJson
                )
            )

            val toolResults = mutableListOf<AnthropicToolResultItem>()
            for (call in turnResult.toolUses) {
                val execution = executeValidatedToolCall(
                    settings = settings,
                    availableTools = tools,
                    stepNumber = step,
                    toolName = call.name,
                    argumentsJson = call.argumentsJson
                )
                toolResults.add(
                    AnthropicToolResultItem(
                        toolUseId = call.id,
                        content = execution.modelFeedback,
                        isError = execution.isError
                    )
                )
            }
            messages.add(AnthropicMessage.UserToolResults(toolResults))
        }

        appendStep(
            AgentStep(
                id = newId(),
                stepNumber = maxSteps,
                type = StepType.ERROR,
                title = strings.maxStepsReachedTitle(maxSteps),
                body = strings.maxStepsReachedBody(maxSteps),
                status = StepStatus.ERROR,
                errorDetail = strings.maxStepsReachedBody(maxSteps)
            )
        )
        _uiState.update { it.copy(runStatus = AgentRunStatus.MAX_STEPS_REACHED) }
    }

    private suspend fun executeGeminiAgentLoop(
        settings: AgentSettings,
        userPrompt: String,
        tools: List<McpTool>,
        deepPlanContext: String?
    ) {
        val strings = stringsFor(settings.language)
        val history = mutableListOf<Content>()
        var nextInput = buildString {
            appendLine("User request:")
            appendLine(userPrompt)
            if (!deepPlanContext.isNullOrBlank()) {
                appendLine()
                appendLine("Pre-computed plan:")
                appendLine(deepPlanContext)
            }
        }

        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)
        for (step in 1..maxSteps) {
            val windowedHistory = ContextBudgetManager.applyGeminiSlidingWindow(
                history = history,
                maxRecentTurns = settings.contextWindowTurns
            )
            _uiState.update {
                it.copy(
                    currentStepIndex = step,
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.stepCounterLabel(step, maxSteps))
                )
            }

            val streamStepId = newId()
            appendStep(
                AgentStep(
                    id = streamStepId,
                    stepNumber = step,
                    type = StepType.REASONING,
                    title = strings.reasoningTitle(step),
                    body = strings.testingLabel,
                    status = StepStatus.RUNNING
                )
            )

            val startMs = System.currentTimeMillis()
            val decision = geminiThinkingClient.runAgentTurn(
                history = windowedHistory,
                latestMessage = nextInput,
                tools = tools,
                stepIndex = step,
                maxSteps = maxSteps,
                language = settings.language,
                reasoningEffort = settings.reasoningEffort,
                onStreamChunk = { partial ->
                    updateStep(streamStepId) { s -> s.copy(body = partial) }
                }
            )
            val elapsed = System.currentTimeMillis() - startMs

            _uiState.update {
                it.copy(
                    llmStatus = ServiceStatus(ConnectionState.CONNECTED, strings.providerGeminiHigh)
                )
            }

            updateStep(streamStepId) { s ->
                s.copy(
                    body = decision.thought ?: decision.finalAnswer ?: "${decision.toolCalls.size}",
                    status = StepStatus.SUCCESS,
                    durationMs = elapsed
                )
            }

            history.add(content("user") { text(nextInput) })
            history.add(
                content("model") {
                    text(
                        decision.finalAnswer
                            ?: decision.thought
                            ?: "Calling ${decision.toolCalls.joinToString { it.name }}"
                    )
                }
            )

            if (decision.toolCalls.isEmpty()) {
                appendStep(
                    AgentStep(
                        id = newId(),
                        stepNumber = step,
                        type = StepType.ASSISTANT_FINAL,
                        title = strings.finalResponseTitle(step),
                        body = decision.finalAnswer ?: strings.statusDone,
                        status = StepStatus.SUCCESS,
                        durationMs = elapsed
                    )
                )
                _uiState.update { it.copy(runStatus = AgentRunStatus.COMPLETED) }
                return
            }

            val resultsArray = JSONArray()
            for (call in decision.toolCalls) {
                val execution = executeValidatedToolCall(
                    settings = settings,
                    availableTools = tools,
                    stepNumber = step,
                    toolName = call.name,
                    argumentsJson = call.argumentsJson
                )
                resultsArray.put(
                    JSONObject().apply {
                        put("tool", call.name)
                        put("isError", execution.isError)
                        put("content", execution.modelFeedback)
                    }
                )
            }

            nextInput = "Tool execution results:\n${resultsArray.toString()}\nDecide the next tool_calls or provide final_answer."
        }

        appendStep(
            AgentStep(
                id = newId(),
                stepNumber = maxSteps,
                type = StepType.ERROR,
                title = strings.maxStepsReachedTitle(maxSteps),
                body = strings.maxStepsReachedBody(maxSteps),
                status = StepStatus.ERROR,
                errorDetail = strings.maxStepsReachedBody(maxSteps)
            )
        )
        _uiState.update { it.copy(runStatus = AgentRunStatus.MAX_STEPS_REACHED) }
    }

    private data class ToolCallExecutionOutcome(
        val modelFeedback: String,
        val isError: Boolean
    )

    private suspend fun executeValidatedToolCall(
        settings: AgentSettings,
        availableTools: List<McpTool>,
        stepNumber: Int,
        toolName: String,
        argumentsJson: String
    ): ToolCallExecutionOutcome {
        val strings = stringsFor(settings.language)
        val stepCardId = newId()
        val prettyArgs = HttpClients.prettyJson(argumentsJson)
        appendStep(
            AgentStep(
                id = stepCardId,
                stepNumber = stepNumber,
                type = StepType.TOOL_CALL,
                title = toolName,
                toolName = toolName,
                argumentsJson = prettyArgs,
                status = StepStatus.RUNNING
            )
        )

        // 1. Validate tool exists in MCP tools/list
        if (availableTools.none { it.name == toolName }) {
            val validNames = availableTools.joinToString(", ") { it.name }.ifBlank { "none" }
            val err = "${strings.unknownToolError(toolName)} Available tools: $validNames"
            updateStep(stepCardId) { existing ->
                existing.copy(
                    status = StepStatus.ERROR,
                    errorDetail = err,
                    durationMs = 0L
                )
            }
            return ToolCallExecutionOutcome(modelFeedback = err, isError = true)
        }

        // 2. Validate JSON arguments form a valid JSON object before invoking MCP
        val cleanArgs = argumentsJson.trim().ifBlank { "{}" }
        val argsValidError = runCatching { JSONObject(cleanArgs) }.exceptionOrNull()
        if (argsValidError != null) {
            val err = "Invalid JSON arguments for tool '$toolName': ${argsValidError.localizedMessage}"
            updateStep(stepCardId) { existing ->
                existing.copy(
                    status = StepStatus.ERROR,
                    errorDetail = err,
                    durationMs = 0L
                )
            }
            return ToolCallExecutionOutcome(modelFeedback = err, isError = true)
        }

        val toolStart = System.currentTimeMillis()
        return try {
            val result = mcpClient.callTool(
                mcpUrl = settings.mcpUrl,
                userAgent = settings.userAgent,
                toolName = toolName,
                argumentsJson = cleanArgs
            )
            val elapsed = System.currentTimeMillis() - toolStart
            val uiJson = capText(HttpClients.prettyJson(result.rawJson), MAX_UI_RESULT_CHARS)
            val boundedModelFeedback = ContextBudgetManager.minifyAndTruncateToolOutput(
                rawOutput = result.contentText,
                maxChars = settings.maxToolOutputChars
            )

            updateStep(stepCardId) { existing ->
                existing.copy(
                    body = capText(result.contentText, MAX_UI_RESULT_CHARS),
                    resultJson = uiJson,
                    status = if (result.isError) StepStatus.ERROR else StepStatus.SUCCESS,
                    errorDetail = if (result.isError) result.contentText else null,
                    durationMs = elapsed
                )
            }
            ToolCallExecutionOutcome(
                modelFeedback = boundedModelFeedback,
                isError = result.isError
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - toolStart
            val err = e.localizedMessage ?: strings.toolErrorTitle
            updateStep(stepCardId) { existing ->
                existing.copy(
                    status = StepStatus.ERROR,
                    errorDetail = err,
                    durationMs = elapsed
                )
            }
            ToolCallExecutionOutcome(
                modelFeedback = "Tool execution error: $err",
                isError = true
            )
        }
    }

    private fun capText(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val omitted = text.length - maxChars
        return text.take(maxChars) + "\n...[truncated $omitted chars]"
    }

    private fun appendStep(step: AgentStep) {
        _uiState.update { it.copy(steps = it.steps + step) }
    }

    private fun updateStep(stepId: String, transform: (AgentStep) -> AgentStep) {
        _uiState.update { state ->
            state.copy(
                steps = state.steps.map { if (it.id == stepId) transform(it) else it }
            )
        }
    }

    private fun newId(): String = UUID.randomUUID().toString()
}
