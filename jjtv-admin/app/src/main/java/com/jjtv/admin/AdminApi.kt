package com.jjtv.admin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AdminSession(val token: String, val email: String, val role: String, val expiresAt: Long)
data class AdminChannel(
    val id: Long, val name: String, val category: String, val streamUrl: String,
    val logoUrl: String?, val language: String?, val country: String?, val isActive: Boolean
)

object AdminApi {
    // Production hostname is configured in the JJTV Worker project.
    private const val BASE_URL = "https://jjtv-api.jacksonjulius51.workers.dev"

    private suspend fun request(
        path: String,
        method: String = "GET",
        token: String? = null,
        body: JSONObject? = null
    ): JSONObject = withContext(Dispatchers.IO) {
        val connection = (URL(BASE_URL + path).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Accept", "application/json")
            if (token != null) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            val result = if (text.isBlank()) JSONObject() else JSONObject(text)
            if (status !in 200..299) throw IllegalStateException(result.optString("error", "Server request failed ($status)"))
            result
        } finally {
            connection.disconnect()
        }
    }

    suspend fun login(email: String, password: String): AdminSession {
        val result = request("/api/admin/login", "POST", body = JSONObject()
            .put("email", email.trim()).put("password", password))
        val admin = result.getJSONObject("admin")
        return AdminSession(
            token = result.getString("token"),
            email = admin.getString("email"),
            role = admin.getString("role"),
            expiresAt = result.getLong("expiresAt")
        )
    }

    suspend fun channels(token: String, status: String = "all"): List<AdminChannel> {
        val suffix = if (status == "all") "" else "?status=$status"
        val rows = request("/api/admin/channels$suffix", token = token).getJSONArray("channels")
        return (0 until rows.length()).map { i ->
            val item = rows.getJSONObject(i)
            AdminChannel(
                id = item.getLong("id"),
                name = item.getString("name"),
                category = item.getString("category"),
                streamUrl = item.getString("streamUrl"),
                logoUrl = item.optString("logoUrl").takeIf { it.isNotBlank() && it != "null" },
                language = item.optString("language").takeIf { it.isNotBlank() && it != "null" },
                country = item.optString("country").takeIf { it.isNotBlank() && it != "null" },
                isActive = item.optInt("isActive") == 1 || item.optBoolean("isActive")
            )
        }
    }

    suspend fun createChannel(token: String, name: String, category: String, streamUrl: String, logoUrl: String?) {
        request("/api/admin/channels", "POST", token, JSONObject()
            .put("name", name.trim()).put("category", category.trim())
            .put("streamUrl", streamUrl.trim()).put("logoUrl", logoUrl?.trim().orEmpty()))
    }

    suspend fun setActive(token: String, id: Long, active: Boolean) {
        request("/api/admin/channels", "PATCH", token,
            JSONObject().put("id", id).put("isActive", active))
    }

    suspend fun logout(token: String) {
        request("/api/admin/logout", "POST", token, JSONObject())
    }
}
