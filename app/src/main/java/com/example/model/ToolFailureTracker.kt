package com.example.model

/**
 * Tracks consecutive and repeated MCP tool failures within a single agent task
 * and triggers a clean abort after at most 1 retry (2 tool errors in a row
 * or 2 failures with the same tool approach/error).
 */
class ToolFailureTracker(
    private val maxConsecutiveFailures: Int = DEFAULT_MAX_CONSECUTIVE_FAILURES,
    private val maxRepeatedApproachFailures: Int = DEFAULT_MAX_REPEATED_APPROACH_FAILURES
) {
    data class FailureDecision(
        val shouldAbort: Boolean,
        val failedToolName: String = "",
        val exactError: String = "",
        val consecutiveErrors: Int = 0,
        val totalErrors: Int = 0
    )

    private var consecutiveErrors: Int = 0
    private var totalErrors: Int = 0
    private val failuresBySignature = mutableMapOf<String, Int>()
    private val failuresByToolError = mutableMapOf<String, Int>()

    fun recordResult(
        toolName: String,
        argumentsJson: String,
        isError: Boolean,
        errorDetail: String
    ): FailureDecision {
        if (!isError) {
            consecutiveErrors = 0
            return FailureDecision(
                shouldAbort = false,
                consecutiveErrors = 0,
                totalErrors = totalErrors
            )
        }

        consecutiveErrors++
        totalErrors++

        val cleanTool = toolName.trim().ifBlank { "unknown_tool" }
        val cleanError = errorDetail.trim().ifBlank { "Unknown tool execution error" }

        val approachSignature = "${cleanTool.lowercase()}|${normalizeCompactJson(argumentsJson)}"
        val approachCount = (failuresBySignature[approachSignature] ?: 0) + 1
        failuresBySignature[approachSignature] = approachCount

        val toolErrorKey = "${cleanTool.lowercase()}|${cleanError.lowercase().take(240)}"
        val toolErrorCount = (failuresByToolError[toolErrorKey] ?: 0) + 1
        failuresByToolError[toolErrorKey] = toolErrorCount

        val shouldAbort = consecutiveErrors >= maxConsecutiveFailures ||
            approachCount >= maxRepeatedApproachFailures ||
            toolErrorCount >= maxRepeatedApproachFailures

        return FailureDecision(
            shouldAbort = shouldAbort,
            failedToolName = cleanTool,
            exactError = cleanError,
            consecutiveErrors = consecutiveErrors,
            totalErrors = totalErrors
        )
    }

    private fun normalizeCompactJson(raw: String): String {
        val out = StringBuilder(raw.length)
        var inString = false
        var escaped = false
        for (ch in raw.trim()) {
            if (inString) {
                out.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
            } else if (!ch.isWhitespace()) {
                if (ch == '"') inString = true
                out.append(ch)
            }
        }
        return out.toString()
    }

    companion object {
        const val DEFAULT_MAX_CONSECUTIVE_FAILURES = 2
        const val DEFAULT_MAX_REPEATED_APPROACH_FAILURES = 2
    }
}
