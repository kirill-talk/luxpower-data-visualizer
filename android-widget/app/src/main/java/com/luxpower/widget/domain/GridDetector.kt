package com.luxpower.widget.domain

import kotlin.math.max

/**
 * Field-scale normalization and grid/battery state detection.
 * Luxpower reports some values scaled x10 (vBat 506 -> 50.6 V, vacr 2374 -> 237.4 V).
 */
object GridDetector {

    fun normalizeVBat(raw: Double): Double = if (raw > 100.0) raw / 10.0 else raw

    fun normalizeVacr(raw: Double): Double = if (raw > 500.0) raw / 10.0 else raw

    fun isGridOnline(normalizedVacr: Double): Boolean = normalizedVacr > 50.0

    fun batteryState(raw: RawTelemetry): Pair<BatteryState, Int> {
        val pCharge = max(0, raw.pChargeW)
        val pDischarge = max(0, raw.pDischargeW)
        return when {
            pCharge >= 20 -> BatteryState.CHARGING to pCharge
            pDischarge >= 20 -> BatteryState.DISCHARGING to pDischarge
            !raw.gridOnline && raw.pepsW >= 20 -> BatteryState.DISCHARGING to raw.pepsW
            !raw.gridOnline && raw.pinvW > 0 -> BatteryState.DISCHARGING to raw.pinvW
            else -> BatteryState.IDLE to 0
        }
    }
}
