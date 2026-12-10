package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlin.test.*

class CourseProjectionTest {
    private fun source(revision:Int=1,room:String="A101",day:Int=1,empty:Boolean=false):CourseSyncState = CourseSync.apply(CourseSyncState("local-import","feed"),
        CourseSnapshot("feed",revision,if(empty)emptyList()else listOf(SyncCourse("source-a","合成数学","合成教师",room,day,1,2,listOf(1,2)))))
    private fun local(id:String="local-a",room:String="A101")=ProjectionCourse(id,"合成数学","合成教师",room,1,1,2,listOf(1,2),3)
    private fun draft(s:CourseSyncState,rows:List<ProjectionCourse>,state:CourseProjectionState?=null,choices:Map<String,String> = emptyMap()):ProjectionDraft {
        var n=0;return CourseProjection.draft(CourseProjection.preview(s,rows,state),choices){"new-${n++}"}
    }
    private fun attached()=CourseProjection.resolve(draft(source(),listOf(local().copy(remark="主课表备注"))),emptyMap())
    @Test fun initialExactMatchKeepsLocalIdNoteAndColorAndDoesNotDuplicate(){
        val r=attached();assertEquals("local-a",r.courses.single().id);assertEquals("主课表备注",r.courses.single().remark);assertEquals(3,r.courses.single().color)
        assertEquals(r,CourseProjection.resolve(draft(source(),r.courses,r.state),emptyMap()))
    }
    @Test fun publicTimingAndRoomUpdatePreservesMainNoteAndColor(){
        val first=attached();val next=CourseProjection.resolve(draft(source(2,"B202",3),first.courses,first.state),emptyMap())
        assertEquals(3,next.courses.single().day);assertEquals("B202",next.courses.single().position)
        assertEquals("主课表备注",next.courses.single().remark);assertEquals(3,next.courses.single().color)
    }
    @Test fun personalMainRoomAndPublicRoomConflictRequiresChoiceAndRebases(){
        val first=attached();val edited=first.courses.map{it.copy(position="个人教室")}
        val d=draft(source(2,"B202",3),edited,first.state)
        assertEquals("position",d.conflicts.single().field);assertFails{CourseProjection.resolve(d,emptyMap())}
        val kept=CourseProjection.resolve(d,mapOf("source-a:position" to true));assertEquals("个人教室",kept.courses.single().position);assertEquals(3,kept.courses.single().day)
        assertTrue(draft(source(2,"B202",3),kept.courses,kept.state).conflicts.isEmpty())
        val accepted=CourseProjection.resolve(d,mapOf("source-a:position" to false));assertEquals("B202",accepted.courses.single().position);assertEquals("主课表备注",accepted.courses.single().remark)
    }
    @Test fun deletedMainCourseNeverResurrectsOnSourceRefresh(){
        val first=attached();val d=draft(source(2,"B202",3),emptyList(),first.state)
        assertEquals(1,d.preservedDeletions);assertTrue(d.courses.isEmpty())
        val next=CourseProjection.resolve(d,emptyMap());assertTrue(draft(source(3,"C303",4),emptyList(),next.state).courses.isEmpty())
    }
    @Test fun sourceDeletionKeepsMainNotesUntilExplicitChoice(){
        val first=attached();val d=draft(source(2,empty=true),first.courses,first.state)
        assertEquals("deleted",d.conflicts.single().field)
        val keep=CourseProjection.resolve(d,mapOf("source-a:deleted" to true));assertEquals("主课表备注",keep.courses.single().remark)
        assertTrue(draft(source(2,empty=true),keep.courses,keep.state).conflicts.isEmpty())
        val remove=CourseProjection.resolve(d,mapOf("source-a:deleted" to false));assertTrue(remove.courses.isEmpty())
    }
    @Test fun sourceDeletionWithoutPersonalContentRemovesOnlyOwnedCourse(){
        val extra=local("personal").copy(name="个人活动",isCustomTime=true,customStartTime="12:00",customEndTime="13:00")
        val first=CourseProjection.resolve(draft(source(),listOf(local(),extra)),emptyMap())
        val next=CourseProjection.resolve(draft(source(2,empty=true),first.courses,first.state),emptyMap())
        assertEquals(listOf(extra),next.courses)
    }
    @Test fun firstChangedArrangementRequiresMatchAndFieldConfirmation(){
        val p=CourseProjection.preview(source(1,"B202",3),listOf(local()),null)
        assertEquals(listOf("local-a"),p.candidates["source-a"])
        assertFails{CourseProjection.draft(p,emptyMap()){ "n" }}
        val d=CourseProjection.draft(p,mapOf("source-a" to "local-a")){ "n" }
        assertEquals(setOf("position","timing"),d.conflicts.map{it.field}.toSet())
        val r=CourseProjection.resolve(d,d.conflicts.associate{it.key to false});assertEquals(3,r.courses.single().day)
    }
    @Test fun ambiguousSameNameRowsCannotBothUseOneLocalId(){
        val s=CourseSync.apply(source(),CourseSnapshot("feed",2,listOf(source().courses.single().copy(day=3),source().courses.single().copy(id="source-b",day=4))))
        val p=CourseProjection.preview(s,listOf(local()),null)
        assertFails{CourseProjection.draft(p,mapOf("source-a" to "local-a","source-b" to "local-a")){"n"}}
    }
    @Test fun undoRestoresPreviousCoursesAndBindingButRefusesLaterPersonalEdit(){
        val first=attached();val next=CourseProjection.resolve(draft(source(2,"B202",3),first.courses,first.state),emptyMap())
        val (rows,state)=CourseProjection.undo(next.courses,next.state);assertEquals(first.courses,rows);assertEquals(first.state.binding,state!!.binding)
        assertFails{CourseProjection.undo(next.courses.map{it.copy(remark="新编辑")},next.state)}
        assertNull(CourseProjection.undo(first.courses,first.state).second)
    }
    @Test fun unresolvedSubscriptionConflictsAndOtherFeedOrOldRevisionAreRejected(){
        val conflicted=CourseSync.apply(CourseSync.edit(source(),"source-a",mapOf("position" to "个人")),CourseSnapshot("feed",2,source(2,"B").courses))
        assertFails{CourseProjection.preview(conflicted,emptyList(),null)}
        val first=attached();assertFails{CourseProjection.preview(source().copy(feedId="other"),first.courses,first.state)}
        val latest=CourseProjection.resolve(draft(source(3,"B202"),first.courses,first.state),emptyMap())
        assertFails{CourseProjection.preview(source(2),latest.courses,latest.state)}
    }
    @Test fun timingIsOneAtomicGroupSoCustomPersonalTimeRemainsValid(){
        val first=attached();val edited=first.courses.map{it.copy(isCustomTime=true,startSection=null,endSection=null,customStartTime="12:00",customEndTime="13:00")}
        val d=draft(source(2,day=4),edited,first.state);assertEquals("timing",d.conflicts.single().field)
        val kept=CourseProjection.resolve(d,mapOf("source-a:timing" to true));assertEquals("12:00",kept.courses.single().customStartTime)
        val accepted=CourseProjection.resolve(d,mapOf("source-a:timing" to false));assertFalse(accepted.courses.single().isCustomTime);assertEquals(4,accepted.courses.single().day)
    }
}
