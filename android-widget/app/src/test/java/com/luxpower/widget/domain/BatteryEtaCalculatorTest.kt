package com.luxpower.widget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BatteryEtaCalculatorTest {

    private val config = BatteryConfig(capacityWh = 7680.0, minSoc = 15, targetSoc = 100)

    @Test
    fun chargeTwoStageMatchesWebLogic() {
        // Stage1: 35% of 7680Wh at 1000W; Stage2: 15% at 660W (66% of bulk, capped)
        val seconds = BatteryEtaCalculator.etaSeconds(50, BatteryState.CHARGING, 1000.0, config)
        assertEquals(15960L, seconds)
    }

    @Test
    fun chargeInAbsorptionStage() {
        val seconds = BatteryEtaCalculator.etaSeconds(90, BatteryState.CHARGING, 800.0, config)
        assertEquals(3456L, seconds)
    }

    @Test
    fun chargeFullOrTooWeakReturnsNull() {
        assertNull(BatteryEtaCalculator.etaSeconds(100, BatteryState.CHARGING, 1500.0, config))
        assertNull(BatteryEtaCalculator.etaSeconds(50, BatteryState.CHARGING, 30.0, config))
    }

    @Test
    fun dischargeUsesUsableSocAboveMin() {
        val seconds = BatteryEtaCalculator.etaSeconds(65, BatteryState.DISCHARGING, 1000.0, config)
        assertEquals(13824L, seconds)
    }

    @Test
    fun dischargeAtMinSocIsZero() {
        assertEquals(0L, BatteryEtaCalculator.etaSeconds(10, BatteryState.DISCHARGING, 1000.0, config))
        assertEquals("Розряджена", BatteryEtaCalculator.etaText(10, BatteryState.DISCHARGING, 0L, config))
    }

    @Test
    fun formatDurationCompact() {
        assertEquals("~2г 05хв", BatteryEtaCalculator.formatDurationCompact(7500L))
        assertEquals("~45хв", BatteryEtaCalculator.formatDurationCompact(2700L))
        assertEquals("~0хв", BatteryEtaCalculator.formatDurationCompact(0L))
        assertEquals("1г 15хв", BatteryEtaCalculator.formatDurationShort(75))
        assertEquals("45хв", BatteryEtaCalculator.formatDurationShort(45))
    }
}
