package com.luxpower.widget.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class BatteryConfigFromApiTest {

    private val stored = BatteryConfig(capacityWh = 5000.0, minSoc = 20, targetSoc = 90)

    @Test
    fun capacityDerivedFromApiAh() {
        // Live inverter reports batCapacity = "150" (Ah) -> 150 * 51.2V = 7680 Wh.
        val effective = BatteryConfig.fromApiCapacityAh(150.0, stored)
        assertEquals(7680.0, effective.capacityWh, 0.001)
        assertEquals(15, effective.minSoc)
        assertEquals(100, effective.targetSoc)
    }

    @Test
    fun missingOrInvalidCapacityKeepsStoredCapacityButFixesThresholds() {
        val missing = BatteryConfig.fromApiCapacityAh(null, stored)
        assertEquals(5000.0, missing.capacityWh, 0.001)
        assertEquals(15, missing.minSoc)
        assertEquals(100, missing.targetSoc)

        val invalid = BatteryConfig.fromApiCapacityAh(0.0, stored)
        assertEquals(5000.0, invalid.capacityWh, 0.001)
    }
}
