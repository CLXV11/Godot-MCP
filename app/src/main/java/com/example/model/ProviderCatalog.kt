package com.example.model

enum class ApiProtocol {
    OPENAI_COMPATIBLE,
    ANTHROPIC_MESSAGES,
    GEMINI_HIGH_THINKING
}

enum class LlmProviderPreset(
    val id: String,
    val displayName: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val protocol: ApiProtocol,
    val requiresApiKey: Boolean = true,
    val mirrorBaseUrls: List<String> = emptyList()
) {
    OPENAI(
        id = "openai",
        displayName = "OpenAI",
        defaultBaseUrl = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    ANTHROPIC(
        id = "anthropic",
        displayName = "Claude (Anthropic)",
        defaultBaseUrl = "https://api.anthropic.com/v1",
        defaultModel = "claude-sonnet-4-20250514",
        protocol = ApiProtocol.ANTHROPIC_MESSAGES
    ),
    GROQ(
        id = "groq",
        displayName = "Groq",
        defaultBaseUrl = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    DEEPSEEK(
        id = "deepseek",
        displayName = "DeepSeek",
        defaultBaseUrl = "https://api.deepseek.com",
        defaultModel = "deepseek-chat",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    QWEN(
        id = "qwen",
        displayName = "Qwen (DashScope)",
        defaultBaseUrl = "https://dashscope-intl.aliyuncs.com/compatible-mode/v1",
        defaultModel = "qwen-plus",
        protocol = ApiProtocol.OPENAI_COMPATIBLE,
        mirrorBaseUrls = listOf("https://dashscope.aliyuncs.com/compatible-mode/v1")
    ),
    GLM(
        id = "glm",
        displayName = "GLM (Zhipu AI)",
        defaultBaseUrl = "https://open.bigmodel.cn/api/paas/v4",
        defaultModel = "glm-4-plus",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    KIMI(
        id = "kimi",
        displayName = "Kimi (Moonshot)",
        defaultBaseUrl = "https://api.moonshot.ai/v1",
        defaultModel = "moonshot-v1-auto",
        protocol = ApiProtocol.OPENAI_COMPATIBLE,
        mirrorBaseUrls = listOf("https://api.moonshot.cn/v1")
    ),
    OPENROUTER(
        id = "openrouter",
        displayName = "OpenRouter",
        defaultBaseUrl = "https://openrouter.ai/api/v1",
        defaultModel = "openai/gpt-4o-mini",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    MISTRAL(
        id = "mistral",
        displayName = "Mistral AI",
        defaultBaseUrl = "https://api.mistral.ai/v1",
        defaultModel = "mistral-large-latest",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    XAI(
        id = "xai",
        displayName = "xAI (Grok)",
        defaultBaseUrl = "https://api.x.ai/v1",
        defaultModel = "grok-3-mini",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    GEMINI_BYOK(
        id = "gemini_byok",
        displayName = "Gemini (API Key)",
        defaultBaseUrl = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-2.5-flash",
        protocol = ApiProtocol.OPENAI_COMPATIBLE
    ),
    GEMINI_HIGH_THINKING(
        id = "gemini_high_thinking",
        displayName = "Gemini 4 Carbon (High)",
        defaultBaseUrl = "",
        defaultModel = "gemini-4-carbon",
        protocol = ApiProtocol.GEMINI_HIGH_THINKING,
        requiresApiKey = false
    ),
    CUSTOM(
        id = "custom",
        displayName = "Custom / Ollama",
        defaultBaseUrl = "http://127.0.0.1:11434/v1",
        defaultModel = "qwen2.5-coder",
        protocol = ApiProtocol.OPENAI_COMPATIBLE,
        requiresApiKey = false
    );

    companion object {
        fun fromId(id: String?): LlmProviderPreset =
            entries.firstOrNull { it.id == id } ?: OPENAI
    }
}

data class DiscoveredModel(
    val id: String,
    val displayName: String = id,
    val contextWindowTokens: Int? = null,
    val ownedBy: String? = null
)

data class TokenUsage(
    val inputTokens: Int = 0,
    val outputTokens: Int = 0,
    val totalTokens: Int = 0
) {
    operator fun plus(other: TokenUsage): TokenUsage = TokenUsage(
        inputTokens = inputTokens + other.inputTokens,
        outputTokens = outputTokens + other.outputTokens,
        totalTokens = totalTokens + other.totalTokens
    )
}

data class RateLimitInfo(
    val remainingRequests: Int? = null,
    val remainingTokens: Int? = null,
    val resetWindow: String? = null
)

data class KeyVerificationResult(
    val isSuccess: Boolean,
    val matchedPreset: LlmProviderPreset,
    val resolvedBaseUrl: String,
    val models: List<DiscoveredModel> = emptyList(),
    val rateLimit: RateLimitInfo? = null,
    val message: String,
    val modelsListSupported: Boolean = true
)

object ApiKeyDetector {
    private val zhipuKeyRegex = Regex("^[a-fA-F0-9]{16,}\\.[A-Za-z0-9_-]{8,}$")

    /**
     * Returns an unambiguous preset if the key prefix/format uniquely identifies a provider.
     */
    fun detectExactPreset(rawKey: String): LlmProviderPreset? {
        val key = rawKey.trim()
        if (key.isEmpty()) return null
        return when {
            key.startsWith("sk-ant-") -> LlmProviderPreset.ANTHROPIC
            key.startsWith("gsk_") -> LlmProviderPreset.GROQ
            key.startsWith("sk-or-") -> LlmProviderPreset.OPENROUTER
            key.startsWith("xai-") -> LlmProviderPreset.XAI
            key.startsWith("AIza") -> LlmProviderPreset.GEMINI_BYOK
            key.startsWith("sk-proj-") -> LlmProviderPreset.OPENAI
            zhipuKeyRegex.matches(key) -> LlmProviderPreset.GLM
            else -> null
        }
    }

    /**
     * Builds an ordered list of candidate providers to probe live against /models when
     * the key format (e.g. generic "sk-...") is shared across multiple providers.
     */
    fun candidatePresetsForProbe(
        rawKey: String,
        currentPreset: LlmProviderPreset
    ): List<LlmProviderPreset> {
        val exact = detectExactPreset(rawKey)
        if (exact != null) return listOf(exact)

        val key = rawKey.trim()
        val ordered = linkedSetOf<LlmProviderPreset>()
        if (currentPreset.protocol != ApiProtocol.GEMINI_HIGH_THINKING) {
            ordered.add(currentPreset)
        }
        if (key.startsWith("sk-")) {
            ordered.add(LlmProviderPreset.OPENAI)
            ordered.add(LlmProviderPreset.DEEPSEEK)
            ordered.add(LlmProviderPreset.KIMI)
            ordered.add(LlmProviderPreset.QWEN)
            ordered.add(LlmProviderPreset.MISTRAL)
        } else {
            ordered.add(LlmProviderPreset.MISTRAL)
            ordered.add(LlmProviderPreset.GLM)
            ordered.add(LlmProviderPreset.OPENROUTER)
            ordered.add(LlmProviderPreset.OPENAI)
        }
        return ordered.toList()
    }
}
