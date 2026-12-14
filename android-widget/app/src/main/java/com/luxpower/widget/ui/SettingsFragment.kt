package com.luxpower.widget.ui

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.luxpower.widget.BatteryWidgetProvider
import com.luxpower.widget.LuxpowerApplication
import com.luxpower.widget.R
import com.luxpower.widget.data.local.AppStore
import com.luxpower.widget.data.local.CredentialsStore
import com.luxpower.widget.data.remote.ScheduleParsers
import com.luxpower.widget.data.repository.AppContainer
import com.luxpower.widget.domain.BatteryConfig
import com.luxpower.widget.domain.ScheduleSourceMode
import com.luxpower.widget.domain.TelemetryMode
import com.luxpower.widget.domain.ThemeMode
import kotlinx.coroutines.launch
import java.util.Locale

class SettingsFragment : Fragment() {

    private lateinit var spinnerMode: Spinner
    private lateinit var editApiUrl: EditText
    private lateinit var labelApiUrl: View
    private lateinit var editAccount: EditText
    private lateinit var editPassword: EditText
    private lateinit var editSerial: EditText
    private lateinit var capacityValue: TextView
    private lateinit var minSocValue: TextView
    private lateinit var targetSocValue: TextView
    private lateinit var spinnerScheduleSource: Spinner
    private lateinit var editScheduleCustomUrl: EditText
    private lateinit var labelScheduleCustomUrl: View
    private lateinit var spinnerScheduleGroup: Spinner
    private lateinit var spinnerTheme: Spinner
    private lateinit var spinnerWidgetTheme: Spinner
    private lateinit var spinnerInterval: Spinner
    private lateinit var statusText: TextView
    private lateinit var latencyBadge: TextView
    private lateinit var scheduleUpdatedText: TextView

    private var groupValues: List<String> = emptyList()
    private var loadingFields = false
    private var configureMode: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureMode = arguments?.getBoolean(ARG_CONFIGURE, false) ?: false
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        val ctx = requireContext()
        AppContainer.ensure(ctx)

        spinnerMode = view.findViewById(R.id.spinner_mode)
        editApiUrl = view.findViewById(R.id.edit_api_url)
        labelApiUrl = view.findViewById(R.id.label_api_url)
        editAccount = view.findViewById(R.id.edit_account)
        editPassword = view.findViewById(R.id.edit_password)
        editSerial = view.findViewById(R.id.edit_serial)
        capacityValue = view.findViewById(R.id.text_capacity_value)
        minSocValue = view.findViewById(R.id.text_min_soc_value)
        targetSocValue = view.findViewById(R.id.text_target_soc_value)
        spinnerScheduleSource = view.findViewById(R.id.spinner_schedule_source)
        editScheduleCustomUrl = view.findViewById(R.id.edit_schedule_custom_url)
        labelScheduleCustomUrl = view.findViewById(R.id.label_schedule_custom_url)
        spinnerScheduleGroup = view.findViewById(R.id.spinner_schedule_group)
        spinnerTheme = view.findViewById(R.id.spinner_theme)
        spinnerWidgetTheme = view.findViewById(R.id.spinner_widget_theme)
        spinnerInterval = view.findViewById(R.id.spinner_interval)
        statusText = view.findViewById(R.id.text_settings_status)
        latencyBadge = view.findViewById(R.id.text_connection_latency)
        scheduleUpdatedText = view.findViewById(R.id.text_schedule_updated)

        spinnerMode.adapter = spinnerAdapter(
            listOf("Прямий · eu.luxpowertek.com", "Проксі · Cloudflare / свій сервер")
        )
        spinnerScheduleSource.adapter = spinnerAdapter(
            listOf("Авто: YASNO → дзеркало", "Тільки дзеркало", "Свій URL JSON")
        )
        spinnerTheme.adapter = spinnerAdapter(listOf("Системна", "Світла", "Темна"))
        spinnerWidgetTheme.adapter = spinnerAdapter(listOf("Системна", "Світла", "Темна"))
        spinnerInterval.adapter = spinnerAdapter(listOf("15 хвилин", "30 хвилин", "60 хвилин"))

        spinnerMode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                if (!loadingFields) applyModeToUrlField(pos == 0)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        spinnerScheduleSource.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                val visible = selectedScheduleMode() == ScheduleSourceMode.CUSTOM_URL
                editScheduleCustomUrl.visibility = if (visible) View.VISIBLE else View.GONE
                labelScheduleCustomUrl.visibility = if (visible) View.VISIBLE else View.GONE
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        loadFields()

        view.findViewById<MaterialButton>(R.id.btn_save_settings).setOnClickListener {
            saveAndRefresh(finishConfigure = true)
        }
        view.findViewById<MaterialButton>(R.id.btn_test_connection).setOnClickListener {
            saveAndRefresh(finishConfigure = configureMode)
        }
        view.findViewById<MaterialButton>(R.id.btn_refresh_schedule).setOnClickListener {
            refreshScheduleAndRepopulateGroups()
        }
    }

    private fun spinnerAdapter(items: List<String>): ArrayAdapter<String> {
        val adapter = ArrayAdapter(requireContext(), android.R.layout.simple_spinner_item, items)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        return adapter
    }

    private fun loadFields() {
        val ctx = requireContext()
        loadingFields = true

        val mode = AppStore.getMode(ctx)
        spinnerMode.setSelection(if (mode == TelemetryMode.DIRECT) 0 else 1)
        applyModeToUrlField(mode == TelemetryMode.DIRECT)

        editAccount.setText(AppStore.getAccount(ctx))
        editPassword.setText("")
        val hasPassword = CredentialsStore.getPassword(ctx).isNotEmpty()
        editPassword.hint = getString(if (hasPassword) R.string.hint_password else R.string.hint_password_new)
        editSerial.setText(AppStore.getSerial(ctx))

        updateBatteryRows()

        spinnerScheduleSource.setSelection(
            when (AppStore.getScheduleSourceMode(ctx)) {
                ScheduleSourceMode.AUTO -> 0
                ScheduleSourceMode.MIRROR_ONLY -> 1
                ScheduleSourceMode.CUSTOM_URL -> 2
            }
        )
        editScheduleCustomUrl.setText(AppStore.getScheduleCustomUrl(ctx))

        val cached = AppStore.getScheduleCacheJson(ctx)?.let { ScheduleParsers.parseNormalized(it) }
        val selectedGroup = AppStore.getScheduleGroup(ctx).ifBlank { cached?.group.orEmpty() }
        populateGroupSpinner(cached?.groups.orEmpty(), selectedGroup)
        updateScheduleUpdatedLabel()

        spinnerTheme.setSelection(themeIndex(AppStore.getThemeMode(ctx)))
        spinnerWidgetTheme.setSelection(themeIndex(AppStore.getWidgetThemeMode(ctx)))
        spinnerInterval.setSelection(
            when (AppStore.getUpdateIntervalMinutes(ctx)) {
                30 -> 1
                60 -> 2
                else -> 0
            }
        )

        loadingFields = false
        val visible = selectedScheduleMode() == ScheduleSourceMode.CUSTOM_URL
        editScheduleCustomUrl.visibility = if (visible) View.VISIBLE else View.GONE
        labelScheduleCustomUrl.visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun applyModeToUrlField(direct: Boolean) {
        val ctx = requireContext()
        if (direct) {
            editApiUrl.hint = getString(R.string.hint_direct_base)
            editApiUrl.setText(AppStore.getDirectBase(ctx))
        } else {
            editApiUrl.hint = getString(R.string.hint_api_url_proxy)
            editApiUrl.setText(AppStore.getProxyUrl(ctx))
        }
    }

    private fun populateGroupSpinner(groups: List<String>, selected: String) {
        groupValues = groups
        val labels = if (groups.isEmpty()) listOf("— спочатку оновіть графік —") else groups
        spinnerScheduleGroup.adapter = spinnerAdapter(labels)
        val index = groups.indexOf(selected)
        spinnerScheduleGroup.setSelection(if (index >= 0) index else 0)
    }

    private fun selectedMode(): TelemetryMode =
        if (spinnerMode.selectedItemPosition == 0) TelemetryMode.DIRECT else TelemetryMode.PROXY

    private fun selectedScheduleMode(): ScheduleSourceMode = when (spinnerScheduleSource.selectedItemPosition) {
        1 -> ScheduleSourceMode.MIRROR_ONLY
        2 -> ScheduleSourceMode.CUSTOM_URL
        else -> ScheduleSourceMode.AUTO
    }

    private fun selectedTheme(spinner: Spinner): ThemeMode = when (spinner.selectedItemPosition) {
        1 -> ThemeMode.LIGHT
        2 -> ThemeMode.DARK
        else -> ThemeMode.SYSTEM
    }

    private fun themeIndex(mode: ThemeMode): Int = when (mode) {
        ThemeMode.SYSTEM -> 0
        ThemeMode.LIGHT -> 1
        ThemeMode.DARK -> 2
    }

    private fun selectedInterval(): Int = when (spinnerInterval.selectedItemPosition) {
        1 -> 30
        2 -> 60
        else -> 15
    }

    private fun selectedGroup(): String =
        groupValues.getOrNull(spinnerScheduleGroup.selectedItemPosition) ?: AppStore.getScheduleGroup(requireContext())

    private fun saveForm(): Boolean {
        val ctx = requireContext()

        val mode = selectedMode()
        AppStore.saveConnectionConfig(
            context = ctx,
            mode = mode,
            proxyUrl = if (mode == TelemetryMode.PROXY) editApiUrl.text.toString() else AppStore.getProxyUrl(ctx),
            directBase = if (mode == TelemetryMode.DIRECT) editApiUrl.text.toString() else AppStore.getDirectBase(ctx),
            account = editAccount.text.toString(),
            password = editPassword.text.toString().ifBlank { null },
            serial = editSerial.text.toString()
        )

        // Battery capacity/thresholds intentionally not saved from the form:
        // they are derived from the inverter API on every telemetry refresh.

        AppStore.saveScheduleConfig(
            ctx,
            selectedScheduleMode(),
            selectedGroup(),
            editScheduleCustomUrl.text.toString()
        )

        val theme = selectedTheme(spinnerTheme)
        AppStore.saveAppearanceConfig(ctx, theme, selectedTheme(spinnerWidgetTheme), selectedInterval())
        LuxpowerApplication.applyTheme(theme)

        // Serial may have been auto-resolved by a previous login; reflect it back.
        editSerial.setText(AppStore.getSerial(ctx))
        editPassword.setText("")
        // The field is cleared after save, but the hint must still say whether a
        // password is actually stored — otherwise it looks like it was reset.
        editPassword.hint = getString(
            if (CredentialsStore.getPassword(ctx).isNotEmpty()) R.string.hint_password
            else R.string.hint_password_new
        )

        BatteryWidgetProvider.schedulePeriodicWork(ctx)
        return true
    }

    private fun saveAndRefresh(finishConfigure: Boolean) {
        if (!saveForm()) return
        statusText.text = "Підключення та оновлення…"
        latencyBadge.visibility = View.GONE
        val startedNs = System.nanoTime()
        lifecycleScope.launch {
            val result = AppContainer.telemetryRepository.refreshTelemetry()
            val elapsedMs = (System.nanoTime() - startedNs) / 1_000_000
            AppContainer.scheduleRepository.refreshSchedule(force = true)
            if (!isAdded) return@launch
            val resolvedSerial = AppStore.getSerial(requireContext())
            if (resolvedSerial.isNotBlank() && editSerial.text.toString().isBlank()) {
                editSerial.setText(resolvedSerial)
            }
            populateGroupSpinner(
                AppContainer.scheduleRepository.cached()?.groups.orEmpty(),
                selectedGroup()
            )
            updateScheduleUpdatedLabel()
            updateBatteryRows()
            if (result.isSuccess) {
                val soc = AppContainer.telemetryRepository.state.value.snapshot?.soc
                statusText.text = if (soc != null) "Збережено · SOC $soc%" else "Збережено"
                latencyBadge.visibility = View.VISIBLE
                latencyBadge.text = "$elapsedMs мс"
                if (finishConfigure && configureMode) {
                    (activity as? WidgetConfigureActivity)?.finishConfigureSuccess()
                }
            } else {
                val error = AppContainer.telemetryRepository.state.value.errorMessage
                statusText.text = error?.let { "Помилка: $it" } ?: "Не вдалося оновити дані"
            }
            BatteryWidgetProvider.updateAllWidgets(requireContext())
        }
    }

    private fun refreshScheduleAndRepopulateGroups() {
        if (!saveForm()) return
        statusText.text = "Оновлення графіка…"
        lifecycleScope.launch {
            val result = AppContainer.scheduleRepository.refreshSchedule(force = true)
            if (!isAdded) return@launch
            populateGroupSpinner(
                AppContainer.scheduleRepository.cached()?.groups.orEmpty(),
                selectedGroup()
            )
            updateScheduleUpdatedLabel()
            statusText.text = if (result.isSuccess) {
                "Графік оновлено · група ${selectedGroup()}"
            } else {
                "Графік не оновлено · показано збережені дані"
            }
            BatteryWidgetProvider.updateAllWidgets(requireContext())
        }
    }

    /** Read-only battery rows: values come from the inverter API (see TelemetryRepository). */
    private fun updateBatteryRows() {
        val battery = AppStore.getBatteryConfig(requireContext())
        capacityValue.text = "${formatKwh(battery.capacityWh)} кВт·год"
        minSocValue.text = "${battery.minSoc}%"
        targetSocValue.text = "${battery.targetSoc}%"
    }

    private fun updateScheduleUpdatedLabel() {
        val fetchedAt = AppContainer.scheduleRepository.cached()?.fetchedAtEpochMs ?: 0L
        scheduleUpdatedText.text = if (fetchedAt > 0L) {
            val time = java.text.SimpleDateFormat("HH:mm", Locale.getDefault()).format(fetchedAt)
            "Оновлено о $time"
        } else {
            ""
        }
    }

    private fun formatKwh(capacityWh: Double): String {
        val formatted = String.format(Locale.US, "%.2f", capacityWh / 1000.0)
        return formatted.trimEnd('0').trimEnd('.')
    }

    companion object {
        private const val ARG_CONFIGURE = "configure"

        fun newInstance(configure: Boolean): SettingsFragment {
            val fragment = SettingsFragment()
            fragment.arguments = Bundle().apply { putBoolean(ARG_CONFIGURE, configure) }
            return fragment
        }
    }
}
