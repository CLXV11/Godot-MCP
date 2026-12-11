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
     * Preserves [System], prior conversation memory pairs (trimmed from oldest if needed),
     * the latest [User] task, plus only the last [maxRecentTurns] assistant+tool turns.
     */
    fun applyOpenAiSlidingWindow(
        messages: List<OpenAiMessage>,
        maxRecentTurns: Int = AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS,
        charBudget: Int = SOFT_CONTEXT_CHAR_BUDGET
    ): List<OpenAiMessage> {
        if (messages.size <= 2) return messages

        val latestUserIndex = messages.indexOfLast { it is OpenAiMessage.User }
            .takeIf { it >= 0 } ?: 1.coerceAtMost(messages.lastIndex)

        val rawPrefix = messages.subList(0, latestUserIndex + 1).toMutableList()
        val systemMsg = rawPrefix.firstOrNull() as? OpenAiMessage.System
        val currentUserMsg = rawPrefix.lastOrNull() as? OpenAiMessage.User
        val middleHistory = if (systemMsg != null && currentUserMsg != null && rawPrefix.size > 2) {
            rawPrefix.subList(1, rawPrefix.lastIndex).toMutableList()
        } else {
            mutableListOf()
        }

        // Cap prior conversation memory to ~45% of total budget so tool outputs have room
        val maxPrefixBudget = (charBudget * 45) / 100
        while (middleHistory.size >= 2 &&
            (systemMsg?.content?.length ?: 0) +
            (currentUserMsg?.content?.length ?: 0) +
            middleHistory.sumOf(::estimateOpenAiChars) > maxPrefixBudget
        ) {
            middleHistory.removeAt(0)
            if (middleHistory.isNotEmpty() && middleHistory.first() is OpenAiMessage.Assistant) {
                middleHistory.removeAt(0)
            }
        }

        val prefix = if (systemMsg != null && currentUserMsg != null && latestUserIndex > 0) {
            listOf(systemMsg) + middleHistory + listOf(currentUserMsg)
        } else {
            rawPrefix
        }

        val turns = mutableListOf<List<OpenAiMessage>>()
        var idx = latestUserIndex + 1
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
     * Preserves prior conversation memory turns (trimmed from oldest if needed),
     * the latest [AnthropicMessage.UserText] task, plus only the last [maxRecentTurns]
     * assistant+tool_result turns within [charBudget].
     */
    fun applyAnthropicSlidingWindow(
        messages: List<AnthropicMessage>,
        maxRecentTurns: Int = AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS,
        charBudget: Int = SOFT_CONTEXT_CHAR_BUDGET
    ): List<AnthropicMessage> {
        if (messages.size <= 1) return messages

        val latestUserIndex = messages.indexOfLast { it is AnthropicMessage.UserText }
            .takeIf { it >= 0 } ?: 0

        val currentUserTask = messages[latestUserIndex]
        val priorHistory = if (latestUserIndex > 0) {
            messages.subList(0, latestUserIndex).toMutableList()
        } else {
            mutableListOf()
        }

        val maxPrefixBudget = (charBudget * 45) / 100
        while (priorHistory.size >= 2 &&
            estimateAnthropicChars(currentUserTask) +
            priorHistory.sumOf(::estimateAnthropicChars) > maxPrefixBudget
        ) {
            priorHistory.removeAt(0)
            if (priorHistory.isNotEmpty() && priorHistory.first() is AnthropicMessage.AssistantTurn) {
                priorHistory.removeAt(0)
            }
        }
        val prefix = priorHistory + currentUserTask

        val turns = mutableListOf<List<AnthropicMessage>>()
        var idx = latestUserIndex + 1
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
        val prefixChars = prefix.sumOf(::estimateAnthropicChars)

        while (windowedTurns.size > 1 &&
            prefixChars + windowedTurns.sumOf { g -> g.sumOf(::estimateAnthropicChars) } > charBudget
        ) {
            windowedTurns.removeAt(0)
        }

        return prefix + windowedTurns.flatten()
    }

    /**
     * Sliding window for Firebase Gemini Content history:
     * Keeps prior context plus the most recent [maxRecentTurns] pairs.
     */
    fun applyGeminiSlidingWindow(
        history: List<Content>,
        maxRecentTurns: Int = AgentSettings.DEFAULT_CONTEXT_WINDOW_TURNS
    ): List<Content> {
        val pairs = history.chunked(2)
        val keepCount = (maxRecentTurns + 2).coerceAtLeast(2)
        if (pairs.size <= keepCount) return history
        val firstPair = pairs.first()
        val recentPairs = pairs.drop(1).takeLast(keepCount - 1)
        return firstPair + recentPairs.flatten()
    }

    private fun estimateOpenAiChars(msg: OpenAiMessage): Int = when (msg) {
        is OpenAiMessage.System -> msg.content.length
        is OpenAiMessage.User -> msg.content.length + msg.attachments.sumOf { it.name.length + 120 }
        is OpenAiMessage.Assistant -> (msg.content?.length ?: 0) +
            msg.toolCalls.sumOf { it.name.length + it.argumentsJson.length }
        is OpenAiMessage.ToolResult -> msg.name.length + msg.content.length
    }

    private fun estimateAnthropicChars(msg: AnthropicMessage): Int = when (msg) {
        is AnthropicMessage.UserText -> msg.text.length + msg.attachments.sumOf { it.name.length + 120 }
        is AnthropicMessage.AssistantTurn -> (msg.text?.length ?: 0) +
            msg.toolUses.sumOf { it.name.length + it.argumentsJson.length }
        is AnthropicMessage.UserToolResults -> msg.results.sumOf { it.content.length }
    }
}
