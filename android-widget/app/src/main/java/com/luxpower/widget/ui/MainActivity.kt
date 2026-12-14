package com.luxpower.widget.ui

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.R
import com.luxpower.widget.data.repository.AppContainer

class MainActivity : AppCompatActivity() {

    private lateinit var bottomNav: BottomNavigationView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppContainer.ensure(this)
        setContentView(R.layout.activity_main)
        BatteryWidgetProvider.schedulePeriodicWork(this)

        bottomNav = findViewById(R.id.bottom_nav)
        bottomNav.setOnItemSelectedListener { item ->
            val tab = when (item.itemId) {
                R.id.nav_schedule -> TAB_SCHEDULE
                R.id.nav_settings -> TAB_SETTINGS
                else -> TAB_DASHBOARD
            }
            showTab(tab)
            true
        }

        val initialTab = intent?.getStringExtra(BatteryWidgetProvider.EXTRA_START_TAB) ?: TAB_DASHBOARD
        openTab(initialTab)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val tab = intent.getStringExtra(BatteryWidgetProvider.EXTRA_START_TAB) ?: TAB_DASHBOARD
        openTab(tab)
    }

    fun openTab(tab: String) {
        val menuId = when (tab) {
            TAB_SCHEDULE -> R.id.nav_schedule
            TAB_SETTINGS -> R.id.nav_settings
            else -> R.id.nav_dashboard
        }
        if (::bottomNav.isInitialized && bottomNav.selectedItemId != menuId) {
            bottomNav.selectedItemId = menuId
        } else {
            showTab(tab)
        }
    }

    private fun showTab(tab: String) {
        if (supportFragmentManager.findFragmentByTag(tab) != null) return
        val fragment: Fragment = when (tab) {
            TAB_SCHEDULE -> ScheduleFragment()
            TAB_SETTINGS -> SettingsFragment()
            else -> DashboardFragment()
        }
        supportFragmentManager.beginTransaction()
            .replace(R.id.fragment_container, fragment, tab)
            .commit()
    }

    companion object {
        const val TAB_DASHBOARD = "dashboard"
        const val TAB_SCHEDULE = "schedule"
        const val TAB_SETTINGS = "settings"
    }
}
