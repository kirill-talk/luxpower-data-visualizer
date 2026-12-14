package com.luxpower.widget.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.luxpower.widget.R
import com.luxpower.widget.domain.ScheduleSlot
import com.luxpower.widget.domain.SlotStatus

/** 24-hour segmented bar (00:00–24:00) with a marker for the current time. */
class ScheduleTimelineView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var slots: List<ScheduleSlot> = emptyList()
    private var nowMinute: Int = -1
    private var dimmed: Boolean = false

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 3f * resources.displayMetrics.density
    }
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)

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

        bgPaint.color = ContextCompat.getColor(context, R.color.surface_variant)
        canvas.drawRect(0f, 0f, w, h, bgPaint)

        val pxPerMinute = w / 1440f
        for (slot in slots) {
            val colorRes = when (slot.status) {
                SlotStatus.ON -> R.color.schedule_on
                SlotStatus.OFF -> R.color.schedule_off
                SlotStatus.MAYBE -> R.color.schedule_maybe
            }
            fillPaint.color = ContextCompat.getColor(context, colorRes)
            fillPaint.alpha = if (dimmed) 110 else 255
            val left = slot.startMin * pxPerMinute
            val right = slot.endMin * pxPerMinute
            if (right > left) {
                canvas.drawRect(left, 0f, right, h, fillPaint)
            }
        }

        if (nowMinute in 0 until 1440 && slots.isNotEmpty()) {
            linePaint.color = ContextCompat.getColor(context, R.color.on_surface)
            val x = nowMinute * pxPerMinute
            canvas.drawLine(x, 0f, x, h, linePaint)
        }
    }
}
