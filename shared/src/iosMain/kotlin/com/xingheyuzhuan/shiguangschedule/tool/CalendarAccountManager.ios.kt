package com.xingheyuzhuan.shiguangschedule.tool

import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseWithWeeks
import com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot
import kotlinx.datetime.LocalDate

/**
 * iOS 当前先保持与系统日历同步入口兼容。
 *
 * iOS 的 EventKit 授权和重复事件写入需要在原生 App 生命周期中处理，
 * 等 Xcode 工程可以在真实设备上运行后再接入，避免把“未同步”伪装成“已同步”。
 */
actual object CalendarAccountManager {
    actual suspend fun syncCurrentTableToSystemCalendar(
        courses: List<CourseWithWeeks>,
        timeSlots: List<TimeSlot>,
        semesterStartDate: LocalDate,
        semesterTotalWeeks: Int,
        firstDayOfWeekInt: Int,
        alarmMinutes: Int?,
        skippedDates: Set<String>?
    ): Boolean = false
}
