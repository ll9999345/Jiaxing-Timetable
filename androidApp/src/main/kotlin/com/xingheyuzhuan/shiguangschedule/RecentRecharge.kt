package com.xingheyuzhuan.shiguangschedule

import androidx.core.content.edit

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageEventsQuery
import android.app.usage.UsageStatsManager
import android.content.Context
import android.os.Build
import android.os.Process
import android.os.SystemClock
import android.provider.Settings

/** A local navigation hint. No account, amount, payment code or web session.
 * A new boot or a clock discontinuity makes old usage timestamps ambiguous.
 * There is deliberately no age limit. */
internal data class RechargeVisit(
    val started: Long, val reached: Long, val elapsed: Long, val boot: Int, val confirmedReturn: Boolean = false
) {
    fun valid(now: Long, uptime: Long, currentBoot: Int): Boolean =
        boot >= 0 && boot == currentBoot && started > 0 && reached >= started &&
        elapsed > 0 && uptime >= elapsed && now >= reached &&
        kotlin.math.abs((now-reached)-(uptime-elapsed)) <= 1500
}

/** Only a web window opened by this visit and subsequently left in the
 * background qualifies. Only the isolated mini-program task can intervene. */
internal class RechargeHistory(private val visit: RechargeVisit) {
    private var opened = false
    private var paused = false
    private var rejected = false
    private var last = Long.MIN_VALUE

    private var launcherSeen = false
    private var launcherPaused = false

    fun window(time: Long, resume: Boolean, name: String?) {
        if(time < visit.started)return
        // A deliberate return can briefly resume the WeChat launcher before
        // restoring its web task. Admit exactly one paired transition, only
        // around the verified title/domain. Usage events can trail the visible
        // title. Apply the same 250 ms tolerance as the web resume below.
        // Later launcher visits still veto.
        if(visit.confirmedReturn && !opened && name=="com.tencent.mm.ui.LauncherUI") {
            if(time<last || time>visit.reached+250 || time-visit.started>1500 ||
                (if(resume) launcherSeen else !launcherSeen || launcherPaused))rejected=true
            if(resume)launcherSeen=true else launcherPaused=true
            last=time
            return
        }
        if(launcherSeen && !opened && (!launcherPaused || !resume || name!=RecentRecharge.WEB ||
                time-visit.started>1500 || time>visit.reached+250))rejected=true
        val separate = name == "com.tencent.mm.plugin.base.stub.WXShortcutEntryActivity" ||
            (name != null && mini.matches(name))
        event(time, resume, name == RecentRecharge.WEB, separate)
    }

    companion object {
        private val mini = Regex("""com\.tencent\.mm\.plugin\.appbrand\.ui\.AppBrandUI[0-9]{0,2}""")
    }

    fun event(time: Long, resume: Boolean, isWeb: Boolean, separate: Boolean = false) {
        if(time < visit.started)return
        if(time < last)rejected=true
        last=time
        // This phone keeps the program in a different task. Its launcher and
        // program never count as proof of a web visit. The title/domain check
        // on return is still required. Chat and all other windows invalidate.
        if(separate && opened && paused)return
        if(resume) {
            if(opened || !isWeb || time>visit.reached+250)rejected=true
            opened=true
        } else if(opened && isWeb) {
            if(time<visit.reached)rejected=true
            paused=true
        }
    }
    fun invalid()=rejected
    fun reusable()=opened && paused && !rejected
}

internal object RecentRecharge {
    const val WEB="com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI"
    private fun prefs(c:Context)=c.getSharedPreferences("last_campus_window",Context.MODE_PRIVATE)
    private fun boot(c:Context)=Settings.Global.getInt(c.contentResolver,Settings.Global.BOOT_COUNT,-1)
    fun clear(c:Context){prefs(c).edit { clear() }}

    fun mark(c:Context,started:Long,confirmedReturn:Boolean=false) {
        if(!allowed(c)){clear(c);return}
        prefs(c).edit { putLong("start",started).putLong("seen",System.currentTimeMillis())
            .putLong("elapsed",SystemClock.elapsedRealtime()).putInt("boot",boot(c)).putBoolean("confirmedReturn",confirmedReturn) }
    }
    @Suppress("DEPRECATION")
    fun allowed(c:Context):Boolean {
        if(Build.VERSION.SDK_INT<35)return false
        return runCatching {
            c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,Process.myUid(),c.packageName
            )==AppOpsManager.MODE_ALLOWED
        }.getOrDefault(false)
    }

    // Called only on a deliberate recharge tap. Filter at the OS boundary.
    // On older Android never fall back to querying the whole device.
    fun take(c:Context):RechargeVisit? {
        val store=prefs(c)
        if(!store.contains("start"))return null
        val previous=RechargeVisit(store.getLong("start",0),store.getLong("seen",0),
            store.getLong("elapsed",0),store.getInt("boot",-1),store.getBoolean("confirmedReturn",false))
        clear(c)
        val now=System.currentTimeMillis()
        if(Build.VERSION.SDK_INT<35 || !previous.valid(now,SystemClock.elapsedRealtime(),boot(c)) || !allowed(c))return null
        return runCatching {
            val query=UsageEventsQuery.Builder(previous.started,now+1)
                .setPackageNames(WechatRoutes.wx)
                .setEventTypes(UsageEvents.Event.ACTIVITY_RESUMED,UsageEvents.Event.ACTIVITY_PAUSED)
                .build()
            val events=c.getSystemService(UsageStatsManager::class.java).queryEvents(query) ?: return null
            val event=UsageEvents.Event()
            val history=RechargeHistory(previous)
            while(events.hasNextEvent()) {
                if(!events.getNextEvent(event) || event.packageName!=WechatRoutes.wx)return null
                history.window(event.timeStamp,event.eventType==UsageEvents.Event.ACTIVITY_RESUMED,event.className)
                if(history.invalid() && android.util.Log.isLoggable("TimetableNav",android.util.Log.DEBUG))
                    android.util.Log.d("TimetableNav","history changed confirmed="+previous.confirmedReturn+
                        " offsetMs="+(event.timeStamp-previous.reached))
                if(history.invalid())return null
            }
            previous.takeIf { history.reusable() }
        }.getOrNull()
    }
}
