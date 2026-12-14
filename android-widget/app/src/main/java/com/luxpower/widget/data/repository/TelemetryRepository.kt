package com.luxpower.widget.data.repository

import android.content.Context
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.local.CredentialsStore
import com.luxpower.widget.data.remote.AuthExpiredException
import com.luxpower.widget.data.remote.DirectLuxpowerRemote
import com.luxpower.widget.data.remote.LoginResult
import com.luxpower.widget.data.remote.ProxyTelemetryRemote
import com.luxpower.widget.data.remote.TelemetryRemote
import com.luxpower.widget.domain.BatteryEtaCalculator
import com.luxpower.widget.domain.BatteryState
import com.luxpower.widget.domain.ErrorMapper
import com.luxpower.widget.domain.GridDetector
import com.luxpower.widget.domain.OutageState
import com.luxpower.widget.domain.OutageTracker
import com.luxpower.widget.domain.RawTelemetry
import com.luxpower.widget.domain.TelemetryMode
import com.luxpower.widget.domain.TelemetrySnapshot
import com.luxpower.widget.domain.UserError
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException

class UserErrorException(val userError: UserError) : IOException(userError.message)

data class TelemetryUiState(
    val snapshot: TelemetrySnapshot? = null,
    val outage: OutageState = OutageState(),
    val errorMessage: String? = null,
    val isRefreshing: Boolean = false
)

/**
 * Single entry point for telemetry refresh (app UI, widget, WorkManager).
 * Concurrent callers are coalesced by a mutex (single-flight).
 */
class TelemetryRepository(
    private val appContext: Context,
    @Suppress("unused") private val scheduleRepository: ScheduleRepository
) {

    private val mutex = Mutex()

    private val _state = MutableStateFlow(loadInitialState())
    val state: StateFlow<TelemetryUiState> = _state.asStateFlow()

    suspend fun refreshTelemetry(): Result<TelemetrySnapshot> = withContext(Dispatchers.IO) {
        mutex.withLock {
            _state.value = _state.value.copy(isRefreshing = true)
            try {
                val remote = remoteForCurrentMode()
                val account = AppStore.getAccount(appContext)
                val password = CredentialsStore.getPassword(appContext)
                var serial = AppStore.getSerial(appContext)
                var cookie = CredentialsStore.getCookie(appContext)
                val hadStoredCookie = cookie.isNotBlank()

                if (cookie.isBlank() && (account.isBlank() || password.isBlank())) {
                    // Fail fast with a clear auth error instead of a doomed login
                    // attempt with an empty password (previously masked as a
                    // generic network error).
                    throw IOException("Не задано логін або пароль · введіть їх у налаштуваннях")
                }

                val raw: RawTelemetry = try {
                    fetchWithSession(remote, account, password, serial, cookie) { newCookie, newSerial ->
                        cookie = newCookie
                        if (newSerial.isNotBlank()) serial = newSerial
                    }
                } catch (e: AuthExpiredException) {
                    // Stored session is dead: drop it, login once, retry once.
                    CredentialsStore.clearCookie(appContext)
                    loginAndFetch(remote, account, password, serial)
                } catch (e: Exception) {
                    // A pre-existing stored cookie may be stale even when the
                    // server reports it as a generic error instead of UNLOGIN.
                    // Retry once with a fresh login before surfacing the error.
                    if (!hadStoredCookie || account.isBlank() || password.isBlank()) throw e
                    CredentialsStore.clearCookie(appContext)
                    loginAndFetch(remote, account, password, serial)
                }

                val snapshot = buildSnapshot(raw)
                _state.value = TelemetryUiState(
                    snapshot = snapshot,
                    outage = AppStore.getOutageState(appContext),
                    errorMessage = null,
                    isRefreshing = false
                )
                BatteryWidgetProvider.updateAllWidgets(appContext)
                Result.success(snapshot)
            } catch (e: Exception) {
                val userError = ErrorMapper.fromThrowable(e)
                AppStore.saveError(appContext, userError.message)
                _state.value = _state.value.copy(errorMessage = userError.message, isRefreshing = false)
                BatteryWidgetProvider.updateAllWidgets(appContext)
                Result.failure(UserErrorException(userError))
            }
        }
    }

    private fun loginAndFetch(
        remote: TelemetryRemote,
        account: String,
        password: String,
        serial: String
    ): RawTelemetry {
        val login = remote.login(account, password)
        CredentialsStore.setCookie(appContext, login.cookie)
        AppStore.saveSerialIfBlank(appContext, login.defaultSerial)
        return remote.fetchLive(login.cookie, serial.ifBlank { login.defaultSerial })
    }

    private fun fetchWithSession(
        remote: TelemetryRemote,
        account: String,
        password: String,
        serial: String,
        cookie: String,
        onSession: (cookie: String, serial: String) -> Unit
    ): RawTelemetry {
        var activeCookie = cookie
        var activeSerial = serial
        if (activeCookie.isBlank() && account.isNotBlank() && password.isNotBlank()) {
            val login: LoginResult = remote.login(account, password)
            CredentialsStore.setCookie(appContext, login.cookie)
            AppStore.saveSerialIfBlank(appContext, login.defaultSerial)
            if (activeSerial.isBlank()) activeSerial = login.defaultSerial
            activeCookie = login.cookie
            onSession(activeCookie, activeSerial)
        }
        return remote.fetchLive(activeCookie, activeSerial)
    }

    private fun buildSnapshot(raw: RawTelemetry): TelemetrySnapshot {
        val (state, powerW) = GridDetector.batteryState(raw)
        val now = System.currentTimeMillis()
        val prevOutage = AppStore.getOutageState(appContext)
        val newOutage = OutageTracker.onSnapshot(prevOutage, raw.gridOnline, state, powerW, now)

        // Battery/forecast parameters come from the inverter API (batCapacity),
        // not from user-editable settings; persist the effective config so the
        // dashboard, widget and read-only settings rows all show the same values.
        val config = com.luxpower.widget.domain.BatteryConfig.fromApiCapacityAh(
            raw.batCapacityAh,
            AppStore.getBatteryConfig(appContext)
        )
        AppStore.saveBatteryConfig(appContext, config)
        val effectivePower = newOutage.smoothedPowerW ?: powerW.toDouble()
        val etaSeconds = BatteryEtaCalculator.etaSeconds(raw.soc, state, effectivePower, config)
        val etaText = BatteryEtaCalculator.etaText(raw.soc, state, etaSeconds, config)

        val snapshot = TelemetrySnapshot(
            soc = raw.soc,
            voltageVolts = raw.voltageVolts,
            gridVoltageVolts = raw.gridVoltageVolts,
            gridOnline = raw.gridOnline,
            state = state,
            powerW = powerW,
            smoothedPowerW = newOutage.smoothedPowerW,
            etaSeconds = etaSeconds,
            etaText = etaText,
            homeLoadW = raw.homeLoadW,
            pChargeW = raw.pChargeW,
            pDischargeW = raw.pDischargeW,
            pepsW = raw.pepsW,
            pinvW = raw.pinvW,
            fetchedAtEpochMs = now
        )
        AppStore.saveSnapshot(appContext, snapshot, newOutage)
        return snapshot
    }

    private fun remoteForCurrentMode(): TelemetryRemote {
        return when (AppStore.getMode(appContext)) {
            TelemetryMode.DIRECT -> DirectLuxpowerRemote(
                AppStore.normalizeDirectBase(AppStore.getDirectBase(appContext))
            )
            TelemetryMode.PROXY -> ProxyTelemetryRemote(
                AppStore.normalizeApiUrl(AppStore.getProxyUrl(appContext))
            )
        }
    }

    private fun loadInitialState(): TelemetryUiState {
        if (!AppStore.hasSnapshot(appContext)) {
            return TelemetryUiState(outage = AppStore.getOutageState(appContext))
        }
        val etaSec = AppStore.getLastEtaSeconds(appContext)
        val snapshot = TelemetrySnapshot(
            soc = AppStore.getLastSoc(appContext),
            voltageVolts = AppStore.getLastVoltageVolts(appContext),
            gridVoltageVolts = AppStore.getLastGridVoltageVolts(appContext),
            gridOnline = AppStore.getLastGridOnline(appContext) ?: true,
            state = AppStore.getLastState(appContext),
            powerW = AppStore.getLastPowerW(appContext),
            smoothedPowerW = null,
            etaSeconds = if (etaSec < 0) null else etaSec,
            etaText = AppStore.getLastEtaText(appContext),
            homeLoadW = AppStore.getLastHomeLoadW(appContext),
            pChargeW = AppStore.getLastPChargeW(appContext),
            pDischargeW = AppStore.getLastPDischargeW(appContext),
            pepsW = AppStore.getLastPepsW(appContext),
            pinvW = AppStore.getLastPinvW(appContext),
            fetchedAtEpochMs = AppStore.getFetchedAtEpochMs(appContext)
        )
        val outage = AppStore.getOutageState(appContext)
        val error = AppStore.getLastError(appContext).ifBlank { null }
        return TelemetryUiState(snapshot = snapshot, outage = outage, errorMessage = error)
    }

    companion object {
        fun stateLabel(state: BatteryState): String = when (state) {
            BatteryState.CHARGING -> "Зарядка"
            BatteryState.DISCHARGING -> "Разрядка"
            BatteryState.IDLE -> "Ожидание"
        }
    }
}
