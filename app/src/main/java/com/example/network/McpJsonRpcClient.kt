package com.example.network

import com.example.model.McpTool
import com.example.model.McpToolCallResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.atomic.AtomicInteger

class McpBridgeException(
    message: String,
    cause: Throwable? = null,
    val httpStatusCode: Int? = null,
    val jsonRpcErrorCode: Int? = null
) : Exception(message, cause)

internal data class McpConnectionConfig(
    val url: String,
    val authToken: String?
)

class McpJsonRpcClient(
    private val clientProvider: () -> OkHttpClient = { HttpClients.sharedClient }
) {
    constructor(client: OkHttpClient) : this({ client })

    private val client: OkHttpClient by lazy { clientProvider() }
    private val requestIdCounter = AtomicInteger(1)
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    @Volatile
    private var lastSessionId: String? = null

    @Volatile
    private var lastSessionUrl: String? = null

    internal fun setSessionForTest(url: String, sessionId: String?) {
        lastSessionUrl = parseMcpConnectionUrl(url).url
        lastSessionId = sessionId
    }

    internal fun peekSessionId(): String? = lastSessionId

    internal fun ensureSessionMatchesUrl(normalizedUrl: String) {
        if (lastSessionUrl != normalizedUrl) {
            lastSessionId = null
            lastSessionUrl = normalizedUrl
        }
    }

    suspend fun testConnection(mcpUrl: String, userAgent: String): List<McpTool> =
        listTools(mcpUrl = mcpUrl, userAgent = userAgent)

    suspend fun listTools(mcpUrl: String, userAgent: String): List<McpTool> =
        withContext(Dispatchers.IO) {
            val connection = parseMcpConnectionUrl(mcpUrl)
            val normalizedUrl = connection.url
            ensureSessionMatchesUrl(normalizedUrl)
            val responseJson = try {
                executeRpcWithInitFallback(
                    url = normalizedUrl,
                    authToken = connection.authToken,
                    userAgent = userAgent,
                    method = "tools/list",
                    params = JSONObject()
                )
            } catch (e: McpBridgeException) {
                throw e
            } catch (e: Exception) {
                throw McpBridgeException(HttpClients.friendlyNetworkError(normalizedUrl, e), e)
            }

            val resultObj = responseJson.optJSONObject("result")
                ?: throw McpBridgeException("MCP tools/list response missing 'result' object.")

            val toolsArray = resultObj.optJSONArray("tools")
                ?: throw McpBridgeException("MCP tools/list result missing 'tools' array.")

            val tools = ArrayList<McpTool>(toolsArray.length())
            for (i in 0 until toolsArray.length()) {
                val item = toolsArray.optJSONObject(i) ?: continue
                val name = item.optString("name").trim()
                if (name.isEmpty()) continue
                val description = item.optString("description", "").trim()
                val schemaObj = item.optJSONObject("inputSchema") ?: JSONObject().apply {
                    put("type", "object")
                    put("properties", JSONObject())
                }
                tools.add(
                    McpTool(
                        name = name,
                        description = description,
                        inputSchemaJson = schemaObj.toString(2)
                    )
                )
            }
            tools
        }

    suspend fun callTool(
        mcpUrl: String,
        userAgent: String,
        toolName: String,
        argumentsJson: String
    ): McpToolCallResult = withContext(Dispatchers.IO) {
        val connection = parseMcpConnectionUrl(mcpUrl)
        val normalizedUrl = connection.url
        ensureSessionMatchesUrl(normalizedUrl)
        val parsedArgs = parseArgumentsObject(argumentsJson)
        val params = JSONObject().apply {
            put("name", toolName)
            put("arguments", parsedArgs)
        }

        val responseJson = try {
            executeRpcWithInitFallback(
                url = normalizedUrl,
                authToken = connection.authToken,
                userAgent = userAgent,
                method = "tools/call",
                params = params
            )
        } catch (e: McpBridgeException) {
            throw e
        } catch (e: Exception) {
            throw McpBridgeException(HttpClients.friendlyNetworkError(normalizedUrl, e), e)
        }

        val resultObj = responseJson.optJSONObject("result")
            ?: throw McpBridgeException("MCP tools/call response missing 'result' object.")

        val isError = resultObj.optBoolean("isError", false)
        val contentArray = resultObj.optJSONArray("content")
        val textParts = mutableListOf<String>()

        if (contentArray != null) {
            for (i in 0 until contentArray.length()) {
                val part = contentArray.optJSONObject(i) ?: continue
                val type = part.optString("type")
                when {
                    type == "text" && part.has("text") -> textParts.add(part.optString("text"))
                    part.has("text") -> textParts.add(part.optString("text"))
                    else -> textParts.add(part.toString(2))
                }
            }
        }

        val contentText = if (textParts.isNotEmpty()) {
            textParts.joinToString("\n")
        } else {
            resultObj.toString(2)
        }

        McpToolCallResult(
            toolName = toolName,
            isError = isError,
            rawJson = resultObj.toString(2),
            contentText = contentText
        )
    }

    private fun executeRpcWithInitFallback(
        url: String,
        authToken: String?,
        userAgent: String,
        method: String,
        params: JSONObject
    ): JSONObject {
        return try {
            executeSingleRpc(url, authToken, userAgent, method, params)
        } catch (e: McpBridgeException) {
            if (shouldRetryWithSessionInit(e)) {
                lastSessionId = null
                initializeSession(url, authToken, userAgent)
                executeSingleRpc(url, authToken, userAgent, method, params)
            } else {
                throw e
            }
        }
    }

    internal fun shouldRetryWithSessionInit(error: McpBridgeException): Boolean {
        if (error.httpStatusCode == 400 || error.httpStatusCode == 404) {
            return true
        }
        val rpcCode = error.jsonRpcErrorCode
        // Standard JSON-RPC request/method/param/parse errors must never trigger session re-initialization.
        if (rpcCode != null && rpcCode in -32700..-32600) {
            return false
        }
        val msg = error.message.orEmpty().lowercase()
        return "not initialized" in msg ||
            "missing session" in msg ||
            "invalid session" in msg ||
            "session expired" in msg ||
            "mcp-session-id" in msg
    }

    private fun initializeSession(url: String, authToken: String?, userAgent: String) {
        lastSessionUrl = url
        val initParams = JSONObject().apply {
            put("protocolVersion", "2024-11-05")
            put("capabilities", JSONObject())
            put(
                "clientInfo",
                JSONObject().apply {
                    put("name", "GodotMCP-Android")
                    put("version", "1.0.0")
                }
            )
        }
        executeSingleRpc(url, authToken, userAgent, "initialize", initParams)
        runCatching {
            val notifyBody = JSONObject().apply {
                put("jsonrpc", "2.0")
                put("method", "notifications/initialized")
            }
            val requestBuilder = Request.Builder()
                .url(url)
                .post(notifyBody.toString().toRequestBody(jsonMediaType))
                .header("Accept", "application/json, text/event-stream")
                .header("User-Agent", userAgent.ifBlank { "GodotMCP-Android/1.0" })
            authToken?.let { requestBuilder.header("Authorization", "Bearer $it") }
            lastSessionId?.let { requestBuilder.header("Mcp-Session-Id", it) }
            client.newCall(requestBuilder.build()).execute().close()
        }
    }

    private fun executeSingleRpc(
        url: String,
        authToken: String?,
        userAgent: String,
        method: String,
        params: JSONObject
    ): JSONObject {
        val rpcId = requestIdCounter.getAndIncrement()
        val payload = JSONObject().apply {
            put("jsonrpc", "2.0")
            put("id", rpcId)
            put("method", method)
            put("params", params)
        }

        val requestBuilder = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json, text/event-stream")
            .header("User-Agent", userAgent.ifBlank { "GodotMCP-Android/1.0" })

        authToken?.let { requestBuilder.header("Authorization", "Bearer $it") }
        lastSessionId?.let { sessionId ->
            requestBuilder.header("Mcp-Session-Id", sessionId)
        }

        client.newCall(requestBuilder.build()).execute().use { response ->
            response.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let {
                lastSessionId = it
            }

            val rawBody = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val snippet = rawBody.take(400).ifBlank { response.message }
                throw McpBridgeException(
                    message = "MCP HTTP ${response.code}: $snippet",
                    httpStatusCode = response.code
                )
            }

            if (rawBody.isBlank()) {
                throw McpBridgeException("MCP server returned an empty response for $method.")
            }

            val jsonPayload = extractJsonFromBody(rawBody)
                ?: throw McpBridgeException("Invalid JSON-RPC response from MCP server: ${rawBody.take(240)}")

            val parsed = try {
                JSONObject(jsonPayload)
            } catch (e: Exception) {
                throw McpBridgeException("Failed to parse MCP JSON: ${e.localizedMessage}", e)
            }

            if (parsed.has("error") && !parsed.isNull("error")) {
                val errObj = parsed.optJSONObject("error")
                val code = errObj?.optInt("code", -1) ?: -1
                val errMsg = errObj?.optString("message") ?: parsed.optString("error")
                throw McpBridgeException(
                    message = "JSON-RPC error ($code): $errMsg",
                    jsonRpcErrorCode = code
                )
            }

            return parsed
        }
    }

    internal fun extractJsonFromBody(rawBody: String): String? {
        val trimmed = rawBody.trim()
        if (trimmed.startsWith("{")) return trimmed

        // Support Streamable HTTP / SSE format ("data: {...}")
        val dataLines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.startsWith("data:") }
            .map { it.removePrefix("data:").trim() }
            .filter { it.startsWith("{") }
            .toList()

        return dataLines.lastOrNull()
    }

    private fun parseArgumentsObject(argumentsJson: String): JSONObject {
        val trimmed = argumentsJson.trim()
        if (trimmed.isEmpty()) return JSONObject()
        return try {
            JSONObject(trimmed)
        } catch (e: Exception) {
            throw McpBridgeException("Invalid tool arguments JSON: ${e.localizedMessage}", e)
        }
    }

    internal fun parseMcpConnectionUrl(raw: String): McpConnectionConfig {
        val normalized = normalizeMcpUrl(raw)
        val fragmentIndex = normalized.indexOf('#')
        if (fragmentIndex < 0) return McpConnectionConfig(normalized, null)

        val requestUrl = normalized.substring(0, fragmentIndex)
        val fragment = normalized.substring(fragmentIndex + 1)
        if (!fragment.startsWith("mcp-token=")) {
            // Never send arbitrary URL fragments to the HTTP server.
            return McpConnectionConfig(requestUrl, null)
        }

        val token = fragment.removePrefix("mcp-token=")
        if (token.length != 64 || token.any { it !in '0'..'9' && it !in 'a'..'f' && it !in 'A'..'F' }) {
            throw McpBridgeException("Invalid MCP authentication token. Copy the authenticated URL again from the Godot MCP dock.")
        }
        if (requestUrl.isBlank()) {
            throw McpBridgeException("MCP URL is empty. Copy the authenticated URL again from the Godot MCP dock.")
        }
        return McpConnectionConfig(requestUrl, token)
    }

    internal fun normalizeMcpUrl(raw: String): String {
        val trimmed = raw.trim().ifBlank { "http://127.0.0.1:8765" }
        val withoutFragment = trimmed.substringBefore('#')
        return if (withoutFragment.startsWith("http://") || withoutFragment.startsWith("https://")) {
            withoutFragment
        } else {
            "http://$withoutFragment"
        }
    }
}
