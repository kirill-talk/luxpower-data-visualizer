package com.luxpower.widget.data.remote

import com.luxpower.widget.domain.EmergencyInfo
import com.luxpower.widget.domain.ScheduleSlot
import com.luxpower.widget.domain.ScheduleSnapshot
import com.luxpower.widget.domain.SlotStatus
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

object ScheduleParsers {

    /** Numeric-aware group order: 1.1, 1.2, 2.1, ..., 10.1, 18.1 */
    val groupComparator = Comparator<String> { a, b ->
        val pa = a.split('.').map { it.toIntOrNull() ?: Int.MAX_VALUE }
        val pb = b.split('.').map { it.toIntOrNull() ?: Int.MAX_VALUE }
        var result = 0
        val size = maxOf(pa.size, pb.size)
        var i = 0
        while (i < size && result == 0) {
            result = (pa.getOrElse(i) { Int.MAX_VALUE }).compareTo(pb.getOrElse(i) { Int.MAX_VALUE })
            i++
        }
        if (result == 0) a.compareTo(b) else result
    }

    fun sortedGroups(groups: Collection<String>): List<String> = groups.sortedWith(groupComparator)

    // ---------- YASNO blackout-service ----------
    // GET /api/blackout-service/public/shutdowns/regions/{regionId}/dsos/{dsoId}/planned-outages
    // { "5.1": { "today": {"slots":[{"start":0,"end":390,"type":"NotPlanned"}], "date":..., "status":"ScheduleApplies"},
    //            "tomorrow": {...} }, ... }

    fun parseYasnoBlackout(root: JSONObject, group: String, fetchedAtEpochMs: Long): ScheduleSnapshot {
        val groups = sortedGroups(root.keys().asSequence().toList())
        val selected = if (group.isNotBlank() && root.has(group)) group else groups.firstOrNull().orEmpty()
        val entry = root.optJSONObject(selected) ?: JSONObject()

        val todayObj = entry.optJSONObject("today")
        val tomorrowObj = entry.optJSONObject("tomorrow")

        val status = todayObj?.optString("status").orEmpty()
        val emergencyActive = status.contains("mergency", ignoreCase = true) ||
            (status.isNotBlank() && !status.equals("ScheduleApplies", ignoreCase = true) && yasnoSlots(todayObj).isEmpty())

        return ScheduleSnapshot(
            group = selected,
            groups = groups,
            updatedAtEpochMs = fetchedAtEpochMs,
            fetchedAtEpochMs = fetchedAtEpochMs,
            today = fillGaps(yasnoSlots(todayObj)),
            tomorrow = tomorrowObj?.let { fillGaps(yasnoSlots(it)) },
            emergency = if (emergencyActive) {
                EmergencyInfo(active = true, message = status.ifBlank { null }, sinceEpochMs = fetchedAtEpochMs)
            } else {
                EmergencyInfo()
            },
            source = "yasno"
        )
    }

    private fun yasnoSlots(dayObj: JSONObject?): List<ScheduleSlot> {
        val arr = dayObj?.optJSONArray("slots") ?: return emptyList()
        val result = mutableListOf<ScheduleSlot>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONObject(i) ?: continue
            val start = item.optInt("start", -1)
            val end = item.optInt("end", -1)
            if (start < 0 || end <= start) continue
            val type = item.optString("type", "")
            val status = when {
                type.contains("Definite", ignoreCase = true) -> SlotStatus.OFF
                type.contains("Possible", ignoreCase = true) || type.contains("Probable", ignoreCase = true) -> SlotStatus.MAYBE
                else -> SlotStatus.ON
            }
            result.add(ScheduleSlot(start.coerceIn(0, 1440), end.coerceIn(0, 1440), status))
        }
        return result
    }

    /** Build full-day coverage by filling gaps with ON. */
    fun fillGaps(slots: List<ScheduleSlot>): List<ScheduleSlot> {
        if (slots.isEmpty()) return emptyList()
        val sorted = slots.sortedBy { it.startMin }
        val result = mutableListOf<ScheduleSlot>()
        var cursor = 0
        for (slot in sorted) {
            if (slot.startMin > cursor) {
                result.add(ScheduleSlot(cursor, minOf(slot.startMin, 1440), SlotStatus.ON))
            }
            val clipped = slot.copy(
                startMin = maxOf(slot.startMin, cursor).coerceIn(0, 1440),
                endMin = slot.endMin.coerceIn(0, 1440)
            )
            if (clipped.endMin > clipped.startMin) result.add(clipped)
            cursor = maxOf(cursor, clipped.endMin)
            if (cursor >= 1440) break
        }
        if (cursor < 1440) result.add(ScheduleSlot(cursor, 1440, SlotStatus.ON))
        return result
    }

    // ---------- GitHub mirror (outage-data-ua schema) ----------
    // { "fact": {"data": {"<todayEpoch>": {"GPV5.1": {"1":"yes",...,"24":"no"}}}, "update":"14.12.2026 15:02", "today":...},
    //   "preset": {"sch_names": {"GPV5.1":"Черга 5.1",...}, "data": {"GPV5.1": {"1":{weekday slots},...}}},
    //   "attention": {"text": "..."} }

    fun parseMirror(
        root: JSONObject,
        groupShort: String,
        fetchedAtEpochMs: Long,
        todayWeekday: Int // 1=Monday .. 7=Sunday
    ): ScheduleSnapshot {
        val schNames = root.optJSONObject("preset")?.optJSONObject("sch_names")
        val groups = mutableListOf<String>()
        if (schNames != null) {
            val keys = schNames.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                groups.add(key.removePrefix("GPV"))
            }
        }

        val gpv = toGpvKey(groupShort)
        val fact = root.optJSONObject("fact")
        val factData = fact?.optJSONObject("data")
        val todayKey = fact?.opt("today")?.toString()
        val todayHours = (todayKey?.let { factData?.optJSONObject(it) } ?: factData?.optJSONObject(factData.keys().next()))
            ?.optJSONObject(gpv)

        if (groups.isEmpty()) {
            factData?.optJSONObject(todayKey ?: "")?.let { day ->
                val keys = day.keys()
                while (keys.hasNext()) groups.add(keys.next().removePrefix("GPV"))
            }
        }

        val selectedShort = when {
            groupShort.isNotBlank() && groups.contains(groupShort.trim()) -> groupShort.trim()
            groupShort.isNotBlank() && groups.contains(groupShort.trim().removePrefix("GPV")) -> groupShort.trim().removePrefix("GPV")
            else -> sortedGroups(groups).firstOrNull().orEmpty()
        }
        val selectedGpv = toGpvKey(selectedShort)

        val presetData = root.optJSONObject("preset")?.optJSONObject("data")?.optJSONObject(selectedGpv)
        val tomorrowWeekday = (todayWeekday % 7) + 1

        val todaySlots = hourMapToSlots(todayHours)
            ?.takeIf { it.isNotEmpty() }
            ?: hourMapToSlots(presetData?.optJSONObject(todayWeekday.toString()))
            ?: emptyList()

        val tomorrowSlots = hourMapToSlots(presetData?.optJSONObject(tomorrowWeekday.toString()))

        val attentionText = root.optJSONObject("attention")?.optString("text").orEmpty().trim()

        return ScheduleSnapshot(
            group = selectedShort,
            groups = sortedGroups(groups),
            updatedAtEpochMs = parseMirrorUpdate(fact?.optString("update").orEmpty()) ?: fetchedAtEpochMs,
            fetchedAtEpochMs = fetchedAtEpochMs,
            today = todaySlots,
            tomorrow = tomorrowSlots,
            emergency = if (attentionText.isNotBlank()) {
                EmergencyInfo(active = true, message = attentionText, sinceEpochMs = fetchedAtEpochMs)
            } else {
                EmergencyInfo()
            },
            source = "mirror"
        )
    }

    fun toGpvKey(groupShort: String): String {
        val g = groupShort.trim()
        return if (g.startsWith("GPV")) g else "GPV$g"
    }

    private fun hourMapToSlots(hours: JSONObject?): List<ScheduleSlot>? {
        if (hours == null) return null
        val result = mutableListOf<ScheduleSlot>()
        for (hour in 1..24) {
            val code = hours.optString(hour.toString(), "yes").trim().lowercase(Locale.US)
            val start = (hour - 1) * 60
            val mid = start + 30
            val end = start + 60
            when (code) {
                "no" -> result.add(ScheduleSlot(start, end, SlotStatus.OFF))
                "first" -> {
                    result.add(ScheduleSlot(start, mid, SlotStatus.OFF))
                    result.add(ScheduleSlot(mid, end, SlotStatus.ON))
                }
                "second" -> {
                    result.add(ScheduleSlot(start, mid, SlotStatus.ON))
                    result.add(ScheduleSlot(mid, end, SlotStatus.OFF))
                }
                "maybe" -> result.add(ScheduleSlot(start, end, SlotStatus.MAYBE))
                "mfirst" -> {
                    result.add(ScheduleSlot(start, mid, SlotStatus.MAYBE))
                    result.add(ScheduleSlot(mid, end, SlotStatus.ON))
                }
                "msecond" -> {
                    result.add(ScheduleSlot(start, mid, SlotStatus.ON))
                    result.add(ScheduleSlot(mid, end, SlotStatus.MAYBE))
                }
                else -> result.add(ScheduleSlot(start, end, SlotStatus.ON)) // "yes" and unknown
            }
        }
        return result
    }

    private fun parseMirrorUpdate(raw: String): Long? {
        if (raw.isBlank()) return null
        val formats = listOf("dd.MM.yyyy HH:mm", "dd.MM.yyyy HH:mm:ss")
        for (pattern in formats) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US)
                fmt.timeZone = TimeZone.getTimeZone("Europe/Kyiv")
                return fmt.parse(raw.trim())?.time
            } catch (_: Exception) {
            }
        }
        return null
    }

    // ---------- normalized cache serialization ----------

    fun serializeNormalized(snapshot: ScheduleSnapshot): String {
        val root = JSONObject()
        root.put("group", snapshot.group)
        root.put("groups", JSONArray(snapshot.groups))
        root.put("updatedAt", snapshot.updatedAtEpochMs ?: JSONObject.NULL)
        root.put("fetchedAt", snapshot.fetchedAtEpochMs)
        root.put("source", snapshot.source)
        val emergency = JSONObject()
        emergency.put("active", snapshot.emergency.active)
        emergency.put("message", snapshot.emergency.message ?: JSONObject.NULL)
        emergency.put("since", snapshot.emergency.sinceEpochMs ?: JSONObject.NULL)
        root.put("emergency", emergency)
        root.put("today", slotsToJson(snapshot.today))
        root.put("tomorrow", snapshot.tomorrow?.let { slotsToJson(it) } ?: JSONObject.NULL)
        return root.toString()
    }

    fun parseNormalized(jsonText: String): ScheduleSnapshot? {
        return try {
            val root = JSONObject(jsonText)
            val emergencyObj = root.optJSONObject("emergency")
            ScheduleSnapshot(
                group = root.optString("group", ""),
                groups = jsonStringList(root.optJSONArray("groups")),
                updatedAtEpochMs = if (root.isNull("updatedAt")) null else root.optLong("updatedAt"),
                fetchedAtEpochMs = root.optLong("fetchedAt", 0L),
                today = jsonToSlots(root.optJSONArray("today")),
                tomorrow = if (root.isNull("tomorrow")) null else jsonToSlots(root.optJSONArray("tomorrow")),
                emergency = EmergencyInfo(
                    active = emergencyObj?.optBoolean("active", false) ?: false,
                    message = emergencyObj?.let { if (it.isNull("message")) null else it.optString("message").ifBlank { null } },
                    sinceEpochMs = emergencyObj?.let { if (it.isNull("since")) null else it.optLong("since") }
                ),
                source = root.optString("source", "cache")
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun slotsToJson(slots: List<ScheduleSlot>): JSONArray {
        val arr = JSONArray()
        for (slot in slots) {
            arr.put(JSONArray().put(slot.startMin).put(slot.endMin).put(slot.status.name))
        }
        return arr
    }

    private fun jsonToSlots(arr: JSONArray?): List<ScheduleSlot> {
        if (arr == null) return emptyList()
        val result = mutableListOf<ScheduleSlot>()
        for (i in 0 until arr.length()) {
            val item = arr.optJSONArray(i) ?: continue
            val status = try {
                SlotStatus.valueOf(item.optString(2, "ON"))
            } catch (_: Exception) {
                SlotStatus.ON
            }
            result.add(ScheduleSlot(item.optInt(0, 0), item.optInt(1, 0), status))
        }
        return result
    }

    private fun jsonStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map { arr.optString(it) }
    }
}
