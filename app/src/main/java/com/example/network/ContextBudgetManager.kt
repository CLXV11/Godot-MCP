package com.example.network

import com.example.model.AgentSettings
import com.google.firebase.ai.type.Content

object ContextBudgetManager {
    private const val TRUNCATED_MARKER = "\n[truncated]"
    const val SOFT_CONTEXT_CHAR_BUDGET = 24_000 // ~6,000 tokens

    /**
     * Strips extra formatting whitespace from JSON payloads (while preserving whitespace inside strings)
     * and truncates tool outputs beyond [maxChars] with a "[truncated]" marker.
     */
    fun minifyAndTruncateToolOutput(
        rawOutput: String,
        maxChars: Int = AgentSettings.DEFAULT_MAX_TOOL_OUTPUT_CHARS
    ): String {
        val trimmed = rawOutput.trim()
        if (trimmed.isEmpty()) return ""

        val compacted = if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
            compactJsonWhitespace(trimmed)
        } else {
            trimmed.replace(Regex("[ \t]+"), " ")
                .replace(Regex("\n{3,}"), "\n\n")
        }

        val effectiveMax = maxChars.coerceAtLeast(120)
        if (compacted.length <= effectiveMax) return compacted

        val keepLen = (effectiveMax - TRUNCATED_MARKER.length).coerceAtLeast(64)
        return compacted.take(keepLen) + TRUNCATED_MARKER
    }

    /**
     * Pure-Kotlin JSON whitespace compactor that strips formatting whitespace outside string literals.
     */
    internal fun compactJsonWhitespace(input: String): String {
        val out = StringBuilder(input.length)
        var inString = false
        var escaped = false

        for (ch in input) {
            if (inString) {
                out.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else {
                when {
                    ch == '"' -> {
                        inString = true
                        out.append(ch)
                    }
                    ch.isWhitespace() -> {
                        // Drop indentation, spaces, and newlines outside JSON strings
                    }
                    else -> out.append(ch)
                }
            }
        }
        return out.toString()
    }

    /**
     * Sliding window for OpenAI-compatible message histories:
     * Always keeps [System] and initial [User] task, plus only the last [maxRecentTurns]
     * assistant+tool turns, and respects [SOFT_CONTEXT_CHAR_BUDGET].
     */
    fun applyOpenAiSlidingWindow(
        messages: List<OpenAiMessage>,
        maxRecentTurns: Int = AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS,
        charBudget: Int = SOFT_CONTEXT_CHAR_BUDGET
    ): List<OpenAiMessage> {
        if (messages.size <= 2) return messages

        val prefix = mutableListOf<OpenAiMessage>()
        var bodyStartIndex = 0
        while (bodyStartIndex < messages.size && bodyStartIndex < 2 &&
            (messages[bodyStartIndex] is OpenAiMessage.System || messages[bodyStartIndex] is OpenAiMessage.User)
        ) {
            prefix.add(messages[bodyStartIndex])
            bodyStartIndex++
        }

        val turns = mutableListOf<List<OpenAiMessage>>()
        var idx = bodyStartIndex
        while (idx < messages.size) {
            val current = messages[idx]
            if (current is OpenAiMessage.Assistant) {
                val group = mutableListOf<OpenAiMessage>(current)
                idx++
                while (idx < messages.size && messages[idx] is OpenAiMessage.ToolResult) {
                    group.add(messages[idx])
                    idx++
                }
                turns.add(group)
            } else {
                turns.add(listOf(current))
                idx++
            }
        }

        val keepCount = maxRecentTurns.coerceAtLeast(1)
        val windowedTurns = turns.takeLast(keepCount).toMutableList()
        val prefixChars = prefix.sumOf(::estimateOpenAiChars)

        while (windowedTurns.size > 1 &&
            prefixChars + windowedTurns.sumOf { g -> g.sumOf(::estimateOpenAiChars) } > charBudget
        ) {
            windowedTurns.removeAt(0)
        }

        return prefix + windowedTurns.flatten()
    }

    /**
     * Sliding window for Anthropic Messages histories:
     * Always keeps initial [AnthropicMessage.UserText] task, plus the last [maxRecentTurns]
     * assistant+tool_result turns within [charBudget].
     */
    fun applyAnthropicSlidingWindow(
        messages: List<AnthropicMessage>,
        maxRecentTurns: Int = AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS,
        charBudget: Int = SOFT_CONTEXT_CHAR_BUDGET
    ): List<AnthropicMessage> {
        if (messages.size <= 1) return messages

        val firstTask = messages.first()
        val turns = mutableListOf<List<AnthropicMessage>>()
        var idx = 1
        while (idx < messages.size) {
            val current = messages[idx]
            if (current is AnthropicMessage.AssistantTurn) {
                val group = mutableListOf<AnthropicMessage>(current)
                idx++
                if (idx < messages.size && messages[idx] is AnthropicMessage.UserToolResults) {
                    group.add(messages[idx])
                    idx++
                }
                turns.add(group)
            } else {
                turns.add(listOf(current))
                idx++
            }
        }

        val keepCount = maxRecentTurns.coerceAtLeast(1)
        val windowedTurns = turns.takeLast(keepCount).toMutableList()
        val prefixChars = estimateAnthropicChars(firstTask)

        while (windowedTurns.size > 1 &&
            prefixChars + windowedTurns.sumOf { g -> g.sumOf(::estimateAnthropicChars) } > charBudget
        ) {
            windowedTurns.removeAt(0)
        }

        return listOf(firstTask) + windowedTurns.flatten()
    }

    /**
     * Sliding window for Firebase Gemini Content history:
     * Keeps initial (user, model) pair and only the last [maxRecentTurns] pairs.
     */
    fun applyGeminiSlidingWindow(
        history: List<Content>,
        maxRecentTurns: Int = AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS
    ): List<Content> {
        val pairs = history.chunked(2)
        val keepCount = maxRecentTurns.coerceAtLeast(1)
        if (pairs.size <= keepCount + 1) return history
        val firstPair = pairs.first()
        val recentPairs = pairs.drop(1).takeLast(keepCount)
        return firstPair + recentPairs.flatten()
    }

    private fun estimateOpenAiChars(msg: OpenAiMessage): Int = when (msg) {
        is OpenAiMessage.System -> msg.content.length
        is OpenAiMessage.User -> msg.content.length
        is OpenAiMessage.Assistant -> (msg.content?.length ?: 0) +
            msg.toolCalls.sumOf { it.name.length + it.argumentsJson.length }
        is OpenAiMessage.ToolResult -> msg.name.length + msg.content.length
    }

    private fun estimateAnthropicChars(msg: AnthropicMessage): Int = when (msg) {
        is AnthropicMessage.UserText -> msg.text.length
        is AnthropicMessage.AssistantTurn -> (msg.text?.length ?: 0) +
            msg.toolUses.sumOf { it.name.length + it.argumentsJson.length }
        is AnthropicMessage.UserToolResults -> msg.results.sumOf { it.content.length }
    }
}
