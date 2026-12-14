package com.luxpower.widget.ui

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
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
import com.luxpower.widget.domain.BatteryEtaCalculator
import com.luxpower.widget.domain.ScheduleLogic
import com.luxpower.widget.domain.ScheduleSnapshot
import com.luxpower.widget.domain.SlotStatus
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class ScheduleFragment : Fragment() {

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var emergencyBanner: TextView
    private lateinit var groupLabel: TextView
    private lateinit var summaryText: TextView
    private lateinit var updatedText: TextView
    private lateinit var todayButton: MaterialButton
    private lateinit var tomorrowButton: MaterialButton
    private lateinit var timeline: ScheduleTimelineView
    private lateinit var emptyText: TextView
    private lateinit var intervalsList: LinearLayout

    private var latestState: ScheduleUiState? = null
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
        groupLabel = view.findViewById(R.id.schedule_group_label)
        summaryText = view.findViewById(R.id.schedule_summary)
        updatedText = view.findViewById(R.id.schedule_updated)
        todayButton = view.findViewById(R.id.schedule_today_btn)
        tomorrowButton = view.findViewById(R.id.schedule_tomorrow_btn)
        timeline = view.findViewById(R.id.schedule_timeline)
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

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                AppContainer.scheduleRepository.state.collectLatest { state ->
                    latestState = state
                    bind()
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

        // Day toggle styling
        val primary = ContextCompat.getColor(ctx, R.color.colorPrimary)
        val transparent = ContextCompat.getColor(ctx, android.R.color.transparent)
        todayButton.backgroundTintList = ColorStateList.valueOf(if (!showTomorrow) primary else transparent)
        tomorrowButton.backgroundTintList = ColorStateList.valueOf(if (showTomorrow) primary else transparent)
        todayButton.setTextColor(
            ContextCompat.getColor(ctx, if (!showTomorrow) R.color.colorOnPrimary else R.color.colorPrimary)
        )
        tomorrowButton.setTextColor(
            ContextCompat.getColor(ctx, if (showTomorrow) R.color.colorOnPrimary else R.color.colorPrimary)
        )

        val emergency = snapshot?.emergency
        if (emergency?.active == true) {
            emergencyBanner.visibility = View.VISIBLE
            emergencyBanner.text = buildString {
                append("Экстренные отключения")
                emergency.message?.takeIf { it.isNotBlank() }?.let { append(" · "); append(it) }
            }
        } else {
            emergencyBanner.visibility = View.GONE
        }

        intervalsList.removeAllViews()

        if (snapshot == null) {
            groupLabel.text = "Группа не выбрана"
            summaryText.text = state?.errorMessage ?: getString(R.string.schedule_no_data)
            updatedText.text = ""
            timeline.setSchedule(emptyList())
            emptyText.visibility = View.VISIBLE
            emptyText.text = getString(R.string.schedule_no_data)
            return
        }

        groupLabel.text = "Группа ${snapshot.group}"
        val nowMinute = DashboardFragment.currentMinute()

        summaryText.text = buildSummary(snapshot, nowMinute)

        val fetchedLabel = DashboardFragment.formatDateTime(snapshot.fetchedAtEpochMs)
        updatedText.text = buildString {
            append("Источник: ${sourceLabel(snapshot.source)} · обновлено $fetchedLabel")
            state?.errorMessage?.let { append(" · "); append(it) }
        }

        val slots = if (showTomorrow) snapshot.tomorrow.orEmpty() else snapshot.today
        val noTomorrow = showTomorrow && snapshot.tomorrow == null

        timeline.setSchedule(
            slots = slots,
            nowMinute = if (!showTomorrow) nowMinute else -1,
            dimmed = emergency?.active == true
        )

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

        for (slot in ScheduleLogic.merged(slots)) {
            val row = TextView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = (8 * resources.displayMetrics.density).toInt() }
                setPadding(
                    (12 * resources.displayMetrics.density).toInt(),
                    (10 * resources.displayMetrics.density).toInt(),
                    (12 * resources.displayMetrics.density).toInt(),
                    (10 * resources.displayMetrics.density).toInt()
                )
                setBackgroundResource(R.drawable.bg_card)
                val range = "${ScheduleLogic.formatMinute(slot.startMin)}–${ScheduleLogic.formatMinute(slot.endMin)}"
                val statusText = when (slot.status) {
                    SlotStatus.ON -> getString(R.string.schedule_on)
                    SlotStatus.OFF -> getString(R.string.schedule_off)
                    SlotStatus.MAYBE -> getString(R.string.schedule_maybe)
                }
                val isNow = !showTomorrow && nowMinute >= slot.startMin && nowMinute < slot.endMin
                text = if (isNow) "$range · $statusText · сейчас" else "$range · $statusText"
                textSize = 14f
                setTextColor(
                    ContextCompat.getColor(
                        ctx,
                        when (slot.status) {
                            SlotStatus.ON -> R.color.schedule_on
                            SlotStatus.OFF -> R.color.schedule_off
                            SlotStatus.MAYBE -> R.color.schedule_maybe
                        }
                    )
                )
            }
            intervalsList.addView(row)
        }
    }

    private fun buildSummary(snapshot: ScheduleSnapshot, nowMinute: Int): String {
        if (snapshot.emergency.active) return "Экстренные отключения · плановый график не действует"

        val status = ScheduleLogic.statusAt(snapshot.today, nowMinute)
        return when (status) {
            SlotStatus.ON -> {
                val change = ScheduleLogic.nextChange(snapshot, nowMinute)
                if (change != null && change.statusAfter == SlotStatus.OFF) {
                    val at = nowMinute + change.minutesUntil
                    val timeStr = if (at < 1440) {
                        ScheduleLogic.formatMinute(at)
                    } else {
                        "завтра ${ScheduleLogic.formatMinute(at - 1440)}"
                    }
                    "Свет есть · отключение в $timeStr (через ${formatCountdown(change.minutesUntil)})"
                } else {
                    "Свет есть"
                }
            }
            SlotStatus.OFF -> {
                val nextOn = ScheduleLogic.nextOn(snapshot, nowMinute)
                if (nextOn != null) {
                    val untilMin = if (nextOn.dayOffset == 0) {
                        nextOn.minuteOfDay - nowMinute
                    } else {
                        (1440 - nowMinute) + nextOn.minuteOfDay
                    }
                    "Нет света · включение ${ScheduleLogic.formatNextOn(nextOn)} (через ${formatCountdown(untilMin)})"
                } else {
                    "Нет света"
                }
            }
            SlotStatus.MAYBE -> "Возможно отключение · следите за фактическим светом"
        }
    }

    private fun formatCountdown(minutes: Int): String =
        BatteryEtaCalculator.formatDurationCompact(minutes * 60L).removePrefix("~")

    private fun sourceLabel(source: String): String = when (source) {
        "yasno" -> "YASNO"
        "mirror" -> "зеркало"
        "custom" -> "свой URL"
        else -> source
    }
}
