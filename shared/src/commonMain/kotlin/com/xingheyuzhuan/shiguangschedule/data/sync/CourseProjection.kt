package com.xingheyuzhuan.shiguangschedule.data.sync

import kotlinx.serialization.Serializable

/** Source identity and the user's main-timetable identity are deliberately separate. */
@Serializable data class ProjectionCourse(val id:String,val name:String,val teacher:String,val position:String,
    val day:Int,val startSection:Int?,val endSection:Int?,val weeks:List<Int>,val color:Int=0,val remark:String="",
    val isCustomTime:Boolean=false,val customStartTime:String?=null,val customEndTime:String?=null) {
    fun standard()=SyncCourse(id,name,teacher,position,day,requireNotNull(startSection),requireNotNull(endSection),weeks)
}
@Serializable data class ProjectionLink(val localId:String,val source:ProjectionCourse,
    val suppressed:Boolean=false,val retainedDeleted:Boolean=false)
@Serializable data class ProjectionBinding(val userId:String,val feedId:String,val links:Map<String,ProjectionLink>,val revision:Int=0)
@Serializable data class ProjectionUndo(val courses:List<ProjectionCourse>,val binding:ProjectionBinding?,val after:List<ProjectionCourse>)
@Serializable data class CourseProjectionState(val binding:ProjectionBinding,val undo:ProjectionUndo?=null)
data class ProjectionPreview(val source:CourseSyncState,val current:List<ProjectionCourse>,val previous:CourseProjectionState?,
    val matches:Map<String,String>,val candidates:Map<String,List<String>>)
data class ProjectionConflict(val key:String,val localId:String,val courseName:String,val field:String,
    val local:ProjectionCourse,val incoming:ProjectionCourse?)
data class ProjectionDraft(val preview:ProjectionPreview,val courses:List<ProjectionCourse>,
    val links:Map<String,ProjectionLink>,val conflicts:List<ProjectionConflict>,val preservedDeletions:Int)
data class ProjectionResult(val courses:List<ProjectionCourse>,val state:CourseProjectionState)

object CourseProjection {
    val fields=listOf("name","teacher","position","timing","remark")
    private fun sorted(rows:List<ProjectionCourse>)=rows.map{it.copy(weeks=it.weeks.sorted())}.sortedBy{it.id}
    private fun sourceRows(state:CourseSyncState)=CourseSync.visible(state).map { c ->
        ProjectionCourse(c.course.id,c.course.name,c.course.teacher,c.course.position,c.course.day,
            c.course.startSection,c.course.endSection,c.course.weeks,remark=c.remark)
    }
    private fun sameField(a:ProjectionCourse,b:ProjectionCourse,field:String)=when(field){
        "name"->a.name==b.name;"teacher"->a.teacher==b.teacher;"position"->a.position==b.position;"remark"->a.remark==b.remark
        "timing"->a.day==b.day&&a.startSection==b.startSection&&a.endSection==b.endSection&&a.weeks.sorted()==b.weeks.sorted()&&a.isCustomTime==b.isCustomTime&&a.customStartTime==b.customStartTime&&a.customEndTime==b.customEndTime
        else->error("未知字段")
    }
    private fun useField(a:ProjectionCourse,b:ProjectionCourse,field:String)=when(field){
        "name"->a.copy(name=b.name);"teacher"->a.copy(teacher=b.teacher);"position"->a.copy(position=b.position);"remark"->a.copy(remark=b.remark)
        "timing"->a.copy(day=b.day,startSection=b.startSection,endSection=b.endSection,weeks=b.weeks,isCustomTime=b.isCustomTime,customStartTime=b.customStartTime,customEndTime=b.customEndTime)
        else->error("未知字段")
    }
    fun preview(source:CourseSyncState,current:List<ProjectionCourse>,previous:CourseProjectionState?):ProjectionPreview {
        CourseSync.validateState(source,source.userId,source.feedId)
        require(CourseSync.conflicts(source).isEmpty()){"请先处理订阅中的冲突，再应用到主课表"}
        require(current.map{it.id}.distinct().size==current.size)
        previous?.binding?.let{require(it.userId==source.userId&&it.feedId==source.feedId){"目标课表已关联其他订阅，请先解除关联（保留课程）"}}
        require(source.revision>=(previous?.binding?.revision?:0)){"订阅版本落后于主课表已应用版本"}
        val links=previous?.binding?.links.orEmpty()
        require(links.values.map{it.localId}.distinct().size==links.size)
        val desired=sourceRows(source).filterNot{it.id in links}
        val matchable=current.filterNot{c->c.id in links.values.map{it.localId}}
            .filter{!it.isCustomTime&&runCatching{CourseSync.validate(it.standard())}.isSuccess}
        val fake=CourseSyncState("projection","projection",courses=matchable.map{it.standard()})
        val plan=ImportedCourseRefresh.preview(fake,desired.map{it.standard()})
        return ProjectionPreview(source,sorted(current),previous,
            plan.matches.mapKeys{desired[it.key].id},plan.candidates.mapKeys{desired[it.key].id})
    }
    fun draft(preview:ProjectionPreview,choices:Map<String,String>,newId:()->String):ProjectionDraft {
        require(preview==CourseProjection.preview(preview.source,preview.current,preview.previous)){"应用预览已变化"}
        require(choices.keys==preview.candidates.keys){"请逐项确认与主课表课程的对应关系"}
        choices.forEach{(id,local)->require(local.isEmpty()||local in preview.candidates.getValue(id))}
        val matches=preview.matches+choices.filterValues{it.isNotEmpty()}
        val prior=preview.previous?.binding?.links.orEmpty()
        require((matches.values+prior.values.map{it.localId}).distinct().size==matches.size+prior.size){"同一主课表安排不能关联两条订阅安排"}
        val current=preview.current.associateBy{it.id};val result=current.toMutableMap();val links=prior.toMutableMap()
        val reserved=(current.keys+prior.values.map{it.localId}).toMutableSet()
        val conflicts=mutableListOf<ProjectionConflict>();var preservedDeletions=0
        val desired=sourceRows(preview.source).associateBy{it.id}
        for((id,incoming)in desired){
            val oldLink=prior[id];val localId=oldLink?.localId?:matches[id]?:newId().also{CourseSync.checkId(it);require(reserved.add(it)){"新增主课表标识重复"}}
            val local=current[localId]
            if(oldLink!=null&&local==null){
                links[id]=oldLink.copy(source=incoming.copy(id=localId),suppressed=true,retainedDeleted=false)
                preservedDeletions++;continue // A main-timetable deletion is a personal choice, never resurrect it.
            }
            var merged=local?:incoming.copy(id=localId)
            for(field in fields){
                if(local==null)continue
                val base=oldLink?.source
                val localChanged=base==null||!sameField(local,base,field)
                val remoteChanged=base==null||!sameField(incoming,base,field)
                // An empty source note never erases an existing personal main-timetable note.
                val keepNote=field=="remark"&&local.remark.isNotEmpty()&&incoming.remark.isEmpty()
                if(keepNote)continue
                if(!localChanged||sameField(local,incoming,field))merged=useField(merged,incoming,field)
                else if(remoteChanged)conflicts+=ProjectionConflict("$id:$field",localId,local.name,field,local,incoming)
            }
            result[localId]=merged
            links[id]=ProjectionLink(localId,incoming.copy(id=localId,color=merged.color))
        }
        for((id,link)in prior.filterKeys{it !in desired}){
            val local=current[link.localId]
            if(local==null){links[id]=link.copy(suppressed=true);continue}
            if(link.retainedDeleted)continue
            val changed=fields.any{!sameField(local,link.source,it)}||local.color!=link.source.color||local.remark.isNotEmpty()
            if(changed){conflicts+=ProjectionConflict("$id:deleted",local.id,local.name,"deleted",local,null);links[id]=link.copy(retainedDeleted=true)}
            else{result.remove(local.id);links.remove(id)}
        }
        require(links.size<=2000){"关联记录过多，请保留备份后解除关联"}
        return ProjectionDraft(preview,sorted(result.values.toList()),links,conflicts,preservedDeletions)
    }
    fun resolve(draft:ProjectionDraft,keepMain:Map<String,Boolean>):ProjectionResult {
        require(keepMain.keys==draft.conflicts.map{it.key}.toSet()){"请处理全部主课表冲突"}
        val rows=draft.courses.associateBy{it.id}.toMutableMap();val links=draft.links.toMutableMap()
        draft.conflicts.forEach{c->if(keepMain.getValue(c.key)==false){
            if(c.field=="deleted"){rows.remove(c.localId);links.entries.removeAll{it.value.localId==c.localId}}
            else rows[c.localId]=useField(rows.getValue(c.localId),requireNotNull(c.incoming),c.field)
        }}
        val courses=sorted(rows.values.toList())
        val binding=ProjectionBinding(draft.preview.source.userId,draft.preview.source.feedId,links,draft.preview.source.revision)
        val previous=draft.preview.previous
        if(courses==draft.preview.current&&binding==previous?.binding)return ProjectionResult(courses,previous)
        return ProjectionResult(courses,CourseProjectionState(binding,ProjectionUndo(draft.preview.current,previous?.binding,courses)))
    }
    fun undo(current:List<ProjectionCourse>,state:CourseProjectionState):Pair<List<ProjectionCourse>,CourseProjectionState?> {
        val undo=requireNotNull(state.undo){"没有可撤销的应用"}
        require(sorted(current)==undo.after){"应用后主课表已有编辑，请保留编辑，不能直接撤销"}
        return undo.courses to undo.binding?.let{CourseProjectionState(it)}
    }
}
