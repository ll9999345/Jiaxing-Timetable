package com.xingheyuzhuan.shiguangschedule.ui.schedule

import com.xingheyuzhuan.shiguangschedule.data.db.main.Course
import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseWeek
import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseWithWeeks
import com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleModeProto
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ScheduleCourseLayoutTest {
    private val slots = listOf("08:20" to "09:05", "09:10" to "09:55",
        "10:15" to "11:00", "11:05" to "11:50", "14:20" to "15:05",
        "15:10" to "15:55", "16:15" to "17:00", "17:05" to "17:50")
        .mapIndexed { index, (start, end) -> TimeSlot(index + 1, start, end, "test") }

    private fun course(id: String, start: Int, end: Int, weeks: List<Int>, day: Int = 4,
                       name: String = id, room: String = ""): CourseWithWeeks = CourseWithWeeks(
        Course(id, "test", name, "", room, day, start, end,
            customStartTime = null, customEndTime = null, colorInt = 0),
        weeks.map { CourseWeek(id, it) }
    )

    // 合成数据复现显示故障，不声称来自同学的完整教务数据。
    @Test fun inactiveLongCourseMustNotHideThursdayAfternoonMeetingInWeekSeven() {
        val courses = listOf(
            course("other-week", 5, 8, listOf(8)),
            course("theory", 5, 6, listOf(7)),
            course("reading", 7, 8, listOf(7), name = "新闻前沿外刊选读", room = "明理2-204")
        )
        val blocks = mergeScheduleCourses(courses, slots, 7)
        assertEquals(listOf("theory", "reading"), blocks.map { it.courses.single().course.id })
        val reading = blocks.last()
        assertEquals(4, reading.day)
        assertEquals(6f, reading.startSection)
        assertEquals(8f, reading.endSection)
        assertEquals("明理2-204", reading.courses.single().course.position)
        assertFalse(reading.isVisualDemoted)
        assertEquals(setOf("other-week", "reading"), reading.clusterCourses.map { it.course.id }.toSet())
    }

    @Test fun changingWeekUsesItsOwnMeetingsAndClassroomsWithoutMovingOtherDays() {
        val courses = listOf(
            course("tuesday-reading", 7, 8, listOf(6, 8), 2, "新闻前沿外刊选读", "明理7-403"),
            course("thursday-reading", 7, 8, listOf(5, 7), 4, "新闻前沿外刊选读", "明理2-204"),
            course("theory", 5, 6, listOf(7)),
            course("other-week", 5, 8, listOf(8))
        )
        val week7 = mergeScheduleCourses(courses, slots, 7)
        assertEquals(setOf("theory", "thursday-reading"), week7.filterNot { it.isVisualDemoted }
            .map { it.courses.single().course.id }.toSet())
        assertTrue(week7.single { it.day == 2 }.isVisualDemoted)
        val week8 = mergeScheduleCourses(courses, slots, 8)
        assertEquals(setOf("tuesday-reading", "other-week"), week8.filterNot { it.isVisualDemoted }
            .map { it.courses.single().course.id }.toSet())
        assertEquals("明理7-403", week8.single { it.day == 2 }.courses.single().course.position)
        assertEquals(mergeScheduleCourses(courses, slots, 7).sortedBy { it.day },
            mergeScheduleCourses(courses.reversed(), slots, 7).sortedBy { it.day })
    }

    @Test fun genuineOverlapRetainsAllDetailsButDoesNotSwallowLaterNonOverlappingCourse() {
        val courses = listOf(course("first", 1, 2, listOf(7)),
            course("overlap", 2, 3, listOf(7)), course("later", 3, 4, listOf(7)))
        val blocks = mergeScheduleCourses(courses, slots, 7)
        assertEquals(listOf("first", "later"), blocks.map { it.courses.single().course.id })
        assertEquals(setOf("first", "overlap"), blocks[0].clusterCourses.map { it.course.id }.toSet())
        assertEquals(setOf("overlap", "later"), blocks[1].clusterCourses.map { it.course.id }.toSet())
    }

    @Test fun identicalTimesStayOneFullWidthCardWithBothArrangementsAvailable() {
        val courses = listOf(course("other-week", 1, 2, listOf(8)),
            course("current", 1, 2, listOf(7)))
        val block = mergeScheduleCourses(courses, slots, 7).single()
        assertEquals("current", block.courses.single().course.id)
        assertEquals(0f, block.startSection)
        assertEquals(2f, block.endSection)
        assertEquals(2, block.clusterCourses.size)
        assertFalse(block.isVisualDemoted)
    }

    @Test fun inactiveCoursesInFreeSlotsRemainDimmedAndDistinct() {
        val courses = listOf(course("first", 1, 2, listOf(8)),
            course("second", 3, 4, listOf(8)), course("other-day", 1, 2, listOf(8), 5))
        val blocks = mergeScheduleCourses(courses, slots, 7)
        assertEquals(3, blocks.size)
        assertTrue(blocks.all { it.isVisualDemoted && it.clusterCourses.size == 1 })
        assertEquals(emptyList(), mergeScheduleCourses(emptyList(), slots, 7))
    }

    @Test fun customTimesIn24HourModeDoNotNeedSectionSlotsOrHideLaterMeetings() {
        fun custom(id: String, start: String, end: String, weeks: List<Int>): CourseWithWeeks {
            val item = course(id, 1, 1, weeks)
            return item.copy(course = item.course.copy(startSection = null, endSection = null,
                isCustomTime = true, customStartTime = start, customEndTime = end))
        }
        val blocks = mergeScheduleCourses(listOf(custom("other-week", "14:00", "18:00", listOf(8)),
            custom("first", "14:00", "16:00", listOf(7)),
            custom("later", "16:00", "18:00", listOf(7))), emptyList(), 7, ScheduleModeProto.TIME_24H_MODE)
        assertEquals(listOf("first", "later"), blocks.map { it.courses.single().course.id })
        assertEquals(listOf(14f to 16f, 16f to 18f), blocks.map { it.startSection to it.endSection })
        assertTrue(blocks.all { it.needsProportionalRendering && !it.isVisualDemoted })
    }
}
