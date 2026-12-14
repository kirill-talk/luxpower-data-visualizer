package com.luxpower.widget.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleLogicTest {

    private fun snapshot(
        emergency: EmergencyInfo = EmergencyInfo(),
        tomorrow: List<ScheduleSlot>? = listOf(ScheduleSlot(0, 360, SlotStatus.OFF), ScheduleSlot(360, 1440, SlotStatus.ON))
    ) = ScheduleSnapshot(
        group = "5.1",
        groups = listOf("5.1"),
        updatedAtEpochMs = 1L,
        fetchedAtEpochMs = 1L,
        today = listOf(
            ScheduleSlot(0, 360, SlotStatus.ON),
            ScheduleSlot(360, 720, SlotStatus.OFF),
            ScheduleSlot(720, 1440, SlotStatus.ON)
        ),
        tomorrow = tomorrow,
        emergency = emergency,
        source = "test"
    )

    @Test
    fun statusAt() {
        val s = snapshot()
        assertEquals(SlotStatus.ON, ScheduleLogic.statusAt(s.today, 100))
        assertEquals(SlotStatus.OFF, ScheduleLogic.statusAt(s.today, 400))
        assertEquals(SlotStatus.ON, ScheduleLogic.statusAt(s.today, 800))
    }

    @Test
    fun nextOnTodayAndTomorrow() {
        val s = snapshot()
        assertEquals(NextOn(0, 720), ScheduleLogic.nextOn(s, 400))
        assertEquals(NextOn(1, 360), ScheduleLogic.nextOn(s, 1300))
    }

    @Test
    fun emergencyDisablesScheduleLogic() {
        val s = snapshot(emergency = EmergencyInfo(active = true, message = "test"))
        assertNull(ScheduleLogic.nextOn(s, 400))
        assertNull(ScheduleLogic.nextChange(s, 400))
    }

    @Test
    fun nextChangeCountdown() {
        val s = snapshot()
        val change = ScheduleLogic.nextChange(s, 100)
        assertEquals(260, change?.minutesUntil)
        assertEquals(SlotStatus.OFF, change?.statusAfter)
    }

    @Test
    fun mergedContiguousSlots() {
        val merged = ScheduleLogic.merged(
            listOf(
                ScheduleSlot(0, 60, SlotStatus.ON),
                ScheduleSlot(60, 120, SlotStatus.ON),
                ScheduleSlot(120, 180, SlotStatus.OFF)
            )
        )
        assertEquals(2, merged.size)
        assertEquals(120, merged[0].endMin)
        assertTrue(merged[1].status == SlotStatus.OFF)
    }
}
