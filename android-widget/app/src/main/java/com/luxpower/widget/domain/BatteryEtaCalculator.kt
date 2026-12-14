package com.luxpower.widget.domain

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong

/**
 * ETA estimation ported from client/src/utils/energyMath.js
 * (two-stage LiFePO4 charge curve) with configurable capacity / SOC bounds.
 */
object BatteryEtaCalculator {

    private const val BULK_TARGET_SOC = 85

    fun etaSeconds(
        soc: Int,
        state: BatteryState,
        powerW: Double,
        config: BatteryConfig
    ): Long? {
        val p = powerW
        return when (state) {
            BatteryState.CHARGING -> {
                if (soc >= config.targetSoc || p < 50.0) null else estimateChargeSeconds(soc, p, config)
            }
            BatteryState.DISCHARGING -> {
                val usableSoc = max(0, soc - config.minSoc)
                if (usableSoc <= 0) {
                    0L
                } else if (p < 20.0) {
                    null
                } else {
                    val remainingWh = (usableSoc / 100.0) * config.capacityWh
                    ((remainingWh / p) * 3600.0).roundToLong()
                }
            }
            BatteryState.IDLE -> null
        }
    }

    fun etaText(soc: Int, state: BatteryState, etaSeconds: Long?, config: BatteryConfig): String {
        return when (state) {
            BatteryState.CHARGING -> when {
                soc >= config.targetSoc -> "Повна"
                etaSeconds != null -> formatDurationCompact(etaSeconds)
                else -> "Зарядка"
            }
            BatteryState.DISCHARGING -> when {
                soc - config.minSoc <= 0 -> "Розряджена"
                etaSeconds != null -> formatDurationCompact(etaSeconds)
                else -> "Розрядка"
            }
            BatteryState.IDLE -> if (soc >= 99) "Повна" else "Очікування"
        }
    }

    private fun estimateChargeSeconds(soc: Int, chargePowerW: Double, config: BatteryConfig): Long? {
        val target = config.targetSoc
        val bulkTarget = min(BULK_TARGET_SOC, target)
        var seconds = 0.0

        if (soc < bulkTarget) {
            val whStage1 = ((bulkTarget - soc) / 100.0) * config.capacityWh
            val effectivePowerStage1 = max(1000.0, chargePowerW)
            seconds += (whStage1 / effectivePowerStage1) * 3600.0

            if (target > bulkTarget) {
                val whStage2 = ((target - bulkTarget) / 100.0) * config.capacityWh
                val effectivePowerStage2 = min(1000.0, max(500.0, effectivePowerStage1 * 0.66))
                seconds += (whStage2 / effectivePowerStage2) * 3600.0
            }
        } else if (target > soc) {
            val whStage2 = ((target - soc) / 100.0) * config.capacityWh
            val effectivePowerStage2 = max(300.0, chargePowerW)
            seconds += (whStage2 / effectivePowerStage2) * 3600.0
        }

        val totalSec = seconds.roundToLong()
        return if (totalSec > 0L) totalSec else null
    }

    fun formatDurationCompact(seconds: Long): String {
        if (seconds <= 0L) return "~0хв"
        val totalMinutes = max(1L, (seconds + 30L) / 60L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return if (hours > 0L) {
            "~${hours}г ${minutes.toString().padStart(2, '0')}хв"
        } else {
            "~${minutes}хв"
        }
    }

    /** Ukrainian countdown without the ~ prefix, e.g. "1г 15хв" / "45хв" (VoltFlow UA style). */
    fun formatDurationShort(totalMinutes: Int): String {
        val m = max(0, totalMinutes)
        val hours = m / 60
        val minutes = m % 60
        return if (hours > 0) "${hours}г ${minutes.toString().padStart(2, '0')}хв" else "${minutes}хв"
    }
}
