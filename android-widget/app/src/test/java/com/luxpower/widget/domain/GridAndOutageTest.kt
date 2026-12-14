package com.luxpower.widget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GridAndOutageTest {

    private fun raw(
        vacr: Double,
        pCharge: Int = 0,
        pDischarge: Int = 0,
        peps: Int = 0,
        pinv: Int = 0
    ) = RawTelemetry(
        soc = 80,
        voltageVolts = 50.6,
        gridVoltageVolts = vacr,
        gridOnline = GridDetector.isGridOnline(vacr),
        pChargeW = pCharge,
        pDischargeW = pDischarge,
        pinvW = pinv,
        pepsW = peps
    )

    @Test
    fun scaledVoltagesAreNormalized() {
        assertEquals(50.6, GridDetector.normalizeVBat(506.0), 0.001)
        assertEquals(237.4, GridDetector.normalizeVacr(2374.0), 0.001)
        assertEquals(221.9, GridDetector.normalizeVacr(221.9), 0.001)
        assertTrue(GridDetector.isGridOnline(237.4))
        assertFalse(GridDetector.isGridOnline(0.0))
    }

    @Test
    fun batteryStateDetection() {
        assertEquals(BatteryState.CHARGING to 1200, GridDetector.batteryState(raw(230.0, pCharge = 1200)))
        assertEquals(BatteryState.DISCHARGING to 900, GridDetector.batteryState(raw(0.0, peps = 900)))
        assertEquals(BatteryState.DISCHARGING to 700, GridDetector.batteryState(raw(230.0, pDischarge = 700)))
        assertEquals(BatteryState.IDLE to 0, GridDetector.batteryState(raw(230.0)))
    }

    @Test
    fun outageTransitionsAreRecordedOnce() {
        val online = OutageTracker.onSnapshot(OutageState(), true, BatteryState.CHARGING, 1000, 1000L)
        assertEquals(true, online.lastGridOnline)
        assertNull(online.lastOutageEpochMs)

        val offline = OutageTracker.onSnapshot(online, false, BatteryState.DISCHARGING, 800, 2000L)
        assertEquals(2000L, offline.lastOutageEpochMs)

        // Repeated offline snapshot must not overwrite the original outage time.
        val stillOffline = OutageTracker.onSnapshot(offline, false, BatteryState.DISCHARGING, 800, 3000L)
        assertEquals(2000L, stillOffline.lastOutageEpochMs)
        assertNull(stillOffline.lastRestoreEpochMs)

        val restored = OutageTracker.onSnapshot(stillOffline, true, BatteryState.CHARGING, 1000, 4000L)
        assertEquals(4000L, restored.lastRestoreEpochMs)
        assertEquals(2000L, restored.lastOutageEpochMs)
    }

    @Test
    fun emaSmoothsSameStateAndResetsOnChange() {
        val prev = OutageState(
            lastGridOnline = true,
            smoothedPowerW = 1000.0,
            smoothedForState = BatteryState.CHARGING
        )
        val smoothed = OutageTracker.onSnapshot(prev, true, BatteryState.CHARGING, 2000, 1000L)
        assertEquals(1300.0, smoothed.smoothedPowerW!!, 0.001)

        val switched = OutageTracker.onSnapshot(smoothed, false, BatteryState.DISCHARGING, 500, 2000L)
        assertEquals(500.0, switched.smoothedPowerW!!, 0.001)

        val idle = OutageTracker.onSnapshot(switched, false, BatteryState.IDLE, 0, 3000L)
        assertNull(idle.smoothedPowerW)
        assertNull(idle.smoothedForState)
    }
}
