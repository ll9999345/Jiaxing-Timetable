package com.xingheyuzhuan.shiguangschedule

import androidx.core.net.toUri

import androidx.core.content.edit

import android.app.AlertDialog
import android.content.Intent
import androidx.lifecycle.lifecycleScope
import cn.local.zfjw.schedule.*
import com.xingheyuzhuan.shiguangschedule.ui.campus.*
import kotlinx.coroutines.*
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Lifecycle-bound adapter; phone mode talks directly to the school. */
class CampusController(private val activity: MainActivity) {
    private val p = activity.getSharedPreferences("zfjw", 0)
    private val scope = activity.lifecycleScope
    private var syncing = false
    private var queuedAccountRefresh = false
    private var noticeError = ""
    private var gradeError = ""
    private var examError = ""
    private val keys = listOf("schedule", "today", "grades", "exams", "notices")
    private var lastStarted = 0L
    private var retry: Job? = null
    private var gradeFailedAt = 0L
    private var noticeFailedAt = 0L
    private var examFailedAt = 0L
    private val cacheListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if(key?.startsWith("saved_")==true || key=="campus_schedule_status" || key=="campus_schedule_pending") publish()
    }
    private val network = activity.getSystemService(android.net.ConnectivityManager::class.java)
    private val networkCallback = object: android.net.ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network:android.net.Network) { activity.runOnUiThread { if(activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))refresh(true) } }
    }
    private val renderer = Dispatchers.Default.limitedParallelism(1)
    private var publication: Job? = null
    private var detached = false
    private var lastRaw: List<String>? = null
    private var lastData = CampusState()
    private fun json(raw: String) = runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
    private fun saved(key: String): String = p.getLong("saved_$key", 0).let { if(it == 0L) "尚未同步" else Instant.ofEpochMilli(it).atZone(ZoneId.of("Asia/Shanghai")).format(DateTimeFormatter.ofPattern("MM-dd HH:mm")) }
    fun attach() {
        p.registerOnSharedPreferenceChangeListener(cacheListener)
        runCatching { network.registerDefaultNetworkCallback(networkCallback) }
        runCatching { SchoolAccount.consumePrivateImport(activity) }
        runCatching { AcademicAccount.consumePrivateImport(activity) }
        fun filterKey(grades: Boolean) = if (grades) "ui_grade_term" else "ui_notice_source"
        CampusHub.filterFor = { p.getString(filterKey(it), "").orEmpty() }
        CampusHub.saveFilter = { grades, value -> p.edit { putString(filterKey(grades), value) } }
        CampusHub.refresh = { refresh(true,true) }
        CampusHub.openNotice = { notice ->
            if(NoticeLogin.supported(notice.url)) activity.startActivity(Intent(activity, NoticeActivity::class.java).putExtra("url",notice.url).putExtra("title",notice.title))
            else {
                val uri=notice.url.toUri()
                if(uri.scheme in listOf("https","http") && !uri.host.isNullOrBlank()) runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW,uri)) }
            }
        }
        CampusHub.account = { if(!syncing) SchoolDialogs.account(activity) { publish() } }
        CampusHub.academicAccount = { SchoolDialogs.academicAccount(activity) { publish();queuedAccountRefresh=true;refresh(true,true) } }
        CampusHub.connection = { if(!syncing) SchoolDialogs.connection(activity) { publish();refresh(true) } }
        CampusHub.applySchedule = { reviewSchedule() }
        AcademicSyncWorker.schedule(activity)
        publish()
        SchoolDialogs.previewIntro(activity)
        scope.launch { while(isActive) { delay(60_000);if(activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))refresh(true) } }
        scope.launch {
            try { withContext(Dispatchers.IO) { importSchedule(false) } } catch(e: Exception) { CampusScheduleSync.status(p,"课表载入未完成，可点击同步重试");publish() }
            refresh(true)
        }
    }
    private fun publish() {
        if(gradeFailedAt>0 && p.getLong("saved_grades",0)>gradeFailedAt){gradeError="";gradeFailedAt=0}
        if(noticeFailedAt>0 && p.getLong("saved_notices",0)>noticeFailedAt){noticeError="";noticeFailedAt=0}
        if(examFailedAt>0 && p.getLong("saved_exams",0)>examFailedAt){examError="";examFailedAt=0}
        if (detached) return
        publication?.cancel()
        val busy = syncing
        val noticeIssue = noticeError
        val gradeIssue = gradeError
        val examIssue = examError
        publication = scope.launch {
            val snapshot = withContext(renderer) {
                val raw = listOf("notices", "grades", "exams", "gpa").map { p.getString("cache_$it", "{}").orEmpty() }
                if (lastRaw != raw) {
                    lastData = parse(raw)
                    lastRaw = raw
                }
                lastData.copy(
                    syncing = busy, noticeSaved = saved("notices"), gradeSaved = saved("grades"), examSaved = saved("exams"),
                    noticeError = noticeIssue, gradeError = gradeIssue, examError = examIssue,
                    scheduleStatus = p.getString("campus_schedule_status", "").orEmpty(),
                    accountSaved = SchoolAccount.saved(activity), academicAccountSaved = AcademicAccount.saved(activity),
                    phoneDirect = AcademicDataSource.phone(p), connected = AcademicDataSource.configured(activity),
                    schedulePending = p.getBoolean("campus_schedule_pending", false)
                )
            }
            if (!detached) CampusHub.state.value = snapshot
        }
    }

    private val configuredSources by lazy {
        runCatching {
            val rows = org.json.JSONArray(activity.assets.open(CampusProfile.NOTICE_ASSET)
                .bufferedReader().use { it.readText() })
            (0 until rows.length()).map { rows.getJSONObject(it).getString("name") }
        }.getOrDefault(emptyList())
    }

    private fun parse(raw: List<String>): CampusState {
        val notices = json(raw[0])
        val n = notices.optJSONArray("items")
        val repeats = mutableMapOf<String, Int>()
        fun stableId(vararg fields: String): String {
            val base = fields.joinToString("|") { it.length.toString() + ":" + it }
            val count = repeats.getOrElse(base) { 0 }
            repeats[base] = count + 1
            return "$base#$count"
        }
        val sources = notices.optJSONArray("sources")
        val g = json(raw[1]).optJSONArray("grades")
        val examData=json(raw[2]);val exams=examData.optJSONArray("exams")
        val stats = json(raw[3])
        val terms = stats.optJSONArray("by_term")
        val termStats = (0 until (terms?.length() ?: 0)).mapNotNull { i -> terms?.optJSONObject(i)?.let { t ->
            t.optString("term") to CampusStats(t.optString("gpa","—"),t.optString("credits","—"),t.optString("average","—"),t.optString("courses","—")) } }.toMap()
        return CampusState(
            schoolName=CampusProfile.NAME,noticeAuthSupported=!CampusProfile.XMUT,accessHint=CampusProfile.ACCESS_HINT,
            configuredSources=configuredSources,
            prioritySources=if(CampusProfile.XMUT) listOf("教务处","学校通知","信息中心") else priorityNoticeSources,
            noticeSources=(0 until (sources?.length() ?: 0)).mapNotNull { i -> sources?.optJSONObject(i)?.let { s -> CampusNoticeSource(s.optString("name"),s.optString("status"),s.optInt("count"),s.optString("error")) } },
            exams = (0 until (exams?.length() ?: 0)).mapNotNull { i -> exams?.optJSONObject(i)?.let { e -> CampusExam(e.optString("name"),e.optString("time"),e.optString("location"),e.optString("seat"),e.optString("mode")) } }.sortedBy { Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}").find(it.time)?.value ?: "9999" },
            examTerm=examData.optJSONObject("term")?.optString("label","") ?: "",
            notices = (0 until (n?.length() ?: 0)).mapNotNull { i -> n?.optJSONObject(i)?.let { row ->
                CampusNotice(stableId(row.optString("source"), row.optString("key"), row.optString("url")), row.optString("title").removeSuffix(" new"), row.optString("source"), row.optString("date"),row.optString("url")) } },
            grades = (0 until (g?.length() ?: 0)).mapNotNull { i -> g?.optJSONObject(i)?.let { row ->
                CampusGrade(stableId(row.optString("term"), row.optString("name")),row.optString("name"),row.optString("term"),row.optString("score"),row.optString("credit"),row.optString("gpa")) } },
            gpa = stats.optString("gpa","—"),credits = stats.optString("credits","—"),average = stats.optString("average","—"),totalCourses = stats.optString("courses","—"),termStats = termStats,
        )
    }
    fun networkDenied(){gradeFailedAt=System.currentTimeMillis();noticeFailedAt=gradeFailedAt;examFailedAt=gradeFailedAt;noticeError="需要允许局域网访问，才能连接 Mac 教务服务。点击同步可重新授权。";gradeError=noticeError;examError=noticeError;CampusScheduleSync.status(p,noticeError);publish()}
    fun resume(){publish();if(System.currentTimeMillis()-lastStarted>30_000 || noticeError.isNotEmpty() || gradeError.isNotEmpty() || examError.isNotEmpty())refresh(true)}
    fun refresh(force: Boolean, fromUser: Boolean = false) {
        if (syncing || detached) return
        if(!AcademicDataSource.configured(activity)){CampusScheduleSync.status(p,"请先在“同步方式”中选择手机直接同步");publish();return}
        if(!AcademicDataSource.phone(p)&&android.os.Build.VERSION.SDK_INT>=37&&activity.checkSelfPermission("android.permission.ACCESS_LOCAL_NETWORK")!=android.content.pm.PackageManager.PERMISSION_GRANTED) {
            networkDenied()
            if(fromUser||!p.getBoolean("local_permission_asked",false)){p.edit { putBoolean("local_permission_asked",true) };activity.requestLanPermission()}
            return
        }
        if(!AcademicSyncWorker.BUSY.compareAndSet(false,true))return
        retry?.cancel()
        queuedAccountRefresh=false
        lastStarted=System.currentTimeMillis();syncing=true;publish()
        scope.launch {
            try {
                val source=AcademicDataSource(activity)
                val connection=CampusScheduleSync.connectionStamp(p)
                for(key in keys) {
                    try {
                        val (previous, value) = withContext(Dispatchers.IO) {
                            val previous = if (key == "schedule") CampusScheduleSync.cached(p) else JSONObject()
                            val fresh = source.get(key, force)
                            AcademicSyncWorker.saveCurrent(p, key, fresh, connection)
                            previous to fresh
                        }
                        if (CampusScheduleSync.connectionStamp(p) != connection) break
                        when(key){"notices"->noticeError="";"grades"->gradeError="";"exams"->examError="";"schedule"->withContext(Dispatchers.IO) { CampusScheduleSync.reconcile(activity,p,value,previous,connection) }}
                    } catch(cancel: CancellationException){throw cancel}
                    catch(e: Exception){if (CampusScheduleSync.connectionStamp(p) != connection) break;val message=AcademicDataSource.problem(e,AcademicDataSource.phone(p));when(key){"notices"->{noticeError=message;noticeFailedAt=System.currentTimeMillis()};"grades"->{gradeError=message;gradeFailedAt=System.currentTimeMillis()};"exams"->{examError=message;examFailedAt=System.currentTimeMillis()};"schedule"->CampusScheduleSync.status(p,"离线课表 · 保留上次内容（${saved("schedule")}） · $message")}}
                    publish()
                }
            }catch(cancel: CancellationException){throw cancel}
            catch(e: Exception){noticeError=AcademicDataSource.problem(e,AcademicDataSource.phone(p));gradeError=noticeError;examError=noticeError}
            finally{syncing=false;AcademicSyncWorker.BUSY.set(false);publish()
                if(queuedAccountRefresh)scope.launch { refresh(true,true) }
                else if((!AcademicDataSource.phone(p)||AcademicAccount.saved(activity))&&(noticeError.isNotEmpty()||gradeError.isNotEmpty()||examError.isNotEmpty())&&activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) {
                    retry = scope.launch {
                        delay(15_000)
                        retry = null
                        if (!syncing && activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)) refresh(true)
                    }
                }
            }
        }
    }
    private suspend fun importSchedule(applyUpdate: Boolean) {
        val data=CampusScheduleSync.cached(p)
        CampusScheduleSync.reconcile(activity,p,data,data,CampusScheduleSync.connectionStamp(p),applyUpdate)
    }
    private fun reviewSchedule() {
        val selected=CampusScheduleSync.cached(p)
        val connection=CampusScheduleSync.connectionStamp(p)
        val courses=selected.optJSONArray("courses") ?: return
        val overview=(0 until courses.length()).map { courses.getJSONObject(it).optString("name") }.distinct().joinToString("、")
        val bellNote=if(!CampusProfile.XMUT) "" else if(selected.optJSONArray("time_slots")!=null) "\n已读取学校节次时间；同学期个人作息修改保留。" else "\n尚未读到学校作息；应用后请到“我的 → 作息设置”核对时间，不能把默认时间当作学校时间。"
        val firstWeek = android.widget.EditText(activity).apply {
            hint="第一周周一日期 YYYY-MM-DD（同学期可留空沿用）"
            inputType=android.text.InputType.TYPE_CLASS_DATETIME or android.text.InputType.TYPE_DATETIME_VARIATION_DATE
            if(p.getString("phone_calendar_term","")==selected.optJSONObject("term")?.optString("label")) setText(p.getString("week1",""))
        }
        AlertDialog.Builder(activity).setTitle("应用学校最新课表").setMessage("共 ${courses.length()} 条课程安排：\n$overview\n\n将创建并切换到更新后的课表；原课表和个人修改保留在“我的 → 课表管理”中。新学期请填写已核对的第一周周一日期。$bellNote")
            .setView(firstWeek)
            .setPositiveButton("应用更新") { _,_ -> scope.launch { try{CampusScheduleSync.reconcile(activity,p,selected,selected,connection,true,firstWeek.text.toString())}catch(e:Exception){CampusScheduleSync.status(p,if(e is java.time.DateTimeException || e is IllegalArgumentException)"日期或课表信息需要核对，原课表已保留" else "更新未完成，原课表已保留")};publish() } }.setNegativeButton("稍后",null).show()
    }
    fun detach(){detached=true;retry?.cancel();publication?.cancel();CampusHub.filterFor={ "" };CampusHub.saveFilter={ _, _ -> };p.unregisterOnSharedPreferenceChangeListener(cacheListener);runCatching { network.unregisterNetworkCallback(networkCallback) };CampusHub.refresh={};CampusHub.openNotice={};CampusHub.account={};CampusHub.academicAccount={};CampusHub.connection={};CampusHub.applySchedule={}}
}
