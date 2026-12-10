package com.xingheyuzhuan.shiguangschedule.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room3.Room
import androidx.sqlite.driver.AndroidSQLiteDriver
import com.xingheyuzhuan.shiguangschedule.data.db.main.*
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.ImportCourseJsonModel
import com.xingheyuzhuan.shiguangschedule.data.model.CourseImportExport.TimeSlotJsonModel
import com.xingheyuzhuan.shiguangschedule.data.model.schedule_style.ScheduleGridStyleProto
import com.xingheyuzhuan.shiguangschedule.ui.schedule.mergeScheduleCourses
import kotlinx.datetime.LocalDate
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [28])
class WebImportIntegrationTest {
    private class MemoryStore<T>(initial: T) : DataStore<T> {
        override val data = MutableStateFlow(initial)
        override suspend fun updateData(transform: suspend (t: T) -> T): T = transform(data.value).also { data.value = it }
    }

    private fun database(): MainAppDatabase = Room.databaseBuilder<MainAppDatabase>(
        context = RuntimeEnvironment.getApplication(),
        name = Files.createTempDirectory("jiaxing-import-test-").resolve("test.db").toString(),
        factory = { MainAppDatabaseConstructor.initialize() }
    ).setDriver(AndroidSQLiteDriver()).build()

    @Test fun importingIntoAnotherTableSelectsItAndRejectsEmptyOrBrokenImport() = runBlocking {
        val db = database()
        try {
            db.courseTableDao().insert(CourseTable("old", "原课表", 1))
            db.courseTableDao().insert(CourseTable("target", "导入目标", 2))
            db.timeSlotDao().insertAll((1..14).map { TimeSlot(it, "08:00", "08:40", "target") })
            val settings = AppSettingsRepository(MemoryStore(emptyPreferences()), db.courseTableDao(), db.courseTableConfigDao())
            settings.selectCourseTable("old")
            val config = CourseTableConfig("target", showWeekends = true, semesterStartDate = "2026-09-07")
            settings.insertOrUpdateCourseConfig(config)
            val repo = CourseConversionRepository(db.courseDao(), db.courseWeekDao(), db.timeSlotDao(), settings,
                StyleSettingsRepository(MemoryStore(ScheduleGridStyleProto())))
            val course = ImportCourseJsonModel(name = "晚课", teacher = "", position = "", day = 4,
                startSection = 11, endSection = 12, weeks = listOf(6, 7, 7))
            repo.importCoursesFromList("target", listOf(course))
            assertEquals("target", settings.getAppSettingsOnce().currentCourseTableId)
            assertEquals(config, settings.getCourseConfigOnce("target"))
            val saved = db.courseDao().getCoursesWithWeeksByTableId("target").first()
            assertEquals(1, saved.size)
            assertEquals(listOf(6, 7), saved.single().weeks.map { it.weekNumber }.sorted())
            assertEquals(1, db.courseDao().getCoursesWithWeeksByTableAndWeek("target", 6).first().size)
            assertEquals(0, db.courseDao().getCoursesWithWeeksByTableAndWeek("target", 2).first().size)
            settings.selectCourseTable("old")
            for (payload in listOf(emptyList(), listOf(course.copy(startSection = null)), listOf(course.copy(weeks = emptyList())))) {
                assertFailsWith<IllegalArgumentException> { repo.importCoursesFromList("target", payload) }
                assertEquals(saved, db.courseDao().getCoursesWithWeeksByTableId("target").first())
                assertEquals("old", settings.getAppSettingsOnce().currentCourseTableId)
            }
        } finally { db.close() }
    }

    @Test fun failedWeekInsertionRollsBackCourseDeletionAndInsertion() = runBlocking {
        val db = database()
        try {
            db.courseTableDao().insert(CourseTable("table", "课表", 1))
            val original = Course("original", "table", "已有课程", "", "", 1, 1, 2,
                customStartTime = null, customEndTime = null, colorInt = 0)
            db.courseDao().replaceImportedCourses("table", listOf(original), listOf(CourseWeek("original", 1)))
            val before = db.courseDao().getCoursesWithWeeksByTableId("table").first()
            assertFails {
                db.courseDao().replaceImportedCourses("table", listOf(original.copy(id = "new")),
                    listOf(CourseWeek("new", 2), CourseWeek("new", 2)))
            }
            assertEquals(before, db.courseDao().getCoursesWithWeeksByTableId("table").first())
        } finally { db.close() }
    }

    @Test fun schoolImportReplacesOnlyBundledDefaultHoursAndKeepsEachMeeting() = runBlocking {
        val db = database()
        try {
            db.courseTableDao().insert(CourseTable("xmut", "厦理工", 1))
            val defaults = defaultTimeSlots.map { it.copy(courseTableId = "xmut", alias = if (it.number == 1) "第一节" else null) }
            db.timeSlotDao().insertAll(defaults)
            val settings = AppSettingsRepository(MemoryStore(emptyPreferences()), db.courseTableDao(), db.courseTableConfigDao())
            val config = CourseTableConfig("xmut", showWeekends = true, semesterStartDate = "2026-09-07")
            settings.insertOrUpdateCourseConfig(config)
            val repo = CourseConversionRepository(db.courseDao(), db.courseWeekDao(), db.timeSlotDao(), settings,
                StyleSettingsRepository(MemoryStore(ScheduleGridStyleProto())))
            val early = ImportCourseJsonModel(name = "新媒体产品项目管理", teacher = "教师甲", position = "明理2-301", day = 2,
                startSection = 1, endSection = 4, weeks = listOf(2, 4, 6))
            val week5 = early.copy(teacher = "教师乙", position = "明理9-208", startSection = 3, endSection = 4, weeks = listOf(1, 3, 5))
            val school = listOf(TimeSlotJsonModel(1,"08:20","09:05"), TimeSlotJsonModel(2,"09:10","09:55"),
                TimeSlotJsonModel(3,"10:15","11:00"), TimeSlotJsonModel(4,"11:05","11:50"))
            repo.importCoursesFromList("xmut", listOf(early, week5), school)
            assertEquals(config, settings.getCourseConfigOnce("xmut"))
            assertEquals("08:20", db.timeSlotDao().getTimeSlot(1,"xmut")!!.startTime)
            assertEquals("第一节", db.timeSlotDao().getTimeSlot(1,"xmut")!!.alias)
            assertEquals(4, db.timeSlotDao().getTimeSlotsByCourseTableId("xmut").first().size)
            assertEquals(2, db.courseDao().getCoursesWithWeeksByTableId("xmut").first().size)
            assertEquals("明理9-208", db.courseDao().getCoursesWithWeeksByTableAndWeek("xmut",5).first().single().course.position)
            val before = db.courseDao().getCoursesWithWeeksByTableId("xmut").first()
            val slotsBefore = db.timeSlotDao().getTimeSlotsByCourseTableId("xmut").first()
            assertFails { repo.importCoursesFromList("xmut", listOf(week5), listOf(school[0].copy(startTime="25:00"))) }
            assertEquals(before, db.courseDao().getCoursesWithWeeksByTableId("xmut").first())
            assertEquals(slotsBefore, db.timeSlotDao().getTimeSlotsByCourseTableId("xmut").first())
        } finally { db.close() }
    }

    @Test fun importedWeekSevenMeetingsSurviveDatabaseExportAndLayout() = runBlocking {
        val db = database()
        try {
            db.courseTableDao().insert(CourseTable("layout", "课表", 1))
            val settings = AppSettingsRepository(MemoryStore(emptyPreferences()), db.courseTableDao(), db.courseTableConfigDao())
            settings.insertOrUpdateCourseConfig(CourseTableConfig("layout", semesterStartDate = "2026-09-07"))
            val repo = CourseConversionRepository(db.courseDao(), db.courseWeekDao(), db.timeSlotDao(), settings,
                StyleSettingsRepository(MemoryStore(ScheduleGridStyleProto())))
            val school = listOf("08:20" to "09:05", "09:10" to "09:55", "10:15" to "11:00", "11:05" to "11:50",
                "14:20" to "15:05", "15:10" to "15:55", "16:15" to "17:00", "17:05" to "17:50")
                .mapIndexed { index, (start, end) -> TimeSlotJsonModel(index + 1, start, end) }
            val reading = ImportCourseJsonModel(name = "新闻前沿外刊选读", teacher = "", position = "明理2-204",
                day = 4, startSection = 7, endSection = 8, weeks = listOf(5, 7, 9))
            // 合成一条跨越两门本周课的其他周安排，验证存储到显示的完整路径。
            val imported = listOf(reading, reading.copy(day = 2, position = "明理7-403", weeks = listOf(6, 8, 10)),
                reading.copy(name = "理论课", position = "", startSection = 5, endSection = 6),
                reading.copy(name = "其他周长课", position = "", startSection = 5, endSection = 8, weeks = listOf(8)))
            repo.importCoursesFromList("layout", imported, school)
            val exported = repo.exportCourseTableToJson("layout")!!
            assertEquals(4, exported.courses.size)
            assertEquals(setOf(2, 4), exported.courses.filter { it.name == reading.name }.map { it.day }.toSet())
            val week = settings.getWeekIndexAtDate(LocalDate(2026, 10, 19), "2026-09-07", 1)!!
            assertEquals(7, week)
            val stored = db.courseDao().getCoursesWithWeeksByTableId("layout").first()
            val slots = db.timeSlotDao().getTimeSlotsByCourseTableId("layout").first()
            val blocks = mergeScheduleCourses(stored, slots, week)
            val active = blocks.filterNot { it.isVisualDemoted }
            assertEquals(2, active.size)
            val shownReading = active.single { it.courses.single().course.name == reading.name }
            assertEquals(4, shownReading.day)
            assertEquals(6f, shownReading.startSection)
            assertEquals(8f, shownReading.endSection)
            assertEquals("明理2-204", shownReading.courses.single().course.position)
            assertEquals(exported, repo.exportCourseTableToJson("layout"))
        } finally { db.close() }
    }

    @Test fun schoolImportPreservesCustomHours() = runBlocking {
        val db = database()
        try {
            db.courseTableDao().insert(CourseTable("custom", "自定义", 1))
            val custom = listOf(TimeSlot(1,"09:00","09:45","custom","自定"))
            db.timeSlotDao().insertAll(custom)
            val settings = AppSettingsRepository(MemoryStore(emptyPreferences()),db.courseTableDao(),db.courseTableConfigDao())
            val repo = CourseConversionRepository(db.courseDao(),db.courseWeekDao(),db.timeSlotDao(),settings,
                StyleSettingsRepository(MemoryStore(ScheduleGridStyleProto())))
            repo.importCoursesFromList("custom",listOf(ImportCourseJsonModel(name="单节课",teacher="",position="",day=1,
                startSection=1,endSection=1,weeks=listOf(5))),listOf(TimeSlotJsonModel(1,"08:20","09:05")))
            assertEquals(custom,db.timeSlotDao().getTimeSlotsByCourseTableId("custom").first())
        } finally { db.close() }
    }

    @Test fun failedSchoolSlotInsertionRollsBackCoursesWeeksAndSlotsTogether() = runBlocking {
        val db = database()
        try {
            db.courseTableDao().insert(CourseTable("atomic", "原课表", 1))
            val original = Course("old","atomic","旧课程","","",1,1,1,customStartTime=null,customEndTime=null,colorInt=0)
            val slots = listOf(TimeSlot(1,"08:00","08:40","atomic"))
            db.courseDao().replaceImportedCourses("atomic",listOf(original),listOf(CourseWeek("old",1)),slots)
            val before=db.courseDao().getCoursesWithWeeksByTableId("atomic").first()
            assertFails {
                val duplicate=TimeSlot(1,"08:20","09:05","atomic")
                db.courseDao().replaceImportedCourses("atomic",listOf(original.copy(id="new")),listOf(CourseWeek("new",5)),listOf(duplicate,duplicate))
            }
            assertEquals(before,db.courseDao().getCoursesWithWeeksByTableId("atomic").first())
            assertEquals(slots,db.timeSlotDao().getTimeSlotsByCourseTableId("atomic").first())
        } finally { db.close() }
    }
}
