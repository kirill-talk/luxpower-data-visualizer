package com.luxpower.widget.domain

enum class SlotStatus { ON, OFF, MAYBE }

data class ScheduleSlot(
    val startMin: Int,
    val endMin: Int,
    val status: SlotStatus
)

data class EmergencyInfo(
    val active: Boolean = false,
    val message: String? = null,
    val sinceEpochMs: Long? = null
)

data class ScheduleSnapshot(
    val group: String,
    val groups: List<String>,
    val updatedAtEpochMs: Long?,
    val fetchedAtEpochMs: Long,
    val today: List<ScheduleSlot>,
    val tomorrow: List<ScheduleSlot>?,
    val emergency: EmergencyInfo,
    val source: String
)

data class NextOn(val dayOffset: Int, val minuteOfDay: Int)

data class NextChange(val minutesUntil: Int, val statusAfter: SlotStatus)
