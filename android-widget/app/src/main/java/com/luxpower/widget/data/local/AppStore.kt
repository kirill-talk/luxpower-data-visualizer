package com.luxpower.widget.data.local

import android.content.Context
import android.content.SharedPreferences
import com.luxpower.widget.domain.BatteryConfig
import com.luxpower.widget.domain.BatteryState
import com.luxpower.widget.domain.OutageState
import com.luxpower.widget.domain.ScheduleSourceMode
import com.luxpower.widget.domain.TelemetryMode
import com.luxpower.widget.domain.TelemetrySnapshot
import com.luxpower.widget.domain.ThemeMode

/**
 * Synchronous preferences store (widget-friendly). Secrets (password, cookie)
 * are NOT stored here — see CredentialsStore. Legacy keys of the original
 * widget are preserved so existing installs migrate transparently.
 */
object AppStore {

    const val DEFAULT_PROXY_URL = "https://luxpower-proxy.kirill-talk.workers.dev/api"
    const val DEFAULT_DIRECT_BASE = "https://eu.luxpowertek.com"

    private const val PREFS_NAME = "luxpower_widget_prefs"

    private const val KEY_MODE = "telemetry_mode"
    private const val KEY_API_URL = "api_base_url" // legacy proxy url
    private const val KEY_DIRECT_BASE = "direct_base_url"
    private const val KEY_ACCOUNT = "account"
    private const val KEY_SERIAL = "serial"

    private const val KEY_CAPACITY_WH = "battery_capacity_wh"
    private const val KEY_MIN_SOC = "battery_min_soc"
    private const val KEY_TARGET_SOC = "battery_target_soc"

    private const val KEY_SCHEDULE_GROUP = "schedule_group"
    private const val KEY_SCHEDULE_MODE = "schedule_source_mode"
    private const val KEY_SCHEDULE_CUSTOM_URL = "schedule_custom_url"

    private const val KEY_THEME = "theme_mode"
    private const val KEY_WIDGET_THEME = "widget_theme_mode"
    private const val KEY_INTERVAL = "update_interval_minutes"

    private const val KEY_LAST_SOC = "last_soc"
    private const val KEY_LAST_VOLTAGE = "last_voltage_v"
    private const val KEY_LAST_GRID_VOLTAGE = "last_grid_voltage_v"
    private const val KEY_LAST_FETCHED = "last_fetched_epoch_ms"
    private const val KEY_LAST_GRID_ONLINE = "last_grid_online"
    private const val KEY_LAST_STATE = "last_state"
    private const val KEY_LAST_ETA = "last_eta"
    private const val KEY_LAST_ETA_SEC = "last_eta_seconds"
    private const val KEY_LAST_POWER_W = "last_power_w"
    private const val KEY_LAST_PCHARGE = "last_pcharge_w"
    private const val KEY_LAST_PDISCHARGE = "last_pdischarge_w"
    private const val KEY_LAST_PEBS = "last_peps_w"
    private const val KEY_LAST_PINV = "last_pinv_w"
    private const val KEY_LAST_HOME_LOAD = "last_home_load_w"
    private const val KEY_LAST_ERROR = "last_error"
    private const val KEY_LAST_ERROR_AT = "last_error_at_ms"

    private const val KEY_LAST_OUTAGE = "last_outage_epoch_ms"
    private const val KEY_LAST_RESTORE = "last_restore_epoch_ms"
    private const val KEY_SMOOTHED_POWER = "smoothed_power_w"
    private const val KEY_SMOOTHED_STATE = "smoothed_for_state"

    private const val KEY_SCHEDULE_CACHE = "schedule_cache_json"
    private const val KEY_SCHEDULE_FETCHED = "schedule_fetched_epoch_ms"

    fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun normalizeApiUrl(rawUrl: String?): String {
        val trimmed = (rawUrl ?: "").trim().trimEnd('/')
        if (trimmed.isEmpty()) return DEFAULT_PROXY_URL
        return if (trimmed.endsWith("/api")) trimmed else "$trimmed/api"
    }

    fun normalizeDirectBase(rawUrl: String?): String {
        val trimmed = (rawUrl ?: "").trim().trimEnd('/')
        if (trimmed.isEmpty()) return DEFAULT_DIRECT_BASE
        return trimmed
    }

    // ---- connection config ----

    fun getMode(context: Context): TelemetryMode {
        val p = prefs(context)
        p.getString(KEY_MODE, null)?.let { stored ->
            return try {
                TelemetryMode.valueOf(stored)
            } catch (_: Exception) {
                TelemetryMode.PROXY
            }
        }
        // Existing installs already have a proxy URL configured -> stay on PROXY.
        return if (p.contains(KEY_API_URL)) TelemetryMode.PROXY else TelemetryMode.DIRECT
    }

    fun getProxyUrl(context: Context): String = prefs(context).getString(KEY_API_URL, DEFAULT_PROXY_URL) ?: DEFAULT_PROXY_URL

    fun getDirectBase(context: Context): String = prefs(context).getString(KEY_DIRECT_BASE, "") ?: ""

    fun getAccount(context: Context): String = prefs(context).getString(KEY_ACCOUNT, "") ?: ""

    fun getSerial(context: Context): String = prefs(context).getString(KEY_SERIAL, "") ?: ""

    fun saveConnectionConfig(
        context: Context,
        mode: TelemetryMode,
        proxyUrl: String,
        directBase: String,
        account: String,
        password: String?,
        serial: String
    ) {
        val p = prefs(context)
        val oldMode = getMode(context)
        val oldProxy = getProxyUrl(context)
        val oldAccount = getAccount(context)
        val oldPassword = CredentialsStore.getPassword(context)
        val newProxy = normalizeApiUrl(proxyUrl)
        val newAccount = account.trim()

        p.edit()
            .putString(KEY_MODE, mode.name)
            .putString(KEY_API_URL, newProxy)
            .putString(KEY_DIRECT_BASE, directBase.trim().trimEnd('/'))
            .putString(KEY_ACCOUNT, newAccount)
            .putString(KEY_SERIAL, serial.trim())
            .apply()

        if (!password.isNullOrEmpty()) {
            CredentialsStore.setPassword(context, password)
        }

        val credsChanged = (oldMode != mode) || oldProxy != newProxy ||
            oldAccount != newAccount || (!password.isNullOrEmpty() && oldPassword != password)
        if (credsChanged) {
            CredentialsStore.clearCookie(context)
        }
    }

    fun saveSerialIfBlank(context: Context, serial: String?) {
        if (!serial.isNullOrBlank() && getSerial(context).isBlank()) {
            prefs(context).edit().putString(KEY_SERIAL, serial.trim()).apply()
        }
    }

    // ---- battery / schedule / appearance config ----

    fun getBatteryConfig(context: Context): BatteryConfig {
        val p = prefs(context)
        return BatteryConfig(
            capacityWh = p.getFloat(KEY_CAPACITY_WH, 7680f).toDouble().takeIf { it > 0 } ?: 7680.0,
            minSoc = p.getInt(KEY_MIN_SOC, 15).coerceIn(0, 90),
            targetSoc = p.getInt(KEY_TARGET_SOC, 100).coerceIn(50, 100)
        )
    }

    fun saveBatteryConfig(context: Context, config: BatteryConfig) {
        prefs(context).edit()
            .putFloat(KEY_CAPACITY_WH, config.capacityWh.toFloat())
            .putInt(KEY_MIN_SOC, config.minSoc.coerceIn(0, 90))
            .putInt(KEY_TARGET_SOC, config.targetSoc.coerceIn(50, 100))
            .apply()
    }

    fun getScheduleGroup(context: Context): String = prefs(context).getString(KEY_SCHEDULE_GROUP, "") ?: ""

    fun getScheduleSourceMode(context: Context): ScheduleSourceMode {
        val stored = prefs(context).getString(KEY_SCHEDULE_MODE, null) ?: return ScheduleSourceMode.AUTO
        return try {
            ScheduleSourceMode.valueOf(stored)
        } catch (_: Exception) {
            ScheduleSourceMode.AUTO
        }
    }

    fun getScheduleCustomUrl(context: Context): String =
        prefs(context).getString(KEY_SCHEDULE_CUSTOM_URL, "") ?: ""

    fun saveScheduleConfig(context: Context, mode: ScheduleSourceMode, group: String, customUrl: String) {
        prefs(context).edit()
            .putString(KEY_SCHEDULE_MODE, mode.name)
            .putString(KEY_SCHEDULE_GROUP, group.trim())
            .putString(KEY_SCHEDULE_CUSTOM_URL, customUrl.trim())
            .apply()
    }

    fun getThemeMode(context: Context): ThemeMode = parseTheme(prefs(context).getString(KEY_THEME, null))

    fun getWidgetThemeMode(context: Context): ThemeMode =
        parseTheme(prefs(context).getString(KEY_WIDGET_THEME, null))

    private fun parseTheme(stored: String?): ThemeMode {
        if (stored == null) return ThemeMode.SYSTEM
        return try {
            ThemeMode.valueOf(stored)
        } catch (_: Exception) {
            ThemeMode.SYSTEM
        }
    }

    fun getUpdateIntervalMinutes(context: Context): Int {
        val v = prefs(context).getInt(KEY_INTERVAL, 15)
        return if (v in listOf(15, 30, 60)) v else 15
    }

    fun saveAppearanceConfig(context: Context, theme: ThemeMode, widgetTheme: ThemeMode, intervalMinutes: Int) {
        prefs(context).edit()
            .putString(KEY_THEME, theme.name)
            .putString(KEY_WIDGET_THEME, widgetTheme.name)
            .putInt(KEY_INTERVAL, if (intervalMinutes in listOf(15, 30, 60)) intervalMinutes else 15)
            .apply()
    }

    // ---- last telemetry snapshot ----

    val hasSnapshot: (Context) -> Boolean = { ctx -> prefs(ctx).contains(KEY_LAST_FETCHED) }

    fun getLastSoc(context: Context): Int = prefs(context).getInt(KEY_LAST_SOC, -1)

    fun getLastVoltageVolts(context: Context): Double? {
        val v = prefs(context).getFloat(KEY_LAST_VOLTAGE, -1f)
        return if (v < 0f) null else v.toDouble()
    }

    fun getLastGridVoltageVolts(context: Context): Double =
        prefs(context).getFloat(KEY_LAST_GRID_VOLTAGE, 0f).toDouble()

    fun getFetchedAtEpochMs(context: Context): Long = prefs(context).getLong(KEY_LAST_FETCHED, 0L)

    fun getLastGridOnline(context: Context): Boolean? {
        val p = prefs(context)
        return if (p.contains(KEY_LAST_GRID_ONLINE)) p.getBoolean(KEY_LAST_GRID_ONLINE, true) else null
    }

    fun getLastState(context: Context): BatteryState {
        val stored = prefs(context).getString(KEY_LAST_STATE, null) ?: return BatteryState.IDLE
        return try {
            BatteryState.valueOf(stored)
        } catch (_: Exception) {
            BatteryState.IDLE
        }
    }

    fun getLastEtaText(context: Context): String = prefs(context).getString(KEY_LAST_ETA, "") ?: ""

    fun getLastEtaSeconds(context: Context): Long = prefs(context).getLong(KEY_LAST_ETA_SEC, -1L)

    fun getLastPowerW(context: Context): Int = prefs(context).getInt(KEY_LAST_POWER_W, 0)

    fun getLastPChargeW(context: Context): Int = prefs(context).getInt(KEY_LAST_PCHARGE, 0)

    fun getLastPDischargeW(context: Context): Int = prefs(context).getInt(KEY_LAST_PDISCHARGE, 0)

    fun getLastPepsW(context: Context): Int = prefs(context).getInt(KEY_LAST_PEBS, 0)

    fun getLastPinvW(context: Context): Int = prefs(context).getInt(KEY_LAST_PINV, 0)

    fun getLastHomeLoadW(context: Context): Int? {
        val v = prefs(context).getInt(KEY_LAST_HOME_LOAD, -1)
        return if (v < 0) null else v
    }

    fun getOutageState(context: Context): OutageState {
        val p = prefs(context)
        val smoothed = if (p.contains(KEY_SMOOTHED_POWER)) p.getFloat(KEY_SMOOTHED_POWER, -1f).toDouble() else null
        val smoothedState = p.getString(KEY_SMOOTHED_STATE, null)?.let {
            try {
                BatteryState.valueOf(it)
            } catch (_: Exception) {
                null
            }
        }
        return OutageState(
            lastGridOnline = getLastGridOnline(context),
            lastOutageEpochMs = p.getLong(KEY_LAST_OUTAGE, 0L).takeIf { it > 0 },
            lastRestoreEpochMs = p.getLong(KEY_LAST_RESTORE, 0L).takeIf { it > 0 },
            smoothedPowerW = smoothed?.takeIf { it >= 0 },
            smoothedForState = smoothedState
        )
    }

    fun saveSnapshot(context: Context, snap: TelemetrySnapshot, outage: OutageState) {
        val e = prefs(context).edit()
            .putInt(KEY_LAST_SOC, snap.soc)
            .putFloat(KEY_LAST_VOLTAGE, (snap.voltageVolts ?: -1.0).toFloat())
            .putFloat(KEY_LAST_GRID_VOLTAGE, snap.gridVoltageVolts.toFloat())
            .putLong(KEY_LAST_FETCHED, snap.fetchedAtEpochMs)
            .putBoolean(KEY_LAST_GRID_ONLINE, snap.gridOnline)
            .putString(KEY_LAST_STATE, snap.state.name)
            .putString(KEY_LAST_ETA, snap.etaText)
            .putLong(KEY_LAST_ETA_SEC, snap.etaSeconds ?: -1L)
            .putInt(KEY_LAST_POWER_W, snap.powerW)
            .putInt(KEY_LAST_PCHARGE, snap.pChargeW)
            .putInt(KEY_LAST_PDISCHARGE, snap.pDischargeW)
            .putInt(KEY_LAST_PEBS, snap.pepsW)
            .putInt(KEY_LAST_PINV, snap.pinvW)
            .putInt(KEY_LAST_HOME_LOAD, snap.homeLoadW ?: -1)
            .remove(KEY_LAST_ERROR)
            .remove(KEY_LAST_ERROR_AT)

        outage.lastOutageEpochMs?.let { e.putLong(KEY_LAST_OUTAGE, it) }
        outage.lastRestoreEpochMs?.let { e.putLong(KEY_LAST_RESTORE, it) }
        if (outage.smoothedPowerW != null && outage.smoothedForState != null) {
            e.putFloat(KEY_SMOOTHED_POWER, outage.smoothedPowerW.toFloat())
            e.putString(KEY_SMOOTHED_STATE, outage.smoothedForState.name)
        } else {
            e.remove(KEY_SMOOTHED_POWER).remove(KEY_SMOOTHED_STATE)
        }
        e.apply()
    }

    fun getLastError(context: Context): String = prefs(context).getString(KEY_LAST_ERROR, "") ?: ""

    fun getLastErrorAtEpochMs(context: Context): Long = prefs(context).getLong(KEY_LAST_ERROR_AT, 0L)

    fun saveError(context: Context, message: String) {
        prefs(context).edit()
            .putString(KEY_LAST_ERROR, message)
            .putLong(KEY_LAST_ERROR_AT, System.currentTimeMillis())
            .apply()
    }

    // ---- schedule cache ----

    fun saveScheduleCache(context: Context, normalizedJson: String, fetchedAtEpochMs: Long) {
        prefs(context).edit()
            .putString(KEY_SCHEDULE_CACHE, normalizedJson)
            .putLong(KEY_SCHEDULE_FETCHED, fetchedAtEpochMs)
            .apply()
    }

    fun getScheduleCacheJson(context: Context): String? = prefs(context).getString(KEY_SCHEDULE_CACHE, null)

    fun getScheduleFetchedAtEpochMs(context: Context): Long = prefs(context).getLong(KEY_SCHEDULE_FETCHED, 0L)

    private fun etagKey(url: String) = "sched_etag_" + url.hashCode()
    private fun bodyKey(url: String) = "sched_body_" + url.hashCode()
    private fun kindKey(url: String) = "sched_kind_" + url.hashCode()

    fun getScheduleEtag(context: Context, url: String): String? =
        prefs(context).getString(etagKey(url), null)

    fun getScheduleBody(context: Context, url: String): String? =
        prefs(context).getString(bodyKey(url), null)

    fun getScheduleKind(context: Context, url: String): String? =
        prefs(context).getString(kindKey(url), null)

    fun saveScheduleHttpCache(context: Context, url: String, etag: String?, body: String?, kind: String) {
        val e = prefs(context).edit()
        if (etag != null) e.putString(etagKey(url), etag)
        if (body != null) e.putString(bodyKey(url), body)
        e.putString(kindKey(url), kind)
        e.apply()
    }
}
