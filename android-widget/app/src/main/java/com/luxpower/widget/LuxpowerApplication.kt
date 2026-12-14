package com.luxpower.widget

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.local.CredentialsStore
import com.luxpower.widget.data.repository.AppContainer
import com.luxpower.widget.domain.ThemeMode

class LuxpowerApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        CredentialsStore.migrateLegacy(this)
        AppContainer.init(this)
        applyTheme(AppStore.getThemeMode(this))
    }

    companion object {
        fun applyTheme(mode: ThemeMode) {
            val nightMode = when (mode) {
                ThemeMode.SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                ThemeMode.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                ThemeMode.DARK -> AppCompatDelegate.MODE_NIGHT_YES
            }
            AppCompatDelegate.setDefaultNightMode(nightMode)
        }
    }
}
