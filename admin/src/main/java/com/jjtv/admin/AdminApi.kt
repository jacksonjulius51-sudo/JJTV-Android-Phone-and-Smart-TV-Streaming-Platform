package com.jjtv.admin

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AdminLoginResult(
    val accessToken: String,
    val displayName: String,
    val email: String,
    val role: String,
    val apiBaseUrl: String
)

object AdminApi {
    fun login(baseUrl: String, email: String, password: String): AdminLoginResult {
        val normalized = baseUrl.trim().trimEnd('/')
        require(normalized.startsWith("https://", ignoreCase = true)) {
            "Enter the HTTPS URL of the JJTV API."
        }
        val connection = (URL("$normalized/api/admin/auth/login").openConnection() as HttpURLConnection)
        try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 15_000
            connection.readTimeout = 15_000
            connection.doOutput = true
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val payload = JSONObject()
                .put("email", email.trim())
                .put("password", password)
                .toString()
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val responseText = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val response = runCatching { JSONObject(responseText) }.getOrNull()
            if (status !in 200..299) {
                throw IllegalStateException(response?.optString("error").takeUnless { it.isNullOrBlank() }
                    ?: "Login failed (HTTP $status).")
            }
            val admin = response?.optJSONObject("admin")
                ?: throw IllegalStateException("The API returned an invalid login response.")
            val token = response.optString("accessToken")
            if (token.isBlank()) throw IllegalStateException("The API did not return an access token.")
            return AdminLoginResult(
                accessToken = token,
                displayName = admin.optString("displayName", admin.optString("email")),
                email = admin.optString("email"),
                role = admin.optString("role"),
                apiBaseUrl = normalized
            )
        } finally {
            connection.disconnect()
        }
    }
}
