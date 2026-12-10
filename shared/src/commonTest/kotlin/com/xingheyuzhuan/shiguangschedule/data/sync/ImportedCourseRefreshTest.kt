package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlin.test.*

class ImportedCourseRefreshTest {
    private fun course(id:String="parser-random",name:String="合成数学",room:String="A101",day:Int=1) =
        SyncCourse(id,name,"合成教师",room,day,1,2,listOf(1,2))
    private fun initial() = CourseSync.apply(CourseSyncState("local-import","synthetic-feed"),
        CourseSnapshot("synthetic-feed",1,listOf(course("stable-a"),course("stable-b","合成英语"))))
    private fun commit(base:CourseSyncState,rows:List<SyncCourse>,choices:Map<Int,String> = emptyMap()):CourseSyncState {
        var i=0
        return ImportedCourseRefresh.commit(base,ImportedCourseRefresh.preview(base,rows),choices){"new-${i++}"}
    }
    @Test fun parserIdsAndOrderNeverChangeUnmodifiedStableIdsOrRevision(){
        val base=CourseSync.acknowledge(initial())
        assertEquals(base,commit(base,listOf(course("random-b","合成英语"),course("random-a"))))
    }
    @Test fun timeAndRoomChangesRequireConfirmationThenKeepNotes(){
        val base=CourseSync.edit(initial(),"stable-a",mapOf("remark" to "合成私人备注"))
        val rows=listOf(course(room="B202",day=3),course(name="合成英语"))
        val plan=ImportedCourseRefresh.preview(base,rows)
        assertEquals(listOf("stable-a"),plan.candidates[0]);assertFails{ImportedCourseRefresh.commit(base,plan,emptyMap()){ "new" }}
        val next=commit(base,rows,mapOf(0 to "stable-a"))
        assertEquals(3,CourseSync.effective(next,"stable-a").course.day)
        assertEquals("B202",CourseSync.effective(next,"stable-a").course.position)
        assertEquals("合成私人备注",CourseSync.effective(next,"stable-a").remark)
        assertTrue(CourseSync.conflicts(next).isEmpty())
    }
    @Test fun personalRoomConflictDoesNotBlockPublicTimingOrDropNote(){
        val base=CourseSync.edit(initial(),"stable-a",mapOf("position" to "个人教室","remark" to "保留备注"))
        val next=commit(base,listOf(course(room="B202",day=4),course(name="合成英语")),mapOf(0 to "stable-a"))
        assertEquals(4,CourseSync.effective(next,"stable-a").course.day)
        assertEquals("个人教室",CourseSync.effective(next,"stable-a").course.position)
        assertEquals("position",CourseSync.conflicts(next).single().field)
        assertEquals("保留备注",CourseSync.effective(CourseSync.resolve(next,"stable-a","position",false),"stable-a").remark)
    }
    @Test fun addedRemovedAndPrivateOrphansAreKeptDistinct(){
        val base=CourseSync.edit(initial(),"stable-b",mapOf("remark" to "被删课的备注"))
        val next=commit(base,listOf(course(),course(name="合成物理")))
        assertEquals(setOf("stable-a","new-0"),next.courses.map{it.id}.toSet())
        assertEquals("被删课的备注",CourseSync.effective(next,"stable-b").remark)
        assertEquals("__deleted__",CourseSync.conflicts(next).single().field)
    }
    @Test fun ambiguousMultipleArrangementsNeverPairByListOrder(){
        val base=CourseSync.apply(CourseSyncState("local-import","f"),CourseSnapshot("f",1,listOf(course("a"),course("b",day=2))))
        val rows=listOf(course(room="C303",day=5),course(room="D404",day=6))
        val plan=ImportedCourseRefresh.preview(base,rows)
        assertTrue(plan.matches.isEmpty());assertEquals(setOf("a","b"),plan.candidates.getValue(0).toSet())
        assertFails{ImportedCourseRefresh.commit(base,plan,mapOf(0 to "a",1 to "a")){"x"}}
        assertEquals(setOf("a","b"),ImportedCourseRefresh.commit(base,plan,mapOf(0 to "b",1 to "a")){"x"}.courses.map{it.id}.toSet())
    }
    @Test fun sameNameCanBeConfirmedAsNewInsteadOfStealingPrivateNote(){
        val base=CourseSync.edit(initial(),"stable-a",mapOf("remark" to "旧课备注"))
        val next=commit(base,listOf(course(room="X"),course(name="合成英语")),mapOf(0 to ""))
        assertEquals("",CourseSync.effective(next,"new-0").remark)
        assertEquals("旧课备注",CourseSync.effective(next,"stable-a").remark)
    }
    @Test fun personalEditAfterPreviewRejectsTheEntireRefresh(){
        val base=initial();val plan=ImportedCourseRefresh.preview(base,listOf(course()))
        assertFails{ImportedCourseRefresh.commit(CourseSync.edit(base,"stable-a",mapOf("remark" to "刚写的")),plan,emptyMap()){ "n" }}
    }
    @Test fun inputValidationAndUnexpectedChoicesFailBeforeApply(){
        val base=initial()
        assertFails{ImportedCourseRefresh.preview(base,listOf(course().copy(weeks=emptyList())))}
        assertFails{ImportedCourseRefresh.preview(base,List(1001){course()})}
        assertFails{commit(base,listOf(course()),mapOf(0 to "stable-b"))}
        assertFails{commit(base,listOf(course(name="新课")),emptyMap()).let{commit(it,listOf(course(name="另一个新课")))}}
    }
    @Test fun duplicateExactRowsRequireExplicitChoicesAndDoNotStealOneId(){
        val base=initial();val rows=listOf(course(),course())
        val plan=ImportedCourseRefresh.preview(base,rows)
        assertTrue(plan.matches.isEmpty());assertEquals(2,plan.candidates.size)
        val next=commit(base,rows,mapOf(0 to "stable-a",1 to ""))
        assertEquals(2,next.courses.map{it.id}.distinct().size)
    }
    @Test fun reappearingUnchangedDeletedCourseRestoresItsOwnNote(){
        val base=CourseSync.edit(initial(),"stable-a",mapOf("remark" to "保存"))
        val deleted=commit(base,emptyList())
        val next=commit(deleted,listOf(course()))
        assertEquals("stable-a",next.courses.single().id)
        assertEquals("保存",CourseSync.effective(next,"stable-a").remark)
    }
}
