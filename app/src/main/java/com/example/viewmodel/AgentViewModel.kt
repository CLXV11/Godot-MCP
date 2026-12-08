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
import com.example.model.AppLanguage
import com.example.model.ConnectionState
import com.example.model.LlmProviderType
import com.example.model.McpTool
import com.example.model.ServiceStatus
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.model.TestDiagnostics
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

class AgentViewModel(application: Application) : AndroidViewModel(application) {

    private val settingsRepository = SettingsRepository(application.applicationContext)
    private val mcpClient = McpJsonRpcClient()
    private val openAiClient = OpenAiLlmClient()
    private val geminiThinkingClient = GeminiThinkingClient()

    private val _uiState = MutableStateFlow(AgentConsoleUiState())
    val uiState: StateFlow<AgentConsoleUiState> = _uiState.asStateFlow()

    private var activeAgentJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settingsFlow.collect { loaded ->
                _uiState.update { state ->
                    val updatedLlmStatus = if (state.llmStatus.state == ConnectionState.UNKNOWN) {
                        val label = when (loaded.providerType) {
                            LlmProviderType.OPENAI_COMPATIBLE -> loaded.modelName.ifBlank { "OpenAI" }
                            LlmProviderType.GEMINI_HIGH_THINKING -> stringsFor(loaded.language).providerGeminiHigh
                        }
                        state.llmStatus.copy(summary = label)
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

    fun toggleDeepThinkingPlan(enabled: Boolean) {
        _uiState.update { it.copy(useDeepThinkingBeforeRun = enabled) }
    }

    fun toggleLanguage() {
        val current = _uiState.value.settings.language
        val next = if (current == AppLanguage.ENGLISH) AppLanguage.ARABIC else AppLanguage.ENGLISH
        setLanguage(next)
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            settingsRepository.setLanguage(language)
        }
    }

    fun saveSettings(newSettings: AgentSettings) {
        viewModelScope.launch {
            settingsRepository.saveSettings(newSettings)
            _uiState.update { state ->
                val strings = stringsFor(newSettings.language)
                val llmLabel = when (newSettings.providerType) {
                    LlmProviderType.OPENAI_COMPATIBLE -> newSettings.modelName.ifBlank { "OpenAI" }
                    LlmProviderType.GEMINI_HIGH_THINKING -> strings.providerGeminiHigh
                }
                state.copy(
                    llmStatus = ServiceStatus(ConnectionState.UNKNOWN, llmLabel),
                    mcpStatus = if (newSettings.mcpUrl != state.settings.mcpUrl) {
                        ServiceStatus(ConnectionState.UNKNOWN, strings.mcpIdle)
                    } else {
                        state.mcpStatus
                    }
                )
            }
        }
    }

    fun resetSettings() {
        viewModelScope.launch {
            settingsRepository.resetDefaults()
        }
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
                    when (currentSettings.providerType) {
                        LlmProviderType.OPENAI_COMPATIBLE ->
                            openAiClient.testConnection(currentSettings)
                        LlmProviderType.GEMINI_HIGH_THINKING ->
                            geminiThinkingClient.testConnection()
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

            val llmShort = when (currentSettings.providerType) {
                LlmProviderType.OPENAI_COMPATIBLE -> currentSettings.modelName.ifBlank { "OpenAI" }
                LlmProviderType.GEMINI_HIGH_THINKING -> strings.providerGeminiHigh
            }

            val llmStatus = llmResult.fold(
                onSuccess = { detail ->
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
                currentStepIndex = 0
            )
        }
    }

    fun stopAgent() {
        activeAgentJob?.cancel()
        activeAgentJob = null
        _uiState.update { state ->
            val updatedSteps = state.steps.map { step ->
                if (step.status == StepStatus.RUNNING) {
                    step.copy(
                        status = StepStatus.ERROR,
                        errorDetail = "Execution stopped by user."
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
                    currentStepIndex = 0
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
                // 1. Ensure we have fresh Godot MCP tools before invoking the agent
                val tools = ensureToolsLoaded(settings)

                // 2. Optional Gemini 4 Carbon High-Thinking pre-execution planning step
                var deepPlanContext: String? = null
                if (usePlan) {
                    deepPlanContext = executeDeepThinkingPlan(settings, prompt, tools)
                }

                // 3. Execute Autonomous Multi-Step Agent Loop
                when (settings.providerType) {
                    LlmProviderType.OPENAI_COMPATIBLE ->
                        executeOpenAiAgentLoop(settings, prompt, tools, deepPlanContext)
                    LlmProviderType.GEMINI_HIGH_THINKING ->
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

        val languageInstruction = when (settings.language) {
            AppLanguage.ARABIC ->
                "Respond exclusively in clear, natural Arabic while keeping Godot/MCP technical terms (node types, GDScript identifiers, tool names) accurate."
            AppLanguage.ENGLISH ->
                "Respond exclusively in clear, concise English."
        }

        val systemContent = buildString {
            appendLine("You are an autonomous Godot 4 AI Agent connected to a live Godot 4 editor via MCP tools.")
            appendLine("Inspect available tools carefully, execute the exact sequence of MCP tool calls needed to fulfill the user's request, verify changes, and provide a concise final summary.")
            appendLine(languageInstruction)
            if (!deepPlanContext.isNullOrBlank()) {
                appendLine()
                appendLine("High-Thinking Execution Plan:")
                appendLine(deepPlanContext)
            }
        }

        val messages = mutableListOf<OpenAiMessage>(
            OpenAiMessage.System(systemContent),
            OpenAiMessage.User(userPrompt)
        )

        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)
        for (step in 1..maxSteps) {
            _uiState.update {
                it.copy(
                    currentStepIndex = step,
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.stepCounterLabel(step, maxSteps))
                )
            }

            val llmStarted = System.currentTimeMillis()
            val turnResult = openAiClient.createChatCompletion(
                settings = settings,
                messages = messages,
                tools = tools
            )
            val llmElapsed = System.currentTimeMillis() - llmStarted

            _uiState.update {
                it.copy(
                    llmStatus = ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = settings.modelName.ifBlank { "OpenAI" }
                    )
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
                val finalBody = turnResult.assistantText.ifBlank { strings.statusDone }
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
                    toolCalls = turnResult.toolCalls
                )
            )

            for (call in turnResult.toolCalls) {
                val stepCardId = newId()
                val prettyArgs = HttpClients.prettyJson(call.argumentsJson)
                appendStep(
                    AgentStep(
                        id = stepCardId,
                        stepNumber = step,
                        type = StepType.TOOL_CALL,
                        title = call.name,
                        toolName = call.name,
                        argumentsJson = prettyArgs,
                        status = StepStatus.RUNNING
                    )
                )

                val toolStart = System.currentTimeMillis()
                val toolOutputForModel: String = try {
                    val result = mcpClient.callTool(
                        mcpUrl = settings.mcpUrl,
                        userAgent = settings.userAgent,
                        toolName = call.name,
                        argumentsJson = call.argumentsJson
                    )
                    val elapsed = System.currentTimeMillis() - toolStart
                    val prettyResult = HttpClients.prettyJson(result.rawJson)
                    updateStep(stepCardId) { existing ->
                        existing.copy(
                            body = result.contentText,
                            resultJson = prettyResult,
                            status = if (result.isError) StepStatus.ERROR else StepStatus.SUCCESS,
                            errorDetail = if (result.isError) result.contentText else null,
                            durationMs = elapsed
                        )
                    }
                    result.contentText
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
                    "Tool execution error: $err"
                }

                messages.add(
                    OpenAiMessage.ToolResult(
                        toolCallId = call.id,
                        name = call.name,
                        content = toolOutputForModel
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
                history = history.toList(),
                latestMessage = nextInput,
                tools = tools,
                stepIndex = step,
                maxSteps = maxSteps,
                language = settings.language,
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
                val cardId = newId()
                appendStep(
                    AgentStep(
                        id = cardId,
                        stepNumber = step,
                        type = StepType.TOOL_CALL,
                        title = call.name,
                        toolName = call.name,
                        argumentsJson = HttpClients.prettyJson(call.argumentsJson),
                        status = StepStatus.RUNNING
                    )
                )

                val toolStart = System.currentTimeMillis()
                val toolResultPayload = try {
                    val res = mcpClient.callTool(
                        mcpUrl = settings.mcpUrl,
                        userAgent = settings.userAgent,
                        toolName = call.name,
                        argumentsJson = call.argumentsJson
                    )
                    val toolElapsed = System.currentTimeMillis() - toolStart
                    updateStep(cardId) { s ->
                        s.copy(
                            body = res.contentText,
                            resultJson = HttpClients.prettyJson(res.rawJson),
                            status = if (res.isError) StepStatus.ERROR else StepStatus.SUCCESS,
                            errorDetail = if (res.isError) res.contentText else null,
                            durationMs = toolElapsed
                        )
                    }
                    JSONObject().apply {
                        put("tool", call.name)
                        put("isError", res.isError)
                        put("content", res.contentText)
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val toolElapsed = System.currentTimeMillis() - toolStart
                    val err = e.localizedMessage ?: strings.toolErrorTitle
                    updateStep(cardId) { s ->
                        s.copy(
                            status = StepStatus.ERROR,
                            errorDetail = err,
                            durationMs = toolElapsed
                        )
                    }
                    JSONObject().apply {
                        put("tool", call.name)
                        put("isError", true)
                        put("error", err)
                    }
                }
                resultsArray.put(toolResultPayload)
            }

            nextInput = "Tool execution results:\n${resultsArray.toString(2)}\nDecide the next tool_calls or provide final_answer."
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
