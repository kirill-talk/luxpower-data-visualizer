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
    fun formatMinuteMidnightEnd() {
        assertEquals("24:00", ScheduleLogic.formatMinute(1440))
        assertEquals("23:59", ScheduleLogic.formatMinute(1439))
        assertEquals("00:00", ScheduleLogic.formatMinute(0))
    }

    @Test
    fun nextSlotStartCrossesMidnight() {
        // Screenshot case: 23:56 inside a scheduled OFF slot that ends at 24:00;
        // grid is actually on, so the next scheduled OFF is tomorrow's first OFF.
        val s = snapshot(
            tomorrow = listOf(
                ScheduleSlot(0, 180, SlotStatus.OFF),
                ScheduleSlot(180, 1440, SlotStatus.ON)
            )
        )
        val nextOff = ScheduleLogic.nextSlotStart(s, 1436, SlotStatus.OFF)
        assertEquals(NextOn(1, 0), nextOff)
        assertEquals(4, ScheduleLogic.minutesUntil(1436, nextOff!!))
        // And the next ON from inside today's OFF slot is today 12:00 (720) in the default fixture.
        assertEquals(NextOn(0, 720), ScheduleLogic.nextOn(snapshot(), 400))
        assertEquals(320, ScheduleLogic.minutesUntil(400, NextOn(0, 720)))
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
