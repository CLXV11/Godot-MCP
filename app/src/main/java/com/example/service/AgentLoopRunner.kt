package com.example.service

import android.util.Log
import com.example.ai.GeminiThinkingClient
import com.example.model.AgentConsoleUiState
import com.example.model.AgentRunStatus
import com.example.model.AgentSettings
import com.example.model.AgentStep
import com.example.model.ApiProtocol
import com.example.model.AppLanguage
import com.example.model.ConnectionState
import com.example.model.McpTool
import com.example.model.ServiceStatus
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.model.ToolFailureTracker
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
import com.example.ui.i18n.AppStrings
import com.example.ui.i18n.stringsFor
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val TAG = "AgentLoopRunner"
private const val MAX_UI_RESULT_CHARS = 40_000
private const val MAX_FINAL_ERROR_DISPLAY_CHARS = 1_600

internal interface AgentLoopHost {
    fun currentState(): AgentConsoleUiState
    fun updateState(transform: (AgentConsoleUiState) -> AgentConsoleUiState)
    fun appendStep(step: AgentStep)
    fun updateStep(stepId: String, transform: (AgentStep) -> AgentStep)
    fun formatLlmSummary(settings: AgentSettings): String
    fun notifyBackgroundProgress(step: Int, maxSteps: Int, toolName: String?, language: AppLanguage)
}

internal class AgentLoopRunner(
    private val mcpClient: McpJsonRpcClient,
    private val openAiClient: OpenAiLlmClient,
    private val anthropicClient: AnthropicLlmClient,
    private val geminiThinkingClient: GeminiThinkingClient,
    private val host: AgentLoopHost
) {
    private data class ToolCallExecutionOutcome(
        val modelFeedback: String,
        val isError: Boolean,
        val errorDetail: String? = null
    )

    suspend fun runFullSession(
        settings: AgentSettings,
        prompt: String,
        usePlan: Boolean
    ) {
        val tools = ensureToolsLoaded(settings)

        var deepPlanContext: String? = null
        if (usePlan) {
            deepPlanContext = executeDeepThinkingPlan(settings, prompt, tools)
        }

        when (settings.providerPreset.protocol) {
            ApiProtocol.OPENAI_COMPATIBLE ->
                executeOpenAiAgentLoop(settings, prompt, tools, deepPlanContext)
            ApiProtocol.ANTHROPIC_MESSAGES ->
                executeAnthropicAgentLoop(settings, prompt, tools, deepPlanContext)
            ApiProtocol.GEMINI_HIGH_THINKING ->
                executeGeminiAgentLoop(settings, prompt, tools, deepPlanContext)
        }
    }

    private suspend fun ensureToolsLoaded(settings: AgentSettings): List<McpTool> {
        val strings = stringsFor(settings.language)
        host.updateState {
            it.copy(
                isFetchingTools = true,
                mcpStatus = ServiceStatus(ConnectionState.CHECKING, strings.mcpSyncing)
            )
        }
        return try {
            val tools = mcpClient.listTools(settings.mcpUrl, settings.userAgent)
            host.updateState {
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
            host.updateState {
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
        host.appendStep(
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
                    host.updateStep(planStepId) { step -> step.copy(body = partial) }
                }
            )
            val elapsed = System.currentTimeMillis() - started
            host.updateStep(planStepId) { step ->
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
            host.updateStep(planStepId) { step ->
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
            appendLine("Error Handling Rule: If an MCP tool returns an error (such as tool error, file not found, parse error, or invalid arguments), report the exact error transparently to the user instead of guessing paths, fabricating parameters, or retrying in a loop. Check an authoritative listing tool at most once; if the next attempt fails, immediately stop calling tools and explain clearly why the task could not be completed.")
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
        val failureTracker = ToolFailureTracker()
        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)

        for (step in 1..maxSteps) {
            host.notifyBackgroundProgress(step, maxSteps, null, settings.language)
            val windowedMessages = ContextBudgetManager.applyOpenAiSlidingWindow(
                messages = messages,
                maxRecentTurns = settings.contextWindowTurns
            )

            host.updateState {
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
                startingKeyIndex = host.currentState().activeKeyIndex,
                onKeyRotated = { nextIdx ->
                    host.updateState { it.copy(activeKeyIndex = nextIdx) }
                }
            )
            val llmElapsed = System.currentTimeMillis() - llmStarted

            host.updateState { state ->
                state.copy(
                    llmStatus = ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = host.formatLlmSummary(settings)
                    ),
                    sessionTokenUsage = turnResult.usage?.let { state.sessionTokenUsage + it }
                        ?: state.sessionTokenUsage,
                    latestRateLimit = turnResult.rateLimit ?: state.latestRateLimit
                )
            }

            if (!turnResult.reasoningText.isNullOrBlank()) {
                host.appendStep(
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
                emitFinalSuccessReply(
                    step = step,
                    text = turnResult.assistantText,
                    truncated = turnResult.finishReason == "length",
                    durationMs = llmElapsed,
                    strings = strings
                )
                return
            }

            if (turnResult.assistantText.isNotBlank()) {
                host.appendStep(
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
                host.notifyBackgroundProgress(step, maxSteps, call.name, settings.language)
                val execution = executeValidatedToolCall(
                    settings = settings,
                    availableTools = tools,
                    stepNumber = step,
                    toolName = call.name,
                    argumentsJson = call.argumentsJson
                )
                val failureDecision = failureTracker.recordResult(
                    toolName = call.name,
                    argumentsJson = call.argumentsJson,
                    isError = execution.isError,
                    errorDetail = execution.errorDetail ?: execution.modelFeedback
                )
                if (failureDecision.shouldAbort) {
                    abortForRepeatedToolFailures(step, failureDecision, strings)
                    return
                }
                messages.add(
                    OpenAiMessage.ToolResult(
                        toolCallId = call.id,
                        name = call.name,
                        content = execution.modelFeedback
                    )
                )
            }
        }

        emitMaxStepsReached(maxSteps, strings)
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
        val failureTracker = ToolFailureTracker()
        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)

        for (step in 1..maxSteps) {
            host.notifyBackgroundProgress(step, maxSteps, null, settings.language)
            val windowedMessages = ContextBudgetManager.applyAnthropicSlidingWindow(
                messages = messages,
                maxRecentTurns = settings.contextWindowTurns
            )

            host.updateState {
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
                startingKeyIndex = host.currentState().activeKeyIndex,
                onKeyRotated = { nextIdx ->
                    host.updateState { it.copy(activeKeyIndex = nextIdx) }
                }
            )
            val llmElapsed = System.currentTimeMillis() - llmStarted

            host.updateState { state ->
                state.copy(
                    llmStatus = ServiceStatus(
                        state = ConnectionState.CONNECTED,
                        summary = host.formatLlmSummary(settings)
                    ),
                    sessionTokenUsage = turnResult.usage?.let { state.sessionTokenUsage + it }
                        ?: state.sessionTokenUsage,
                    latestRateLimit = turnResult.rateLimit ?: state.latestRateLimit
                )
            }

            if (!turnResult.reasoningText.isNullOrBlank()) {
                host.appendStep(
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
                emitFinalSuccessReply(
                    step = step,
                    text = turnResult.assistantText,
                    truncated = turnResult.stopReason == "max_tokens",
                    durationMs = llmElapsed,
                    strings = strings
                )
                return
            }

            if (turnResult.assistantText.isNotBlank()) {
                host.appendStep(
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
                host.notifyBackgroundProgress(step, maxSteps, call.name, settings.language)
                val execution = executeValidatedToolCall(
                    settings = settings,
                    availableTools = tools,
                    stepNumber = step,
                    toolName = call.name,
                    argumentsJson = call.argumentsJson
                )
                val failureDecision = failureTracker.recordResult(
                    toolName = call.name,
                    argumentsJson = call.argumentsJson,
                    isError = execution.isError,
                    errorDetail = execution.errorDetail ?: execution.modelFeedback
                )
                if (failureDecision.shouldAbort) {
                    abortForRepeatedToolFailures(step, failureDecision, strings)
                    return
                }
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

        emitMaxStepsReached(maxSteps, strings)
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
        val failureTracker = ToolFailureTracker()
        val maxSteps = settings.maxSteps.coerceIn(AgentSettings.MIN_STEPS, AgentSettings.MAX_STEPS_LIMIT)

        for (step in 1..maxSteps) {
            host.notifyBackgroundProgress(step, maxSteps, null, settings.language)
            val windowedHistory = ContextBudgetManager.applyGeminiSlidingWindow(
                history = history,
                maxRecentTurns = settings.contextWindowTurns
            )
            host.updateState {
                it.copy(
                    currentStepIndex = step,
                    llmStatus = ServiceStatus(ConnectionState.CHECKING, strings.stepCounterLabel(step, maxSteps))
                )
            }

            val streamStepId = newId()
            host.appendStep(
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
                    host.updateStep(streamStepId) { s -> s.copy(body = partial) }
                }
            )
            val elapsed = System.currentTimeMillis() - startMs

            host.updateState {
                it.copy(llmStatus = ServiceStatus(ConnectionState.CONNECTED, strings.providerGeminiHigh))
            }

            host.updateStep(streamStepId) { s ->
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
                emitFinalSuccessReply(
                    step = step,
                    text = decision.finalAnswer.orEmpty(),
                    truncated = false,
                    durationMs = elapsed,
                    strings = strings
                )
                return
            }

            val resultsArray = JSONArray()
            for (call in decision.toolCalls) {
                host.notifyBackgroundProgress(step, maxSteps, call.name, settings.language)
                val execution = executeValidatedToolCall(
                    settings = settings,
                    availableTools = tools,
                    stepNumber = step,
                    toolName = call.name,
                    argumentsJson = call.argumentsJson
                )
                val failureDecision = failureTracker.recordResult(
                    toolName = call.name,
                    argumentsJson = call.argumentsJson,
                    isError = execution.isError,
                    errorDetail = execution.errorDetail ?: execution.modelFeedback
                )
                if (failureDecision.shouldAbort) {
                    abortForRepeatedToolFailures(step, failureDecision, strings)
                    return
                }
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

        emitMaxStepsReached(maxSteps, strings)
    }

    private fun emitFinalSuccessReply(
        step: Int,
        text: String,
        truncated: Boolean,
        durationMs: Long,
        strings: AppStrings
    ) {
        val baseText = text.ifBlank { strings.statusDone }
        val finalBody = if (truncated) "$baseText\n\n[${strings.truncatedOutputNotice}]" else baseText
        host.appendStep(
            AgentStep(
                id = newId(),
                stepNumber = step,
                type = StepType.ASSISTANT_FINAL,
                title = strings.finalResponseTitle(step),
                body = finalBody,
                status = StepStatus.SUCCESS,
                durationMs = durationMs
            )
        )
        host.updateState { it.copy(runStatus = AgentRunStatus.COMPLETED) }
    }

    private fun abortForRepeatedToolFailures(
        stepNumber: Int,
        decision: ToolFailureTracker.FailureDecision,
        strings: AppStrings
    ) {
        val cleanError = capText(decision.exactError, MAX_FINAL_ERROR_DISPLAY_CHARS)
        host.appendStep(
            AgentStep(
                id = newId(),
                stepNumber = stepNumber,
                type = StepType.ASSISTANT_FINAL,
                title = strings.finalResponseTitle(stepNumber),
                body = strings.toolFailureAbortMessage(
                    decision.failedToolName,
                    cleanError,
                    decision.totalErrors
                ),
                status = StepStatus.ERROR,
                errorDetail = cleanError
            )
        )
        host.updateState { it.copy(runStatus = AgentRunStatus.ERROR) }
    }

    private fun emitMaxStepsReached(maxSteps: Int, strings: AppStrings) {
        host.appendStep(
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
        host.updateState { it.copy(runStatus = AgentRunStatus.MAX_STEPS_REACHED) }
    }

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
        host.appendStep(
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

        if (availableTools.none { it.name == toolName }) {
            val validNames = availableTools.joinToString(", ") { it.name }.ifBlank { "none" }
            val err = "${strings.unknownToolError(toolName)} Available tools: $validNames"
            host.updateStep(stepCardId) { existing ->
                existing.copy(status = StepStatus.ERROR, errorDetail = err, durationMs = 0L)
            }
            return ToolCallExecutionOutcome(modelFeedback = err, isError = true, errorDetail = err)
        }

        val cleanArgs = argumentsJson.trim().ifBlank { "{}" }
        val argsValidError = runCatching { JSONObject(cleanArgs) }.exceptionOrNull()
        if (argsValidError != null) {
            val err = "Invalid JSON arguments for tool '$toolName': ${argsValidError.localizedMessage}"
            host.updateStep(stepCardId) { existing ->
                existing.copy(status = StepStatus.ERROR, errorDetail = err, durationMs = 0L)
            }
            return ToolCallExecutionOutcome(modelFeedback = err, isError = true, errorDetail = err)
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

            host.updateStep(stepCardId) { existing ->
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
                isError = result.isError,
                errorDetail = if (result.isError) result.contentText.ifBlank { result.rawJson } else null
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val elapsed = System.currentTimeMillis() - toolStart
            val err = e.localizedMessage ?: strings.toolErrorTitle
            host.updateStep(stepCardId) { existing ->
                existing.copy(status = StepStatus.ERROR, errorDetail = err, durationMs = elapsed)
            }
            ToolCallExecutionOutcome(
                modelFeedback = "Tool execution error: $err",
                isError = true,
                errorDetail = err
            )
        }
    }

    private fun capText(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        val omitted = text.length - maxChars
        return text.take(maxChars) + "\n...[truncated $omitted chars]"
    }

    private fun newId(): String = UUID.randomUUID().toString()
}
