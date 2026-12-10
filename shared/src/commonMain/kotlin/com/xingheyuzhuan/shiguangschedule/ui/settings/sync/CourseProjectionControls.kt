package com.xingheyuzhuan.shiguangschedule.ui.settings.sync

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.xingheyuzhuan.shiguangschedule.data.db.main.CourseTable
import com.xingheyuzhuan.shiguangschedule.data.sync.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private val labels=mapOf("name" to "名称","teacher" to "教师","position" to "教室","timing" to "时间和周次","remark" to "备注","deleted" to "订阅删除")
private fun detail(c:ProjectionCourse?)=c?.let{"${it.name} / ${it.teacher} / 周${it.day} ${if(it.isCustomTime) "${it.customStartTime}–${it.customEndTime}" else "${it.startSection}–${it.endSection}节"} / 周次${it.weeks.joinToString()} / ${it.position} / 备注：${it.remark}"}?:"删除该安排"

@OptIn(ExperimentalUuidApi::class)
@Composable fun CourseProjectionControls(source:CourseSyncState,subscription:CourseSyncRepository,
    repository:CourseProjectionRepository,onMessage:(String)->Unit) {
    val scope=rememberCoroutineScope();var busy by remember{mutableStateOf(false)}
    var tables by remember{mutableStateOf<List<CourseTable>?>(null)}
    var operation by remember{mutableStateOf("apply")}
    var preview by remember{mutableStateOf<MainProjectionPreview?>(null)}
    var matches by remember{mutableStateOf<Map<String,String>>(emptyMap())}
    var draft by remember{mutableStateOf<ProjectionDraft?>(null)}
    var decisions by remember{mutableStateOf<Map<String,Boolean>>(emptyMap())}
    var actionConfirm by remember{mutableStateOf<Pair<String,com.xingheyuzhuan.shiguangschedule.data.db.main.ProjectionTargetSnapshot>?>(null)}
    fun run(action:suspend ()->Unit){if(busy)return;busy=true;scope.launch{try{action()}catch(e:Exception){onMessage(e.message?:"主课表未更新")}finally{busy=false}}}
    fun select(action:String){operation=action;run{tables=withContext(Dispatchers.IO){repository.tables()}}}
    Text("主课表衔接：先预览并确认；未关联的个人课程、配色、作息及开学日期保留。")
    Button(enabled=!busy,onClick={select("apply")}){Text("预览应用到主课表")}
    Row { TextButton(enabled=!busy,onClick={select("undo")}){Text("撤销上次应用")};TextButton(enabled=!busy,onClick={select("detach")}){Text("解除关联并保留课程")} }
    tables?.let{items->AlertDialog(onDismissRequest={tables=null},title={Text("选择目标课表")},text={Column(Modifier.verticalScroll(rememberScrollState())){
        items.forEach{table->TextButton(onClick={tables=null;run{
            if(operation=="apply"){
                val p=withContext(Dispatchers.IO){repository.preview(table.id,source)}
                preview=p;matches=emptyMap();decisions=emptyMap();draft=null
                if(p.preview.candidates.isEmpty())draft=CourseProjection.draft(p.preview,emptyMap()){Uuid.random().toString()}
            }else actionConfirm=operation to withContext(Dispatchers.IO){repository.undoPreview(table.id)}
        }}){Text(table.name)}}
    }},confirmButton={},dismissButton={TextButton(onClick={tables=null}){Text("取消")}})}
    preview?.let{p->
        Card {Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("应用预览：${p.target.table.name}（订阅版本${source.revision}）")
            if(draft==null){
                val desired=CourseSync.visible(p.preview.source).associateBy{it.course.id}
                p.preview.candidates.forEach{(id,ids)->
                    Text("确认对应：${desired.getValue(id).course.name}")
                    TextButton(onClick={matches=matches+(id to "")}){Text(if(matches[id]=="")"✓ 作为新增" else "作为新增")}
                    ids.forEach{local->val c=p.target.courses.first{it.id==local};TextButton(onClick={matches=matches+(id to local)}){Text((if(matches[id]==local)"✓ " else "")+detail(c))}}
                }
                Button(enabled=matches.keys==p.preview.candidates.keys,onClick={run{draft=CourseProjection.draft(p.preview,matches){Uuid.random().toString()}}}){Text("生成主课表变更预览")}
            }
            draft?.let{d->
                val ready=decisions.keys==d.conflicts.map{it.key}.toSet()
                val reviewed=if(ready)CourseProjection.resolve(d,decisions).courses else d.courses
                val before=p.target.courses.associateBy{it.id};val after=reviewed.associateBy{it.id}
                Text("预览含${after.size}条：新增${after.keys.count{it !in before}}，删除${before.keys.count{it !in after}}，需选择冲突${d.conflicts.size}项。保持个人删除${d.preservedDeletions}条。")
                (before.keys+after.keys).filter{before[it]!=after[it]}.forEach{id->Text("原：${detail(before[id])}\n更新后：${detail(after[id])}")}
                d.conflicts.forEach{c->
                    Text("${c.courseName} · ${labels[c.field]}")
                    Text("主课表：${detail(c.local)}\n订阅：${detail(c.incoming)}")
                    Row {TextButton(onClick={decisions=decisions+(c.key to true)}){Text(if(decisions[c.key]==true)"✓ 保留主课表" else "保留主课表")}
                        TextButton(onClick={decisions=decisions+(c.key to false)}){Text(if(decisions[c.key]==false)"✓ 采用订阅" else "采用订阅")}}
                }
                Text("空订阅备注不清空主课表个人备注；确认后可撤销上次应用。")
                Button(enabled=!busy&&decisions.keys==d.conflicts.map{it.key}.toSet(),onClick={
                    run {val result=CourseProjection.resolve(d,decisions)
                        withContext(Dispatchers.IO){subscription.withSnapshot(p.preview.source){repository.apply(p,result)}}
                        preview=null;draft=null;onMessage("已应用到「${p.target.table.name}」；主页切换到该课表即可查看。个人修改按选择保留。")}
                }){Text("确认更新选定主课表")}
            }
            TextButton(enabled=!busy,onClick={preview=null;draft=null;matches=emptyMap();decisions=emptyMap()}){Text("取消应用预览")}
        }}
    }
    actionConfirm?.let{(action,target)->AlertDialog(onDismissRequest={actionConfirm=null},title={Text(if(action=="undo")"撤销上次主课表应用？" else "解除订阅关联？")},
        text={Text("目标：${target.table.name}。"+if(action=="undo")"仅恢复上次应用前的课程；若应用后已有个人编辑会拒绝撤销。作息和开学日期不变。" else "所有现有课程保留，之后不会按旧关联更新。")},
        confirmButton={TextButton(enabled=!busy,onClick={run{withContext(Dispatchers.IO){if(action=="undo")repository.undo(target)else repository.detach(target)};actionConfirm=null;onMessage(if(action=="undo")"上次主课表应用已撤销" else "已解除关联，课程保留")}}){Text("确认")}},
        dismissButton={TextButton(onClick={actionConfirm=null}){Text("取消")}})}
}
