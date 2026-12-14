package com.luxpower.widget.data.remote

import com.luxpower.widget.domain.RawTelemetry
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Direct client for eu.luxpowertek.com, mirroring src/api/luxpower.js:
 *  1) POST /WManage/web/login (form, manual redirect) -> 302 + Set-Cookie (JSESSIONID)
 *  2) POST /WManage/api/login  (form + Cookie) -> success + plants[0].inverters[0].serialNum
 *  3) POST /WManage/api/inverter/getInverterRuntime (form serialNum + Cookie)
 */
class DirectLuxpowerRemote(
    baseUrl: String,
    private val client: OkHttpClient = defaultClient(),
    private val noRedirectClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()
) : TelemetryRemote {

    private val baseUrl: String = baseUrl.trim().trimEnd('/').ifBlank { DEFAULT_BASE }

    override fun login(account: String, password: String): LoginResult {
        // Step 1: web login. Success is a 302 redirect away from the login page.
        val webBody = FormBody.Builder()
            .add("account", account)
            .add("password", password)
            .build()
        val webRequest = Request.Builder()
            .url("$baseUrl/WManage/web/login")
            .post(webBody)
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .build()

        val cookie: String
        noRedirectClient.newCall(webRequest).execute().use { response ->
            response.body?.close()
            val location = response.header("Location").orEmpty()
            cookie = response.headers.values("Set-Cookie")
                .mapNotNull { it.split(';').firstOrNull()?.trim()?.takeIf { s -> s.isNotBlank() } }
                .joinToString("; ")
            val redirectOk = response.code == 302 || (location.isNotBlank() && !location.contains("login"))
            if (cookie.isBlank() || (!redirectOk && response.code !in 200..299)) {
                throw IOException("Помилка входу. Перевірте логін і пароль")
            }
        }

        // Step 2: api/login verifies credentials and yields the default inverter serial.
        var defaultSerial = ""
        val apiBody = FormBody.Builder()
            .add("account", account)
            .add("password", password)
            .build()
        val apiRequest = Request.Builder()
            .url("$baseUrl/WManage/api/login")
            .post(apiBody)
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Cookie", cookie)
            .build()

        client.newCall(apiRequest).execute().use { response ->
            val body = response.body?.string().orEmpty()
            try {
                val json = JSONObject(body)
                if (json.optBoolean("success", false)) {
                    val plants = json.optJSONArray("plants")
                    val plant = plants?.optJSONObject(0)
                    val inverters = plant?.optJSONArray("inverters")
                    val inverter = inverters?.optJSONObject(0)
                    defaultSerial = inverter?.optString("serialNum", "").orEmpty()
                } else {
                    val msg = json.optString("msg", "")
                    if (msg == "LOGIN_ERROR_DISMATCH") {
                        throw IOException("Incorrect username or password")
                    }
                    // web/login already produced a cookie; keep it (same tolerance as the server client).
                }
            } catch (e: IOException) {
                throw e
            } catch (_: Exception) {
                // Non-JSON api/login response: cookie from step 1 is still usable.
            }
        }

        return LoginResult(cookie = cookie, defaultSerial = defaultSerial)
    }

    override fun fetchLive(cookie: String, serial: String): RawTelemetry {
        if (serial.isBlank()) throw IOException("Не задано серійний номер інвертора")
        val bodyForm = FormBody.Builder().add("serialNum", serial).build()
        val request = Request.Builder()
            .url("$baseUrl/WManage/api/inverter/getInverterRuntime")
            .post(bodyForm)
            .header("User-Agent", USER_AGENT)
            .header("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
            .header("Cookie", cookie)
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (response.code == 401 || TelemetryParser.isUnloginBody(body)) throw AuthExpiredException()
            if (!response.isSuccessful) throw IOException("Luxpower повернув HTTP ${response.code}")
            return TelemetryParser.fromJson(JSONObject(body))
        }
    }

    companion object {
        const val DEFAULT_BASE = "https://eu.luxpowertek.com"
        const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS)
            .build()
    }
}
