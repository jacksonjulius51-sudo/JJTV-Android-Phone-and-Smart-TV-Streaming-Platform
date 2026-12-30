package com.jjtv.admin

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private fun formatMoney(minor: Long, currency: String): String { val digits = if (currency == "USD" || currency == "EUR") 2 else 0; return java.math.BigDecimal.valueOf(minor, digits).stripTrailingZeros().toPlainString() }
data class AdminSession(val token: String, val email: String, val role: String, val expiresAt: Long)
data class SubscriptionPlan(
    val id: Long, val code: String, val name: String, val description: String?,
    val amount: String, val currency: String, val intervalUnit: String,
    val intervalCount: Int, val isActive: Boolean, val providerPlanId: String?
)
data class AdminSubscription(
    val id: Long, val customerEmail: String, val status: String,
    val startsAt: Long?, val expiresAt: Long?, val planName: String,
    val amount: String, val currency: String
)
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

    suspend fun updateChannel(token: String, id: Long, name: String, category: String, streamUrl: String, logoUrl: String?, language: String?, country: String?) {
        request("/api/admin/channels", "PUT", token, JSONObject()
            .put("id", id).put("name", name.trim()).put("category", category.trim())
            .put("streamUrl", streamUrl.trim()).put("logoUrl", logoUrl?.trim().orEmpty())
            .put("language", language.orEmpty()).put("country", country.orEmpty()))
    }

    suspend fun deleteChannel(token: String, id: Long) {
        request("/api/admin/channels?id=$id", "DELETE", token)
    }

    suspend fun reorderChannels(token: String, ids: List<Long>) {
        request("/api/admin/channels/reorder", "POST", token,
            JSONObject().put("orderIds", org.json.JSONArray(ids)))
    }

    suspend fun reorderSubscriptionPlans(token: String, ids: List<Long>) {
        request("/api/admin/subscription-plans/reorder", "POST", token,
            JSONObject().put("orderIds", org.json.JSONArray(ids)))
    }

    suspend fun setActive(token: String, id: Long, active: Boolean) {
        request("/api/admin/channels", "PATCH", token,
            JSONObject().put("id", id).put("isActive", active))
    }


    suspend fun subscriptionPlans(token: String): List<SubscriptionPlan> {
        val rows = request("/api/admin/subscription-plans", token = token).getJSONArray("plans")
        return (0 until rows.length()).map { i ->
            val item = rows.getJSONObject(i)
            SubscriptionPlan(
                id=item.getLong("id"), code=item.getString("code"), name=item.getString("name"),
                description=item.optString("description").takeIf { it.isNotBlank() && it != "null" },
                amount=formatMoney(item.getLong("amount"), item.optString("currency","TZS")), currency=item.optString("currency","TZS"),
                intervalUnit=item.optString("intervalUnit","month"), intervalCount=item.optInt("intervalCount",1),
                isActive=item.optInt("isActive") == 1 || item.optBoolean("isActive"),
                providerPlanId=item.optString("providerPlanId").takeIf { it.isNotBlank() && it != "null" }
            )
        }
    }

    suspend fun createSubscriptionPlan(
        token: String, code: String, name: String, amount: Long,
        intervalUnit: String, intervalCount: Int, providerPlanId: String?, channelIds: List<Long>, currency: String
    ) {
        request("/api/admin/subscription-plans", "POST", token, JSONObject()
            .put("code",code.trim().lowercase()).put("name",name.trim())
            .put("amount",amount).put("currency",currency)
            .put("intervalUnit",intervalUnit).put("intervalCount",intervalCount)
            .put("providerPlanId",providerPlanId?.trim().orEmpty()).put("channelIds",org.json.JSONArray(channelIds)).put("isActive",true))
    }

    suspend fun subscriptions(token: String): List<AdminSubscription> {
        val rows=request("/api/admin/subscriptions",token=token).getJSONArray("subscriptions")
        return (0 until rows.length()).map { i ->
            val item=rows.getJSONObject(i)
            AdminSubscription(
                id=item.getLong("id"),customerEmail=item.getString("customerEmail"),
                status=item.getString("status"),
                startsAt=if(item.isNull("startsAt")) null else item.optLong("startsAt"),
                expiresAt=if(item.isNull("expiresAt")) null else item.optLong("expiresAt"),
                planName=item.getString("planName"),amount=formatMoney(item.getLong("amount"), item.optString("currency","TZS")),
                currency=item.optString("currency","TZS")
            )
        }
    }

    suspend fun updateSubscription(token: String, id: Long, status: String, extendDays: Int = 0) {
        val body=JSONObject().put("id",id).put("status",status)
        if(extendDays>0) body.put("extendDays",extendDays)
        request("/api/admin/subscriptions","PATCH",token,body)
    }

    suspend fun logout(token: String) {
        request("/api/admin/logout", "POST", token, JSONObject())
    }
}
