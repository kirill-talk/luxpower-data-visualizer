package com.luxpower.widget.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.luxpower.widget.R
import com.luxpower.widget.data.repository.AppContainer
import com.luxpower.widget.data.repository.ScheduleUiState
import com.luxpower.widget.data.repository.TelemetryUiState
import com.luxpower.widget.domain.BatteryEtaCalculator
import com.luxpower.widget.domain.BatteryState
import com.luxpower.widget.domain.ScheduleLogic
import com.luxpower.widget.domain.ScheduleSnapshot
import com.luxpower.widget.domain.SlotStatus
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ScheduleFragment : Fragment() {

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var emergencyBanner: View
    private lateinit var emergencyTitle: TextView
    private lateinit var emergencyMessage: TextView
    private lateinit var groupLabel: TextView
    private lateinit var gridBadge: TextView
    private lateinit var updatedText: TextView
    private lateinit var todayButton: MaterialButton
    private lateinit var tomorrowButton: MaterialButton
    private lateinit var summaryLabel: TextView
    private lateinit var summaryText: TextView
    private lateinit var summarySub: TextView
    private lateinit var statusBadge: TextView
    private lateinit var timelineTitle: TextView
    private lateinit var legend: View
    private lateinit var timelineDimLabel: TextView
    private lateinit var timeline: ScheduleTimelineView
    private lateinit var emptyText: TextView
    private lateinit var intervalsList: LinearLayout

    private var latestState: ScheduleUiState? = null
    private var latestTelemetry: TelemetryUiState? = null
    private var showTomorrow: Boolean = false

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_schedule, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        AppContainer.ensure(requireContext())

        swipeRefresh = view.findViewById(R.id.swipe_refresh)
        emergencyBanner = view.findViewById(R.id.schedule_emergency_banner)
        emergencyTitle = view.findViewById(R.id.schedule_emergency_title)
        emergencyMessage = view.findViewById(R.id.schedule_emergency_message)
        groupLabel = view.findViewById(R.id.schedule_group_label)
        gridBadge = view.findViewById(R.id.schedule_grid_badge)
        updatedText = view.findViewById(R.id.schedule_updated)
        todayButton = view.findViewById(R.id.schedule_today_btn)
        tomorrowButton = view.findViewById(R.id.schedule_tomorrow_btn)
        summaryLabel = view.findViewById(R.id.schedule_summary_label)
        summaryText = view.findViewById(R.id.schedule_summary)
        summarySub = view.findViewById(R.id.schedule_summary_sub)
        statusBadge = view.findViewById(R.id.schedule_status_badge)
        timelineTitle = view.findViewById(R.id.schedule_timeline_title)
        legend = view.findViewById(R.id.schedule_legend)
        timelineDimLabel = view.findViewById(R.id.schedule_timeline_dim_label)
        timeline = view.findViewById(R.id.schedule_timeline)
        timeline.showTimePin = true
        emptyText = view.findViewById(R.id.schedule_empty)
        intervalsList = view.findViewById(R.id.schedule_intervals_list)

        todayButton.setOnClickListener {
            showTomorrow = false
            bind()
        }
        tomorrowButton.setOnClickListener {
            showTomorrow = true
            bind()
        }
        view.findViewById<MaterialButton>(R.id.schedule_change_group).setOnClickListener {
            (activity as? MainActivity)?.openTab(MainActivity.TAB_SETTINGS)
        }

        swipeRefresh.setOnRefreshListener {
            lifecycleScope.launch {
                AppContainer.scheduleRepository.refreshSchedule(force = true)
            }
        }

        lifecycleScope.launch {
            AppContainer.scheduleRepository.refreshScheduleIfStale()
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    AppContainer.scheduleRepository.state.collectLatest { state ->
                        latestState = state
                        bind()
                    }
                }
                launch {
                    AppContainer.telemetryRepository.state.collectLatest { state ->
                        latestTelemetry = state
                        bind()
                    }
                }
            }
        }

        bind()
    }

    private fun bind() {
        val ctx = context ?: return
        val state = latestState
        val snapshot: ScheduleSnapshot? = state?.snapshot
        swipeRefresh.isRefreshing = state?.isRefreshing == true

        // Segmented switcher: selected pill = surface_container on the high track.
        todayButton.setBackgroundResource(if (!showTomorrow) R.drawable.bg_segment_selected else android.R.color.transparent)
        tomorrowButton.setBackgroundResource(if (showTomorrow) R.drawable.bg_segment_selected else android.R.color.transparent)
        todayButton.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(ctx, android.R.color.transparent)
        )
        tomorrowButton.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(ctx, android.R.color.transparent)
        )
        todayButton.setTextColor(
            ContextCompat.getColor(ctx, if (!showTomorrow) R.color.on_surface else R.color.on_surface_variant)
        )
        tomorrowButton.setTextColor(
            ContextCompat.getColor(ctx, if (showTomorrow) R.color.on_surface else R.color.on_surface_variant)
        )

        val emergency = snapshot?.emergency
        if (emergency?.active == true) {
            emergencyBanner.visibility = View.VISIBLE
            emergencyTitle.text = "Екстрені відключення"
            emergencyMessage.text = emergency.message?.takeIf { it.isNotBlank() }
                ?: "Графіки тимчасово не діють"
        } else {
            emergencyBanner.visibility = View.GONE
        }

        intervalsList.removeAllViews()

        // Header grid badge from live telemetry (voltage pill / battery-work pill).
        val snap = latestTelemetry?.snapshot
        if (snap != null) {
            gridBadge.visibility = View.VISIBLE
            if (snap.gridOnline) {
                gridBadge.text = "${snap.gridVoltageVolts.toInt()} В"
                gridBadge.setBackgroundResource(R.drawable.bg_pill_primary_container)
                gridBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_container))
            } else {
                gridBadge.text = "Робота від АКБ"
                gridBadge.setBackgroundResource(R.drawable.bg_pill_error_container)
                gridBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_error_container))
            }
        } else {
            gridBadge.visibility = View.GONE
        }

        if (snapshot == null) {
            groupLabel.text = "Група не вибрана"
            updatedText.text = ""
            summaryLabel.text = ""
            summaryText.text = state?.errorMessage ?: getString(R.string.schedule_no_data)
            summarySub.text = ""
            statusBadge.visibility = View.GONE
            timeline.setSchedule(emptyList())
            legend.visibility = View.VISIBLE
            timelineDimLabel.visibility = View.GONE
            timelineTitle.text = getString(R.string.schedule_timeline_title)
            emptyText.visibility = View.VISIBLE
            emptyText.text = getString(R.string.schedule_no_data)
            return
        }

        groupLabel.text = "Група ${snapshot.group}"
        val nowMinute = DashboardFragment.currentMinute()
        val fetchedLabel = DashboardFragment.formatTimeOnly(snapshot.fetchedAtEpochMs)
        updatedText.text = "${sourceLabel(snapshot.source)} · $fetchedLabel" +
            state?.errorMessage?.let { " · $it" }.orEmpty()

        val slots = if (showTomorrow) snapshot.tomorrow.orEmpty() else snapshot.today
        val noTomorrow = showTomorrow && snapshot.tomorrow == null

        timeline.showTimePin = !showTomorrow
        timeline.setSchedule(
            slots = slots,
            nowMinute = if (!showTomorrow) nowMinute else -1,
            dimmed = emergency?.active == true
        )

        val isEmergency = emergency?.active == true
        legend.visibility = if (isEmergency) View.GONE else View.VISIBLE
        timelineDimLabel.visibility = if (isEmergency) View.VISIBLE else View.GONE
        timelineTitle.text = if (isEmergency) {
            getString(R.string.schedule_timeline_suspended)
        } else {
            getString(R.string.schedule_timeline_title)
        }
        timelineTitle.setTextColor(
            ContextCompat.getColor(ctx, if (isEmergency) R.color.on_surface_variant else R.color.on_surface)
        )

        bindCountdownHero(snapshot, nowMinute, showTomorrow, slots)

        when {
            noTomorrow -> {
                emptyText.visibility = View.VISIBLE
                emptyText.text = getString(R.string.schedule_no_tomorrow)
            }
            slots.isEmpty() -> {
                emptyText.visibility = View.VISIBLE
                emptyText.text = getString(R.string.schedule_no_data)
            }
            else -> emptyText.visibility = View.GONE
        }

        // Interval rows: current interval first, then newest-to-oldest (VoltFlow UA list).
        val merged = ScheduleLogic.merged(slots)
        val ordered = merged.sortedByDescending { it.startMin }
        for (slot in ordered) {
            intervalsList.addView(intervalRow(slot, nowMinute, isEmergency))
        }
    }

    private fun bindCountdownHero(
        snapshot: ScheduleSnapshot,
        nowMinute: Int,
        tomorrow: Boolean,
        slots: List<com.luxpower.widget.domain.ScheduleSlot>
    ) {
        val ctx = context ?: return
        val snap = latestTelemetry?.snapshot

        if (snapshot.emergency.active) {
            summaryLabel.text = "Автономний режим"
            statusBadge.visibility = View.VISIBLE
            val badgeText = snap?.let {
                val label = when (it.state) {
                    BatteryState.CHARGING -> "Зарядка"
                    BatteryState.DISCHARGING -> "Розрядка"
                    BatteryState.IDLE -> "Очікування"
                }
                "$label · ${it.soc}%"
            } ?: "Екстрені відключення"
            statusBadge.text = badgeText
            statusBadge.setBackgroundResource(R.drawable.bg_pill_secondary_container)
            statusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_secondary_container))
            summaryText.text = snap?.etaSeconds?.let {
                BatteryEtaCalculator.formatDurationCompact(it)
            } ?: "—"
            summarySub.text = snap?.let {
                val load = it.homeLoadW
                if (load != null) {
                    "Залишок заряду при поточному навантаженні $load Вт"
                } else {
                    "Графіки тимчасово не діють"
                }
            } ?: "Графіки тимчасово не діють"
            return
        }

        val daySlots = if (tomorrow) slots else snapshot.today
        val status = if (tomorrow) {
            ScheduleLogic.statusAt(daySlots, 0)
        } else {
            ScheduleLogic.statusAt(snapshot.today, nowMinute)
        }
        val gridOnline = snap?.gridOnline

        statusBadge.visibility = View.VISIBLE
        when {
            !tomorrow && gridOnline == false -> {
                statusBadge.text = "Робота від АКБ"
                statusBadge.setBackgroundResource(R.drawable.bg_pill_error_container)
                statusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_error_container))
            }
            status == SlotStatus.MAYBE -> {
                statusBadge.text = "Можливо відключення"
                statusBadge.setBackgroundResource(R.drawable.bg_pill_secondary_container)
                statusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_secondary_container))
            }
            else -> {
                statusBadge.text = "Мережа активна"
                statusBadge.setBackgroundResource(R.drawable.bg_pill_primary_container)
                statusBadge.setTextColor(ContextCompat.getColor(ctx, R.color.on_primary_container))
            }
        }

        if (tomorrow) {
            val firstOff = daySlots.firstOrNull { it.status == SlotStatus.OFF }
            val firstOn = daySlots.firstOrNull { it.status == SlotStatus.ON && it.startMin > 0 }
            summaryLabel.text = "Завтра"
            if (firstOff != null) {
                summaryText.text = ScheduleLogic.formatMinute(firstOff.startMin)
                summarySub.text = "Перше відключення о ${ScheduleLogic.formatMinute(firstOff.startMin)}"
            } else if (firstOn != null) {
                summaryText.text = ScheduleLogic.formatMinute(firstOn.startMin)
                summarySub.text = "Світло є"
            } else {
                summaryText.text = "Світло є"
                summarySub.text = ""
            }
            return
        }

        // Effective current period: actual grid telemetry wins over the schedule
        // (power is often given/removed earlier than planned). Without telemetry,
        // fall back to the scheduled status at the current minute.
        val effectiveOn = gridOnline ?: (status == SlotStatus.ON)
        if (status == SlotStatus.MAYBE && gridOnline == null) {
            summaryLabel.text = "Можливо відключення"
            summaryText.text = "Стежте за мережею"
            summarySub.text = "Фактичний стан мережі показує Головна"
            return
        }

        if (effectiveOn) {
            summaryLabel.text = "До відключення"
            val nextOff = ScheduleLogic.nextSlotStart(snapshot, nowMinute, SlotStatus.OFF)
            if (nextOff != null) {
                val untilMin = ScheduleLogic.minutesUntil(nowMinute, nextOff)
                summaryText.text = BatteryEtaCalculator.formatDurationShort(untilMin)
                val timeStr = if (nextOff.dayOffset == 0) {
                    ScheduleLogic.formatMinute(nextOff.minuteOfDay)
                } else {
                    "завтра о ${ScheduleLogic.formatMinute(nextOff.minuteOfDay)}"
                }
                val actualNote = correlationNote(effectiveOn, status)
                summarySub.text = buildString {
                    append("Наступне планове вимкнення о $timeStr")
                    actualNote?.let { append(" · "); append(it) }
                }
            } else {
                summaryText.text = "Світло є"
                summarySub.text = correlationNote(effectiveOn, status).orEmpty()
            }
        } else {
            summaryLabel.text = "До увімкнення"
            val nextOn = ScheduleLogic.nextSlotStart(snapshot, nowMinute, SlotStatus.ON)
            if (nextOn != null) {
                val untilMin = ScheduleLogic.minutesUntil(nowMinute, nextOn)
                summaryText.text = BatteryEtaCalculator.formatDurationShort(untilMin)
                val actualNote = correlationNote(effectiveOn, status)
                summarySub.text = buildString {
                    append("Увімкнення за графіком: ${ScheduleLogic.formatNextOn(nextOn)}")
                    actualNote?.let { append(" · "); append(it) }
                }
            } else {
                summaryText.text = "Немає світла"
                summarySub.text = "Час увімкнення невідомий"
            }
        }
    }

    private fun correlationNote(gridOnline: Boolean, scheduled: SlotStatus): String? = when {
        gridOnline && scheduled == SlotStatus.OFF -> "Дали раніше графіка"
        !gridOnline && scheduled == SlotStatus.ON -> "Вимкнули раніше графіка"
        gridOnline && scheduled == SlotStatus.ON -> "За графіком"
        !gridOnline && scheduled == SlotStatus.OFF -> "За графіком"
        else -> null
    }

    private fun intervalRow(
        slot: com.luxpower.widget.domain.ScheduleSlot,
        nowMinute: Int,
        dimmed: Boolean
    ): View {
        val ctx = requireContext()
        val density = resources.displayMetrics.density
        val isNow = !showTomorrow && nowMinute >= slot.startMin && nowMinute < slot.endMin
        val statusText = when (slot.status) {
            SlotStatus.ON -> getString(R.string.schedule_on)
            SlotStatus.OFF -> getString(R.string.schedule_off)
            SlotStatus.MAYBE -> getString(R.string.schedule_maybe)
        }
        val range = "${ScheduleLogic.formatMinute(slot.startMin)} – ${ScheduleLogic.formatMinute(slot.endMin)}"
        val subtitle = if (isNow) "Зараз · $statusText" else statusText
        val durationText = BatteryEtaCalculator.formatDurationShort(slot.endMin - slot.startMin)

        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = (8 * density).toInt() }
            setPadding(
                (16 * density).toInt(), (16 * density).toInt(),
                (16 * density).toInt(), (16 * density).toInt()
            )
            setBackgroundResource(
                if (isNow && !dimmed) {
                    when (slot.status) {
                        SlotStatus.ON -> R.drawable.bg_active_interval
                        SlotStatus.OFF -> R.drawable.bg_active_interval_off
                        SlotStatus.MAYBE -> R.drawable.bg_active_interval_maybe
                    }
                } else {
                    R.drawable.bg_card_16
                }
            )
            alpha = if (dimmed) 0.55f else 1f
        }

        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
        val accent = View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams((6 * density).toInt(), (32 * density).toInt())
            setBackgroundResource(
                when (slot.status) {
                    SlotStatus.ON -> R.drawable.bg_accent_on
                    SlotStatus.OFF -> R.drawable.bg_accent_off
                    SlotStatus.MAYBE -> R.drawable.bg_accent_maybe
                }
            )
        }
        header.addView(accent)

        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = (12 * density).toInt() }
        }
        texts.addView(TextView(ctx).apply {
            text = range
            textSize = 16f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(ctx, if (dimmed) R.color.on_surface_variant else R.color.on_surface))
        })
        texts.addView(TextView(ctx).apply {
            text = subtitle
            textSize = 12f
            setTextColor(
                ContextCompat.getColor(
                    ctx,
                    when {
                        dimmed -> R.color.on_surface_variant
                        isNow && slot.status == SlotStatus.ON -> R.color.on_primary_container
                        isNow && slot.status == SlotStatus.OFF -> R.color.on_error_container
                        isNow -> R.color.on_secondary_container
                        else -> R.color.on_surface_variant
                    }
                )
            )
        })
        header.addView(texts)

        header.addView(TextView(ctx).apply {
            text = durationText
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(ContextCompat.getColor(ctx, if (isNow && !dimmed) R.color.on_surface else R.color.on_surface_variant))
        })
        row.addView(header)

        if (isNow && !dimmed) {
            val span = (slot.endMin - slot.startMin).coerceAtLeast(1)
            val elapsedPct = ((nowMinute - slot.startMin) * 100 / span).coerceIn(0, 100)
            row.addView(ProgressBar(ctx, null, android.R.attr.progressBarStyleHorizontal).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    (6 * density).toInt()
                ).apply { topMargin = (12 * density).toInt() }
                max = 100
                progress = elapsedPct
                progressDrawable = ContextCompat.getDrawable(
                    ctx,
                    when (slot.status) {
                        SlotStatus.ON -> R.drawable.widget_progress
                        SlotStatus.OFF -> R.drawable.widget_progress_off
                        SlotStatus.MAYBE -> R.drawable.widget_progress_maybe
                    }
                )
            })
        }
        return row
    }

    private fun sourceLabel(source: String): String = when (source) {
        "yasno" -> "YASNO"
        "mirror" -> "Дзеркало"
        "custom" -> "Свій URL"
        else -> source
    }
}
