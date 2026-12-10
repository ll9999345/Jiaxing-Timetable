package cn.local.jxda.assistant

import androidx.core.content.edit

import com.xingheyuzhuan.shiguangschedule.ui.campus.*
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject

private data class Entry(val id:String,val title:String,val place:String,val time:String,val start:Long,val end:Long,
    val registered:Long,val open:Long,val unread:Boolean,val cancelled:Boolean,val state:String)
private data class Library(val booked:List<Entry>,val results:List<Entry>,val excluded:List<Entry>,val watches:List<Entry>,val uncertain:Int)

private fun load(p:SharedPreferences,now:Long):Library {
    val l=GrabLedger(p)
    fun row(id:String,watch:Boolean=false):Entry {
        val result=EnrollmentResults.get(p,id)
        val pre=PreheatWatch.get(p,id)
        val r=if(watch || !result.has("id")) pre else result
        val start=r.optString("start")
        return Entry(id,r.optString("title").ifBlank{"活动 $id"},r.optString("place"),ShareChannel.time(start),
            GrabPolicy.parseTime(start),GrabPolicy.parseTime(r.optString("end")),r.optLong("registered_at").takeIf{it>0}?:r.optLong("at"),
            if(watch)pre.optLong("begin") else 0, result.has("id")&&!result.optBoolean("inactive")&&result.optLong("ack_at")==0L,
            result.optBoolean("inactive"),p.getString("activity_status_$id","").orEmpty())
    }
    val keys=p.all.keys
    val booked=l.ids("booked_ids").map { row(it) }.sortedByDescending { it.registered }
    val results=keys.filter { it.startsWith(EnrollmentResults.PREFIX) }.map { it.removePrefix(EnrollmentResults.PREFIX) }
        .filter { EnrollmentResults.get(p,it).optString("source")!="test" }.map { row(it) }
        .sortedWith(compareByDescending<Entry>{it.unread}.thenByDescending{it.registered})
    val excluded=l.ids("optout_ids").map { row(it) }.sortedByDescending { it.registered }
    val watches=(PreheatWatch.active(p).map { it.optString("id") }+l.ids("watch_ids")).distinct()
        .filter { !l.excluded(it) && it !in l.ids("closed_ids") && it !in l.ids("booked_ids") }
        .filter { PreheatWatch.get(p,it).optLong("deadline").let { d->d<=0||d>now } }
        .map { row(it,true) }.sortedBy { if(it.open>0)it.open else Long.MAX_VALUE }
    return Library(booked,results,excluded,watches,keys.count{it.startsWith("attempt_")})
}

@Composable private fun Caption(text:String) {
    if(text.isNotBlank())Text(text,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
}
@Composable private fun Heading(text:String) {
    Text(text,Modifier.semantics { heading() }.padding(start=3.dp,top=2.dp),style=MaterialTheme.typography.titleSmall,color=MaterialTheme.colorScheme.primary)
}
@Composable private fun Group(content:@Composable ColumnScope.()->Unit){
    Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surfaceContainerLow){
        Column(content=content)
    }
}
@Composable private fun Line(label:String,note:String="",value:String="",danger:Boolean=false,click:()->Unit) {
    Row(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=click).heightIn(min=48.dp).padding(horizontal=12.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(1.dp)){
            Text(label,style=MaterialTheme.typography.titleSmall,color=if(danger)MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Caption(note)
        }
        if(value.isNotBlank()) {
            val colors=MaterialTheme.colorScheme
            val important=value.contains("未读")
            Surface(shape=MaterialTheme.shapes.small,
                color=if(important) colors.primaryContainer else colors.surfaceContainerHighest,
                contentColor=if(important) colors.onPrimaryContainer else colors.onSurfaceVariant) {
                Text(value,Modifier.padding(horizontal=9.dp,vertical=3.dp),
                    style=MaterialTheme.typography.labelLarge.copy(fontFeatureSettings="tnum"))
            }
        }
        CampusChevron()
    }
}
private fun Entry.summary()=listOf(time,place).filter(String::isNotBlank).joinToString("  ·  ").ifBlank{"活动 $id"}
private fun Entry.countdown(enabled:Boolean,now:Long)=when {
    !enabled->"监视已暂停"
    open>now->"距开放 "+PreheatWatch.countdown(open-now)
    else->state.ifBlank{"等待学校返回最新状态"}
}
private fun ErkeHost.notificationsOn():Boolean {
    val nm=getSystemService(NotificationManager::class.java)
    return nm.areNotificationsEnabled() && nm.getNotificationChannel(EnrollmentResults.CHANNEL)?.importance!=NotificationManager.IMPORTANCE_NONE
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun ErkeScreen(host:ErkeHost) {
    val p=host.prefs
    var page by rememberSaveable { mutableStateOf("home") }
    var selected by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var now by remember { mutableLongStateOf(MobileApi.serverNow()) }
    var dirty by remember { mutableIntStateOf(0) }
    val refresh by host.refresh.collectAsState()
    val target by host.target.collectAsState()
    val holder=rememberSaveableStateHolder()
    DisposableEffect(p){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener { _,key ->
            if(key==null || key.endsWith("_ids") || key.startsWith("attempt_") || key.startsWith("enrollment_result_") ||
                key.startsWith("preheat_watch_") || key.startsWith("activity_status_") && key.removePrefix("activity_status_") in p.getStringSet("watch_ids",emptySet()).orEmpty())dirty++
        }
        p.registerOnSharedPreferenceChangeListener(listener)
        onDispose { p.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(target){
        if(target.isNotEmpty()){
            page=when(target.substringBefore('/')){"watch"->"watch";"result"->"results";else->"home"}
            selected=target.substringAfter('/',"");confirm="";host.target.compareAndSet(target,"")
        }
    }
    val library=remember(dirty,refresh,now/60000){load(p,now)}
    // Only a visible countdown needs second precision. Resume samples the school clock immediately.
    val ticking = (page=="home" || page=="watch") && library.watches.any { it.open > now }
    LaunchedEffect(host,ticking,page) {
        host.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while(true) {
                now=MobileApi.serverNow()
                delay(if(ticking) 1000L else 10000L)
            }
        }
    }
    val enabled=RecoveryWorker.enabled(host)
    val title=when(page){"watch"->"待开放与抢报进度";"results"->"报名结果";"booked"->"已报活动";"excluded"->"不再自动报名";"settings"->"二课设置";"reader"->"屏幕识别";else->"二课"}
    val back={page=if(page=="reader")"settings" else "home"}
    BackHandler(page!="home"){back()}
    Scaffold(contentWindowInsets=WindowInsets(0,0,0,0),topBar={
        CenterAlignedTopAppBar(expandedHeight=48.dp,title={Text(title,style=MaterialTheme.typography.titleMedium)},navigationIcon={
            if(page!="home")TextButton(onClick=back){Text("返回")}
        },actions={if(page!="settings"&&page!="reader")TextButton(onClick={page="settings"}){Text("设置")}})
    }){pad->
        holder.SaveableStateProvider(page){
            var query by if (page == "results") remember(page) { mutableStateOf("") } else rememberSaveable(page) { mutableStateOf("") }
            var only by remember(page) { mutableStateOf(page=="results") }
            val rows = when (page) {
                "booked" -> library.booked
                "excluded" -> library.excluded
                "watch" -> library.watches
                "results" -> library.results
                else -> emptyList()
            }
            val search = remember(query) { CampusQuery(query) }
            val visible = remember(rows, only, query, page, if (only && page == "booked") now / 1000 else 0L) {
                rows.filter { row ->
                    val matches = !only || (if (page == "results") row.unread else row.start > now || row.end > now)
                    matches && search.matches(row.title, row.place, row.id, row.time)
                }
            }
            val list = if(page=="results") remember(page){LazyListState()} else rememberLazyListState()
            ReturnToTop(list)
            LazyColumn(Modifier.fillMaxSize().padding(top=pad.calculateTopPadding()).imePadding(),
                state=list,
                contentPadding=PaddingValues(horizontal=10.dp,vertical=4.dp),
                verticalArrangement=Arrangement.spacedBy(7.dp)){
                when(page){
                    "home"->{
                        val time=System.currentTimeMillis()
                        val blocked=RecoveryWorker.legacyActive(host)
                        val stale=MonitorHealth.stale(p,time)
                        val next=library.booked.filter { it.start>now || it.end>now }.minByOrNull{it.start}
                        val unread=library.results.count{it.unread}
                        item{
                            val colors=MaterialTheme.colorScheme
                            Card(Modifier.fillMaxWidth(),colors=CardDefaults.cardColors(containerColor=when { blocked || enabled && stale -> colors.errorContainer; enabled -> colors.primaryContainer; else -> colors.surfaceContainerHigh })){
                                Column(Modifier.padding(horizontal=13.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(3.dp)){
                                    Text("自动报名  ·  "+if(p.getBoolean("watch_only",false))"仅指定活动" else "自动发现与指定活动",style=MaterialTheme.typography.labelLarge)
                                    Text(if(blocked)"旧版助手仍启用" else MonitorHealth.state(host,GrabService.running,time),style=MaterialTheme.typography.titleMedium,fontWeight=FontWeight.SemiBold,modifier=Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                                    Text(when{blocked->"停用旧版后再开启，避免重复报名。";!enabled->"已保留监视名单和报名记录。恢复前不会提交报名。"
                                        else->MonitorHealth.detail(host,time)},style=MaterialTheme.typography.bodySmall)
                                    if(enabled && stale) Text("暂时未能读取学校活动，可能错过开放时间。",style=MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if(!host.notificationsOn())item{Group{Line("报名通知未开启","开启后才能收到预热和报名提醒"){host.notifySettings()}}}
                        if(!p.getBoolean("session_valid",false))item{Group{Line("二课登录待验证",if(RecoveryWorker.LOGIN.get())"正在自动恢复" else "查看登录状态或完成学校验证"){host.login()}}}
                        library.watches.firstOrNull { it.open>0 }?.let { r->item{Group{Line(r.title,r.countdown(enabled,now),"进度"){page="watch";selected=r.id}}} }
                        item{Group{
                            Line("待开放与抢报进度",value=library.watches.size.toString()){page="watch"}
                            HorizontalDivider(Modifier.padding(horizontal=12.dp),color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.48f))
                            Line("报名结果",value=if(unread>0)"$unread 未读" else ""){page="results"}
                            HorizontalDivider(Modifier.padding(horizontal=12.dp),color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.48f))
                            Line("已报活动",value=library.booked.size.toString()){page="booked"}
                            if(library.uncertain>0)Line("待核实的报名",value=library.uncertain.toString()){host.reviewUncertain()}
                        }}
                        item{
                            if(enabled)OutlinedButton(onClick={host.setEnabledByUser(false)},modifier=Modifier.fillMaxWidth()){Text("暂停所有处理")}
                            else Button(onClick={confirm="start"},enabled=!blocked,modifier=Modifier.fillMaxWidth()){Text("开启自动报名")}
                        }
                        next?.let { r->
                            item{Heading("最近要参加")}
                            item{Group{Line(r.title,r.summary()){page="booked";selected=r.id}}}
                        }
                        item{Group{Line("不再自动报名",value=library.excluded.size.toString()){page="excluded"}}}
                    }
                    "settings"->settings(host,library,now,{page=it},{confirm=it})
                    "reader"->reader(host,now){confirm=it}
                    else->{

                        if(rows.isNotEmpty() && (page!="results" || !only || rows.any{it.unread}) || query.isNotEmpty()) item{CampusSearch(query,{query=it},"搜索活动、地点、时间或编号")}
                        item{Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(7.dp)){
                            Caption("共 ${visible.size} 项")
                            if(page=="results"){
                                Caption(if(only)"只看未读" else "全部记录")
                                TextButton(onClick={only=!only}){Text(if(only)"查看全部" else "仅看未读")}
                            }
                            if(page=="booked")FilterChip(selected=only,onClick={only=!only},label={Text("尚未结束")})
                            if(page=="booked")TextButton(onClick={page="excluded"}){Text("排除名单")}
                            if(page=="watch")TextButton(onClick={host.watches()}){Text("指定活动")}
                        }}
                        if(visible.isEmpty())item{Caption(when{page=="results"&&only&&query.isBlank()->"暂无未读提醒。";query.isNotBlank()||only->"没有符合筛选的记录";page=="watch"->"暂无待抢活动。符合条件的预热活动会在这里显示开放时间。";else->"暂无记录"})}
                        if(visible.isEmpty() && query.isNotBlank())item {
                            TextButton(onClick={query=""}){Text("清除搜索")}
                        }
                        items(visible,key={it.id}){r->
                            Surface(onClick={selected=r.id},modifier=Modifier.fillMaxWidth().animateItem(),shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surfaceContainerLow){
                                Column(Modifier.padding(horizontal=12.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(2.dp)){
                                    Text(when(page){"watch"->r.countdown(enabled,now);"excluded"->"已禁止重报";else->when{r.cancelled->"已取消或已不在名单";r.unread->"未读";r.end in 1..now->"已结束";else->"已报名"}}+"  ·  "+r.id,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                                    Text(r.title,style=MaterialTheme.typography.titleSmall,maxLines=3,overflow=TextOverflow.Ellipsis)
                                    if(page=="watch"&&r.open>0)Text(PreheatWatch.`when`(r.open)+" 开放",style=MaterialTheme.typography.bodyMedium)
                                    Caption(r.summary())
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    if(selected.isNotEmpty())Detail(host,selected,page,now,{selected=""},{confirm=it})
    if(confirm.isNotEmpty()) {
        val action=confirm
        val (titleText,body)=when(action){
            "start"->"开启自动报名？" to host.watchSummary()
            "share"->"开启同学分享？" to "订阅者可以收到报名活动、时间、地点和参加要求。只向你提供订阅说明，不替同学报名。"
            "clear"->"清除识别摘要？" to "只清除屏幕识别摘要，保留报名记录。"
            else->"不再抢这项活动？" to "移出监视并永久排除。已有的报名不会被取消。"
        }
        AlertDialog(onDismissRequest={confirm=""},title={Text(titleText)},text={Text(body,Modifier.verticalScroll(rememberScrollState()))},
            dismissButton={TextButton(onClick={confirm=""}){Text("返回")}},
            confirmButton={TextButton(onClick={
                confirm=""
                when(action){
                    "start"->host.setEnabledByUser(true)
                    "share"->host.shareChannel()
                    "clear"->p.edit { remove("items").remove("last_read").remove("status") }
                    else->if(action.matches(Regex("[0-9]{1,9}")) && GrabLedger(p).exclude(action)){
                        ReviveReceiver.cancelOpening(host,action);selected="";host.toast("已加入永久排除名单")
                    }
                };host.render()
            }){Text("确认")}})
    }
}

private fun ErkeHost.login()=startActivity(Intent(this,LoginActivity::class.java))
@Composable private fun ReminderSwitch(h:ErkeHost,key:String,initial:Boolean,title:String,hint:String) {
    val refresh by h.refresh.collectAsState()
    val checked=remember(refresh,key){h.prefs.getBoolean(key,initial)}
    Row(Modifier.fillMaxWidth().toggleable(checked,role=Role.Switch,onValueChange={on->
        h.prefs.edit { putBoolean(key,on) }
        if(key=="arrival_reminder"&&!on){
            val nm=h.getSystemService(NotificationManager::class.java)
            GrabLedger(h.prefs).ids("booked_ids").forEach { nm.cancel("attendance:"+it,0) }
        }
        h.render()
    }).heightIn(min=48.dp).padding(horizontal=12.dp,vertical=6.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Column(Modifier.weight(1f)){
            Text(title,style=MaterialTheme.typography.titleSmall)
            Caption(hint)
        }
        Switch(checked,onCheckedChange=null)
    }
}
private fun LazyListScope.settings(h:ErkeHost,lib:Library,now:Long,go:(String)->Unit,confirm:(String)->Unit){
    val p=h.prefs
    item{Heading("账号与报名范围")}
    item{Caption("只尝试符合资格、无费用提示且未排除的活动。取消后永久跳过。")}
    item{Group{
        Line("二课登录",if(RecoveryWorker.LOGIN.get())"正在恢复登录" else if(p.getBoolean("session_valid",false))"上次验证通过" else "检查并恢复学校登录"){h.login()}
        Line("管理自动续登资料",if(p.contains("cas_password_enc"))"已加密保存在手机" else "尚未保存"){h.credentials()}
        Line("验证续登与验证码识别"){h.toast(RecoveryWorker.verifySavedCredentials(h))}
        Line("学院与年级",if (p.contains("college") && p.contains("grade")) p.getString("college","").orEmpty()+" · "+p.getInt("grade",0)+" 级" else "请填写"){h.profile()}
        Line("筛选与关键词",p.getString("keyword_status","").orEmpty()){h.monitorSettings()}
        Line("指定监视活动",value=GrabLedger(p).ids("watch_ids").size.toString()){h.watches()}
    }}
    item{Heading("后台与提醒")}
    item{Group{
        val exact=Build.VERSION.SDK_INT<31||h.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
        val power=h.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(h.packageName)
        Line("后台运行与精确闹钟",(if(power)"电池优化已豁免" else "可能受省电限制")+" · "+(if(exact)"精确闹钟可用" else "精确闹钟未授权")){h.backgroundSettings()}
        Line("通知权限与声音",if(h.notificationsOn())"报名提醒可用" else "请检查系统通知权限"){h.notifySettings()}
        Line("测试报名通知","只发送本机测试提醒"){h.testNotification()}
    }}
    item{Heading("提醒频率")}
    item{Group{
        ReminderSwitch(h,"repeat_unread",false,"重复提醒未读结果","默认提醒一次。开启后，未确认时最多再提醒两次。活动变更仍会单独提醒。")
        ReminderSwitch(h,"arrival_reminder",true,"参加前提醒","在活动开始前 24 小时内，检查到时提醒一次。")
        ReminderSwitch(h,"heartbeat_alert",false,"每 6 小时推送巡检摘要","关闭后仍保留常驻状态和异常提醒。")
    }}
    item{Heading("其他设备")}
    item{Group{
        val share=p.getBoolean("share_enabled",false)
        Line("同学分享",if(share)p.getString("share_status","已开启，点击查看订阅或关闭").orEmpty() else "仅分享活动信息，不代报"){if(share)h.shareChannel() else confirm("share")}
        val remote=p.getBoolean("remote_push_enabled",false)
        Row(Modifier.padding(horizontal=12.dp,vertical=8.dp),verticalAlignment=Alignment.CenterVertically){
            Column(Modifier.weight(1f)){Text("个人 ntfy 备用推送",style=MaterialTheme.typography.titleSmall);Caption(if(remote)p.getString("ntfy_status","已开启").orEmpty() else "关闭后仍有手机本地通知")}
            Switch(remote,{if(it)h.configurePersonalPush() else {p.edit { putBoolean("remote_push_enabled",false) };h.render()}})
        }
    }}
    item{Heading("记录与诊断")}
    item{Group{
        Line("同步未结束的已有报名",p.getString("sync_existing_status","只读核对，不会提交或取消").orEmpty()){EnrollmentRecovery.start(h);h.toast("正在核对学校记录")}
        Line("待核实的报名",value=lib.uncertain.toString()){h.reviewUncertain()}
        Line("不再自动报名",value=lib.excluded.size.toString()){go("excluded")}
        Line("刷新运行状态",MonitorHealth.detail(h,System.currentTimeMillis())+"\n"+p.getString("alarm_status","").orEmpty()+
            (if(p.getInt("full_scan_pages",0)>0)"\n列表已查至第 "+p.getInt("full_scan_last_page",0)+"/"+p.getInt("full_scan_pages",0)+" 页" else "")){h.render()}
        Line("屏幕识别与本地样例","选用，自动报名无需开启"){go("reader")}
        Line("打开微信"){h.wechat()}
    }}
    item{Caption("系统可能延迟后台检查。预热活动会在开放时核对资格和余量，最终结果以学校为准。")}
    item{Group{Line("批量退报","暂停监视并逐项退报，释放名额后可能无法恢复",danger=true){h.cancelAll()}}}
}
private fun LazyListScope.reader(h:ErkeHost,now:Long,confirm:(String)->Unit){
    val p=h.prefs
    item{Caption("仅处理前台微信二课页面。截图需要每次授权，不保存原图，不自动点击或签到。离开页面后停止识别。")}
    item{Group{
        Line("无障碍设置",if(ErkeReader.connected)"已连接" else if(h.accessibilityEnabled())"等待连接" else "未启用"){h.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))}
        val armed=p.getBoolean("armed",false)
        Line(if(armed)"停止读取微信二课页面" else "开始读取微信二课页面",ErkeReader.stage){p.edit { putBoolean("armed",!armed) };h.render()}
        Line("开始本机截图识别",OcrCaptureService.status){h.capture()}
        Line("运行本地样例","不发送通知"){h.demo()}
        Line("刷新读取结果",p.getString("status","尚无摘要").orEmpty()+(p.getLong("last_read",0).takeIf{it>0}?.let{" · "+PreheatWatch.`when`(it)}?:"")){h.render()}
    }}
    val rows=runCatching{JSONArray(p.getString("items","[]"))}.getOrDefault(JSONArray())
    items(rows.length()){i->val r=rows.optJSONObject(i);if(r!=null)Group{Column(Modifier.padding(horizontal=12.dp,vertical=8.dp)){Text(r.optString("title"));Caption(r.optString("summary"))}}}
    item{TextButton(onClick={confirm("clear")}){Text("清除本机识别摘要")}}
}

@Composable private fun Detail(h:ErkeHost,id:String,page:String,now:Long,close:()->Unit,confirm:(String)->Unit){
    val p=h.prefs
    val l=GrabLedger(p)
    val r=EnrollmentResults.get(p,id)
    val w=PreheatWatch.get(p,id)
    val watch=page=="watch"||!r.has("id")
    val booked=id in l.ids("booked_ids")
    val excluded=l.excluded(id)
    val title=(if(watch)w else r).optString("title").ifBlank{"活动 $id"}
    AlertDialog(onDismissRequest=close,properties=DialogProperties(usePlatformDefaultWidth=false),
        modifier=Modifier.fillMaxWidth().padding(horizontal=10.dp).widthIn(max=600.dp),
        title={Text(title,style=MaterialTheme.typography.titleMedium)},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(5.dp)){
            Caption("活动 $id"+if(excluded)"  ·  已永久禁止重报" else "")
            if(watch){
                Text(if(w.has("id"))h.preheatMessage(id,now) else p.getString("activity_status_$id","等待学校返回详情").orEmpty())
                if(!excluded)TextButton(onClick={confirm(id)}){Text("不再抢这项活动")}
            }else{
                Text(EnrollmentResults.details(r),fontSize=13.sp,lineHeight=19.sp)
                Caption(EnrollmentResults.source(r))
                if(r.optString("update_reason").isNotBlank())Text(r.optString("update_reason"))
                val req=r.optString("requirements")
                val intro=r.optString("description")
                if(req.isNotBlank()&&!GrabPolicy.plain(intro).contains(GrabPolicy.plain(req))){Heading("参加要求");Text(req)}
                Heading("活动简介")
                Text(r.optString("description").ifBlank{"学校未提供文字简介，可查看学校详情。"},fontSize=13.sp,lineHeight=19.sp)
                Caption(when{r.optLong("ack_at")>0->"已确认收到";r.optString("local_status")=="restored_in_app_not_resent"->"恢复的记录，未重复提醒";r.optLong("local_posted_at")>0->"已提交手机通知，待确认";else->"暂无发送成功记录"})
                if(p.getBoolean("remote_push_enabled",false))Caption(if(r.optLong("remote_accepted_at")>0)"备用推送已由服务器接收" else "备用推送尚未确认")
                if(booked)TextButton(onClick={close();h.chooseWithdrawal(id,title)}){Text("退报与不再抢",color=MaterialTheme.colorScheme.error)}
            }
            if(r.optString("source")!="test")OutlinedButton(onClick={h.startActivity(Intent(h,SchoolPageActivity::class.java).putExtra("activity_id",id))}){Text("打开学校详情")}
        }
    },dismissButton={TextButton(onClick=close){Text("关闭")}},confirmButton={
        if(!watch||w.has("id"))TextButton(onClick={if(watch)PreheatWatch.acknowledge(h,id) else EnrollmentResults.acknowledge(h,id);close()}){Text("我已看到")}
    })
}
