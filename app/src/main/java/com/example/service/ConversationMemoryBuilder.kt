package com.example.service

import com.example.model.AgentStep
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.network.AnthropicMessage
import com.example.network.AnthropicToolUse
import com.example.network.OpenAiMessage
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.content

data class ConversationMemoryTurn(
    val userPromptText: String,
    val assistantDigestText: String
)

object ConversationMemoryBuilder {

    fun extractPriorTurns(
        priorSteps: List<AgentStep>,
        maxTurnsToKeep: Int = 8
    ): List<ConversationMemoryTurn> {
        if (priorSteps.isEmpty()) return emptyList()

        val turns = mutableListOf<ConversationMemoryTurn>()
        var currentUserPrompt: String? = null
        val currentFollowUps = mutableListOf<AgentStep>()

        fun flushCurrent() {
            val prompt = currentUserPrompt?.takeIf { it.isNotBlank() } ?: return
            val digest = formatFollowUpsDigest(currentFollowUps)
            if (digest.isNotBlank()) {
                turns.add(ConversationMemoryTurn(userPromptText = prompt, assistantDigestText = digest))
            }
        }

        for (step in priorSteps) {
            if (step.type == StepType.USER_PROMPT) {
                flushCurrent()
                val attNote = if (step.attachments.isNotEmpty()) {
                    " [Attachments: ${step.attachments.joinToString(", ") { it.name }}]"
                } else {
                    ""
                }
                currentUserPrompt = (step.body.trim() + attNote).trim()
                currentFollowUps.clear()
            } else if (currentUserPrompt != null) {
                currentFollowUps.add(step)
            }
        }
        flushCurrent()

        return turns.takeLast(maxTurnsToKeep.coerceAtLeast(1))
    }

    private fun formatFollowUpsDigest(steps: List<AgentStep>): String {
        val toolLines = mutableListOf<String>()
        var finalSummary: String? = null
        var lastError: String? = null

        for (step in steps) {
            when (step.type) {
                StepType.TOOL_CALL -> {
                    val toolName = step.toolName ?: step.title
                    val statusTag = if (step.status == StepStatus.ERROR) "ERROR" else "OK"
                    val outputSnippet = (step.errorDetail ?: step.body)
                        .trim()
                        .replace(Regex("\\s+"), " ")
                        .take(260)
                    val argsSnippet = step.argumentsJson
                        ?.trim()
                        ?.replace(Regex("\\s+"), " ")
                        ?.take(120)
                        .orEmpty()
                    val callDesc = if (argsSnippet.isNotEmpty() && argsSnippet != "{}") {
                        "$toolName($argsSnippet)"
                    } else {
                        toolName
                    }
                    toolLines.add("- $callDesc [$statusTag]: $outputSnippet")
                }
                StepType.ASSISTANT_FINAL -> {
                    if (step.body.isNotBlank()) {
                        finalSummary = step.body.trim().take(1200)
                    }
                }
                StepType.ERROR -> {
                    val err = (step.errorDetail ?: step.body).trim()
                    if (err.isNotEmpty()) lastError = err.take(500)
                }
                else -> Unit
            }
        }

        return buildString {
            if (toolLines.isNotEmpty()) {
                appendLine("Tools executed in this turn:")
                toolLines.takeLast(8).forEach { appendLine(it) }
            }
            if (!finalSummary.isNullOrBlank()) {
                appendLine("Assistant response:")
                appendLine(finalSummary)
            } else if (!lastError.isNullOrBlank()) {
                appendLine("Run error:")
                appendLine(lastError)
            }
        }.trim()
    }

    fun toOpenAiHistoryMessages(turns: List<ConversationMemoryTurn>): List<OpenAiMessage> {
        val out = mutableListOf<OpenAiMessage>()
        for (turn in turns) {
            out.add(OpenAiMessage.User(content = turn.userPromptText))
            out.add(OpenAiMessage.Assistant(content = turn.assistantDigestText))
        }
        return out
    }

    fun toAnthropicHistoryMessages(turns: List<ConversationMemoryTurn>): List<AnthropicMessage> {
        val out = mutableListOf<AnthropicMessage>()
        for (turn in turns) {
            out.add(AnthropicMessage.UserText(text = turn.userPromptText))
            out.add(
                AnthropicMessage.AssistantTurn(
                    text = turn.assistantDigestText,
                    toolUses = emptyList<AnthropicToolUse>()
                )
            )
        }
        return out
    }

    fun toGeminiHistoryContents(turns: List<ConversationMemoryTurn>): List<Content> {
        val out = mutableListOf<Content>()
        for (turn in turns) {
            out.add(content("user") { text(turn.userPromptText) })
            out.add(content("model") { text(turn.assistantDigestText) })
        }
        return out
    }
}
