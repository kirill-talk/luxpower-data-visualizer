package com.luxpower.widget.data.remote

import com.luxpower.widget.domain.SlotStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScheduleParsersTest {

    @Test
    fun yasnoBlackoutParsingAndGroupOrder() {
        val json = JSONObject(
            """
            {
              "10.1": {"today": {"slots": [], "status": "ScheduleApplies"}},
              "2.1": {"today": {"slots": [], "status": "ScheduleApplies"}},
              "5.1": {
                "today": {"slots": [
                  {"start": 0, "end": 60, "type": "NotPlanned"},
                  {"start": 60, "end": 120, "type": "Definite"}
                ], "status": "ScheduleApplies"},
                "tomorrow": {"slots": [{"start": 0, "end": 1440, "type": "Possible"}]}
              }
            }
            """.trimIndent()
        )
        val snapshot = ScheduleParsers.parseYasnoBlackout(json, "5.1", 1000L)
        assertEquals(listOf("2.1", "5.1", "10.1"), snapshot.groups)
        assertEquals(SlotStatus.ON, snapshot.today[0].status)
        assertEquals(SlotStatus.OFF, snapshot.today[1].status)
        // Gap after 120 is filled with ON until midnight.
        assertEquals(SlotStatus.ON, snapshot.today.last().status)
        assertEquals(1440, snapshot.today.last().endMin)
        assertEquals(SlotStatus.MAYBE, snapshot.tomorrow?.first()?.status)
        assertFalse(snapshot.emergency.active)
    }

    private fun mirrorJson(attentionText: String): JSONObject {
        val factHours = JSONObject()
        for (h in 1..24) factHours.put(h.toString(), "yes")
        factHours.put("2", "first")   // 01:00-01:30 OFF, 01:30-02:00 ON
        factHours.put("3", "no")      // 02:00-03:00 OFF
        factHours.put("5", "maybe")   // 04:00-05:00 MAYBE

        val weekdayHours = JSONObject()
        for (h in 1..24) weekdayHours.put(h.toString(), "yes")

        val gpvToday = JSONObject().put("GPV5.1", factHours)
        val fact = JSONObject()
            .put("data", JSONObject().put("1700000000", gpvToday))
            .put("today", 1700000000)
            .put("update", "14.12.2026 15:02")

        val preset = JSONObject()
            .put("sch_names", JSONObject().put("GPV5.1", "Черга 5.1").put("GPV10.1", "Черга 10.1"))
            .put("data", JSONObject().put("GPV5.1", JSONObject().put("4", weekdayHours)))

        return JSONObject()
            .put("fact", fact)
            .put("preset", preset)
            .put("attention", JSONObject().put("text", attentionText))
    }

    @Test
    fun mirrorParsingHourCodes() {
        // todayWeekday=3 (Wed) -> tomorrow uses preset weekday 4.
        val snapshot = ScheduleParsers.parseMirror(mirrorJson(""), "5.1", 2000L, todayWeekday = 3)
        assertEquals(listOf("5.1", "10.1"), snapshot.groups)
        assertFalse(snapshot.emergency.active)

        val firstHalfOff = snapshot.today.first { it.startMin == 60 }
        assertEquals(SlotStatus.OFF, firstHalfOff.status)
        assertEquals(90, firstHalfOff.endMin)
        val secondHalfOn = snapshot.today.first { it.startMin == 90 }
        assertEquals(SlotStatus.ON, secondHalfOn.status)
        val maybe = snapshot.today.first { it.startMin == 240 }
        assertEquals(SlotStatus.MAYBE, maybe.status)

        assertEquals(24, snapshot.tomorrow?.size)
    }

    @Test
    fun mirrorEmergencyFromAttention() {
        val snapshot = ScheduleParsers.parseMirror(mirrorJson("Аварійні відключення"), "5.1", 2000L, todayWeekday = 3)
        assertTrue(snapshot.emergency.active)
        assertEquals("Аварійні відключення", snapshot.emergency.message)
    }

    @Test
    fun normalizedRoundTrip() {
        val snapshot = ScheduleParsers.parseMirror(mirrorJson(""), "5.1", 2000L, todayWeekday = 3)
        val restored = ScheduleParsers.parseNormalized(ScheduleParsers.serializeNormalized(snapshot))
        assertEquals(snapshot.group, restored?.group)
        assertEquals(snapshot.today, restored?.today)
        assertEquals(snapshot.tomorrow, restored?.tomorrow)
        assertEquals(snapshot.groups, restored?.groups)
    }
}
