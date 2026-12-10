package com.xingheyuzhuan.shiguangschedule

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/** Stable teaching semantics; transport metadata and server row order are not timetable changes. */
internal object CampusSchedulePolicy {
    fun hash(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    fun term(data: JSONObject): String {
        val term = data.getJSONObject("term")
        return if (term.optString("xnm").isNotBlank() && term.optString("xqm").isNotBlank())
            JSONArray().put(term.getString("xnm")).put(term.getString("xqm")).toString()
        else term.getString("label").trim()
    }
    fun row(name: String, teacher: String, location: String, day: Int, start: Int, end: Int, weeks: List<Int>): String {
        require(name.isNotBlank() && day in 1..7 && start in 1..30 && end in start..30)
        require(weeks.isNotEmpty() && weeks.all { it in 1..60 }) { "学校课程周次不完整，保留原课表" }
        return JSONArray().put(name.trim()).put(teacher.trim()).put(location.trim()).put(day).put(start).put(end)
            .put(JSONArray(weeks.distinct().sorted())).toString()
    }
    fun rows(data: JSONObject): List<String> {
        val courses = data.getJSONArray("courses")
        return (0 until courses.length()).map { i ->
            val c = courses.getJSONObject(i); val periods = c.getJSONArray("periods"); val weeks = c.getJSONArray("weeks")
            row(c.getString("name"), c.optString("teacher"), c.optString("location"), c.getInt("weekday"),
                periods.getInt(0), periods.getInt(1), (0 until weeks.length()).map { weeks.getInt(it) })
        }.sorted()
    }
    fun signature(data: JSONObject): String = hash(JSONArray().put(term(data)).put(JSONArray(rows(data))).toString())
    fun legacySignature(data: JSONObject): String = hash(data.getJSONArray("courses").toString() + data.getJSONObject("term").toString())
    fun canImportResult(courseCount: Int, explicit: Boolean): Boolean = courseCount > 0 || explicit
    fun mayAutomaticallyApply(sameTerm: Boolean, managedIsCurrent: Boolean, baselineMatches: Boolean, sameOwner: Boolean, calendarKnown: Boolean): Boolean =
        sameTerm && managedIsCurrent && baselineMatches && sameOwner && calendarKnown
}
