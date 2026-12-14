package com.luxpower.widget

import android.content.Context
import android.graphics.Bitmap
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RemoteViews
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertNotNull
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
        val root = applyWidget(R.layout.widget_battery)
        assertNotNull(root.findViewById<ImageView>(R.id.widget_schedule_strip))
        assertNotNull(root.findViewById<ImageView>(R.id.widget_state_icon))
    }

    @Test
    fun bigWidgetLayoutInflates() {
        val root = applyWidget(R.layout.widget_battery_big)
        assertNotNull(root.findViewById<ImageView>(R.id.widget_schedule_strip))
        assertNotNull(root.findViewById<android.widget.TextView>(R.id.widget_extra))
    }
}
