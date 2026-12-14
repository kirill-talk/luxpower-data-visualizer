package com.luxpower.widget.data.remote

import com.luxpower.widget.domain.GridDetector
import com.luxpower.widget.domain.RawTelemetry
import org.json.JSONObject
import java.io.IOException
import kotlin.math.roundToInt

/** Parses a Luxpower `getInverterRuntime` payload (direct) or the proxy live payload (same shape). */
object TelemetryParser {

    fun fromJson(json: JSONObject): RawTelemetry {
        if (json.optString("msg") == "UNLOGIN_ERROR" || json.optString("code") == "UNLOGIN_ERROR") {
            throw AuthExpiredException()
        }
        if (json.has("success") && !json.optBoolean("success", true)) {
            val msg = json.optString("msg", "")
            if (msg == "UNLOGIN_ERROR") throw AuthExpiredException()
            throw IOException(json.optString("error").ifBlank { msg.ifBlank { "Немає даних від інвертора" } })
        }

        val socRaw = when (val v = json.opt("soc")) {
            is Number -> v.toInt()
            is String -> v.replace("%", "").trim().toDoubleOrNull()?.toInt() ?: -1
            else -> -1
        }
        if (socRaw < 0) throw IOException("Немає значення SOC у відповіді")
        val soc = socRaw.coerceIn(0, 100)

        val vBatRaw = number(json, "vBat")
        val voltage = if (vBatRaw > 0.0) GridDetector.normalizeVBat(vBatRaw) else null

        val vacrNormalized = GridDetector.normalizeVacr(number(json, "vacr"))
        val peps = intField(json, "peps")

        return RawTelemetry(
            soc = soc,
            voltageVolts = voltage,
            gridVoltageVolts = vacrNormalized,
            gridOnline = GridDetector.isGridOnline(vacrNormalized),
            pChargeW = intField(json, "pCharge"),
            pDischargeW = intField(json, "pDisCharge"),
            pinvW = intField(json, "pinv"),
            pepsW = peps,
            pToUserW = optionalInt(json, "pToUser"),
            pToGridW = optionalInt(json, "pToGrid"),
            precW = optionalInt(json, "prec"),
            pLoadW = optionalIntOrNull(json, "pLoad"),
            batCapacityAh = numberOrNull(json, "batCapacity")
        )
    }

    fun number(json: JSONObject, key: String): Double {
        return when (val v = json.opt(key)) {
            is Number -> v.toDouble()
            is String -> v.trim().replace(",", ".").toDoubleOrNull() ?: 0.0
            else -> 0.0
        }
    }

    fun numberOrNull(json: JSONObject, key: String): Double? {
        if (!json.has(key) || json.isNull(key)) return null
        val v = number(json, key)
        return if (v == 0.0) null else v
    }

    fun intField(json: JSONObject, key: String): Int =
        number(json, key).roundToInt().coerceAtLeast(0)

    fun optionalInt(json: JSONObject, key: String): Int =
        if (!json.has(key) || json.isNull(key)) -1 else intField(json, key)

    fun optionalIntOrNull(json: JSONObject, key: String): Int? {
        if (!json.has(key) || json.isNull(key)) return null
        return intField(json, key)
    }

    fun isUnloginBody(body: String): Boolean {
        val trimmed = body.trimStart()
        if (trimmed.startsWith("<")) return true // HTML login page after redirect
        return try {
            val json = JSONObject(body)
            json.optString("msg") == "UNLOGIN_ERROR" || json.optString("code") == "UNLOGIN_ERROR"
        } catch (_: Exception) {
            false
        }
    }
}
