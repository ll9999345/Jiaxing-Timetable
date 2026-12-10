package com.xingheyuzhuan.shiguangschedule.data.repository

import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.ImportCourseJsonModel

/** 在任何删除/写入之前拒绝无法显示的网页数据。地点和教师可暂未安排，不应丢课。 */
internal fun validateWebImport(courses: List<ImportCourseJsonModel>, availableSections: Set<Int>) {
    require(courses.isNotEmpty()) { "没有识别到课程，原课表已保留。请进入课表查询页面后重试。" }
    courses.forEach { course ->
        require(course.name.isNotBlank()) { "网页课程名称缺失，原课表已保留" }
        require(course.day in 1..7) { "${course.name}的星期无效，原课表已保留" }
        require(course.weeks.isNotEmpty() && course.weeks.all { it in 1..60 }) {
            "${course.name}的上课周次缺失或无效，原课表已保留"
        }
        if (!course.isCustomTime) {
            val start = course.startSection
            val end = course.endSection
            require(start != null && end != null && start > 0 && end >= start) {
                "${course.name}的节次无法识别，原课表已保留。请切换教务网页的表格视图后重试。"
            }
            require((start..end).all { it in availableSections }) {
                "${course.name}需要第${start}–${end}节，请先在目标课表的作息设置中补齐节次。原课表已保留。"
            }
        }
    }
}
