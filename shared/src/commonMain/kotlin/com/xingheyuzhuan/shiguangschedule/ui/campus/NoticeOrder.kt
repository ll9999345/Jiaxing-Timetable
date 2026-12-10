package com.xingheyuzhuan.shiguangschedule.ui.campus

import kotlinx.datetime.LocalDate

// Campus feeds use Beijing local time. A missing clock stays less precise than midnight.
private val stamp = Regex("""^(\d{4})[-./年](\d{1,2})[-./月](\d{1,2})日?(?:[T\s]+(\d{1,2}):(\d{2})(?::(\d{2}))?)?""")
private fun publication(raw: String): Long {
    val v = stamp.find(raw.trim())?.groupValues ?: return Long.MIN_VALUE
    val day = runCatching { LocalDate(v[1].toInt(), v[2].toInt(), v[3].toInt()).toEpochDays() }
        .getOrNull() ?: return Long.MIN_VALUE
    val h = v[4].toIntOrNull()
    val m = v[5].toIntOrNull() ?: 0
    val s = v[6].toIntOrNull() ?: 0
    val clock = if (h != null && h in 0..23 && m in 0..59 && s in 0..59) h*3600 + m*60 + s else -1
    return day * 86401L + clock
}

// Stable ties retain the site's order. Source priority belongs only to the picker.
fun chronologicalNotices(rows: List<CampusNotice>) =
    rows.map { publication(it.date) to it }.sortedByDescending { it.first }.map { it.second }

data class NoticeSection(val day: String, val rows: List<CampusNotice>)

private fun noticeDay(raw: String): String {
    val parts = stamp.find(raw.trim())?.groupValues ?: return raw.ifBlank { "日期待核对" }
    return parts[1] + " 年 " + parts[2].toInt() + " 月 " + parts[3].toInt() + " 日"
}

fun noticeTime(raw: String): String {
    val parts = stamp.find(raw.trim())?.groupValues ?: return ""
    return parts.drop(4).filter { it.isNotEmpty() }.joinToString(":")
}

// Group adjacent entries only. An unparseable date must never reorder the feed.
fun noticeSections(rows: List<CampusNotice>): List<NoticeSection> = buildList {
    var group = mutableListOf<CampusNotice>()
    var day = ""
    for (row in rows) {
        val current = noticeDay(row.date)
        if (current != day) {
            group = mutableListOf()
            day = current
            add(NoticeSection(day, group))
        }
        group.add(row)
    }
}

// Keep even empty and temporarily unreachable feeds available before the first sync.
fun noticeSourceOptions(state: CampusState): List<String> =
    (state.prioritySources + state.configuredSources + state.noticeSources.map { it.name } +
        state.notices.map { it.source }).map(String::trim).filter(String::isNotEmpty).distinct()
