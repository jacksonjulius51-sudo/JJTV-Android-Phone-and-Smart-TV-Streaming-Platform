package com.jjtv.admin

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AdminChannel(
    val id: Int, val name: String, val category: String, val streamUrl: String,
    val logoUrl: String?, val language: String?, val isActive: Boolean, val sortOrder: Int
)

data class AdminSubscriptionPlan(
    val id: Int, val name: String, val description: String?, val priceMinor: Long,
    val currency: String, val durationDays: Int, val isActive: Boolean,
    val sortOrder: Int, val channelIds: List<Int>
)

/** HTTPS-only authenticated client for the Admin catalogue and subscription endpoints. */
object AdminManagementApi {
    private fun request(baseUrl: String, token: String, path: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        require(baseUrl.trim().startsWith("https://", ignoreCase = true)) { "The JJTV API must use HTTPS." }
        require(token.isNotBlank()) { "Admin session has expired. Sign in again." }
        val connection = URL(baseUrl.trim().trimEnd('/') + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val result = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
            if (status !in 200..299) throw IllegalStateException(result.optString("error").ifBlank { "Admin request failed (HTTP $status)." })
            return result
        } finally {
            connection.disconnect()
        }
    }

    fun listChannels(baseUrl: String, token: String): List<AdminChannel> {
        val rows = request(baseUrl, token, "/api/admin/channels").optJSONArray("channels") ?: JSONArray()
        return (0 until rows.length()).map { i -> rows.getJSONObject(i).let { o ->
            AdminChannel(o.getInt("id"),o.optString("name"),o.optString("category"),o.optString("streamUrl"),
                o.optString("logoUrl").takeIf(String::isNotBlank),o.optString("language").takeIf(String::isNotBlank),
                o.optInt("isActive",1)==1 || o.optBoolean("isActive"),o.optInt("sortOrder"))
        } }
    }

    fun createChannel(baseUrl: String, token: String, name: String, category: String, streamUrl: String, logoUrl: String?, language: String?) =
        request(baseUrl,token,"/api/admin/channels","POST",JSONObject().put("name",name).put("category",category)
            .put("streamUrl",streamUrl).put("logoUrl",logoUrl).put("language",language))

    fun updateChannel(baseUrl: String, token: String, id: Int, fields: JSONObject) =
        request(baseUrl,token,"/api/admin/channels/$id","PATCH",fields)

    fun removeChannel(baseUrl: String, token: String, id: Int) =
        request(baseUrl,token,"/api/admin/channels/$id","DELETE")

    fun reorderChannels(baseUrl: String, token: String, ids: List<Int>) =
        request(baseUrl,token,"/api/admin/channels/reorder","POST",JSONObject().put("ids",JSONArray(ids)))

    fun listPlans(baseUrl: String, token: String): List<AdminSubscriptionPlan> {
        val rows=request(baseUrl,token,"/api/admin/subscription-plans").optJSONArray("plans") ?: JSONArray()
        return (0 until rows.length()).map { i -> rows.getJSONObject(i).let { o ->
            val assigned=o.optJSONArray("channelIds") ?: JSONArray()
            AdminSubscriptionPlan(o.getInt("id"),o.optString("name"),o.optString("description").takeIf(String::isNotBlank),
                o.optLong("priceMinor"),o.optString("currency"),o.optInt("durationDays"),o.optInt("isActive",1)==1 || o.optBoolean("isActive"),
                o.optInt("sortOrder"),(0 until assigned.length()).map { assigned.getInt(it) })
        } }
    }

    fun createPlan(baseUrl: String, token: String, name: String, description: String?, priceMinor: Long, currency: String, durationDays: Int) =
        request(baseUrl,token,"/api/admin/subscription-plans","POST",JSONObject().put("name",name).put("description",description)
            .put("priceMinor",priceMinor).put("currency",currency).put("durationDays",durationDays))

    fun updatePlan(baseUrl: String, token: String, id: Int, fields: JSONObject) =
        request(baseUrl,token,"/api/admin/subscription-plans/$id","PATCH",fields)

    fun deactivatePlan(baseUrl: String, token: String, id: Int) =
        request(baseUrl,token,"/api/admin/subscription-plans/$id","DELETE")

    fun reorderPlans(baseUrl: String, token: String, ids: List<Int>) =
        request(baseUrl,token,"/api/admin/subscription-plans/reorder","POST",JSONObject().put("ids",JSONArray(ids)))
}
