package com.luxpower.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.remote.ScheduleParsers
import com.luxpower.widget.domain.BatteryState
import com.luxpower.widget.domain.ScheduleLogic
import com.luxpower.widget.domain.SlotStatus
import com.luxpower.widget.domain.ThemeMode
import com.luxpower.widget.ui.MainActivity
import com.luxpower.widget.worker.TelemetryUpdateWorker
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

class BatteryWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) {
        super.onEnabled(context)
        schedulePeriodicWork(context)
    }

    override fun onDisabled(context: Context) {
        super.onDisabled(context)
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(WORK_TELEMETRY)
        workManager.cancelUniqueWork(WORK_SCHEDULE)
        workManager.cancelUniqueWork(WORK_REFRESH)
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        schedulePeriodicWork(context)
        updateWidgets(context, appWidgetManager, appWidgetIds, isLoading = false)
        maybeRefreshIfStale(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = getWidgetIds(context, manager)
            if (ids.isNotEmpty()) {
                updateWidgets(context, manager, ids, isLoading = true)
            }
            enqueueOneTimeRefresh(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "com.luxpower.widget.ACTION_REFRESH"
        const val EXTRA_START_TAB = "start_tab"

        private const val WORK_TELEMETRY = "luxpower_telemetry_periodic"
        private const val WORK_SCHEDULE = "luxpower_schedule_periodic"
        private const val WORK_REFRESH = "luxpower_refresh_once"
        private const val STALE_MS = 5 * 60 * 1000L

        fun getWidgetIds(context: Context, manager: AppWidgetManager): IntArray {
            val component = ComponentName(context, BatteryWidgetProvider::class.java)
            return manager.getAppWidgetIds(component)
        }

        fun updateAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = getWidgetIds(context, manager)
            if (ids.isNotEmpty()) {
                updateWidgets(context, manager, ids, isLoading = false)
            }
        }

        fun schedulePeriodicWork(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val intervalMinutes = AppStore.getUpdateIntervalMinutes(context).toLong()
            val telemetryRequest = PeriodicWorkRequestBuilder<TelemetryUpdateWorker>(
                intervalMinutes, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()

            val scheduleRequest = PeriodicWorkRequestBuilder<TelemetryUpdateWorker>(
                60, TimeUnit.MINUTES
            )
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES)
                .build()

            val workManager = WorkManager.getInstance(context)
            workManager.enqueueUniquePeriodicWork(
                WORK_TELEMETRY,
                ExistingPeriodicWorkPolicy.UPDATE,
                telemetryRequest
            )
            workManager.enqueueUniquePeriodicWork(
                WORK_SCHEDULE,
                ExistingPeriodicWorkPolicy.UPDATE,
                scheduleRequest
            )
        }

        fun enqueueOneTimeRefresh(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<TelemetryUpdateWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                WORK_REFRESH,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        private fun maybeRefreshIfStale(context: Context) {
            val fetchedAt = AppStore.getFetchedAtEpochMs(context)
            if (fetchedAt == 0L || System.currentTimeMillis() - fetchedAt > STALE_MS) {
                enqueueOneTimeRefresh(context)
            }
        }

        private data class WidgetPalette(
            val bgRes: Int,
            val textPrimary: Int,
            val textSecondary: Int
        )

        private fun palette(context: Context): WidgetPalette {
            val night = when (AppStore.getWidgetThemeMode(context)) {
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
                ThemeMode.SYSTEM -> {
                    (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                }
            }
            return if (night) {
                WidgetPalette(
                    bgRes = R.drawable.widget_bg_dark,
                    textPrimary = ContextCompat.getColor(context, R.color.widget_text_primary_night),
                    textSecondary = ContextCompat.getColor(context, R.color.widget_text_secondary_night)
                )
            } else {
                WidgetPalette(
                    bgRes = R.drawable.widget_bg_light,
                    textPrimary = ContextCompat.getColor(context, R.color.widget_text_primary_day),
                    textSecondary = ContextCompat.getColor(context, R.color.widget_text_secondary_day)
                )
            }
        }

        fun socColor(context: Context, soc: Int): Int {
            val res = when {
                soc < 0 -> R.color.widget_text_secondary_day
                soc >= 50 -> R.color.soc_good
                soc >= 25 -> R.color.soc_warn
                else -> R.color.soc_bad
            }
            return ContextCompat.getColor(context, res)
        }

        fun stateIconRes(state: BatteryState): Int = when (state) {
            BatteryState.CHARGING -> R.drawable.ic_state_charging
            BatteryState.DISCHARGING -> R.drawable.ic_state_discharging
            BatteryState.IDLE -> R.drawable.ic_state_idle
        }

        private fun stateColor(context: Context, state: BatteryState, palette: WidgetPalette): Int {
            val res = when (state) {
                BatteryState.CHARGING -> R.color.power_charge
                BatteryState.DISCHARGING -> R.color.power_discharge
                BatteryState.IDLE -> null
            }
            return if (res != null) ContextCompat.getColor(context, res) else palette.textSecondary
        }

        private fun formatTime(epochMs: Long): String {
            val now = Calendar.getInstance()
            val cal = Calendar.getInstance().apply { timeInMillis = epochMs }
            val sameDay = now.get(Calendar.YEAR) == cal.get(Calendar.YEAR) &&
                now.get(Calendar.DAY_OF_YEAR) == cal.get(Calendar.DAY_OF_YEAR)
            val pattern = if (sameDay) "HH:mm" else "dd.MM HH:mm"
            return SimpleDateFormat(pattern, Locale.getDefault()).format(cal.time)
        }

        private fun formatFetched(epochMs: Long): String =
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(epochMs)

        private fun activityPendingIntent(context: Context, tab: String, requestCode: Int): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_START_TAB, tab)
            }
            return PendingIntent.getActivity(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun updateWidgets(
            context: Context,
            appWidgetManager: AppWidgetManager,
            appWidgetIds: IntArray,
            isLoading: Boolean
        ) {
            val palette = palette(context)
            val hasSnapshot = AppStore.hasSnapshot(context)
            val soc = AppStore.getLastSoc(context)
            val voltage = AppStore.getLastVoltageVolts(context)
            val fetchedAt = AppStore.getFetchedAtEpochMs(context)
            val gridOnline = AppStore.getLastGridOnline(context)
            val state = AppStore.getLastState(context)
            val etaText = AppStore.getLastEtaText(context)
            val lastError = AppStore.getLastError(context)
            val outageState = AppStore.getOutageState(context)
            val schedule = AppStore.getScheduleCacheJson(context)
                ?.let { ScheduleParsers.parseNormalized(it) }

            val socText = if (soc >= 0) "$soc%" else context.getString(R.string.widget_placeholder_soc)
            val voltageText = voltage?.let { String.format(Locale.US, "%.1f В", it) }
                ?: context.getString(R.string.widget_placeholder_voltage)
            val etaDisplay = if (soc >= 0) etaText else ""

            val statusText = when {
                isLoading -> "…"
                lastError.isNotBlank() && hasSnapshot -> "Офлайн · ${formatFetched(fetchedAt)}"
                lastError.isNotBlank() -> "Нет данных"
                hasSnapshot -> formatFetched(fetchedAt)
                else -> context.getString(R.string.widget_waiting_short)
            }

            val nowCal = Calendar.getInstance()
            val nowMinute = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)

            val outageLine: String
            var outageIsEmergency = false
            when {
                schedule?.emergency?.active == true -> {
                    outageIsEmergency = true
                    val msg = schedule.emergency.message?.take(60)
                    outageLine = if (msg.isNullOrBlank()) "ЭКСТРЕННЫЕ ОТКЛЮЧЕНИЯ" else "ЭКСТРЕННЫЕ · $msg"
                }
                hasSnapshot && gridOnline == false -> {
                    val outagePart = outageState.lastOutageEpochMs?.let { "Откл: ${formatTime(it)}" } ?: "Нет сети"
                    val nextOn = schedule?.let { ScheduleLogic.nextOn(it, nowMinute) }
                    val restorePart = nextOn?.let { "Вкл: ${ScheduleLogic.formatNextOn(it)}" }
                    outageLine = if (restorePart != null) "$outagePart · $restorePart" else outagePart
                }
                hasSnapshot && gridOnline == true -> {
                    val nextChange = schedule?.let { ScheduleLogic.nextChange(it, nowMinute) }
                    outageLine = if (nextChange != null && nextChange.statusAfter == SlotStatus.OFF) {
                        val at = nowMinute + nextChange.minutesUntil
                        if (at < 1440) "Сеть · откл: ${ScheduleLogic.formatMinute(at)}"
                        else "Сеть · откл: завтра ${ScheduleLogic.formatMinute(at - 1440)}"
                    } else {
                        "Сеть"
                    }
                }
                else -> outageLine = context.getString(R.string.widget_waiting_short)
            }

            val extraLine = buildString {
                when (state) {
                    BatteryState.CHARGING -> append("Заряд ${AppStore.getLastPChargeW(context)} Вт")
                    BatteryState.DISCHARGING -> append("Разряд ${AppStore.getLastPowerW(context)} Вт")
                    BatteryState.IDLE -> append("Ожидание")
                }
                AppStore.getLastHomeLoadW(context)?.let { append(" · Дом $it Вт") }
                val gridV = AppStore.getLastGridVoltageVolts(context)
                if (gridV > 0) append(" · Сеть ${gridV.toInt()} В")
            }

            val refreshIntent = Intent(context, BatteryWidgetProvider::class.java).apply {
                action = ACTION_REFRESH
            }
            val refreshPendingIntent = PendingIntent.getBroadcast(
                context,
                12,
                refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val dashboardPendingIntent = activityPendingIntent(context, "dashboard", 10)
            val schedulePendingIntent = activityPendingIntent(context, "schedule", 11)
            val settingsPendingIntent = activityPendingIntent(context, "settings", 13)

            for (appWidgetId in appWidgetIds) {
                val options: Bundle = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 56)
                val isBig = minHeightDp >= 100
                val layoutRes = if (isBig) R.layout.widget_battery_big else R.layout.widget_battery

                val views = RemoteViews(context.packageName, layoutRes).apply {
                    setInt(R.id.widget_root, "setBackgroundResource", palette.bgRes)
                    setImageViewResource(R.id.widget_state_icon, stateIconRes(state))
                    setTextViewText(R.id.widget_soc, socText)
                    setTextColor(R.id.widget_soc, socColor(context, soc))
                    setTextViewText(R.id.widget_eta, etaDisplay)
                    setTextColor(R.id.widget_eta, stateColor(context, state, palette))
                    setTextViewText(R.id.widget_voltage, voltageText)
                    setTextColor(R.id.widget_voltage, palette.textPrimary)
                    setProgressBar(
                        R.id.widget_progress,
                        100,
                        if (soc >= 0) soc.coerceIn(0, 100) else 0,
                        false
                    )
                    setTextViewText(R.id.widget_updated, statusText)
                    setTextColor(R.id.widget_updated, palette.textSecondary)
                    setTextViewText(R.id.widget_outage, outageLine)
                    setTextColor(
                        R.id.widget_outage,
                        if (outageIsEmergency) ContextCompat.getColor(context, R.color.schedule_off) else palette.textSecondary
                    )
                    if (isBig) {
                        setTextViewText(R.id.widget_extra, extraLine)
                        setTextColor(R.id.widget_extra, palette.textSecondary)
                    }
                    setOnClickPendingIntent(R.id.widget_root, dashboardPendingIntent)
                    setOnClickPendingIntent(R.id.widget_schedule_block, schedulePendingIntent)
                    setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPendingIntent)
                    setOnClickPendingIntent(R.id.widget_btn_settings, settingsPendingIntent)
                }
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }
    }
}
