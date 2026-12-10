package com.xingheyuzhuan.shiguangschedule.ui.schedule

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleModeProto
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.scheduleHighlightColors
import kotlinx.datetime.LocalTime
import kotlin.test.*

class ScheduleTimeMarkerTest {
    private val mode = ScheduleModeProto.SECTION_MODE
    private val slots = listOf(TimeSlot(1, "08:00", "08:40", "test"),
        TimeSlot(2, "08:45", "09:25", "test"), TimeSlot(3, "13:30", "14:10", "test"))

    @Test fun actualTimeAdvancesWithinTheClassInsteadOfOnlyHighlightingItsNumber() {
        assertEquals(ScheduleTimeMarker(0f, 0), scheduleTimeMarker(LocalTime(8, 0), slots, mode))
        assertEquals(ScheduleTimeMarker(0.5f, 0), scheduleTimeMarker(LocalTime(8, 20), slots, mode))
        assertEquals(ScheduleTimeMarker(1.5f, 1), scheduleTimeMarker(LocalTime(9, 5), slots, mode))
    }

    @Test fun breakAndLunchShowTheBoundaryWithoutHighlightingAClass() {
        assertEquals(ScheduleTimeMarker(1f), scheduleTimeMarker(LocalTime(8, 40), slots, mode))
        assertEquals(ScheduleTimeMarker(1f), scheduleTimeMarker(LocalTime(8, 44), slots, mode))
        assertEquals(ScheduleTimeMarker(2f), scheduleTimeMarker(LocalTime(12, 0), slots, mode))
        assertEquals(ScheduleTimeMarker(2f, 2), scheduleTimeMarker(LocalTime(13, 30), slots, mode))
    }

    @Test fun otherWeeksAndTimesOutsideTheGridDoNotShowAnIncorrectCurrentClass() {
        assertNull(scheduleTimeMarker(null, slots, mode))
        assertNull(scheduleTimeMarker(LocalTime(7, 59), slots, mode))
        assertNull(scheduleTimeMarker(LocalTime(14, 10), slots, mode))
        assertNull(scheduleTimeMarker(LocalTime(22, 53), emptyList(), mode))
    }

    @Test fun overlappingCustomSchoolHoursKeepTheSameTimeAxisRowOrder() {
        val overlapping = listOf(TimeSlot(14, "21:45", "22:25", "test"),
            TimeSlot(15, "21:55", "22:35", "test"))
        assertEquals(ScheduleTimeMarker(0.5f, 0), scheduleTimeMarker(LocalTime(22, 5), overlapping, mode))
        assertEquals(ScheduleTimeMarker(1.75f, 1), scheduleTimeMarker(LocalTime(22, 25), overlapping, mode))
    }

    @Test fun twentyFourHourModeWorksAtMidnightWithoutSectionHours() {
        val hours = ScheduleModeProto.TIME_24H_MODE
        assertEquals(ScheduleTimeMarker(0f, 0), scheduleTimeMarker(LocalTime(0, 0), emptyList(), hours))
        assertEquals(ScheduleTimeMarker(13.5f, 13), scheduleTimeMarker(LocalTime(13, 30), emptyList(), hours))
        assertNull(scheduleTimeMarker(null, emptyList(), hours))
    }

    @Test fun malformedSlotIsSkippedWithoutShiftingFollowingRows() {
        val broken = listOf(slots.first().copy(startTime = "invalid"), slots[1])
        assertEquals(ScheduleTimeMarker(1.5f, 1), scheduleTimeMarker(LocalTime(9, 5), broken, mode))
    }

    @Test fun clockAndTodayDateTextHaveStrongContrastInBothThemes() {
        fun contrast(a: Color, b: Color): Float {
            val high = maxOf(a.luminance(), b.luminance())
            val low = minOf(a.luminance(), b.luminance())
            return (high + 0.05f) / (low + 0.05f)
        }
        for (surface in listOf(Color.White, Color(0xFF101318))) {
            val colors = scheduleHighlightColors(surface)
            assertTrue(contrast(colors.date, colors.onDate) >= 4.5f)
            assertTrue(contrast(colors.accent, colors.onAccent) >= 4.5f)
            assertTrue(contrast(colors.accent, surface) >= 4.5f)
        }
    }
}
