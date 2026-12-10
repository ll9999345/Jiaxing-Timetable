package com.xingheyuzhuan.shiguangschedule

import android.content.Context
import android.content.SharedPreferences
import cn.local.zfjw.schedule.AcademicDataSource
import cn.local.zfjw.schedule.ScheduleData
import com.xingheyuzhuan.shiguangschedule.data.db.main.MainAppDatabase
import com.xingheyuzhuan.shiguangschedule.data.db.main.ProjectionTargetSnapshot
import com.xingheyuzhuan.shiguangschedule.data.model.AppThemeMode
import com.xingheyuzhuan.shiguangschedule.data.model.StartScreen
import com.xingheyuzhuan.shiguangschedule.data.repository.AppSettingsRepository
import com.xingheyuzhuan.shiguangschedule.data.repository.CourseTableRepository
import com.xingheyuzhuan.shiguangschedule.data.repository.TimeSlotRepository
import com.xingheyuzhuan.shiguangschedule.data.sync.ProjectionCourse
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/** Shared by foreground and WorkManager. Automatic changes always retain the previous table. */
internal object CampusScheduleSync {
    private val lock = Mutex()
    fun connectionStamp(p: SharedPreferences): String = CampusSchedulePolicy.hash(if (AcademicDataSource.phone(p))
        "phone|" + p.getString("academic_account_enc", "") else "service|" + p.getString("base", "") + "|" + p.getString("token_enc", "") + "|" + p.getString("token", ""))
    fun cached(p: SharedPreferences): JSONObject = runCatching { JSONObject(p.getString("cache_schedule", "{}")!!) }.getOrDefault(JSONObject())
    fun status(p: SharedPreferences, text: String, pending: Boolean = p.getBoolean("campus_schedule_pending", false)) {
        p.persistChecked { putString("campus_schedule_status", text).putBoolean("campus_schedule_pending", pending) }
    }
    private fun nativeHash(snapshot: ProjectionTargetSnapshot): String = CampusSchedulePolicy.hash(JSONArray()
        .put(snapshot.table.toString()).put(JSONArray(snapshot.courses.sortedBy { it.id }.map { it.copy(weeks = it.weeks.sorted()).toString() }))
        .put(JSONArray(snapshot.slots.sortedBy { it.number }.map { it.toString() })).put(snapshot.config.toString())
        .put(snapshot.record?.payload ?: "").toString())
    private fun sameNativeCourses(snapshot: ProjectionTargetSnapshot, source: JSONObject): Boolean = runCatching {
        // Older imports have no baseline. Only adopt an exact teaching match without personal notes,
        // custom times or recolouring; the current calendar/slots are retained on future updates.
        snapshot.courses.all { !it.isCustomTime && it.remark.isEmpty() && it.color == Math.floorMod(it.name.hashCode(), 7) } &&
            snapshot.courses.map { CampusSchedulePolicy.row(it.name, it.teacher, it.position, it.day,
                requireNotNull(it.startSection), requireNotNull(it.endSection), it.weeks) }.sorted() == CampusSchedulePolicy.rows(source)
    }.getOrDefault(false)
    private fun firstDay(p: SharedPreferences, data: JSONObject, sameTerm: Boolean, snapshot: ProjectionTargetSnapshot?): String? {
        if (sameTerm) snapshot?.config?.semesterStartDate?.let { if (runCatching { LocalDate.parse(it) }.isSuccess) return it }
        val today = runCatching { JSONObject(p.getString("cache_today", "{}")!!) }.getOrDefault(JSONObject())
        val label = data.getJSONObject("term").optString("label")
        val matched = p.getString("phone_calendar_term", "") == label || today.optJSONObject("term")?.optString("label") == label
        return if (matched) ScheduleData.monday(today, p.getString("week1", "") ?: "")?.toString() else null
    }
    suspend fun reconcile(context: Context, p: SharedPreferences, data: JSONObject, previousSource: JSONObject,
                          expectedConnection: String, explicit: Boolean = false, semesterStart: String? = null) = lock.withLock {
        fun current() { check(connectionStamp(p) == expectedConnection) { "academic_connection_changed" } }
        current()
        if (data.optJSONArray("courses") == null) return@withLock
        ScheduleData.validate("schedule", data)
        val signature = CampusSchedulePolicy.signature(data)
        val owner = p.getString("campus_schedule_owner", "")!!
        if (!explicit && signature == p.getString("campus_schedule_signature_v2", "") && owner == expectedConnection) {
            status(p, "学校课表已检查 · ${data.getJSONArray("courses").length()} 条安排", false)
            return@withLock
        }
        val koin = GlobalContext.get()
        val tables = koin.get<CourseTableRepository>(); val settings = koin.get<AppSettingsRepository>()
        val db = koin.get<MainAppDatabase>(); val dao = db.courseProjectionDao()
        val all = withTimeout(15_000) { tables.getAllCourseTables().first { it.isNotEmpty() } }
        val currentId = settings.getAppSettingsOnce().currentCourseTableId
        val managedId = p.getString("campus_table_id", "")!!
        val managed = if (managedId.isNotBlank() && all.any { it.id == managedId }) dao.snapshot(managedId) else null
        val legacy = p.getString("campus_schedule_signature", "")!!
        var baseline = p.getString("campus_schedule_baseline", "")!!
        var previousTerm = p.getString("campus_schedule_term", "")!!
        var owned = owner == expectedConnection
        // Migrate against the cache captured BEFORE this network fetch. Never bless new data as
        // the old baseline, because that could erase an intervening personal edit.
        if (baseline.isBlank() && owner.isBlank() && managed != null && currentId == managedId && legacy.isNotBlank() &&
            runCatching { sameNativeCourses(managed, previousSource) }.getOrDefault(false)) {
            current(); baseline = nativeHash(managed); previousTerm = CampusSchedulePolicy.term(previousSource); owned = true
            p.persistChecked { putString("campus_schedule_baseline", baseline).putString("campus_schedule_owner", expectedConnection)
                .putString("campus_schedule_term", previousTerm).putString("campus_schedule_signature_v2", CampusSchedulePolicy.signature(previousSource)) }
            if (!explicit && signature == CampusSchedulePolicy.signature(previousSource)) { status(p, "学校课表已检查 · ${data.getJSONArray("courses").length()} 条安排", false); return@withLock }
        }
        val initial = legacy.isBlank() && p.getString("campus_schedule_signature_v2", "").isNullOrBlank()
        val sameTerm = previousTerm.isNotBlank() && previousTerm == CampusSchedulePolicy.term(data)
        val first = semesterStart?.takeIf { it.isNotBlank() }?.let {
            require(explicit) { "日期修改需先核对" }
            val date = LocalDate.parse(it.trim()); require(date.dayOfWeek == java.time.DayOfWeek.MONDAY) { "请填写第一周周一的日期" }; date.toString()
        } ?: firstDay(p, data, sameTerm, managed)
        if (!CampusSchedulePolicy.canImportResult(data.getJSONArray("courses").length(), explicit)) {
            status(p, "学校本次返回空课表 · 已保留原课表，请核对后应用", true); return@withLock
        }
        val automatic = CampusSchedulePolicy.mayAutomaticallyApply(sameTerm, currentId == managedId,
            managed != null && baseline.isNotBlank() && baseline == nativeHash(managed), owned, first != null)
        if (!initial && !explicit && !automatic) {
            val reason = when { !owned -> "账号或同步来源已变化"; !sameTerm -> "新学期课表需要核对日期"; currentId != managedId -> "当前正在查看其他课表"; else -> "已保留你的个人修改" }
            status(p, "学校课表有更新 · $reason · 可核对后应用", true); return@withLock
        }
        if (first == null) { status(p, "学校课表已获取 · 学期起始日期尚未核对，已保留原课表", true); return@withLock }
        // A first import may reuse an empty table; every subsequent update creates a retained snapshot.
        val empty = if (initial) all.firstOrNull { dao.snapshot(it.id).courses.isEmpty() } else null
        val oldIds = all.map { it.id }.toSet()
        current()
        val targetId = empty?.id ?: run {
            val stamp = DateTimeFormatter.ofPattern("MM-dd HH:mm").withZone(ZoneId.of("Asia/Shanghai")).format(Instant.now())
            val name = "教务课表 · ${data.getJSONObject("term").optString("label")} · $stamp"
            tables.createNewCourseTable(name)
            withTimeout(15_000) { tables.getAllCourseTables().first { list -> list.any { it.id !in oldIds && it.name == name } }
                .single { it.id !in oldIds && it.name == name }.id }
        }
        var target = dao.snapshot(targetId)
        check(target.courses.isEmpty()) { "目标课表已有内容，已保留" }
        if (cn.local.zfjw.schedule.CampusProfile.XMUT && (!sameTerm || managed == null)) {
            data.optJSONArray("time_slots")?.let { slots ->
                val verified=cn.local.zfjw.schedule.JwParser.timeSlots(JSONArray((0 until slots.length()).map { i ->
                    val v=slots.getJSONObject(i);JSONObject().put("jcmc",v.getInt("number")).put("qssj",v.getString("startTime")).put("jssj",v.getString("endTime"))
                }),data.getJSONArray("courses"))
                koin.get<TimeSlotRepository>().replaceAllForCourseTable(targetId,(0 until verified.length()).map { i ->
                    val v=verified.getJSONObject(i);com.xingheyuzhuan.shiguangschedule.data.db.main.TimeSlot(v.getInt("number"),v.getString("startTime"),v.getString("endTime"),targetId)
                })
                target=dao.snapshot(targetId)
            }
        }
        // Preserve the user's established bell times, calendar and display settings for this term.
        if (sameTerm && managed != null && targetId != managedId) {
            koin.get<TimeSlotRepository>().replaceAllForCourseTable(targetId, managed.slots.map { it.copy(courseTableId = targetId) })
            managed.config?.let { settings.insertOrUpdateCourseConfig(it.copy(courseTableId = targetId)) }
            target = dao.snapshot(targetId)
        }
        val courses = data.getJSONArray("courses")
        val numbers = target.slots.map { it.number }.toSet()
        val rows = (0 until courses.length()).map { i ->
            val c = courses.getJSONObject(i); val periods = c.getJSONArray("periods"); val weeks = c.getJSONArray("weeks")
            check((periods.getInt(0)..periods.getInt(1)).all { it in numbers }) { "学校节次超出当前作息，请先核对" }
            ProjectionCourse(UUID.randomUUID().toString(), c.getString("name").trim(), c.optString("teacher").trim(), c.optString("location").trim(),
                c.getInt("weekday"), periods.getInt(0), periods.getInt(1), (0 until weeks.length()).map { weeks.getInt(it) }.distinct().sorted(), Math.floorMod(c.getString("name").trim().hashCode(), 7))
        }
        current()
        dao.commit(target, rows, null)
        val config = requireNotNull(settings.getCourseConfigOnce(targetId))
        settings.insertOrUpdateCourseConfig(config.copy(semesterStartDate = first, showWeekends = if (initial) true else config.showWeekends,
            semesterTotalWeeks = maxOf(config.semesterTotalWeeks, 20, rows.flatMap { it.weeks }.maxOrNull() ?: 20)))
        current()
        // No switch if the user changed their current table or its contents while this snapshot was prepared.
        val targetUnchanged = managed == null || dao.snapshot(managedId) == managed
        if (settings.getAppSettingsOnce().currentCourseTableId != currentId || (!initial && !explicit && !targetUnchanged)) {
            status(p, "学校课表已保存 · 当前课表刚有修改，请核对后应用", true); return@withLock
        }
        settings.selectCourseTable(targetId)
        if (initial) settings.insertOrUpdateAppSettings(settings.getAppSettingsOnce().copy(themeMode = AppThemeMode.DARK,
            startScreen = StartScreen.COURSE_SCHEDULE, showNonCurrentWeekCourses = false))
        current()
        val after = dao.snapshot(targetId)
        p.persistChecked { putString("campus_schedule_signature", CampusSchedulePolicy.legacySignature(data))
            .putString("campus_schedule_signature_v2", signature).putString("campus_schedule_baseline", nativeHash(after))
            .putString("campus_schedule_owner", expectedConnection).putString("campus_schedule_term", CampusSchedulePolicy.term(data))
            .putString("campus_table_id", targetId).putString("phone_calendar_term", data.getJSONObject("term").optString("label"))
            .putString("week1", first).putString("campus_schedule_status", "课表已${if (automatic) "自动更新" else "同步"} · ${rows.size} 条安排 · 原课表已保留")
            .putBoolean("campus_schedule_pending", false).putLong("campus_schedule_applied_at", System.currentTimeMillis()) }
    }
}
