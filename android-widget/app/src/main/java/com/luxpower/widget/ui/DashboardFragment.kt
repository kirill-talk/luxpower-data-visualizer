package com.luxpower.widget.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.R
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.remote.ScheduleParsers
import com.luxpower.widget.data.repository.AppContainer
import com.luxpower.widget.data.repository.TelemetryRepository
import com.luxpower.widget.data.repository.TelemetryUiState
import com.luxpower.widget.domain.BatteryEtaCalculator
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
    private lateinit var emergencyBanner: View
    private lateinit var emergencyText: TextView
    private lateinit var onlineDot: View
    private lateinit var onlineLabel: TextView
    private lateinit var groupLabel: TextView
    private lateinit var stateIcon: ImageView
    private lateinit var stateBadge: View
    private lateinit var stateBadgeIcon: ImageView
    private lateinit var stateBadgeText: TextView
    private lateinit var socText: TextView
    private lateinit var voltageText: TextView
    private lateinit var progress: ProgressBar
    private lateinit var stateEtaText: TextView
    private lateinit var remainingKwhText: TextView
    private lateinit var gridDot: View
    private lateinit var gridStatusText: TextView
    private lateinit var gridBadge: TextView
    private lateinit var nextOnText: TextView
    private lateinit var timeline: ScheduleTimelineView
    private lateinit var lastOutageText: TextView
    private lateinit var scheduleSourceText: TextView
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
        emergencyText = view.findViewById(R.id.emergency_text)
        onlineDot = view.findViewById(R.id.dash_online_dot)
        onlineLabel = view.findViewById(R.id.dash_online_label)
        groupLabel = view.findViewById(R.id.dash_group_label)
        stateIcon = view.findViewById(R.id.dash_state_icon)
        stateBadge = view.findViewById(R.id.dash_state_badge)
        stateBadgeIcon = view.findViewById(R.id.dash_state_badge_icon)
        stateBadgeText = view.findViewById(R.id.dash_state_badge_text)
        socText = view.findViewById(R.id.dash_soc)
        voltageText = view.findViewById(R.id.dash_voltage)
        progress = view.findViewById(R.id.dash_progress)
        stateEtaText = view.findViewById(R.id.dash_state_eta)
        remainingKwhText = view.findViewById(R.id.dash_remaining_kwh)
        gridDot = view.findViewById(R.id.dash_grid_dot)
        gridStatusText = view.findViewById(R.id.dash_grid_status)
        gridBadge = view.findViewById(R.id.dash_grid_badge)
        nextOnText = view.findViewById(R.id.dash_next_on)
        timeline = view.findViewById(R.id.dash_timeline)
        lastOutageText = view.findViewById(R.id.dash_last_outage)
        scheduleSourceText = view.findViewById(R.id.dash_schedule_source)
        vbatValue = view.findViewById(R.id.dash_vbat)
        powerValue = view.findViewById(R.id.dash_power)
        homeLoadValue = view.findViewById(R.id.dash_home_load)
        gridVoltageValue = view.findViewById(R.id.dash_grid_voltage)

        latestSchedule = AppStore.getScheduleCacheJson(requireContext())
            ?.let { ScheduleParsers.parseNormalized(it) }

        view.findViewById<LinearLayout>(R.id.dash_grid_card).setOnClickListener {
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

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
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

        val emergency = schedule?.emergency
        if (emergency?.active == true) {
            emergencyBanner.visibility = View.VISIBLE
            emergencyText.text = buildString {
                append("Екстрені відключення")
                emergency.message?.takeIf { it.isNotBlank() }?.let { append(" · "); append(it) }
            }
        } else {
            emergencyBanner.visibility = View.GONE
        }

        val group = AppStore.getScheduleGroup(ctx).ifBlank { schedule?.group.orEmpty() }
        groupLabel.text = if (group.isNotBlank()) "Група $group" else "Група —"

        if (snap == null) {
            socText.text = getString(R.string.widget_placeholder_soc)
            voltageText.text = getString(R.string.widget_placeholder_voltage)
            stateIcon.setImageResource(R.drawable.ic_state_idle)
            stateBadgeIcon.setImageResource(R.drawable.ic_nav_bolt)
            stateBadgeText.text = "—"
            progress.progress = 0
            stateEtaText.text = state?.errorMessage
                ?: getString(R.string.widget_waiting)
            stateEtaText.setTextColor(ContextCompat.getColor(ctx, R.color.on_surface_variant))
            remainingKwhText.text = ""
            onlineLabel.text = "—"
            onlineDot.setBackgroundResource(R.drawable.bg_dot_coral)
            gridStatusText.text = "—"
            gridDot.setBackgroundResource(R.drawable.bg_dot_coral)
            gridBadge.visibility = View.GONE
            nextOnText.text = ""
            timeline.setSchedule(emptyList())
            lastOutageText.text = ""
            scheduleSourceText.text = ""
            vbatValue.text = "—"
            powerValue.text = "—"
            homeLoadValue.text = "—"
            gridVoltageValue.text = "—"
            return
        }

        val fetchedHm = formatTimeOnly(snap.fetchedAtEpochMs)
        val offline = !state?.errorMessage.isNullOrBlank()
        onlineLabel.text = if (offline) "Офлайн · $fetchedHm" else "Онлайн · $fetchedHm"
        onlineDot.setBackgroundResource(
            if (offline) R.drawable.bg_dot_coral else R.drawable.bg_dot_emerald
        )

        val config = AppStore.getBatteryConfig(ctx)
        socText.text = "${snap.soc}%"
        voltageText.text = snap.voltageVolts?.let { String.format(Locale.US, "%.1f В", it) } ?: "— В"
        stateIcon.setImageResource(BatteryWidgetProvider.stateIconRes(snap.state))
        progress.progress = snap.soc.coerceIn(0, 100)
        remainingKwhText.text = String.format(
            Locale.US, "%.1f кВт·год", snap.soc.coerceIn(0, 100) / 100.0 * config.capacityWh / 1000.0
        )

        val stateLabel = TelemetryRepository.stateLabel(snap.state)
        stateBadgeText.text = stateLabel
        val badgeBg: Int
        val badgeFgRes: Int
        val badgeIcon: Int
        val etaColorRes: Int
        when (snap.state) {
            BatteryState.CHARGING -> {
                badgeBg = R.drawable.bg_pill_primary_container
                badgeFgRes = R.color.on_primary_container
                badgeIcon = R.drawable.ic_nav_bolt
                etaColorRes = R.color.colorPrimary
            }
            BatteryState.DISCHARGING -> {
                badgeBg = R.drawable.bg_pill_secondary_container
                badgeFgRes = R.color.on_secondary_container
                badgeIcon = R.drawable.ic_state_discharging
                etaColorRes = R.color.colorSecondary
            }
            BatteryState.IDLE -> {
                badgeBg = R.drawable.bg_pill_primary_container
                badgeFgRes = R.color.on_primary_container
                badgeIcon = R.drawable.ic_state_check
                etaColorRes = R.color.colorPrimary
            }
        }
        stateBadge.setBackgroundResource(badgeBg)
        stateBadgeText.setTextColor(ContextCompat.getColor(ctx, badgeFgRes))
        stateBadgeIcon.setImageResource(badgeIcon)
        stateBadgeIcon.imageTintList = android.content.res.ColorStateList.valueOf(
            ContextCompat.getColor(ctx, badgeFgRes)
        )
        stateEtaText.setTextColor(ContextCompat.getColor(ctx, etaColorRes))
        stateEtaText.text = etaFooterText(snap.state, snap.soc, snap.etaSeconds, config.targetSoc)

        // Grid card: header, correlation badge, big countdown, mini timeline, footer.
        val gridV = snap.gridVoltageVolts.toInt()
        gridStatusText.text = if (snap.gridOnline) {
            "Мережа активна · $gridV В"
        } else {
            "Робота від АКБ"
        }
        gridDot.setBackgroundResource(
            if (snap.gridOnline) R.drawable.bg_dot_emerald else R.drawable.bg_dot_coral
        )

        val nowMinute = currentMinute()
        val scheduleStatus = schedule?.let { ScheduleLogic.statusAt(it.today, nowMinute) }
        val earlierThanSchedule = scheduleStatus != null && snap.gridOnline && scheduleStatus == SlotStatus.OFF
        val laterThanSchedule = scheduleStatus != null && !snap.gridOnline && scheduleStatus == SlotStatus.ON

        when {
            emergency?.active == true -> {
                gridBadge.visibility = View.VISIBLE
                gridBadge.text = "Екстрені відключення"
                gridBadge.setBackgroundResource(R.drawable.bg_pill_error_container)
                gridBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_error_container))
            }
            earlierThanSchedule -> {
                gridBadge.visibility = View.VISIBLE
                gridBadge.text = "Дали раніше графіка"
                gridBadge.setBackgroundResource(R.drawable.bg_pill_primary_container)
                gridBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_container))
            }
            laterThanSchedule -> {
                gridBadge.visibility = View.VISIBLE
                gridBadge.text = "Вимкнули раніше графіка"
                gridBadge.setBackgroundResource(R.drawable.bg_pill_secondary_container)
                gridBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_secondary_container))
            }
            schedule != null -> {
                gridBadge.visibility = View.VISIBLE
                gridBadge.text = "За графіком"
                gridBadge.setBackgroundResource(R.drawable.bg_pill_primary_container)
                gridBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_container))
            }
            else -> gridBadge.visibility = View.GONE
        }

        nextOnText.text = when {
            emergency?.active == true -> "Графік тимчасово не діє"
            schedule == null -> if (snap.gridOnline) "Світло є" else "Немає світла"
            snap.gridOnline -> {
                // Actual grid is on (possibly earlier than scheduled): count down
                // to the next scheduled OFF slot start, today or tomorrow.
                ScheduleLogic.nextSlotStart(schedule, nowMinute, SlotStatus.OFF)
                    ?.let {
                        "До відключення: ${
                            BatteryEtaCalculator.formatDurationShort(
                                ScheduleLogic.minutesUntil(nowMinute, it)
                            )
                        }"
                    }
                    ?: "Світло є"
            }
            else -> {
                ScheduleLogic.nextOn(schedule, nowMinute)?.let { next ->
                    "До увімкнення: ${
                        BatteryEtaCalculator.formatDurationShort(
                            ScheduleLogic.minutesUntil(nowMinute, next)
                        )
                    }"
                } ?: "Немає світла"
            }
        }

        timeline.setSchedule(
            slots = schedule?.today.orEmpty(),
            nowMinute = nowMinute,
            dimmed = emergency?.active == true
        )

        val outage = state?.outage
        lastOutageText.text = outage?.lastOutageEpochMs?.let {
            "Останнє відкл.: ${formatTimeOnly(it)}"
        } ?: "Відключень не зафіксовано"

        scheduleSourceText.text = schedule?.let {
            "${sourceLabel(it.source)} · ${formatTimeOnly(it.fetchedAtEpochMs)}"
        } ?: ""

        vbatValue.text = snap.voltageVolts?.let { String.format(Locale.US, "%.1f В", it) } ?: "—"
        powerValue.text = when (snap.state) {
            BatteryState.CHARGING -> "+${snap.pChargeW} Вт"
            BatteryState.DISCHARGING -> "−${snap.powerW} Вт"
            BatteryState.IDLE -> "0 Вт"
        }
        powerValue.setTextColor(
            ContextCompat.getColor(
                ctx,
                when (snap.state) {
                    BatteryState.CHARGING -> R.color.colorPrimary
                    BatteryState.DISCHARGING -> R.color.colorSecondary
                    BatteryState.IDLE -> R.color.on_surface
                }
            )
        )
        homeLoadValue.text = snap.homeLoadW?.let { "$it Вт" } ?: "—"
        gridVoltageValue.text = if (snap.gridVoltageVolts > 0) "$gridV В" else "0 В"
    }

    private fun etaFooterText(state: BatteryState, soc: Int, etaSeconds: Long?, targetSoc: Int): String =
        when (state) {
            BatteryState.CHARGING -> when {
                soc >= targetSoc -> "Заряджено повністю"
                etaSeconds != null -> "До $targetSoc%: ${BatteryEtaCalculator.formatDurationCompact(etaSeconds)}"
                else -> "Зарядка"
            }
            BatteryState.DISCHARGING -> when {
                etaSeconds != null -> "Залишок: ${BatteryEtaCalculator.formatDurationCompact(etaSeconds)}"
                else -> "Розрядка"
            }
            BatteryState.IDLE -> if (soc >= targetSoc) "Заряджено" else "Очікування"
        }

    private fun sourceLabel(source: String): String = when (source) {
        "yasno" -> "YASNO"
        "mirror" -> "Дзеркало"
        "custom" -> "Свій URL"
        else -> source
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

        fun formatTimeOnly(epochMs: Long): String =
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(epochMs)
    }
}
