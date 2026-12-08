package com.example.network

import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

object HttpClients {
    val sharedClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun prettyJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
                trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
                else -> raw
            }
        } catch (_: Exception) {
            raw
        }
    }

    fun friendlyNetworkError(endpoint: String, error: Throwable): String {
        return when (error) {
            is ConnectException ->
                "Connection refused by $endpoint. Verify the server is running and reachable from this device (e.g., use adb reverse tcp:8765 tcp:8765 for localhost Godot)."
            is SocketTimeoutException ->
                "Request to $endpoint timed out. Check server load or network latency."
            is UnknownHostException ->
                "Could not resolve host for $endpoint. Check the URL and network connection."
            else -> error.localizedMessage ?: "Unexpected network error communicating with $endpoint."
        }
    }
}
