package com.xingheyuzhuan.shiguangschedule.ui.schedule

import com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleModeProto
import kotlinx.datetime.LocalTime

/** position 为从课表顶部算起的行数，课间落在相邻节次的边界。 */
internal data class ScheduleTimeMarker(val position: Float, val activeRowIndex: Int = -1)

internal fun scheduleTimeMarker(
    time: LocalTime?, slots: List<TimeSlot>, mode: ScheduleModeProto
): ScheduleTimeMarker? {
    if (time == null) return null
    val seconds = time.toSecondOfDay()
    if (mode == ScheduleModeProto.TIME_24H_MODE) {
        return ScheduleTimeMarker(seconds / 3600f, time.hour)
    }
    val ranges = slots.mapIndexedNotNull { index, slot ->
        val start = runCatching { LocalTime.parse(slot.startTime).toSecondOfDay() }.getOrNull()
        val end = runCatching { LocalTime.parse(slot.endTime).toSecondOfDay() }.getOrNull()
        if (start == null || end == null || end <= start) null else Triple(index, start, end)
    }
    // 用户自定义作息可能重叠，按时间轴原有顺序选择第一节正在进行的课。
    ranges.firstOrNull { seconds >= it.second && seconds < it.third }?.let { (index, start, end) ->
        return ScheduleTimeMarker(index + (seconds - start).toFloat() / (end - start), index)
    }
    if (ranges.isEmpty() || seconds < ranges.minOf { it.second } || seconds >= ranges.maxOf { it.third }) return null
    val next = ranges.filter { it.second > seconds }.minByOrNull { it.second } ?: return null
    return ScheduleTimeMarker(next.first.toFloat())
}
