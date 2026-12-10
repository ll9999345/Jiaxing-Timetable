package com.xingheyuzhuan.shiguangschedule.ui.schedule

import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseWithWeeks
import com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleModeProto
import kotlinx.datetime.LocalTime

/**
 * 规范化课程坐标的中间对象
 */
private data class NormalizedCourse(
    val raw: CourseWithWeeks,
    val start: Float,
    val end: Float
)

/**
 * 核心统一时间换算器：将任意 [LocalTime] 转化为网格上的 Float 纵坐标
 * @return 距离网格最顶部的浮点偏置量（1.0f 代表第 1 个格子的顶部起点）
 */
private fun timeToGridScale(
    time: LocalTime,
    timeSlots: List<TimeSlot>,
    mode: ScheduleModeProto
): Float {
    return when (mode) {
        ScheduleModeProto.TIME_24H_MODE -> {
            val currentMinutes = time.hour * 60 + time.minute
            val hourOffset = currentMinutes.toFloat() / 60f
            1.0f + hourOffset
        }
        ScheduleModeProto.SECTION_MODE -> {
            if (timeSlots.isEmpty()) return 1.0f
            val sortedSlots = timeSlots.sortedBy { it.number }

            val firstSlotStart = LocalTime.parse(sortedSlots.first().startTime)
            val lastSlotEnd = LocalTime.parse(sortedSlots.last().endTime)

            if (time <= firstSlotStart) return 1.0f
            if (time >= lastSlotEnd) return (sortedSlots.size + 1).toFloat()

            val currentSlot = sortedSlots.find {
                val s = LocalTime.parse(it.startTime)
                val e = LocalTime.parse(it.endTime)
                time in s..e
            }

            if (currentSlot != null) {
                val sTime = LocalTime.parse(currentSlot.startTime)
                val eTime = LocalTime.parse(currentSlot.endTime)
                val duration = (eTime.toSecondOfDay() - sTime.toSecondOfDay()) / 60
                val safeDuration = if (duration <= 0) 1 else duration
                val elapsedMinutes = (time.toSecondOfDay() - sTime.toSecondOfDay()) / 60
                return currentSlot.number.toFloat() + (elapsedMinutes.toFloat() / safeDuration)
            }

            val nextSlot = sortedSlots.find { LocalTime.parse(it.startTime) > time }
            nextSlot?.number?.toFloat() ?: (sortedSlots.size + 1).toFloat()
        }
    }
}

internal fun mergeScheduleCourses(
    courses: List<CourseWithWeeks>,
    timeSlots: List<TimeSlot>,
    currentWeek: Int,
    mode: ScheduleModeProto = ScheduleModeProto.SECTION_MODE
): List<MergedCourseBlock> {
    if (timeSlots.isEmpty() && mode == ScheduleModeProto.SECTION_MODE) return emptyList()

    val maxSection = if (mode == ScheduleModeProto.TIME_24H_MODE) 24f else timeSlots.size.toFloat()
    val limit = maxSection + 1.0f
    val minSafeHeight = if (mode == ScheduleModeProto.TIME_24H_MODE) 0.0f else 0.3f

    val normalizedList = courses.mapNotNull { cw ->
        try {
            val c = cw.course

            val (sTime, eTime) = if (c.isCustomTime) {
                LocalTime.parse(c.customStartTime ?: return@mapNotNull null) to
                        LocalTime.parse(c.customEndTime ?: return@mapNotNull null)
            } else {
                val startSlot = timeSlots.find { it.number == c.startSection } ?: return@mapNotNull null
                val endSlot = timeSlots.find { it.number == c.endSection } ?: return@mapNotNull null
                LocalTime.parse(startSlot.startTime) to LocalTime.parse(endSlot.endTime)
            }

            val s = timeToGridScale(sTime, timeSlots, mode)
            val e = timeToGridScale(eTime, timeSlots, mode)

            var finalStart = s
            var finalEnd = e
            if (finalStart >= limit) {
                finalEnd = limit
                finalStart = limit - minSafeHeight
            } else if (finalEnd <= 1.0f) {
                finalStart = 1.0f
                finalEnd = 1.0f + minSafeHeight
            }

            if (finalEnd - finalStart < minSafeHeight) {
                if (finalEnd + minSafeHeight <= limit) {
                    finalEnd = finalStart + minSafeHeight
                } else {
                    finalStart = finalEnd - minSafeHeight
                }
            }

            NormalizedCourse(cw, finalStart.coerceIn(1.0f, limit - 0.1f), finalEnd.coerceIn(1.0f + 0.1f, limit))
        } catch (e: Exception) { null }
    }

    val result = mutableListOf<MergedCourseBlock>()

    normalizedList.groupBy { it.raw.course.day }.forEach { (day, dailyCourses) ->
        if (dailyCourses.isEmpty()) return@forEach

        fun overlaps(left: NormalizedCourse, right: NormalizedCourse): Boolean =
            left.start < right.end - 0.01f && left.end > right.start + 0.01f

        val chronological = compareBy<NormalizedCourse> { it.start }
            .thenByDescending { it.end - it.start }
            .thenBy { it.raw.course.id }
        val sorted = dailyCourses.sortedWith(chronological)
        val candidates = dailyCourses.sortedWith(
            compareByDescending<NormalizedCourse> { item ->
                item.raw.weeks.any { it.weekNumber == currentWeek }
            }.then(chronological)
        )
        val visible = mutableListOf<NormalizedCourse>()
        // 优先放置本周课程，再放置空闲位置的非本周课程。
        // 不能把间接相连的时间段全部压成一张卡：一门非本周5–8节长课
        // 会把本周5–6节与7–8节连接起来，导致后者虽已入库却无法显示。
        for (item in candidates) {
            if (visible.none { overlaps(it, item) }) visible.add(item)
        }

        for (displayItem in visible.sortedWith(chronological)) {
            // 真正重叠的安排保留在三角提示和详情中；只收集直接重叠的课程，
            // 不把其他时间的本周课当成这张卡片的冲突项。
            val sortedClusterCourses = sorted.filter { overlaps(it, displayItem) }.map { it.raw }
            val displayCourse = displayItem.raw
            val isCurrentWeekActive = displayCourse.weeks.any { it.weekNumber == currentWeek }

            result.add(
                MergedCourseBlock(
                    day = day,
                    startSection = (displayItem.start - 1f).coerceIn(0f, maxSection),
                    endSection = (displayItem.end - 1f).coerceIn(0f, maxSection),
                    courses = listOf(displayCourse),
                    needsProportionalRendering = (mode == ScheduleModeProto.TIME_24H_MODE) || displayCourse.course.isCustomTime,
                    isVisualDemoted = !isCurrentWeekActive,
                    nonActiveRanges = listOf(0f to 1f),
                    clusterCourses = sortedClusterCourses
                )
            )
        }
    }
    return result
}
