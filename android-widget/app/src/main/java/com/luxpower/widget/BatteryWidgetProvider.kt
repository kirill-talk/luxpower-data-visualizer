package com.luxpower.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.util.TypedValue
import android.view.View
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
import com.luxpower.widget.domain.BatteryEtaCalculator
import com.luxpower.widget.domain.BatteryState
import com.luxpower.widget.domain.ScheduleLogic
import com.luxpower.widget.domain.ScheduleSnapshot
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
            val textSecondary: Int,
            val trackColor: Int,
            val badgeErrorBgRes: Int,
            val badgeErrorText: Int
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
                    textSecondary = ContextCompat.getColor(context, R.color.widget_text_secondary_night),
                    trackColor = ContextCompat.getColor(context, R.color.widget_track_night),
                    badgeErrorBgRes = R.drawable.widget_badge_error_dark,
                    badgeErrorText = ContextCompat.getColor(context, R.color.widget_badge_text_night)
                )
            } else {
                WidgetPalette(
                    bgRes = R.drawable.widget_bg_light,
                    textPrimary = ContextCompat.getColor(context, R.color.widget_text_primary_day),
                    textSecondary = ContextCompat.getColor(context, R.color.widget_text_secondary_day),
                    trackColor = ContextCompat.getColor(context, R.color.widget_track_day),
                    badgeErrorBgRes = R.drawable.widget_badge_error_light,
                    badgeErrorText = ContextCompat.getColor(context, R.color.widget_badge_text_day)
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

        private fun widgetStateIconRes(state: BatteryState, soc: Int, targetSoc: Int): Int = when (state) {
            BatteryState.CHARGING -> R.drawable.ic_state_charging
            BatteryState.DISCHARGING -> R.drawable.ic_state_discharging
            BatteryState.IDLE -> if (soc >= targetSoc && soc >= 0) {
                R.drawable.ic_state_check
            } else {
                R.drawable.ic_state_idle
            }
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

        /**
         * Full-bleed bottom schedule strip (VoltFlow UA): today's segments at 85%
         * opacity with the current segment solid, hairline gaps, a glowing
         * now-marker; emergency = coral→amber gradient; stale data = dimmed.
         */
        private fun createScheduleStripBitmap(
            context: Context,
            schedule: ScheduleSnapshot?,
            nowMinute: Int,
            emergency: Boolean,
            dimmed: Boolean,
            palette: WidgetPalette
        ): Bitmap {
            val widthPx = 1080
            val heightPx = 36
            val bitmap = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG)
            paint.color = palette.trackColor
            canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), paint)

            val coral = ContextCompat.getColor(context, R.color.schedule_off)
            val amber = ContextCompat.getColor(context, R.color.schedule_maybe)
            val emerald = ContextCompat.getColor(context, R.color.schedule_on)

            if (emergency) {
                paint.shader = LinearGradient(
                    0f, 0f, widthPx.toFloat(), 0f,
                    intArrayOf(coral, amber, coral), null, Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), paint)
                paint.shader = null
            } else if (schedule != null) {
                val pxPerMinute = widthPx / 1440f
                for (slot in schedule.today) {
                    val color = when (slot.status) {
                        SlotStatus.ON -> emerald
                        SlotStatus.OFF -> coral
                        SlotStatus.MAYBE -> amber
                    }
                    val isCurrent = nowMinute in slot.startMin until slot.endMin
                    paint.color = color
                    paint.alpha = when {
                        dimmed -> 76
                        isCurrent -> 255
                        else -> 217
                    }
                    val left = slot.startMin * pxPerMinute
                    val right = slot.endMin.coerceAtMost(1440) * pxPerMinute
                    if (right > left) {
                        canvas.drawRect(left, 0f, right, heightPx.toFloat(), paint)
                    }
                }
                // Hairline gaps over the track colour.
                paint.alpha = 255
                paint.color = palette.trackColor
                for (slot in schedule.today) {
                    val edge = slot.endMin * pxPerMinute
                    if (edge > 1.5f && edge < widthPx - 1.5f) {
                        canvas.drawRect(edge - 1.5f, 0f, edge + 1.5f, heightPx.toFloat(), paint)
                    }
                }
                if (!dimmed) {
                    paint.color = palette.textPrimary
                    paint.strokeWidth = 4f
                    paint.setShadowLayer(7f, 0f, 0f, palette.textPrimary)
                    val x = nowMinute * pxPerMinute
                    canvas.drawLine(x, 0f, x, heightPx.toFloat(), paint)
                    paint.setShadowLayer(0f, 0f, 0f, 0)
                }
            }
            eraseStripBottomCorners(canvas, widthPx, heightPx)
            return bitmap
        }

        /**
         * The strip is full-bleed but the card background has 20dp rounded corners;
         * square bitmap corners would poke outside the card silhouette onto the
         * wallpaper. Erase (corner rect minus corner ellipse), clipped to each
         * corner rect — without clipping, the ellipse spill outside the rect
         * erases extra bites out of the strip ends. Radii for a 20dp card radius
         * on the 1080x36 bitmap displayed ~350dp x 8dp: ~62px horizontally,
         * ~90px vertically (non-uniform scale).
         */
        private fun eraseStripBottomCorners(canvas: Canvas, widthPx: Int, heightPx: Int) {
            val rx = 62f
            val ry = 90f
            val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
            }
            val h = heightPx.toFloat()
            val w = widthPx.toFloat()
            val corners = listOf(
                RectF(0f, 0f, rx, h) to RectF(0f, h - 2 * ry, 2 * rx, h),
                RectF(w - rx, 0f, w, h) to RectF(w - 2 * rx, h - 2 * ry, w, h)
            )
            for ((cornerRect, ovalRect) in corners) {
                canvas.save()
                canvas.clipRect(cornerRect)
                val path = Path().apply {
                    fillType = Path.FillType.EVEN_ODD
                    addRect(cornerRect, Path.Direction.CW)
                    addOval(ovalRect, Path.Direction.CW)
                }
                canvas.drawPath(path, clearPaint)
                canvas.restore()
            }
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
            val etaSeconds = AppStore.getLastEtaSeconds(context)
            val lastError = AppStore.getLastError(context)
            val outageState = AppStore.getOutageState(context)
            val config = AppStore.getBatteryConfig(context)
            val schedule = AppStore.getScheduleCacheJson(context)
                ?.let { ScheduleParsers.parseNormalized(it) }

            val socText = if (soc >= 0) "$soc%" else context.getString(R.string.widget_placeholder_soc)
            val stale = lastError.isNotBlank() && hasSnapshot
            val emergency = schedule?.emergency?.active == true

            // Row 1 ETA segment (VoltFlow UA wording by state).
            val etaDisplay: String
            val etaColor: Int
            when {
                soc < 0 -> {
                    etaDisplay = ""
                    etaColor = palette.textSecondary
                }
                stale -> {
                    etaDisplay = "· Немає зв’язку"
                    etaColor = palette.textSecondary
                }
                else -> when (state) {
                    BatteryState.CHARGING -> {
                        etaDisplay = if (soc >= config.targetSoc) {
                            "· Заряджено"
                        } else if (etaSeconds >= 0) {
                            "· До ${config.targetSoc}%: ${BatteryEtaCalculator.formatDurationCompact(etaSeconds)}"
                        } else {
                            "· Зарядка"
                        }
                        etaColor = ContextCompat.getColor(context, R.color.power_charge)
                    }
                    BatteryState.DISCHARGING -> {
                        etaDisplay = if (etaSeconds >= 0) {
                            "· Залишок: ${BatteryEtaCalculator.formatDurationCompact(etaSeconds)}"
                        } else {
                            "· Розрядка"
                        }
                        etaColor = ContextCompat.getColor(
                            context,
                            if (emergency) R.color.schedule_off else R.color.power_discharge
                        )
                    }
                    BatteryState.IDLE -> {
                        etaDisplay = if (soc >= config.targetSoc) "· Заряджено" else "· Очікування"
                        etaColor = palette.textSecondary
                    }
                }
            }

            // During a manual refresh keep showing the last fetched time: replacing
            // it with "…" (small dots floating mid-row in the monospace font) looked
            // like broken alignment/padding in on-device screenshots, while every
            // other element stayed pixel-identical. The final worker update always
            // follows, so the loading state now causes no visual jump at all.
            val statusText = when {
                hasSnapshot -> formatFetched(fetchedAt)
                isLoading -> "…"
                lastError.isNotBlank() -> "—"
                else -> context.getString(R.string.widget_waiting_short)
            }

            val nowCal = Calendar.getInstance()
            val nowMinute = nowCal.get(Calendar.HOUR_OF_DAY) * 60 + nowCal.get(Calendar.MINUTE)

            // Row 3: left status + countdown | right detail (VoltFlow UA states 1–5).
            var lineLeft = ""
            var lineDuration = ""
            var lineRight = ""
            var lineIsBadge = false
            val dotColor: Int
            val leftColor: Int
            val lastOutageHm = outageState.lastOutageEpochMs?.let { formatFetched(it) }
            when {
                emergency -> {
                    dotColor = ContextCompat.getColor(context, R.color.schedule_off)
                    leftColor = palette.textSecondary
                    lineLeft = if (gridOnline == false) {
                        if (lastOutageHm != null) "Без світла з $lastOutageHm" else "Без світла"
                    } else {
                        "Світло є"
                    }
                    lineRight = "ЕКСТРЕНІ · без графіка"
                    lineIsBadge = true
                }
                stale -> {
                    dotColor = palette.textSecondary
                    leftColor = palette.textSecondary
                    lineLeft = "Дані від ${formatFetched(fetchedAt)} · Натисніть для оновлення"
                }
                hasSnapshot && gridOnline == true -> {
                    dotColor = ContextCompat.getColor(context, R.color.schedule_on)
                    leftColor = palette.textPrimary
                    // Grid is actually on (possibly earlier than scheduled): count
                    // down to the next scheduled OFF slot start, today or tomorrow.
                    val nextOff = schedule?.let {
                        ScheduleLogic.nextSlotStart(it, nowMinute, SlotStatus.OFF)
                    }
                    val nextChange = schedule?.let { ScheduleLogic.nextChange(it, nowMinute) }
                    if (nextOff != null) {
                        val untilMin = ScheduleLogic.minutesUntil(nowMinute, nextOff)
                        lineLeft = if (nextOff.dayOffset == 0) {
                            "Світло є до ${ScheduleLogic.formatMinute(nextOff.minuteOfDay)}"
                        } else {
                            "Світло є до завтра ${ScheduleLogic.formatMinute(nextOff.minuteOfDay)}"
                        }
                        lineDuration = "(${BatteryEtaCalculator.formatDurationShort(untilMin)})"
                    } else if (nextChange != null && nextChange.statusAfter == SlotStatus.MAYBE) {
                        val at = nowMinute + nextChange.minutesUntil
                        val timeStr = if (at < 1440) {
                            ScheduleLogic.formatMinute(at)
                        } else {
                            "завтра ${ScheduleLogic.formatMinute(at - 1440)}"
                        }
                        lineLeft = "Можливо відключення о $timeStr"
                        lineDuration = "(${BatteryEtaCalculator.formatDurationShort(nextChange.minutesUntil)})"
                    } else {
                        lineLeft = "Світло є"
                    }
                    lineRight = outageState.lastOutageEpochMs?.let { "Відкл. ${formatTime(it)}" } ?: ""
                }
                hasSnapshot && gridOnline == false -> {
                    dotColor = ContextCompat.getColor(context, R.color.schedule_off)
                    leftColor = palette.textSecondary
                    lineLeft = if (lastOutageHm != null) "Немає з $lastOutageHm" else "Немає світла"
                    val nextOn = schedule?.let { ScheduleLogic.nextOn(it, nowMinute) }
                    if (nextOn != null) {
                        val untilMin = ScheduleLogic.minutesUntil(nowMinute, nextOn)
                        lineDuration = "(${BatteryEtaCalculator.formatDurationShort(untilMin)})"
                        lineRight = "Увімк. ${ScheduleLogic.formatNextOn(nextOn)}"
                    }
                }
                else -> {
                    dotColor = palette.textSecondary
                    leftColor = palette.textSecondary
                    lineLeft = context.getString(R.string.widget_waiting_short)
                }
            }

            val extraLine = buildString {
                voltage?.let { append(String.format(Locale.US, "%.1f В", it)); append(" · ") }
                when (state) {
                    BatteryState.CHARGING -> append("Заряд ${AppStore.getLastPChargeW(context)} Вт")
                    BatteryState.DISCHARGING -> append("Розряд ${AppStore.getLastPowerW(context)} Вт")
                    BatteryState.IDLE -> append("Очікування")
                }
                AppStore.getLastHomeLoadW(context)?.let { append(" · Навантаження $it Вт") }
                val gridV = AppStore.getLastGridVoltageVolts(context)
                if (gridV > 0) append(" · Мережа ${gridV.toInt()} В")
            }

            val stripBitmap = try {
                createScheduleStripBitmap(
                    context = context,
                    schedule = schedule,
                    nowMinute = nowMinute,
                    emergency = emergency,
                    dimmed = stale,
                    palette = palette
                )
            } catch (_: Exception) {
                // Never let strip drawing take the whole widget down.
                Bitmap.createBitmap(1080, 36, Bitmap.Config.ARGB_8888).apply {
                    eraseColor(palette.trackColor)
                }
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

            for (appWidgetId in appWidgetIds) {
                val options: Bundle = appWidgetManager.getAppWidgetOptions(appWidgetId)
                val minHeightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 56)
                val isBig = minHeightDp >= 100
                // v2 layout ids: a fresh id invalidates launcher template caches
                // that kept re-applying actions to the pre-1.2.5 hierarchy.
                val layoutRes = if (isBig) R.layout.widget_battery_big_v2 else R.layout.widget_battery_v2

                val views = RemoteViews(context.packageName, layoutRes).apply {
                    setInt(R.id.widget_root, "setBackgroundResource", palette.bgRes)
                    setImageViewResource(
                        R.id.widget_state_icon,
                        widgetStateIconRes(state, soc, config.targetSoc)
                    )
                    setTextViewText(R.id.widget_soc, socText)
                    setTextColor(R.id.widget_soc, palette.textPrimary)
                    setTextViewText(R.id.widget_eta, etaDisplay)
                    setTextColor(R.id.widget_eta, etaColor)
                    setProgressBar(
                        R.id.widget_progress,
                        100,
                        if (soc >= 0) soc.coerceIn(0, 100) else 0,
                        false
                    )
                    setTextViewText(R.id.widget_updated, statusText)
                    setTextColor(R.id.widget_updated, palette.textSecondary)
                    setTextViewText(R.id.widget_grid_dot, "●")
                    setTextColor(R.id.widget_grid_dot, dotColor)
                    setTextViewText(R.id.widget_outage, lineLeft)
                    setTextColor(R.id.widget_outage, leftColor)
                    setTextViewText(R.id.widget_outage_duration, lineDuration)
                    setTextColor(R.id.widget_outage_duration, palette.textSecondary)
                    // RemoteViews' public setInt takes a single argument, so badge
                    // insets are faked with spaces inside the badge text.
                    setTextViewText(
                        R.id.widget_outage_end,
                        if (lineIsBadge) " $lineRight " else lineRight
                    )
                    if (lineIsBadge) {
                        setTextColor(R.id.widget_outage_end, palette.badgeErrorText)
                        setInt(R.id.widget_outage_end, "setBackgroundResource", palette.badgeErrorBgRes)
                    } else {
                        // "Увімк. ~HH:mm" (power returns) is highlighted green;
                        // other right-aligned details stay secondary.
                        setTextColor(
                            R.id.widget_outage_end,
                            if (lineRight.startsWith("Увімк")) {
                                ContextCompat.getColor(context, R.color.power_charge)
                            } else {
                                palette.textSecondary
                            }
                        )
                        setInt(R.id.widget_outage_end, "setBackgroundResource", android.R.color.transparent)
                    }
                    setImageViewBitmap(R.id.widget_schedule_strip, stripBitmap)
                    if (isBig) {
                        setTextViewText(R.id.widget_extra, extraLine)
                        setTextColor(R.id.widget_extra, palette.textSecondary)
                    }
                    setOnClickPendingIntent(R.id.widget_root, dashboardPendingIntent)
                    setOnClickPendingIntent(R.id.widget_schedule_block, schedulePendingIntent)
                    setOnClickPendingIntent(R.id.widget_btn_refresh, refreshPendingIntent)
                    // Some launchers (MIUI/Poco) keep a snapshot of the widget
                    // hierarchy from when the widget was added and on update
                    // only re-apply RemoteViews actions to it, ignoring new
                    // XML structure. Runtime actions still land there, so
                    // re-assert everything structural that has a setter: hide
                    // the removed settings gear and restore every text size
                    // (an old snapshot carries pre-1.2.3 sizes, which shifts
                    // row heights and text alignment). Margins/paddings and
                    // the state-icon size have no RemoteViews setter — those
                    // only refresh when the widget is removed and re-added.
                    setViewVisibility(R.id.widget_btn_settings, View.GONE)
                    setTextViewTextSize(
                        R.id.widget_soc, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 21f else 17f
                    )
                    setTextViewTextSize(
                        R.id.widget_eta, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 14f else 13f
                    )
                    setTextViewTextSize(
                        R.id.widget_updated, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 13f else 12f
                    )
                    setTextViewTextSize(
                        R.id.widget_grid_dot, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 10f else 9f
                    )
                    setTextViewTextSize(
                        R.id.widget_outage, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 13f else 12f
                    )
                    setTextViewTextSize(
                        R.id.widget_outage_duration, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 13f else 12f
                    )
                    setTextViewTextSize(
                        R.id.widget_outage_end, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 13f else 12f
                    )
                    setTextViewTextSize(
                        R.id.widget_btn_refresh, TypedValue.COMPLEX_UNIT_SP,
                        if (isBig) 21f else 18f
                    )
                    if (isBig) {
                        setTextViewTextSize(
                            R.id.widget_extra, TypedValue.COMPLEX_UNIT_SP, 13f
                        )
                    }
                }
                appWidgetManager.updateAppWidget(appWidgetId, views)
            }
        }
    }
}
