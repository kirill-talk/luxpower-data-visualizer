package com.luxpower.widget.data.remote

import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.domain.RawTelemetry
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Existing behaviour preserved: JSON login against the proxy
 * (`POST /auth/login`) and `GET /telemetry/live` with x-lux-* headers.
 */
class ProxyTelemetryRemote(
    private val proxyBaseUrl: String,
    private val client: OkHttpClient = defaultClient()
) : TelemetryRemote {

    override fun login(account: String, password: String): LoginResult {
        val base = AppStore.normalizeApiUrl(proxyBaseUrl)
        val payload = JSONObject().apply {
            put("account", account)
            put("password", password)
        }.toString()

        val request = Request.Builder()
            .url("$base/auth/login")
            .post(payload.toRequestBody("application/json; charset=UTF-8".toMediaType()))
            .header("Accept", "application/json")
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            val json = try {
                JSONObject(body)
            } catch (_: Exception) {
                throw IOException("Некоректна відповідь сервера входу")
            }
            val cookie = json.optString("cookie", "")
            val defaultSerial = json.optString("defaultSerial", "").let { if (it == "null") "" else it }
            if (response.isSuccessful && json.optBoolean("success", false) && cookie.isNotBlank()) {
                return LoginResult(cookie = cookie, defaultSerial = defaultSerial)
            }
            throw IOException(json.optString("error").ifBlank { "Помилка входу (${response.code})" })
        }
    }

    override fun fetchLive(cookie: String, serial: String): RawTelemetry {
        val base = AppStore.normalizeApiUrl(proxyBaseUrl)
        val builder = Request.Builder()
            .url("$base/telemetry/live")
            .header("Accept", "application/json")
        if (cookie.isNotBlank()) builder.header("x-lux-cookie", cookie)
        if (serial.isNotBlank()) builder.header("x-lux-serial", serial)

        client.newCall(builder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 401 || TelemetryParser.isUnloginBody(body)) throw AuthExpiredException()
            if (!response.isSuccessful) {
                throw IOException(errorMessage(body, "HTTP ${response.code}"))
            }
            return TelemetryParser.fromJson(JSONObject(body))
        }
    }

    private fun errorMessage(body: String, fallback: String): String {
        return try {
            val json = JSONObject(body)
            json.optString("error").ifBlank { json.optString("msg") }.ifBlank { fallback }
        } catch (_: Exception) {
            fallback
        }
    }

    companion object {
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
