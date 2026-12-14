package com.luxpower.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.luxpower.widget.R
import com.luxpower.widget.domain.ScheduleLogic
import com.luxpower.widget.domain.ScheduleSlot
import com.luxpower.widget.domain.SlotStatus

/**
 * VoltFlow UA 24-hour timeline: full-radius segmented bar (emerald = power on,
 * coral = outage, amber = possible) with hairline gaps, plus an optional
 * floating current-time pin (pill + stem) shown on the Schedule screen.
 */
class ScheduleTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var slots: List<ScheduleSlot> = emptyList()
    private var nowMinute: Int = -1
    private var dimmed: Boolean = false

    /** When true, the bar sits at the bottom of the view and a time pin floats above it. */
    var showTimePin: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val needlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pinTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = android.graphics.Typeface.create("monospace", android.graphics.Typeface.NORMAL)
    }

    fun setSchedule(slots: List<ScheduleSlot>, nowMinute: Int = -1, dimmed: Boolean = false) {
        this.slots = slots
        this.nowMinute = nowMinute
        this.dimmed = dimmed
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return

        val barH = (if (showTimePin) 16f else 12f) * density
        val barTop = if (showTimePin) h - barH else (h - barH) / 2f
        val barRect = RectF(0f, barTop, w, barTop + barH)
        val radius = barH / 2f

        val trackColor = ContextCompat.getColor(context, R.color.surface_container_high)
        bgPaint.color = trackColor
        canvas.drawRoundRect(barRect, radius, radius, bgPaint)

        val pxPerMinute = w / 1440f
        val gapPx = 1.5f * density
        canvas.save()
        val clipPath = android.graphics.Path().apply {
            addRoundRect(barRect, radius, radius, android.graphics.Path.Direction.CW)
        }
        canvas.clipPath(clipPath)
        for (slot in slots) {
            val colorRes = when (slot.status) {
                SlotStatus.ON -> R.color.schedule_on
                SlotStatus.OFF -> R.color.schedule_off
                SlotStatus.MAYBE -> R.color.schedule_maybe
            }
            fillPaint.color = ContextCompat.getColor(context, colorRes)
            fillPaint.alpha = if (dimmed) 115 else 255
            val left = slot.startMin * pxPerMinute
            val right = slot.endMin * pxPerMinute
            if (right > left) {
                canvas.drawRect(left, barTop, right, barTop + barH, fillPaint)
            }
        }
        // Hairline gaps between segments (transparent slots show the track).
        bgPaint.alpha = if (dimmed) 140 else 255
        for (slot in slots) {
            val edge = slot.endMin * pxPerMinute
            if (edge > 0f && edge < w) {
                canvas.drawRect(edge - gapPx / 2f, barTop, edge + gapPx / 2f, barTop + barH, bgPaint)
            }
        }
        bgPaint.alpha = 255
        canvas.restore()

        if (nowMinute !in 0 until 1440) return
        val x = nowMinute * pxPerMinute
        val onSurface = ContextCompat.getColor(context, R.color.on_surface)
        if (showTimePin) {
            drawTimePin(canvas, x, barTop, onSurface)
        } else {
            needlePaint.color = onSurface
            needlePaint.strokeWidth = 2.5f * density
            val extend = 3f * density
            canvas.drawLine(x, (barTop - extend).coerceAtLeast(0f), x, (barTop + barH + extend).coerceAtMost(h), needlePaint)
        }
    }

    private fun drawTimePin(canvas: Canvas, x: Float, barTop: Float, onSurface: Int) {
        val label = ScheduleLogic.formatMinute(nowMinute)
        val textSize = 11f * density
        pinTextPaint.textSize = textSize
        val textW = pinTextPaint.measureText(label)
        val padX = 8f * density
        val pillW = textW + padX * 2f
        val pillH = 20f * density
        val halfW = pillW / 2f
        val left = (x - halfW).coerceIn(0f, (width - pillW).coerceAtLeast(0f))
        val pillTop = 0f
        pinPaint.color = onSurface
        canvas.drawRoundRect(RectF(left, pillTop, left + pillW, pillTop + pillH), pillH / 2f, pillH / 2f, pinPaint)

        pinTextPaint.color = ContextCompat.getColor(context, R.color.surface)
        val baseline = pillTop + pillH / 2f - (pinTextPaint.descent() + pinTextPaint.ascent()) / 2f
        canvas.drawText(label, left + halfW, baseline, pinTextPaint)

        // Stem from the pill down to the bar.
        needlePaint.color = onSurface
        needlePaint.strokeWidth = 2f * density
        val stemTop = pillTop + pillH
        val stemBottom = barTop + 2f * density
        if (stemBottom > stemTop) {
            canvas.drawLine(x, stemTop, x, stemBottom, needlePaint)
        }
        // Needle tick across the bar itself.
        canvas.drawLine(x, barTop, x, barTop + 16f * density, needlePaint)
        needlePaint.color = Color.TRANSPARENT
    }
}
