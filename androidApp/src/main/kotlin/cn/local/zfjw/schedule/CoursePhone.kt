package cn.local.zfjw.schedule

import com.xingheyuzhuan.shiguangschedule.persistChecked

import android.app.*
import android.content.*
import android.os.IBinder
import android.webkit.CookieManager
import androidx.work.*
import com.xingheyuzhuan.shiguangschedule.MainActivity
import com.xingheyuzhuan.shiguangschedule.R
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicBoolean

internal fun owner(c:Context)=AcademicAccount.load(c).optString("user").trim()
private fun hash(s:String)=MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).joinToString(""){"%02x".format(it)}
private val codec=Json{ignoreUnknownKeys=true;encodeDefaults=true}
private class PhoneWire(val c:Context,val user:String):CourseWire{
    private val jw=JwClient(c)
    private val jar=CookieManager.getInstance()
    private var session=""
    private fun cookie()=jar.getCookie(JwClient.BASE+entry(user)).orEmpty()
    override fun read(path:String,fields:Map<String,String>?):String{
        requireCourse(!CampusProfile.XMUT&&user.isNotEmpty()&&owner(c)==user,"请先在我的核对嘉大教务账号")
        require(path==entry(user)||path in listOf("_cxZzxkYzbDisplay","_cxZzxkYzbChoosedDisplay","_cxZzxkYzbPartDisplay",
            "jk_cxJxbWithKchZzxkYzb","_xkZyDisplayZzxkYzbZjxb","_cxCtKcZyZzxkYzb").map{PREFIX+it+".html"+MODULE})
        if(path==entry(user))jw.ensure()
        val r=jw.request(path,fields)
        if(r.url.contains("login_slogin")||r.text().contains("id=\"yhm\""))throw IOException("academic_session_expired")
        if(path==entry(user))session=cookie()
        if(r.text().trim()=="0")throw CourseIssue("学校未允许本次查询，请在教务系统核对")
        return r.text()
    }
    override fun submit(fields:Map<String,String>):String{
        // No redirects, login replay, or buffered automatic POST retries on this path.
        requireCourse(owner(c)==user&&session.isNotBlank()&&cookie()==session,"教务会话已变，未继续提交")
        val conn=URL(JwClient.BASE+SAVE).openConnection() as HttpURLConnection
        try{
            conn.connectTimeout=8000;conn.readTimeout=16000;conn.instanceFollowRedirects=false
            conn.requestMethod="POST";conn.doOutput=true
            conn.setRequestProperty("Origin",JwClient.BASE);conn.setRequestProperty("Referer",JwClient.BASE+entry(user))
            conn.setRequestProperty("Cookie",session);conn.setRequestProperty("X-Requested-With","XMLHttpRequest")
            conn.setRequestProperty("Content-Type","application/x-www-form-urlencoded;charset=UTF-8")
            conn.setRequestProperty("Accept","application/json, text/plain, */*")
            val bytes=JwClient.form(fields).toByteArray()
            conn.setFixedLengthStreamingMode(bytes.size)
            conn.outputStream.use{it.write(bytes)}
            if(conn.responseCode!=200)throw IOException("unconfirmed")
            return conn.inputStream.bufferedReader().use{it.readText()}
        }finally{conn.disconnect()}
    }
}
internal fun portal(c:Context,user:String,control:String=""):CoursePortal {
    if(user.isBlank())throw IOException("academic_account_missing")
    return CoursePortal(PhoneWire(c.applicationContext,user),user).load(control)
}
internal const val SHOW_COURSES="campus.SHOW_COURSES"
internal object CourseJobs {
    const val ALERTS="course_selection_results"
    const val STATUS="course_selection_status"
    private const val WORK="jw_course_watch"
    private val lock=Any()
    private val checking=AtomicBoolean()
    private val executor=Executors.newSingleThreadScheduledExecutor()
    private var loop:ScheduledFuture<*>?=null
    val changes=MutableStateFlow(0L)
    @Volatile var foreground=false
    @Volatile var erke=false
    @Volatile var limited=false
    val openWatch = MutableStateFlow(false)
    @Volatile private var retryAfter = 0L
    @Volatile private var nextCheck = 0L
    private fun prefs(c:Context)=c.getSharedPreferences("jw_course_targets",0)
    private fun key(user:String)="targets_"+hash(user)
    fun targets(c:Context,user:String):List<Target> = synchronized(lock){
        codec.decodeFromString<List<Target>>(prefs(c).getString(key(user),"[]")?:"[]")
    }
    private fun save(c:Context,user:String,rows:List<Target>){
        prefs(c).persistChecked { putString(key(user),codec.encodeToString(rows)) }
        nextCheck = rows.filter { it.active }.minOfOrNull { it.due } ?: 0L
        changes.value=System.nanoTime()
    }
    fun channels(c:Context){
        val nm=c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(ALERTS,"选课余量与结果",NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(STATUS,"抢课监视状态",NotificationManager.IMPORTANCE_LOW))
    }
    fun notifications(c:Context):Boolean{
        val nm=c.getSystemService(NotificationManager::class.java)
        return nm.areNotificationsEnabled()&&nm.getNotificationChannel(ALERTS)?.importance!=NotificationManager.IMPORTANCE_NONE
    }
    fun intent(c:Context):PendingIntent=PendingIntent.getActivity(c,83101,Intent(c,MainActivity::class.java).setAction(SHOW_COURSES),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun notify(c:Context,t:Target){
        if(!notifications(c))return
        val a=t.choice
        val line=t.alert+" · "+a.main.number+" · "+a.availability()
        runCatching{c.getSystemService(NotificationManager::class.java).notify("course:"+t.id,83102,Notification.Builder(c,ALERTS)
            .setSmallIcon(R.drawable.ic_erke_notice).setContentTitle("选课 · "+a.course.title).setContentText(line)
            .setStyle(Notification.BigTextStyle().bigText(line+"\n"+a.main.info())).setContentIntent(intent(c)).setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE).build())}
    }
    fun add(c:Context,user:String,choice:Choice,mode:Mode){
        synchronized(lock){
            requireCourse(owner(c)==user&&user.isNotBlank(),"教务账号变化，请刷新")
            val all=targets(c,user)
            requireCourse(all.none{it.id==choice.key&&it.stage==Stage.VERIFY},"上次结果待核实，不能再提交")
            requireCourse(all.none{it.active&&it.id!=choice.key&&it.choice.course.key==choice.course.key&&it.mode==Mode.AUTO&&mode==Mode.AUTO},"同一门课只能自动选一个班，请先停止原目标")
            requireCourse(all.none { it.id == choice.key && it.active }, "这个班已经在监视中，请先在监视页核对")
            val task=Target(choice,mode,UUID.randomUUID().toString())
            save(c,user,listOf(task)+all.filterNot{it.id==task.id})
        }
        runCatching { resume(c) }
        kick(c)
    }
    fun remove(c:Context,user:String,t:Target){
        synchronized(lock){
            val old=targets(c,user)
            requireCourse(old.none{it.nonce==t.nonce&&it.stage==Stage.VERIFY},"提交结果待核实，请先核对学校已选")
            save(c,user,old.filterNot{it.nonce==t.nonce})
            c.getSystemService(NotificationManager::class.java).cancel("course:"+t.id,83102)
        }
        resume(c)
    }
    fun resolveManually(c:Context,user:String,t:Target){
        synchronized(lock){
            save(c,user,targets(c,user).map{if(it.nonce==t.nonce&&it.stage==Stage.VERIFY)it.copy(stage=Stage.PAUSED,note="已手动结束核对，不再提交") else it})
        }
        resume(c)
    }
    fun accountLeaving(c:Context,user:String){
        if(user.isBlank())return
        synchronized(lock){
            val old=targets(c,user)
            nextCheck = 0L
            retryAfter = 0L
            if(old.isNotEmpty())save(c,user,old.map{if(it.stage==Stage.WATCH)it.copy(stage=Stage.PAUSED,note="账号切换，需重新确认",nonce=UUID.randomUUID().toString())else it})
        }
    }
    private fun replace(c:Context,user:String,original:Target,next:Target,claim:Boolean=false):Boolean=synchronized(lock){
        if(owner(c)!=user)return@synchronized false
        val all=targets(c,user)
        val old=all.singleOrNull{it.nonce==original.nonce}?:return@synchronized false
        if(!old.active||claim&&(old.mode!=Mode.AUTO||old.stage!=Stage.WATCH||!old.choice.same(next.choice)))return@synchronized false
        save(c,user,all.map{if(it.nonce==old.nonce)next else it})
        if(next.alert.isNotBlank()&&(next.alert!=old.alert||next.available&&!old.available))notify(c,next)
        true
    }
    fun active(c:Context):Boolean{
        val u=owner(c);return u.isNotEmpty()&&targets(c,u).any{it.active}
    }
    fun kick(context:Context,force:Boolean=false){
        val c=context.applicationContext
        executor.execute{runCatching{scan(c,force)}}
    }
    fun scan(c:Context,force:Boolean=false){
        if(!checking.compareAndSet(false,true))return
        try{
            val user=owner(c);if(user.isBlank())return
            if (System.currentTimeMillis() < retryAfter) return
            val activeRows = targets(c, user).filter { it.active }
            nextCheck = activeRows.minOfOrNull { it.due } ?: 0L
            val due = activeRows.filter { it.due <= System.currentTimeMillis() || force && it.failures == 0 }
            for(t in due){
                if(owner(c)!=user)break
                val now=System.currentTimeMillis()
                val next=try{
                    val control=t.choice.round.key.substringAfterLast('|')
                    val p=portal(c,user,if(t.stage==Stage.VERIFY)"" else control)
                    CourseEngine.check(t,p,now){pending->replace(c,user,t,pending,true)}
                }catch(e:Exception){
                    // A failure after a persisted claim must never return the task to automatic mode.
                    val latest=targets(c,user).find{it.nonce==t.nonce}?:continue
                    CourseEngine.failure(latest,e,now)
                }
                replace(c,user,t,next)
                if (next.failures > 0 && next.stage != Stage.PAUSED) {
                    retryAfter = if (next.note.contains("限制查询频率")) next.due else now + CourseEngine.INTERVAL
                    break
                }
            }
        }finally{
            checking.set(false)
            if(!active(c))idle(c)
        }
    }
    private fun idle(c:Context)=synchronized(lock){
        if(!active(c)){
            loop?.cancel(false);loop=null
            WorkManager.getInstance(c).cancelUniqueWork(WORK)
            c.stopService(Intent(c,CourseService::class.java))
        }
    }
    private fun schedule(c:Context)=synchronized(lock){
        if (loop == null || loop!!.isDone) {
            loop = executor.scheduleWithFixedDelay({
                val now = System.currentTimeMillis()
                // Skip key-store access and JSON decoding between actual checks.
                if ((foreground || erke) && now >= retryAfter && now >= nextCheck) {
                    runCatching { scan(c) }
                }
            }, 1, 3, TimeUnit.SECONDS)
        }
    }
    fun resume(context:Context){
        val c=context.applicationContext
        if(!active(c)){idle(c);return}
        channels(c)
        val req=PeriodicWorkRequestBuilder<CourseWorker>(15,TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build()
        WorkManager.getInstance(c).enqueueUniquePeriodicWork(WORK,ExistingPeriodicWorkPolicy.KEEP,req)
        schedule(c)
        if(!erke&&!foreground)runCatching{c.startForegroundService(Intent(c,CourseService::class.java))}.onFailure{limited=true}
    }
    fun erkeState(context:Context,on:Boolean){
        erke=on
        val c=context.applicationContext
        if(on&&active(c))resume(c)
        if(on&&foreground)c.stopService(Intent(c,CourseService::class.java))
        if(!on&&active(c))resume(c)
    }
}
class CourseService:Service(){
    override fun onBind(intent:Intent?):IBinder?=null
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        CourseJobs.channels(this)
        val n=Notification.Builder(this,CourseJobs.STATUS).setSmallIcon(R.drawable.ic_erke_notice)
            .setContentTitle("抢课监视").setContentText("点开查看目标、实际检查时间或停止监视").setContentIntent(CourseJobs.intent(this)).setOngoing(true).build()
        try{startForeground(83100,n)}catch(_:RuntimeException){CourseJobs.limited=true;stopSelf();return START_NOT_STICKY}
        CourseJobs.foreground=true;CourseJobs.limited=false
        if(CourseJobs.erke||!CourseJobs.active(this)){stopSelf();return START_NOT_STICKY}
        CourseJobs.resume(this);CourseJobs.kick(this)
        return START_STICKY
    }
    override fun onTimeout(startId:Int,fgsType:Int){CourseJobs.limited=true;stopForeground(STOP_FOREGROUND_REMOVE);stopSelf()}
    override fun onDestroy(){CourseJobs.foreground=false;super.onDestroy()}
}
class CourseWorker(c:Context,params:WorkerParameters):Worker(c,params){
    override fun doWork():Result=try{CourseJobs.scan(applicationContext);Result.success()}catch(_:Exception){Result.retry()}
}
