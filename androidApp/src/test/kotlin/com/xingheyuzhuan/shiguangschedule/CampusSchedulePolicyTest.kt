package com.xingheyuzhuan.shiguangschedule

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class CampusSchedulePolicyTest {
    private fun course(name: String = "生理学", room: String = "医101", weeks: List<Int> = listOf(1,3,5)): JSONObject = JSONObject()
        .put("name",name).put("teacher","王老师").put("location",room).put("weekday",1).put("periods",JSONArray(listOf(1,2))).put("weeks",JSONArray(weeks))
    private fun data(vararg courses: JSONObject): JSONObject = JSONObject().put("courses",JSONArray(courses.toList()))
        .put("term",JSONObject().put("xnm","2026").put("xqm","3").put("label","2026-2027 学年 第一学期"))
    @Test fun metadataAndReturnOrderAreNotSchoolChanges() {
        val first = data(course(),course("解剖学"))
        val second = data(course("解剖学").put("code","new-id").put("credit",2),course(weeks=listOf(5,1,3)).put("updated_at",123))
        assertEquals(CampusSchedulePolicy.signature(first),CampusSchedulePolicy.signature(second))
    }
    @Test fun changedRoomWeekAndTermAreRealUpdates() {
        val first = data(course())
        assertNotEquals(CampusSchedulePolicy.signature(first),CampusSchedulePolicy.signature(data(course(room="医202"))))
        assertNotEquals(CampusSchedulePolicy.signature(first),CampusSchedulePolicy.signature(data(course(weeks=listOf(1,3,7)))))
        val newTerm = data(course());newTerm.getJSONObject("term").put("xqm","12")
        assertNotEquals(CampusSchedulePolicy.signature(first),CampusSchedulePolicy.signature(newTerm))
    }
    @Test fun duplicateRowsRemainSignificant() {
        assertNotEquals(CampusSchedulePolicy.signature(data(course())),CampusSchedulePolicy.signature(data(course(),course())))
    }
    @Test fun personalEditsOrSwitchingTablesAlwaysRequireReview() {
        assertTrue(CampusSchedulePolicy.mayAutomaticallyApply(true,true,true,true,true))
        assertFalse(CampusSchedulePolicy.mayAutomaticallyApply(true,true,false,true,true))
        assertFalse(CampusSchedulePolicy.mayAutomaticallyApply(true,false,true,true,true))
    }
    @Test fun newTermUnknownCalendarAndDifferentAccountNeverAutomaticallyApply() {
        assertFalse(CampusSchedulePolicy.mayAutomaticallyApply(false,true,true,true,true))
        assertFalse(CampusSchedulePolicy.mayAutomaticallyApply(true,true,true,false,true))
        assertFalse(CampusSchedulePolicy.mayAutomaticallyApply(true,true,true,true,false))
    }
    @Test fun emptySchoolResponseNeedsExplicitReview() {
        assertFalse(CampusSchedulePolicy.canImportResult(0,false))
        assertTrue(CampusSchedulePolicy.canImportResult(0,true))
        assertTrue(CampusSchedulePolicy.canImportResult(28,false))
    }
    @Test(expected=IllegalArgumentException::class) fun emptyWeeksNeverBecomeEveryWeek() {
        CampusSchedulePolicy.signature(data(course(weeks=emptyList())))
    }
    @Test(expected=IllegalArgumentException::class) fun invalidPeriodNeverImports() {
        CampusSchedulePolicy.signature(data(course().put("periods",JSONArray(listOf(5,2)))))
    }
}
