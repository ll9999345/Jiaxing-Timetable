package com.xingheyuzhuan.shiguangschedule.data.sync

/** A preview is bound to the entire public baseline and private edits, not just a revision. */
data class CourseRefreshPreview(val base: CourseSyncState, val rows: List<SyncCourse>,
    val matches: Map<Int, String>, val candidates: Map<Int, List<String>>)

/** Manual full-snapshot refresh. Parser-generated IDs and names alone are never stable IDs. */
object ImportedCourseRefresh {
    private fun normalized(value: String) = value.trim().replace(Regex("\\s+"), " ")
    private fun anchor(course: SyncCourse) = normalized(course.name) to normalized(course.teacher)
    fun preview(state: CourseSyncState, imported: List<SyncCourse>): CourseRefreshPreview {
        CourseSync.validateState(state, state.userId, state.feedId)
        require(imported.size <= 1000) { "课程数量过大" }
        // Ignore all input IDs: PDF/DOM parsers generate fresh IDs on every extraction.
        val rows = imported.mapIndexed { i, c -> c.copy(id = "row-$i", weeks = c.weeks.sorted()).also(CourseSync::validate) }
        val old = state.courses + state.retired
        val matches = mutableMapOf<Int,String>()
        // Auto-match only globally unique, entirely unchanged arrangements.
        rows.forEachIndexed { i, row ->
            val exact = old.filter { it.fields() == row.fields() }
            if (exact.size == 1 && rows.count { it.fields() == row.fields() } == 1) matches[i] = exact.single().id
        }
        val remaining = old.filter { it.id !in matches.values }
        val candidates = rows.indices.filterNot { it in matches }.associateWith { i ->
            remaining.filter { anchor(it) == anchor(rows[i]) }.map { it.id }
        }.filterValues { it.isNotEmpty() }
        return CourseRefreshPreview(state, rows, matches, candidates)
    }
    /** Each candidate row requires a choice: old ID or empty string for a genuinely new row. */
    fun commit(current: CourseSyncState, preview: CourseRefreshPreview,
        choices: Map<Int,String>, newId: () -> String): CourseSyncState {
        require(current == preview.base) { "预览后课程或个人修改已变化，请重新预览" }
        require(preview == ImportedCourseRefresh.preview(current, preview.rows)) { "刷新预览已变化" }
        require(choices.keys == preview.candidates.keys) { "请逐项确认变化或重复的课程安排" }
        choices.forEach { (i,id) -> require(id.isEmpty() || id in preview.candidates.getValue(i)) { "课程匹配选项无效" } }
        val assigned = preview.matches + choices.filterValues { it.isNotEmpty() }
        require(assigned.values.distinct().size == assigned.size) { "同一原安排不能匹配两条新安排" }
        val reserved = (current.courses + current.retired).map { it.id }.toMutableSet()
        val incoming = preview.rows.mapIndexed { i,c ->
            val id = assigned[i] ?: newId().also { CourseSync.checkId(it); require(reserved.add(it)) { "新增课程标识重复" } }
            c.copy(id = id)
        }
        // Identical full snapshots do not increment a version or reopen notifications.
        if (incoming.sortedBy { it.id } == current.courses.map { it.copy(weeks=it.weeks.sorted()) }.sortedBy { it.id }) return current
        require(current.revision < Int.MAX_VALUE) { "本地刷新版本已达上限" }
        return CourseSync.apply(current, CourseSnapshot(current.feedId, current.revision + 1, incoming))
    }
}
