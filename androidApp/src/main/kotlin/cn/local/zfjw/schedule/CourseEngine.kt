package cn.local.zfjw.schedule

import kotlinx.serialization.Serializable
import org.jsoup.Jsoup

@Serializable internal enum class Mode { ALERT, AUTO }
@Serializable internal enum class Stage { WATCH, VERIFY, DONE, PAUSED }
@Serializable internal data class Target(val choice:Choice,val mode:Mode,val nonce:String,val stage:Stage=Stage.WATCH,
    val note:String="等待首次核对",val checked:Long=0,val due:Long=0,val failures:Int=0,val available:Boolean=false,
    val sentAt:Long=0,val alert:String=""){
    val active get()=stage==Stage.WATCH||stage==Stage.VERIFY
    val id get()=choice.key
}
internal fun readable(t:Throwable):String {
    if(t is CourseIssue)return t.reason
    return when(t.message){
        "academic_account_missing"->"请在「我的」保存教务账号"
        "academic_session_expired","academic_login_rejected","academic_external_login","academic_login_changed"->"教务登录未通过，请核对教务账号"
        "academic_login_cooldown","academic_captcha_failed","academic_slider_required"->"教务认证暂未通过，稍后重试或在学校页面登录"
        "academic_rate_limited"->"学校限制查询频率，已延后检查"
        "academic_http_403"->"学校拒绝访问，请在教务系统核对权限"
        else->when(t){
            is org.json.JSONException->"学校返回格式异常，未覆盖原记录"
            is java.net.SocketTimeoutException->"学校响应超时，请稍后重试"
            is java.io.IOException->"暂时连不上教务系统，请检查网络"
            else->"暂时无法核对，请刷新或查看学校页面"
        }
    }
}
/** Persist VERIFY before any write. Unknown outcomes can only read the selected list. */
internal object CourseEngine {
    const val INTERVAL=30000L
    fun failure(t:Target,e:Exception,now:Long):Target{
        val delay=if(e.message=="academic_rate_limited")300000L else (INTERVAL shl t.failures.coerceIn(0,5)).coerceAtMost(900000L)
        val msg=(if(t.stage==Stage.VERIFY)"已停止提交，仅核对结果。 " else "")+readable(e)
        val stop=e is CourseIssue&&t.stage!=Stage.VERIFY
        return t.copy(stage=if(stop)Stage.PAUSED else t.stage,note=msg,failures=t.failures+1,due=now+delay,
            alert=if(stop||t.failures==2||t.stage==Stage.VERIFY&&t.failures==0)msg else t.alert)
    }
    fun check(t:Target,p:CoursePortal,now:Long,claim:(Target)->Boolean):Target {
        if(!t.active)return t
        fun end(message:String,stage:Stage=Stage.DONE)=t.copy(stage=stage,note=message,checked=now,alert=message)
        val found=p.verdict(t.choice)
        if(found!=null)return end(found)
        if(t.stage==Stage.VERIFY){
            val msg="提交结果待核实，尚未在已选中查到。只回查，不重复提交"
            return t.copy(note=msg,checked=now,due=now+if(now-t.sentAt>600000)900000 else 60000,alert=msg,failures=0)
        }
        if(!p.round.open||p.round.key!=t.choice.round.key)return end("本轮已关闭或规则已变，请重新选择",Stage.PAUSED)
        val (c,token)=p.resolve(t.choice)
        val fresh=t.copy(choice=c,checked=now,due=now+INTERVAL,failures=0)
        val ready=c.ready()
        if(t.mode==Mode.ALERT){
            val msg=if(ready)(if(c.round.capped)"发现余量" else "本轮预选开放")+"，仅提醒，未提交" else "等待余量，未提交"
            return fresh.copy(note=msg,available=ready,alert=if(ready&&!t.available)msg else t.alert)
        }
        p.restriction(c)?.let{return end(it,Stage.PAUSED)}
        if(!ready)return fresh.copy(note=if(c.all.any{it.available==null})"余量未知，继续核对" else "等待余量")
        p.refreshChosen()
        p.verdict(c)?.let { return end(it) }
        val data=p.prepare(c,token)
        val pending=fresh.copy(stage=Stage.VERIFY,sentAt=now,note="正在提交并回查，暂不重复提交")
        if(!claim(pending))return t
        val reply=try{p.send(data)}catch(_:Exception){null}
        val flag=reply?.optString("flag").orEmpty()
        val message=Jsoup.parse(reply?.optString("msg").orEmpty()).text().take(100)
        val match=try{p.refreshChosen();p.verdict(c)}catch(_:Exception){null}
        if(match!=null)return pending.copy(stage=Stage.DONE,note=match,alert=match)
        if (flag == "-1") {
            if (c.round.capped) return fresh.copy(note = "提交时名额已满，继续等待")
            return end("学校返回已满，请核对本轮规则", Stage.PAUSED)
        }
        if(flag=="0"&&message.isNotBlank())return end("学校未接受，已暂停。$message",Stage.PAUSED)
        val msg="提交结果待核实，只回查已选，不重复提交"
        return pending.copy(note=msg,alert=msg)
    }
}
