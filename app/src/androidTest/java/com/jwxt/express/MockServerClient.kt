package com.jwxt.express

import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object MockServerClient {
    const val HTTP_BASE_URL = "http://10.0.2.2:18080"
    const val HTTPS_BASE_URL = "https://10.0.2.2:18443"

    fun reset(baseUrl: String = HTTP_BASE_URL) {
        val conn = (URL("$baseUrl/__reset").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 5000
            readTimeout = 5000
            doOutput = true
        }
        try {
            conn.outputStream.use { it.write(ByteArray(0)) }
            val code = conn.responseCode
            check(code in 200..299) { "POST /__reset failed with HTTP $code" }
        } finally {
            conn.disconnect()
        }
    }

    fun stats(baseUrl: String = HTTP_BASE_URL): JSONObject {
        val conn = (URL("$baseUrl/__stats").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 5000
            readTimeout = 5000
        }
        return try {
            val code = conn.responseCode
            check(code in 200..299) { "GET /__stats failed with HTTP $code" }
            val body = BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use {
                it.readText()
            }
            JSONObject(body)
        } finally {
            conn.disconnect()
        }
    }

    fun count(statKey: String, baseUrl: String = HTTP_BASE_URL): Int =
        stats(baseUrl).getJSONObject("counts").optInt(statKey, 0)

    fun findUserAgentForPath(path: String, baseUrl: String = HTTP_BASE_URL): String? {
        val history = stats(baseUrl).optJSONArray("history") ?: return null
        for (i in history.length() - 1 downTo 0) {
            val item = history.optJSONObject(i) ?: continue
            if (item.optString("path") == path) {
                val ua = item.optString("ua")
                if (ua.isNotBlank()) return ua
            }
        }
        return null
    }

    fun waitUntil(
        timeoutMs: Long = 45_000L,
        pollIntervalMs: Long = 500L,
        description: String,
        predicate: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (predicate()) return
            Thread.sleep(pollIntervalMs)
        }
        throw AssertionError("Timed out after ${timeoutMs}ms waiting for: $description")
    }
}
