package com.luxpower.widget.domain

object ScheduleLogic {

    fun statusAt(slots: List<ScheduleSlot>, minuteOfDay: Int): SlotStatus {
        if (slots.isEmpty()) return SlotStatus.ON
        return slots.firstOrNull { minuteOfDay >= it.startMin && minuteOfDay < it.endMin }?.status
            ?: SlotStatus.ON
    }

    /** Next ON start strictly after [minuteOfDay], crossing into tomorrow when needed. */
    fun nextOn(schedule: ScheduleSnapshot, minuteOfDay: Int): NextOn? =
        nextSlotStart(schedule, minuteOfDay, SlotStatus.ON)

    /**
     * First slot with [status] starting strictly after [minuteOfDay] (today, then
     * tomorrow). Used for countdowns to the next scheduled OFF/ON regardless of
     * whether the actual grid state currently matches the schedule.
     */
    fun nextSlotStart(schedule: ScheduleSnapshot, minuteOfDay: Int, status: SlotStatus): NextOn? {
        if (schedule.emergency.active) return null
        val todaySlot = schedule.today
            .filter { it.status == status && it.startMin > minuteOfDay }
            .minByOrNull { it.startMin }
        if (todaySlot != null) return NextOn(0, todaySlot.startMin)

        val tomorrowSlot = schedule.tomorrow
            ?.filter { it.status == status }
            ?.minByOrNull { it.startMin }
        if (tomorrowSlot != null) return NextOn(1, tomorrowSlot.startMin)

        return null
    }

    /** Minutes from [minuteOfDay] until a [NextOn] point (same or next day). */
    fun minutesUntil(fromMinute: Int, target: NextOn): Int =
        if (target.dayOffset == 0) {
            target.minuteOfDay - fromMinute
        } else {
            (1440 - fromMinute) + target.minuteOfDay
        }

    /** Time until the status at [minuteOfDay] changes (today only, then tomorrow start). */
    fun nextChange(schedule: ScheduleSnapshot, minuteOfDay: Int): NextChange? {
        if (schedule.emergency.active) return null
        val current = statusAt(schedule.today, minuteOfDay)
        val next = schedule.today
            .filter { it.startMin > minuteOfDay && it.status != current }
            .minByOrNull { it.startMin }
        if (next != null) return NextChange(next.startMin - minuteOfDay, next.status)

        val tomorrowFirst = schedule.tomorrow?.minByOrNull { it.startMin }
        if (tomorrowFirst != null) {
            return NextChange((1440 - minuteOfDay) + tomorrowFirst.startMin, tomorrowFirst.status)
        }
        return null
    }

    /** Merge contiguous slots with the same status, assuming sorted non-overlapping input. */
    fun merged(slots: List<ScheduleSlot>): List<ScheduleSlot> {
        if (slots.isEmpty()) return emptyList()
        val sorted = slots.sortedBy { it.startMin }
        val result = mutableListOf<ScheduleSlot>()
        var current = sorted.first()
        for (slot in sorted.drop(1)) {
            if (slot.status == current.status && slot.startMin == current.endMin) {
                current = current.copy(endMin = slot.endMin)
            } else {
                result.add(current)
                current = slot
            }
        }
        result.add(current)
        return result
    }

    fun formatMinute(minuteOfDay: Int): String {
        if (minuteOfDay >= 1440) return "24:00"
        val h = (minuteOfDay / 60).coerceIn(0, 23)
        val m = minuteOfDay % 60
        return "%02d:%02d".format(h, m)
    }

    fun formatNextOn(next: NextOn): String {
        val time = formatMinute(next.minuteOfDay)
        return if (next.dayOffset == 0) "~$time" else "завтра ~$time" // укр. «завтра»
    }
}
