package com.luxpower.widget.domain

enum class BatteryState { CHARGING, DISCHARGING, IDLE }

enum class TelemetryMode { DIRECT, PROXY }

enum class ScheduleSourceMode { AUTO, MIRROR_ONLY, CUSTOM_URL }

enum class ThemeMode { SYSTEM, LIGHT, DARK }

data class BatteryConfig(
    val capacityWh: Double = 7680.0,
    val minSoc: Int = 15,
    val targetSoc: Int = 100
) {
    companion object {
        /** BMS cutoff and charge target are fixed (same constants as the web client). */
        const val FIXED_MIN_SOC = 15
        const val FIXED_TARGET_SOC = 100

        /** LiFePO4 nominal voltage: 16S × 3.2V. */
        const val NOMINAL_VOLTAGE_V = 51.2

        /**
         * Effective config for ETA: capacity derived from the inverter API's
         * `batCapacity` (Ah), thresholds fixed. Falls back to the stored
         * capacity when the API does not report it (e.g. older proxy payloads).
         */
        fun fromApiCapacityAh(capacityAh: Double?, fallback: BatteryConfig): BatteryConfig {
            val derivedWh = capacityAh
                ?.takeIf { it in 10.0..1000.0 }
                ?.let { it * NOMINAL_VOLTAGE_V }
            return BatteryConfig(
                capacityWh = derivedWh ?: fallback.capacityWh,
                minSoc = FIXED_MIN_SOC,
                targetSoc = FIXED_TARGET_SOC
            )
        }
    }
}

/** Raw fields parsed from a Luxpower runtime response. Optional fields use -1 / null. */
data class RawTelemetry(
    val soc: Int,
    val voltageVolts: Double?,
    val gridVoltageVolts: Double,
    val gridOnline: Boolean,
    val pChargeW: Int,
    val pDischargeW: Int,
    val pinvW: Int,
    val pepsW: Int,
    val pToUserW: Int = -1,
    val pToGridW: Int = -1,
    val precW: Int = -1,
    val pLoadW: Int? = null,
    val batCapacityAh: Double? = null
) {
    /**
     * Home load: EPS load when on battery, otherwise grid-fed load
     * (same formula as the web client / dongle normalization).
     */
    val homeLoadW: Int?
        get() = when {
            pepsW > 0 -> pepsW
            pLoadW != null && pLoadW >= 0 -> pLoadW
            pToUserW >= 0 -> maxOf(0, pToUserW + pinvW - precW.coerceAtLeast(0) - pToGridW.coerceAtLeast(0))
            else -> null
        }
}

data class TelemetrySnapshot(
    val soc: Int,
    val voltageVolts: Double?,
    val gridVoltageVolts: Double,
    val gridOnline: Boolean,
    val state: BatteryState,
    val powerW: Int,
    val smoothedPowerW: Double?,
    val etaSeconds: Long?,
    val etaText: String,
    val homeLoadW: Int?,
    val pChargeW: Int,
    val pDischargeW: Int,
    val pepsW: Int,
    val pinvW: Int,
    val fetchedAtEpochMs: Long
)

data class OutageState(
    val lastGridOnline: Boolean? = null,
    val lastOutageEpochMs: Long? = null,
    val lastRestoreEpochMs: Long? = null,
    val smoothedPowerW: Double? = null,
    val smoothedForState: BatteryState? = null
)
