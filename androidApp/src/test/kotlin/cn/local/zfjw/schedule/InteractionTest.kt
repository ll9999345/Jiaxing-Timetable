package cn.local.zfjw.schedule

import com.xingheyuzhuan.shiguangschedule.ui.campus.*
import com.xingheyuzhuan.shiguangschedule.ui.schedule.components.snapSlot
import org.junit.Assert.*
import org.junit.Test

class InteractionTest {
    @Test fun slotHasHysteresisAndCanSkipMultipleSteps() {
        assertEquals(0, snapSlot(0.53f, 0))
        assertEquals(1, snapSlot(0.61f, 0))
        assertEquals(1, snapSlot(0.47f, 1))
        assertEquals(0, snapSlot(0.4f, 1))
        assertEquals(-3, snapSlot(-2.8f, 0))
    }
    @Test fun onlyKnownEndTimeRetiresExam() {
        assertFalse(endedToday("2026-12-10 9:00-10:30",629))
        assertTrue(endedToday("2026-12-10 9:00-10:30",630))
        assertFalse(endedToday("2026-12-10 9:00",1400))
        assertFalse(endedToday("另行通知",1400))
    }
    @Test fun noticeSearchAcceptsSpacedTermsAcrossFields() {
        assertTrue(CampusQuery("  医学　aI  ").matches("AI竞赛", "医学院"))
        assertFalse(CampusQuery("医学 教务").matches("AI竞赛", "医学院"))
    }

    @Test fun mixedWidthInputAndCasesMatchAcrossFields() {
        assertTrue(CampusQuery(" ＡＩ　２０２６ ").matches("Ai 竞赛", "2026-12"))
        assertTrue(CampusQuery("3016").matches("３０１６"))
    }

    @Test fun evenEmptyAndUnavailableSourcesAreReachableBeforeAndAfterSync() {
        val configured = listOf("经济学院", "教务处", "外国语学院", "经济学院")
        val initial = CampusState(configuredSources = configured)
        assertEquals(priorityNoticeSources + listOf("经济学院", "外国语学院"), noticeSourceOptions(initial))
        val offline = initial.copy(noticeSources = listOf(CampusNoticeSource("学院甲","error",0,"超时")),
            notices = listOf(CampusNotice("n","通知","旧来源","2026-01-01","")))
        assertEquals(noticeSourceOptions(initial) + listOf("学院甲", "旧来源"), noticeSourceOptions(offline))
    }

    @Test fun dateSectionsKeepActualTimeAndDoNotPinPrioritySchoolsAboveNewerNews() {
        val rows = listOf(
            CampusNotice("a","甲","医学院","2026/12/9",""),
            CampusNotice("b","乙","经济学院","2026-12-10 08:20:03",""),
            CampusNotice("c","丙","外国语学院","2026年12月10日 9:00",""),
            CampusNotice("d","丁","教务处","",""))
        val sections = noticeSections(chronologicalNotices(rows))
        assertEquals(listOf(2,1,1),sections.map { it.rows.size })
        assertEquals(listOf("c","b","a","d"),sections.flatMap { it.rows }.map { it.id })
        assertEquals("08:20:03",noticeTime(rows[1].date))
        assertEquals("",noticeTime(rows[0].date))
        assertEquals("日期待核对",sections.last().day)
    }
    @Test fun highlightsUseOriginalOffsetsEvenWithEmojiAndWideDigits() {
        val text="📚ＡＩ 2026 ai"
        assertEquals(listOf("ＡＩ","ai","2026"),CampusQuery("ai ２０２６").ranges(text).map { text.substring(it) })
        assertTrue(CampusQuery("　 ").ranges(text).isEmpty())
    }
    @Test fun universalSearchIsLocalAndDoesNotExposeRecordsUntilAsked() {
        val state=CampusState(
            exams=listOf(CampusExam("生理学","待定","东楼","7","")),
            grades=listOf(CampusGrade("g","生理学","秋","90","3","4")),
            notices=listOf(CampusNotice("n","生理学通知","学院","2026-12-10","")))
        assertTrue(campusResults("",state).all { it.destination!=null })
        assertEquals(3,campusResults("生理学",state).size)
        assertEquals("生理学通知",campusResults("学院 ２０２６",state).single().notice?.title)
        assertTrue(campusResults("考场 东楼",state).single().detail.contains("座位 7"))
        assertTrue(campusResults("成绩 生理",state).single().detail.contains("90"))
        assertTrue(campusResults("不存在的项目",state).isEmpty())
    }
}
