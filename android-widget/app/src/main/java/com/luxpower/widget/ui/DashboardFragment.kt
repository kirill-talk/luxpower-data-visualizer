package com.luxpower.widget.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.R
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.remote.ScheduleParsers
import com.luxpower.widget.data.repository.AppContainer
import com.luxpower.widget.data.repository.TelemetryRepository
import com.luxpower.widget.data.repository.TelemetryUiState
import com.luxpower.widget.domain.BatteryState
import com.luxpower.widget.domain.ScheduleLogic
import com.luxpower.widget.domain.ScheduleSnapshot
import com.luxpower.widget.domain.SlotStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class DashboardFragment : Fragment() {

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var emergencyBanner: TextView
    private lateinit var stateIcon: ImageView
    private lateinit var socText: TextView
    private lateinit var voltageText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var stateEtaText: TextView
    private lateinit var updatedText: TextView
    private lateinit var gridStatusText: TextView
    private lateinit var lastOutageText: TextView
    private lateinit var nextOnText: TextView
    private lateinit var vbatValue: TextView
    private lateinit var powerValue: TextView
    private lateinit var homeLoadValue: TextView
    private lateinit var gridVoltageValue: TextView

    private var latestState: TelemetryUiState? = null
    private var latestSchedule: ScheduleSnapshot? = null

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_dashboard, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        AppContainer.ensure(requireContext())

        swipeRefresh = view.findViewById(R.id.swipe_refresh)
        emergencyBanner = view.findViewById(R.id.emergency_banner)
        stateIcon = view.findViewById(R.id.dash_state_icon)
        socText = view.findViewById(R.id.dash_soc)
        voltageText = view.findViewById(R.id.dash_voltage)
        progress = view.findViewById(R.id.dash_progress)
        stateEtaText = view.findViewById(R.id.dash_state_eta)
        updatedText = view.findViewById(R.id.dash_updated)
        gridStatusText = view.findViewById(R.id.dash_grid_status)
        lastOutageText = view.findViewById(R.id.dash_last_outage)
        nextOnText = view.findViewById(R.id.dash_next_on)
        vbatValue = view.findViewById(R.id.dash_vbat)
        powerValue = view.findViewById(R.id.dash_power)
        homeLoadValue = view.findViewById(R.id.dash_home_load)
        gridVoltageValue = view.findViewById(R.id.dash_grid_voltage)

        latestSchedule = AppStore.getScheduleCacheJson(requireContext())
            ?.let { ScheduleParsers.parseNormalized(it) }

        view.findViewById<MaterialButton>(R.id.dash_open_schedule).setOnClickListener {
            (activity as? MainActivity)?.openTab(MainActivity.TAB_SCHEDULE)
        }

        swipeRefresh.setOnRefreshListener {
            lifecycleScope.launch {
                AppContainer.telemetryRepository.refreshTelemetry()
                AppContainer.scheduleRepository.refreshScheduleIfStale()
            }
        }

        lifecycleScope.launch {
            AppContainer.telemetryRepository.refreshTelemetry()
            AppContainer.scheduleRepository.refreshScheduleIfStale()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AppContainer.telemetryRepository.state.collectLatest { state ->
                        latestState = state
                        bind()
                    }
                }
                launch {
                    AppContainer.scheduleRepository.state.collectLatest { state ->
                        latestSchedule = state.snapshot
                        bind()
                    }
                }
                // Foreground polling: only while the dashboard is visible.
                while (true) {
                    delay(30_000L)
                    AppContainer.telemetryRepository.refreshTelemetry()
                }
            }
        }

        bind()
    }

    private fun bind() {
        val ctx = context ?: return
        val state = latestState
        val snap = state?.snapshot
        val schedule = latestSchedule
        val refreshing = state?.isRefreshing == true
        swipeRefresh.isRefreshing = refreshing

        // Emergency banner
        val emergency = schedule?.emergency
        if (emergency?.active == true) {
            emergencyBanner.visibility = View.VISIBLE
            emergencyBanner.text = buildString {
                append("Экстренные отключения")
                emergency.message?.takeIf { it.isNotBlank() }?.let { append(" · "); append(it) }
            }
        } else {
            emergencyBanner.visibility = View.GONE
        }

        if (snap == null) {
            socText.text = getString(R.string.widget_placeholder_soc)
            socText.setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_variant))
            voltageText.text = getString(R.string.widget_placeholder_voltage)
            stateIcon.setImageResource(R.drawable.ic_state_idle)
            progress.progress = 0
            stateEtaText.text = ""
            updatedText.text = state?.errorMessage ?: getString(R.string.widget_waiting)
            gridStatusText.text = "—"
            lastOutageText.text = ""
            nextOnText.text = ""
            vbatValue.text = "—"
            powerValue.text = "—"
            homeLoadValue.text = "—"
            gridVoltageValue.text = "—"
            return
        }

        socText.text = "${snap.soc}%"
        socText.setTextColor(BatteryWidgetProvider.socColor(ctx, snap.soc))
        voltageText.text = snap.voltageVolts?.let { String.format(Locale.US, "%.1f В", it) } ?: "— В"
        stateIcon.setImageResource(BatteryWidgetProvider.stateIconRes(snap.state))
        progress.progress = snap.soc.coerceIn(0, 100)

        val stateLabel = TelemetryRepository.stateLabel(snap.state)
        stateEtaText.text = if (snap.etaText.isNotBlank()) "$stateLabel · ${snap.etaText}" else stateLabel
        stateEtaText.setTextColor(
            ContextCompat.getColor(
                ctx,
                when (snap.state) {
                    BatteryState.CHARGING -> R.color.power_charge
                    BatteryState.DISCHARGING -> R.color.power_discharge
                    BatteryState.IDLE -> R.color.on_surface_variant
                }
            )
        )

        val fetchedLabel = formatDateTime(snap.fetchedAtEpochMs)
        updatedText.text = if (!state?.errorMessage.isNullOrBlank()) {
            "Офлайн · данные от $fetchedLabel"
        } else {
            "Обновлено $fetchedLabel"
        }

        gridStatusText.text = if (snap.gridOnline) "Сеть" else "От батареи"
        gridStatusText.setTextColor(
            ContextCompat.getColor(ctx, if (snap.gridOnline) R.color.soc_good else R.color.power_discharge)
        )

        val outage = state?.outage
        lastOutageText.text = when {
            outage?.lastOutageEpochMs != null && snap.gridOnline && outage.lastRestoreEpochMs != null ->
                "Отключалась ${formatDateTime(outage.lastOutageEpochMs)} · восстановлено ${formatDateTime(outage.lastRestoreEpochMs)}"
            outage?.lastOutageEpochMs != null ->
                "Последнее отключение: ${formatDateTime(outage.lastOutageEpochMs)}"
            else -> "Отключений не зафиксировано"
        }

        val nowMinute = currentMinute()
        nextOnText.text = when {
            schedule?.emergency?.active == true -> "Экстренные отключения · график не действует"
            !snap.gridOnline -> schedule?.let { s ->
                ScheduleLogic.nextOn(s, nowMinute)?.let {
                    "Предполагаемое включение: ${ScheduleLogic.formatNextOn(it)}"
                }
            } ?: "Время включения неизвестно · нет графика"
            else -> schedule?.let { s ->
                ScheduleLogic.nextChange(s, nowMinute)
                    ?.takeIf { it.statusAfter == SlotStatus.OFF }
                    ?.let { change ->
                        val at = nowMinute + change.minutesUntil
                        val timeStr = if (at < 1440) {
                            ScheduleLogic.formatMinute(at)
                        } else {
                            "завтра ${ScheduleLogic.formatMinute(at - 1440)}"
                        }
                        "Ближайшее плановое отключение: $timeStr"
                    }
            } ?: ""
        }

        vbatValue.text = snap.voltageVolts?.let { String.format(Locale.US, "%.1f В", it) } ?: "—"
        powerValue.text = when (snap.state) {
            BatteryState.CHARGING -> "+${snap.pChargeW} Вт"
            BatteryState.DISCHARGING -> "−${snap.powerW} Вт"
            BatteryState.IDLE -> "0 Вт"
        }
        homeLoadValue.text = snap.homeLoadW?.let { "$it Вт" } ?: "—"
        gridVoltageValue.text = if (snap.gridVoltageVolts > 0) {
            "${snap.gridVoltageVolts.toInt()} В"
        } else {
            "0 В"
        }
    }

    companion object {
        fun currentMinute(): Int {
            val cal = Calendar.getInstance()
            return cal.get(Calendar.HOUR_OF_DAY) * 60 + cal.get(Calendar.MINUTE)
        }

        fun formatDateTime(epochMs: Long): String {
            val now = Calendar.getInstance()
            val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
            val sameDay = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
            val pattern = if (sameDay) "HH:mm" else "dd.MM HH:mm"
            return SimpleDateFormat(pattern, Locale.getDefault()).format(cal.time)
        }
    }
}
