package com.luxpower.widget.domain

/**
 * Pure transition logic: given the previous persisted state and a new
 * successful snapshot, produce the next outage + EMA state.
 * Called ONLY on successful telemetry — a phone network error must
 * never be interpreted as a grid outage.
 */
object OutageTracker {

    private const val EMA_ALPHA = 0.3

    fun onSnapshot(
        prev: OutageState,
        gridOnline: Boolean,
        state: BatteryState,
        powerW: Int,
        nowEpochMs: Long
    ): OutageState {
        var lastOutage = prev.lastOutageEpochMs
        var lastRestore = prev.lastRestoreEpochMs

        when {
            prev.lastGridOnline == true && !gridOnline -> lastOutage = nowEpochMs
            prev.lastGridOnline == false && gridOnline -> lastRestore = nowEpochMs
            prev.lastGridOnline == null && !gridOnline && lastOutage == null -> lastOutage = nowEpochMs
        }

        val smoothed: Double?
        val smoothedFor: BatteryState?
        if ((state == BatteryState.CHARGING || state == BatteryState.DISCHARGING) && powerW >= 20) {
            val prevSmoothed = prev.smoothedPowerW
            smoothed = if (prevSmoothed != null && prev.smoothedForState == state) {
                (1.0 - EMA_ALPHA) * prevSmoothed + EMA_ALPHA * powerW.toDouble()
            } else {
                powerW.toDouble()
            }
            smoothedFor = state
        } else {
            smoothed = null
            smoothedFor = null
        }

        return OutageState(
            lastGridOnline = gridOnline,
            lastOutageEpochMs = lastOutage,
            lastRestoreEpochMs = lastRestore,
            smoothedPowerW = smoothed,
            smoothedForState = smoothedFor
        )
    }
}
