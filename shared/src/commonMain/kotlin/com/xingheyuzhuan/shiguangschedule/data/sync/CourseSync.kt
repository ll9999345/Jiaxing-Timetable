package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlinx.serialization.Serializable

/** A stable id denotes one teaching arrangement, never a mutable name/room/time hash. */
@Serializable data class SyncCourse(
    val id: String, val name: String, val teacher: String = "", val position: String = "",
    val day: Int, val startSection: Int, val endSection: Int, val weeks: List<Int>
) {
    fun fields(): Map<String, String> = mapOf("name" to name, "teacher" to teacher,
        "position" to position, "day" to "$day", "startSection" to "$startSection",
        "endSection" to "$endSection", "weeks" to weeks.sorted().joinToString(","))
}
@Serializable data class CourseSnapshot(val feedId: String, val revision: Int,
    val courses: List<SyncCourse>, val schemaVersion: Int = 1)
@Serializable data class PersonalOverlay(val values: Map<String,String> = emptyMap(),
    val baseValues: Map<String,String> = emptyMap(), val hidden: Boolean = false,
    val deletionAcknowledged: Boolean = false)
@Serializable data class CourseChange(val revision: Int, val courseId: String,
    val kind: String, val fields: List<String> = emptyList())
@Serializable data class CourseSyncState(val userId: String, val feedId: String,
    val revision: Int = 0, val courses: List<SyncCourse> = emptyList(),
    val retired: List<SyncCourse> = emptyList(), val overlays: Map<String,PersonalOverlay> = emptyMap(),
    val changes: List<CourseChange> = emptyList(), val unread: Boolean = false,
    val schemaVersion: Int = 1)
data class CourseConflict(val courseId: String, val field: String, val base: String?,
    val personal: String?, val remote: String?)
data class EffectiveSyncCourse(val course: SyncCourse, val remark: String,
    val retired: Boolean, val personal: Boolean)

object CourseSync {
    private val ids = Regex("[A-Za-z0-9_-]{1,100}")
    private val reserved = setOf("__proto__", "constructor", "prototype")
    private val publicFields = setOf("name", "teacher", "position", "day", "startSection", "endSection", "weeks")
    private val timingFields = setOf("day", "startSection", "endSection", "weeks")
    fun checkId(value: String) { require(ids.matches(value) && value !in reserved) { "无效的同步标识" } }
    fun validate(course: SyncCourse) {
        checkId(course.id)
        require(course.name.isNotBlank() && course.name.length <= 200)
        require(course.teacher.length <= 200 && course.position.length <= 200)
        require(course.day in 1..7 && course.startSection in 1..40 && course.endSection in course.startSection..40)
        require(course.weeks.isNotEmpty() && course.weeks.size <= 60 && course.weeks.all { it in 1..60 })
        require(course.weeks.distinct().size == course.weeks.size)
    }
    private fun canonical(courses: List<SyncCourse>) = courses.map { it.copy(weeks = it.weeks.sorted()) }.sortedBy { it.id }
    fun validateState(state: CourseSyncState, userId: String, feedId: String) {
        checkId(userId); checkId(feedId)
        require(state.userId == userId && state.feedId == feedId && state.schemaVersion == 1) { "缓存身份或格式不匹配" }
        require(state.revision >= 0 && state.courses.size <= 1000 && state.retired.size <= 1000)
        (state.courses + state.retired).forEach(::validate)
        require((state.courses + state.retired).map { it.id }.distinct().size == state.courses.size + state.retired.size)
        state.overlays.forEach { (id, overlay) ->
            checkId(id); require((state.courses + state.retired).any { it.id == id })
            require(overlay.values.keys.all { it in publicFields || it == "remark" })
            require(overlay.values.values.all { it.length <= 300 })
            effective(state, id) // validates combined personal fields, too
        }
    }
    fun apply(state: CourseSyncState, snapshot: CourseSnapshot): CourseSyncState {
        validateState(state, state.userId, state.feedId)
        require(snapshot.schemaVersion == 1 && snapshot.feedId == state.feedId) { "订阅或协议不匹配" }
        require(snapshot.revision > 0 && snapshot.courses.size <= 1000)
        snapshot.courses.forEach(::validate)
        require(snapshot.courses.map { it.id }.distinct().size == snapshot.courses.size) { "公共课程标识重复" }
        val incoming = canonical(snapshot.courses)
        require(snapshot.revision >= state.revision) { "服务器版本落后，保留本地缓存" }
        if (snapshot.revision == state.revision) {
            require(incoming == canonical(state.courses)) { "同一版本内容改变，拒绝覆盖" }
            return state
        }
        val before = state.courses.associateBy { it.id }; val after = incoming.associateBy { it.id }
        val changes = (before.keys + after.keys).sorted().mapNotNull { id ->
            when {
                id !in before -> CourseChange(snapshot.revision, id, "added")
                id !in after -> CourseChange(snapshot.revision, id, "removed")
                else -> {
                    val a = before.getValue(id).fields(); val b = after.getValue(id).fields()
                    val fields = publicFields.filter { a[it] != b[it] }.sorted()
                    if (fields.isEmpty()) null else CourseChange(snapshot.revision, id, "updated", fields)
                }
            }
        }
        val retired = (state.retired + state.courses).associateBy { it.id }.values
            .filter { it.id !in after && it.id in state.overlays }.sortedBy { it.id }
        // Personal overrides may no longer form a valid interval after a public timing change.
        // Keep their old effective course rather than accepting an invalid mixed interval.
        val overlays = state.overlays.mapValues { (id, value) -> if (id in after) value.copy(deletionAcknowledged = false) else value }
        val result = state.copy(revision = snapshot.revision, courses = incoming, retired = retired, overlays = overlays,
            changes = (state.changes + changes).takeLast(200), unread = state.unread || changes.isNotEmpty())
        return result
    }
    private fun raw(state: CourseSyncState, id: String) =
        (state.courses + state.retired).firstOrNull { it.id == id } ?: error("课程不存在")
    private fun isValid(course: SyncCourse) = runCatching { validate(course) }.isSuccess
    private fun applyValues(course: SyncCourse, values: Map<String,String>): SyncCourse = course.copy(
        name = values["name"] ?: course.name, teacher = values["teacher"] ?: course.teacher,
        position = values["position"] ?: course.position, day = values["day"]?.toInt() ?: course.day,
        startSection = values["startSection"]?.toInt() ?: course.startSection,
        endSection = values["endSection"]?.toInt() ?: course.endSection,
        weeks = values["weeks"]?.split(",")?.map { it.toInt() } ?: course.weeks)
    fun conflicts(state: CourseSyncState): List<CourseConflict> = state.overlays.flatMap { (id, overlay) ->
        val course = state.courses.firstOrNull { it.id == id }
        if (course == null) {
            if (overlay.deletionAcknowledged) emptyList() else listOf(CourseConflict(id, "__deleted__", "present", "保留个人版本", null))
        } else {
            val fields = course.fields()
            val conflicts = overlay.values.filter { (key, value) -> key in publicFields &&
                fields[key] != overlay.baseValues[key] && fields[key] != value }
                .map { (key, value) -> CourseConflict(id, key, overlay.baseValues[key], value, fields[key]) }
            val intervalValid = runCatching { validate(applyValues(course, overlay.values)) }.isSuccess
            if (intervalValid) conflicts else conflicts + CourseConflict(id, "__invalid__", null, "个人时间与公共更新冲突", null)
        }
    }
    fun effective(state: CourseSyncState, id: String): EffectiveSyncCourse {
        val course = raw(state, id); val overlay = state.overlays[id]
        val mixed = applyValues(course, overlay?.values.orEmpty())
        // Invalid merged schedules are never silently shown as valid public courses. The timing
        // baseline captured at edit time is tried first; when that baseline is incomplete (a field
        // was adopted from the public update in an earlier round) the personal timing is dropped
        // for display instead. Displaying must never throw: an unreadable state would make the
        // whole local cache fail validation and lose every unrelated personal note.
        val baseline = overlay?.let {
            applyValues(mixed, (it.baseValues + it.values).filterKeys { key -> key in timingFields })
        }
        val publicTiming = overlay?.let { applyValues(course, it.values - timingFields) }
        val effective = listOfNotNull(mixed, baseline, publicTiming).firstOrNull(::isValid) ?: course
        return EffectiveSyncCourse(effective, overlay?.values?.get("remark").orEmpty(),
            state.courses.none { it.id == id }, overlay != null)
    }
    fun visible(state: CourseSyncState) = (state.courses + state.retired)
        .filter { state.overlays[it.id]?.hidden != true }.map { effective(state, it.id) }
    fun edit(state: CourseSyncState, id: String, patch: Map<String,String>): CourseSyncState {
        require(patch.keys.all { it in publicFields || it == "remark" } && patch.values.all { it.length <= 300 })
        val course = raw(state, id); val previous = state.overlays[id] ?: PersonalOverlay()
        val values = previous.values.toMutableMap()
        val bases = (previous.baseValues.ifEmpty { course.fields() }).toMutableMap()
        // Keep the timing baseline complete so a later mixed interval can still be rolled back
        // to the arrangement that was valid when the personal edit was made.
        timingFields.forEach { field -> bases.getOrPut(field) { course.fields().getValue(field) } }
        patch.forEach { (field, value) ->
            val base = course.fields()[field] ?: ""
            if (value == base) { values.remove(field); bases[field] = base }
            else { values[field] = value; bases[field] = base }
        }
        validate(applyValues(course, values))
        val next = previous.copy(values = values, baseValues = bases)
        return state.copy(overlays = if (values.isEmpty() && !next.hidden && !next.deletionAcknowledged) state.overlays - id else state.overlays + (id to next))
    }
    fun hide(state: CourseSyncState, id: String, hidden: Boolean): CourseSyncState {
        raw(state, id)
        val next = (state.overlays[id] ?: PersonalOverlay()).copy(hidden = hidden)
        return state.copy(overlays = if (next.values.isEmpty() && !hidden && !next.deletionAcknowledged) state.overlays - id else state.overlays + (id to next))
    }
    fun resolve(state: CourseSyncState, id: String, field: String, keepPersonal: Boolean): CourseSyncState {
        val overlay = state.overlays[id] ?: error("没有个人修改")
        require(conflicts(state).any { it.courseId == id && it.field == field }) { "冲突已变化，请刷新" }
        if (field == "__deleted__") {
            return if (keepPersonal) state.copy(overlays = state.overlays + (id to overlay.copy(deletionAcknowledged = true)))
            else state.copy(overlays = state.overlays - id, retired = state.retired.filterNot { it.id == id })
        }
        if (field == "__invalid__") {
            if (!keepPersonal) return state.copy(overlays = state.overlays + (id to overlay.copy(values = overlay.values - timingFields)))
            val timing = effective(state, id).course.fields().filterKeys { it in timingFields }
            // The personal interval may be impossible against the current public timing. Dropping it
            // keeps the note and the cache readable instead of failing the whole resolution.
            return runCatching { edit(state, id, timing) }.getOrElse {
                state.copy(overlays = state.overlays + (id to overlay.copy(values = overlay.values - timingFields)))
            }
        }
        val value = raw(state, id).fields().getValue(field)
        return if (keepPersonal) state.copy(overlays = state.overlays + (id to overlay.copy(baseValues = overlay.baseValues + (field to value))))
        else state.copy(overlays = state.overlays + (id to overlay.copy(values = overlay.values - field)))
    }
    fun acknowledge(state: CourseSyncState) = state.copy(unread = false)
}
