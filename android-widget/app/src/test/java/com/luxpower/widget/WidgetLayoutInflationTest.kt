package com.luxpower.widget

import android.content.Context
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class WidgetLayoutInflationTest {

    private fun applyWidget(layoutRes: Int): android.view.View {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parent = FrameLayout(context)
        val bitmap = Bitmap.createBitmap(720, 18, Bitmap.Config.ARGB_8888)
        val views = RemoteViews(context.packageName, layoutRes).apply {
            setInt(R.id.widget_root, "setBackgroundResource", R.drawable.widget_bg_dark)
            setTextViewText(R.id.widget_soc, "91%")
            setTextViewText(R.id.widget_eta, "· До 100%: ~33хв")
            setTextViewText(R.id.widget_updated, "22:44")
            setTextViewText(R.id.widget_outage, "Світло є до 01:00")
            setTextViewText(R.id.widget_outage_duration, "(2г 16хв)")
            setTextViewText(R.id.widget_outage_end, " ЕКСТРЕНІ · без графіка ")
            setInt(R.id.widget_outage_end, "setBackgroundResource", R.drawable.widget_badge_error_dark)
            setProgressBar(R.id.widget_progress, 100, 91, false)
            setImageViewBitmap(R.id.widget_schedule_strip, bitmap)
            setImageViewResource(R.id.widget_state_icon, R.drawable.ic_state_charging)
        }
        return views.apply(context, parent)
    }

    @Test
    fun compactWidgetLayoutInflates() {
        val root = applyWidget(R.layout.widget_battery_v2)
        assertNotNull(root.findViewById<ImageView>(R.id.widget_schedule_strip))
        assertNotNull(root.findViewById<ImageView>(R.id.widget_state_icon))
        // Settings gear was removed in 1.2.5; the view stays (gone) only so the
        // provider can re-hide it on launchers caching old hierarchies.
        assertEquals(
            android.view.View.GONE,
            root.findViewById<android.widget.TextView>(R.id.widget_btn_settings).visibility
        )
    }

    private fun absoluteTop(view: android.view.View, root: android.view.View): Int {
        var top = view.top
        var parent = view.parent as? android.view.View
        while (parent != null && parent !== root) {
            top += parent.top
            parent = parent.parent as? android.view.View
        }
        return top
    }

    /**
     * Regression: at the declared minimum height (56dp) every content row must
     * stay inside the card — the status row must not be clipped at the bottom
     * and the schedule strip must not overflow below the root.
     */
    @Test
    fun compactWidgetFitsMinimumHeight() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val root = applyWidget(R.layout.widget_battery_v2)
        val density = context.resources.displayMetrics.density
        val widthPx = (360 * density).toInt()
        val heightPx = (56 * density).toInt()
        root.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(widthPx, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(heightPx, android.view.View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, widthPx, heightPx)

        val scheduleBlock: android.view.View = root.findViewById(R.id.widget_schedule_block)
        val strip: android.view.View = root.findViewById(R.id.widget_schedule_strip)
        val socRow = (root.findViewById<android.widget.TextView>(R.id.widget_soc).parent as android.view.View)
        assertTrue(
            "status row bottom ${absoluteTop(scheduleBlock, root) + scheduleBlock.height} " +
                "below strip top ${strip.top}",
            absoluteTop(scheduleBlock, root) + scheduleBlock.height <= strip.top + 1
        )
        assertTrue("top row clipped above card", absoluteTop(socRow, root) >= 0)
        assertTrue(
            "strip bottom ${strip.bottom} beyond root height ${root.height}",
            strip.bottom <= root.height
        )
    }

    @Test
    fun bigWidgetLayoutInflates() {
        val root = applyWidget(R.layout.widget_battery_big_v2)
        assertNotNull(root.findViewById<ImageView>(R.id.widget_schedule_strip))
        assertNotNull(root.findViewById<android.widget.TextView>(R.id.widget_extra))
    }
}
