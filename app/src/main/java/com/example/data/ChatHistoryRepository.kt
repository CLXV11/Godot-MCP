package com.example.data

import android.content.Context
import android.util.Log
import com.example.model.AgentStep
import com.example.model.ChatAttachment
import com.example.model.ChatSession
import com.example.model.StepStatus
import com.example.model.StepType
import com.example.model.TokenUsage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "ChatHistoryRepository"
private const val HISTORY_FILE_NAME = "chat_history_v1.json"
private const val MAX_PERSISTED_SESSIONS = 50

data class PersistedHistorySnapshot(
    val activeSessionId: String = "",
    val sessions: List<ChatSession> = emptyList()
)

class ChatHistoryRepository(private val context: Context) {

    private val ioMutex = Mutex()
    private val storageFile: File by lazy { File(context.filesDir, HISTORY_FILE_NAME) }

    suspend fun load(): PersistedHistorySnapshot = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            if (!storageFile.exists()) return@withLock PersistedHistorySnapshot()
            try {
                val raw = storageFile.readText(Charsets.UTF_8)
                parseSnapshot(raw)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to load chat history; returning empty snapshot", e)
                PersistedHistorySnapshot()
            }
        }
    }

    suspend fun save(activeSessionId: String, sessions: List<ChatSession>) = withContext(Dispatchers.IO) {
        ioMutex.withLock {
            try {
                val trimmedSessions = sessions
                    .sortedByDescending { it.updatedAtMs }
                    .take(MAX_PERSISTED_SESSIONS)
                val payload = serializeSnapshot(activeSessionId, trimmedSessions)
                val tempFile = File(storageFile.parentFile, "$HISTORY_FILE_NAME.tmp")
                tempFile.writeText(payload, Charsets.UTF_8)
                if (storageFile.exists()) {
                    storageFile.delete()
                }
                if (!tempFile.renameTo(storageFile)) {
                    storageFile.writeText(payload, Charsets.UTF_8)
                    tempFile.delete()
                }
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist chat history", e)
            }
        }
    }

    internal fun serializeSnapshot(activeSessionId: String, sessions: List<ChatSession>): String {
        val root = JSONObject()
        root.put("activeSessionId", activeSessionId)
        val sessionsArr = JSONArray()
        for (session in sessions) {
            sessionsArr.put(
                JSONObject().apply {
                    put("id", session.id)
                    put("title", session.title)
                    put("createdAtMs", session.createdAtMs)
                    put("updatedAtMs", session.updatedAtMs)
                    put("tokenUsage", JSONObject().apply {
                        put("inputTokens", session.tokenUsage.inputTokens)
                        put("outputTokens", session.tokenUsage.outputTokens)
                        put("totalTokens", session.tokenUsage.totalTokens)
                    })
                    val stepsArr = JSONArray()
                    for (step in session.steps) {
                        stepsArr.put(serializeStep(step))
                    }
                    put("steps", stepsArr)
                }
            )
        }
        root.put("sessions", sessionsArr)
        return root.toString()
    }

    internal fun parseSnapshot(raw: String): PersistedHistorySnapshot {
        if (raw.isBlank()) return PersistedHistorySnapshot()
        val root = JSONObject(raw)
        val activeId = root.optString("activeSessionId", "")
        val arr = root.optJSONArray("sessions") ?: JSONArray()
        val sessions = mutableListOf<ChatSession>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val id = item.optString("id").trim()
            if (id.isEmpty()) continue
            val title = item.optString("title", "")
            val createdAt = item.optLong("createdAtMs", System.currentTimeMillis())
            val updatedAt = item.optLong("updatedAtMs", createdAt)
            val usageObj = item.optJSONObject("tokenUsage")
            val tokenUsage = if (usageObj != null) {
                TokenUsage(
                    inputTokens = usageObj.optInt("inputTokens", 0),
                    outputTokens = usageObj.optInt("outputTokens", 0),
                    totalTokens = usageObj.optInt("totalTokens", 0)
                )
            } else {
                TokenUsage()
            }
            val stepsArr = item.optJSONArray("steps") ?: JSONArray()
            val steps = mutableListOf<AgentStep>()
            for (s in 0 until stepsArr.length()) {
                val stepObj = stepsArr.optJSONObject(s) ?: continue
                parseStep(stepObj)?.let { steps.add(it) }
            }
            sessions.add(
                ChatSession(
                    id = id,
                    title = title,
                    createdAtMs = createdAt,
                    updatedAtMs = updatedAt,
                    steps = steps,
                    tokenUsage = tokenUsage
                )
            )
        }
        return PersistedHistorySnapshot(
            activeSessionId = activeId,
            sessions = sessions.sortedByDescending { it.updatedAtMs }
        )
    }

    private fun serializeStep(step: AgentStep): JSONObject = JSONObject().apply {
        put("id", step.id)
        put("stepNumber", step.stepNumber)
        put("type", step.type.name)
        put("title", step.title)
        put("body", step.body)
        step.toolName?.let { put("toolName", it) }
        step.argumentsJson?.let { put("argumentsJson", it) }
        step.resultJson?.let { put("resultJson", it) }
        put("status", step.status.name)
        step.errorDetail?.let { put("errorDetail", it) }
        step.durationMs?.let { put("durationMs", it) }
        put("timestampMs", step.timestampMs)
        if (step.attachments.isNotEmpty()) {
            val attArr = JSONArray()
            for (att in step.attachments) {
                attArr.put(
                    JSONObject().apply {
                        put("id", att.id)
                        put("name", att.name)
                        put("mimeType", att.mimeType)
                        put("sizeBytes", att.sizeBytes)
                        put("isImage", att.isImage)
                        put("localPath", att.localPath)
                    }
                )
            }
            put("attachments", attArr)
        }
    }

    private fun parseStep(obj: JSONObject): AgentStep? {
        val id = obj.optString("id").trim()
        if (id.isEmpty()) return null
        val type = runCatching { StepType.valueOf(obj.optString("type")) }.getOrNull() ?: return null
        val status = runCatching { StepStatus.valueOf(obj.optString("status")) }
            .getOrDefault(StepStatus.SUCCESS)
        // Interrupted runs restored from disk should not appear permanently stuck in RUNNING
        val restoredStatus = if (status == StepStatus.RUNNING) StepStatus.ERROR else status
        val attArr = obj.optJSONArray("attachments")
        val attachments = mutableListOf<ChatAttachment>()
        if (attArr != null) {
            for (i in 0 until attArr.length()) {
                val aObj = attArr.optJSONObject(i) ?: continue
                val path = aObj.optString("localPath").trim()
                if (path.isEmpty()) continue
                attachments.add(
                    ChatAttachment(
                        id = aObj.optString("id", "att_$i"),
                        name = aObj.optString("name", "attachment"),
                        mimeType = aObj.optString("mimeType", "application/octet-stream"),
                        sizeBytes = aObj.optLong("sizeBytes", 0L),
                        isImage = aObj.optBoolean("isImage", false),
                        localPath = path
                    )
                )
            }
        }
        return AgentStep(
            id = id,
            stepNumber = obj.optInt("stepNumber", 0),
            type = type,
            title = obj.optString("title", ""),
            body = obj.optString("body", ""),
            toolName = obj.optString("toolName", "").takeIf { it.isNotBlank() },
            argumentsJson = obj.optString("argumentsJson", "").takeIf { it.isNotBlank() },
            resultJson = obj.optString("resultJson", "").takeIf { it.isNotBlank() },
            status = restoredStatus,
            errorDetail = obj.optString("errorDetail", "").takeIf { it.isNotBlank() },
            durationMs = if (obj.has("durationMs") && !obj.isNull("durationMs")) obj.optLong("durationMs") else null,
            timestampMs = obj.optLong("timestampMs", System.currentTimeMillis()),
            attachments = attachments
        )
    }

    companion object {
        fun deriveTitle(prompt: String, attachments: List<ChatAttachment>): String {
            val clean = prompt.trim().replace(Regex("\\s+"), " ")
            if (clean.isNotEmpty()) {
                return if (clean.length <= 44) clean else clean.take(43) + "…"
            }
            val firstAtt = attachments.firstOrNull()?.name.orEmpty()
            return if (firstAtt.isNotEmpty()) firstAtt.take(40) else "Godot MCP"
        }
    }
}
