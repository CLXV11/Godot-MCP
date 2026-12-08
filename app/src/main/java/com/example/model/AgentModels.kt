package com.example.model

enum class AppLanguage(val code: String, val nativeLabel: String) {
    ENGLISH("en", "English"),
    ARABIC("ar", "العربية")
}

data class AgentSettings(
    val mcpUrl: String = DEFAULT_MCP_URL,
    val providerPreset: LlmProviderPreset = LlmProviderPreset.OPENAI,
    val llmBaseUrl: String = LlmProviderPreset.OPENAI.defaultBaseUrl,
    val apiKey: String = "",
    val modelName: String = LlmProviderPreset.OPENAI.defaultModel,
    val userAgent: String = DEFAULT_USER_AGENT,
    val maxSteps: Int = DEFAULT_MAX_STEPS,
    val language: AppLanguage = AppLanguage.ENGLISH
) {
    companion object {
        const val DEFAULT_MCP_URL = "http://127.0.0.1:8765"
        const val DEFAULT_LLM_BASE_URL = "https://api.openai.com/v1"
        const val DEFAULT_MODEL_NAME = "gpt-4o-mini"
        const val DEFAULT_USER_AGENT = "GodotMCP-Android/1.0"
        const val DEFAULT_MAX_STEPS = 10
        const val MIN_STEPS = 1
        const val MAX_STEPS_LIMIT = 30
    }
}

enum class ConnectionState {
    UNKNOWN,
    CHECKING,
    CONNECTED,
    ERROR
}

data class ServiceStatus(
    val state: ConnectionState = ConnectionState.UNKNOWN,
    val summary: String = "Idle",
    val detail: String? = null
)

data class McpTool(
    val name: String,
    val description: String,
    val inputSchemaJson: String
)

data class McpToolCallResult(
    val toolName: String,
    val isError: Boolean,
    val rawJson: String,
    val contentText: String
)

enum class StepType {
    USER_PROMPT,
    THINKING_PLAN,
    REASONING,
    TOOL_CALL,
    ASSISTANT_FINAL,
    ERROR
}

enum class StepStatus {
    RUNNING,
    SUCCESS,
    ERROR
}

data class AgentStep(
    val id: String,
    val stepNumber: Int,
    val type: StepType,
    val title: String,
    val body: String = "",
    val toolName: String? = null,
    val argumentsJson: String? = null,
    val resultJson: String? = null,
    val status: StepStatus = StepStatus.SUCCESS,
    val errorDetail: String? = null,
    val durationMs: Long? = null,
    val timestampMs: Long = System.currentTimeMillis()
)

enum class AgentRunStatus {
    IDLE,
    RUNNING,
    COMPLETED,
    MAX_STEPS_REACHED,
    ERROR,
    STOPPED
}

data class TestDiagnostics(
    val mcpStatus: ServiceStatus = ServiceStatus(),
    val llmStatus: ServiceStatus = ServiceStatus(),
    val discoveredToolsCount: Int = 0
)

data class AgentConsoleUiState(
    val settings: AgentSettings = AgentSettings(),
    val mcpStatus: ServiceStatus = ServiceStatus(ConnectionState.UNKNOWN, "MCP Idle"),
    val llmStatus: ServiceStatus = ServiceStatus(ConnectionState.UNKNOWN, "OpenAI"),
    val availableTools: List<McpTool> = emptyList(),
    val isFetchingTools: Boolean = false,
    val toolsError: String? = null,
    val steps: List<AgentStep> = emptyList(),
    val runStatus: AgentRunStatus = AgentRunStatus.IDLE,
    val currentStepIndex: Int = 0,
    val isTestingConnection: Boolean = false,
    val lastDiagnostics: TestDiagnostics? = null,
    val useDeepThinkingBeforeRun: Boolean = false,
    val discoveredModels: List<DiscoveredModel> = emptyList(),
    val isVerifyingKey: Boolean = false,
    val keyVerificationStatus: KeyVerificationResult? = null,
    val sessionTokenUsage: TokenUsage = TokenUsage(),
    val latestRateLimit: RateLimitInfo? = null
)
