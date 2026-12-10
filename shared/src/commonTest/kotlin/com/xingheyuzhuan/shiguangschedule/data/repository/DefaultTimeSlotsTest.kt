package com.xingheyuzhuan.shiguangschedule.data.repository

import kotlin.test.*

class DefaultTimeSlotsTest {
    @Test fun matchesSeptember28Screenshots() {
        val expected = listOf("08:00-08:40", "08:45-09:25", "09:45-10:25", "10:30-11:10",
            "11:15-11:55", "13:30-14:10", "14:15-14:55", "15:15-15:55", "16:00-16:40",
            "16:45-17:25", "18:30-19:10", "19:15-19:55", "20:00-20:40", "21:45-22:25",
            "21:55-22:35", "22:05-22:45", "22:15-22:55", "22:25-23:05", "22:35-23:15")
        assertEquals(expected, defaultTimeSlots.map { "${it.startTime}-${it.endTime}" })
        assertEquals((1..19).toList(), defaultTimeSlots.map { it.number })
    }

    @Test fun onlyAppendMissingDefaultSlotsAndNeverReplaceCustomTimes() {
        val old = defaultTimeSlots.take(14).map { it.copy(courseTableId = "user", alias = "自定义别名") }
        val added = defaultTimeSlotUpgrade(old)!!
        assertEquals((15..19).toList(), added.map { it.number })
        assertTrue(added.all { it.courseTableId == "user" })
        assertNull(defaultTimeSlotUpgrade(old + added))
        assertNull(defaultTimeSlotUpgrade(old.map { if (it.number == 1) it.copy(startTime = "08:05") else it }))
        assertNull(defaultTimeSlotUpgrade(emptyList()))
    }
}
