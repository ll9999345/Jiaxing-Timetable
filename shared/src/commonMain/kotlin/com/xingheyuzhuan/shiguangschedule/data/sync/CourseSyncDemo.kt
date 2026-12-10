package com.xingheyuzhuan.shiguangschedule.data.sync

/** Hard-coded synthetic records only. No school credentials or real students. */
class CourseSyncDemoRemote(var revision: Int = 1, var connected: Boolean = true) : CourseSyncRemote {
    override suspend fun fetch(userId: String, feedId: String): CourseSnapshot {
        check(connected) { "模拟断网：继续使用本地缓存" }
        require(userId in setOf("demo-alice", "demo-bob") && feedId == FEED) { "无权访问示例订阅" }
        return snapshot(revision)
    }
    companion object {
        const val FEED = "demo-2026"
        fun snapshot(revision: Int): CourseSnapshot {
            require(revision in 1..3)
            val first = SyncCourse("lesson-001", "合成数学", "示例教师", if (revision == 1) "示例A101" else if (revision == 2) "示例B202" else "示例C303", 1, 1, 2, listOf(1,2,3,4))
            val second = SyncCourse(if (revision == 1) "lesson-002" else "lesson-003", if (revision == 1) "合成物理" else "合成英语", "示例教师", "示例A102", 3, 3, 4, listOf(1,2,3,4))
            return CourseSnapshot(FEED, revision, listOf(first, second))
        }
    }
}
