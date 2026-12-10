package com.xingheyuzhuan.shiguangschedule

import android.accessibilityservice.*
import android.app.KeyguardManager
import android.content.Intent
import android.graphics.*
import android.os.*
import android.view.accessibility.*
import com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction
import com.xingheyuzhuan.shiguangschedule.CardMenu.Step
import kotlinx.coroutines.flow.MutableStateFlow
import java.util.concurrent.Executors

/** Only the foreground WeChat navigation window is eligible. No screenshot files,
 * text entry, clipboard, payment confirmation, network requests or coordinate fallbacks. */
class RechargeEntryService : AccessibilityService() {
    companion object {
        private const val NAVIGATION_MS=12000L
        val connected=MutableStateFlow(false)
        private var instance:RechargeEntryService?=null
        fun arm(action:CardAction) = action != CardAction.WATER && (instance?.begin(action) ?: false)
        val optedIn=MutableStateFlow(false)
        fun resumeIfRecent(activity:android.app.Activity):Boolean {
            val service=instance ?: return false
            if(!activity.getSharedPreferences("campus_card",0).getBoolean("assist",false))return false
            RecentRecharge.take(activity) ?: return false
            val launcher=activity.packageManager.getLaunchIntentForPackage(WechatRoutes.wx) ?: return false
            if(launcher.component?.packageName!=WechatRoutes.wx)return false
            launcher.flags=Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION
            service.watchReturn()
            return try {
                activity.startActivity(launcher,android.app.ActivityOptions.makeCustomAnimation(activity,0,0).toBundle())
                true
            } catch(_:RuntimeException){ service.stop();false }
        }
        fun cancel(){instance?.stop()}
    }
    private val main=Handler(Looper.getMainLooper())
    private val worker=Executors.newSingleThreadExecutor()
    private val matcher by lazy { CardMenu.load(this) }
    // Opt-in local benchmark. Never log window contents, account data, intents or URLs.
    private fun timing(stage:String) {
        val tag="TimetableNav"
        if(!android.util.Log.isLoggable(tag,android.util.Log.DEBUG))return
        android.util.Log.d(tag,"$stage ${SystemClock.elapsedRealtime()-began}ms")
    }
    private var paymentSeenAt=0L
    private var rememberedWeb=false
    private var menuTime=0L
    private var began=0L
    private var returning=false
    private var returnTime=0L
    private var serial=0L
    private var step:Step?=null
    private var until=0L
    private var busy=false
    private var entered=false
    private var lastFrame=0L
    private var retry=SchoolRetry()
    private var schoolWindow=-1
    private var schoolReadyAt=0L
    private var lastWindow=-1
    private var windowClass=""
    private val poll=Runnable { if(Build.VERSION.SDK_INT>=34)inspect() else stop() }
    private fun listen(on:Boolean){
        val info=serviceInfo ?: return
        info.notificationTimeout=if(on) 12L else 60L
        info.packageNames=arrayOf(WechatRoutes.wx)
        info.flags=if(on) AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS else 0
        info.eventTypes=if(on) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED else 0
        serviceInfo=info
    }
    override fun onServiceConnected(){instance=this;stop();connected.value=true}
    private fun locked()=getSystemService(KeyguardManager::class.java).isDeviceLocked
    // Returning to an amount page requires no screenshot or tap. If the user
    // went back one level, require the full visual school menu before navigating.
    private fun watchReturn() {
        stop()
        returning=true
        returnTime=System.currentTimeMillis()
        began=SystemClock.elapsedRealtime()
        until=began+NAVIGATION_MS
        listen(true)
        timing("return requested")
        main.postDelayed(poll,45)
        main.postDelayed({stop()},NAVIGATION_MS)
    }
    private fun checkReturn(){
        if(locked() || SystemClock.elapsedRealtime()>=until){stop();return}
        val root=rootInActiveWindow
        val age=SystemClock.elapsedRealtime()-began
        if(root?.packageName?.toString()!=WechatRoutes.wx) {
            if(entered || age>1000)stop() else again(35)
            return
        }
        entered=true
        if(windowClass==RecentRecharge.WEB){
            fun has(label:String)=root.findAccessibilityNodeInfosByText(label).isNotEmpty()
            if(has("卡充值") && has("webapp.xiaofubao.com")) {
                timing("return title matched")
                RecentRecharge.mark(this,returnTime,confirmedReturn=true)
                stop()
                return
            }
            if(has("嘉兴大学") && has("webapp.xiaofubao.com")) {
                timing("return school web menu")
                returning=false
                menuTime=returnTime
                step=Step.CARD
                again(0)
                return
            }
        }
        if(age<1500){again(40);return}
        // An unknown destination might be a login or an in-progress transaction.
        // Leave it untouched. The visit was consumed, so the next tap starts fresh.
        timing("return unconfirmed")
        stop()
        android.widget.Toast.makeText(this,"微信页面已变化。回到课表再点卡充值，可重新进入。",android.widget.Toast.LENGTH_SHORT).show()
    }
    private fun begin(action:CardAction):Boolean {
        stop()
        if(Build.VERSION.SDK_INT<34 || locked() || !getSharedPreferences("campus_card",0).getBoolean("assist",false))return false
        paymentSeenAt=0L
        step=if(action==CardAction.CODE)Step.CODE else Step.SCHOOL
        began=SystemClock.elapsedRealtime()
        until=began+NAVIGATION_MS
        timing("armed $action")
        worker.execute { runCatching { matcher } }
        listen(true)
        main.post(poll)
        main.postDelayed({
            val missed=step
            val inTarget=entered && !locked() && runCatching {
                rootInActiveWindow?.packageName?.toString()==WechatRoutes.wx
            }.getOrDefault(false)
            stop()
            if(inTarget && missed!=null) {
                val hint=if(missed==Step.CODE) "未能自动进入，请在校园 e 码通点「付款码」"
                    else "校园卡页面仍未就绪，请在微信中继续"
                android.widget.Toast.makeText(this,hint,android.widget.Toast.LENGTH_SHORT).show()
            }
        },(until-SystemClock.elapsedRealtime()).coerceAtLeast(0))
        return true
    }
    private fun stop(){
        serial++
        retry=SchoolRetry()
        schoolWindow=-1;schoolReadyAt=0L
        rememberedWeb=false;returning=false;menuTime=0L
        step=null;busy=false;entered=false;windowClass=""
        main.removeCallbacksAndMessages(null)
        runCatching {listen(false)}
    }
    private fun again(ms:Long=46){
        if(step==null && !returning)return
        main.removeCallbacks(poll)
        main.postDelayed(poll,ms)
    }
    override fun onAccessibilityEvent(event:AccessibilityEvent?){
        if(Build.VERSION.SDK_INT<34 || (step==null && !returning) || event?.packageName?.toString()!=WechatRoutes.wx)return
        if(event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED){
            val name=event.className?.toString().orEmpty()
            if(name.startsWith("com.tencent.mm."))windowClass=name
        }
        if(!busy && event.eventType==AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)again(0)
        else if(!busy && !main.hasCallbacks(poll))again(20)
    }
    // Check again immediately before dispatch. A popup may open during image matching.
    private fun collapsed(root:AccessibilityNodeInfo):Boolean {
        val w=root.window ?: return false
        if(!w.isActive || !w.isFocused || w.type!=AccessibilityWindowInfo.TYPE_APPLICATION ||
            rootInActiveWindow?.windowId!=w.id)return false
        val all=windows
        if(all.none { it.id==w.id } || all.any { it.id!=w.id && (it.isActive || it.isFocused ||
            it.type==AccessibilityWindowInfo.TYPE_INPUT_METHOD ||
            (it.type==AccessibilityWindowInfo.TYPE_APPLICATION && it.layer>=w.layer)) })return false
        return listOf("校园卡充值","校园卡续期").none { root.findAccessibilityNodeInfosByText(it).isNotEmpty() }
    }
    private fun waitForMenu(){
        retry.cancel()
        step=Step.MENU
        again(0)
    }
    private fun eligible(phase:Step):AccessibilityNodeInfo?{
        val root=rootInActiveWindow ?: windows.firstOrNull { it.isActive }?.root ?: return null
        if(root.packageName?.toString()!=WechatRoutes.wx){if(entered)stop();return null}
        entered=true
        // A substring match alone is never actionable. Require either exact, aligned
        // native menu controls or the independent visual menu check below.
        fun has(s:String)=root.findAccessibilityNodeInfosByText(s).isNotEmpty()
        val codeHome = if(phase==Step.CODE) {
            val mini = windowClass.contains(".appbrand.ui.AppBrandUI")
            val school = has("校园e码通") || has("校园E码通")
            val labels = root.findAccessibilityNodeInfosByText("付款码")
            val payment = labels.isNotEmpty()
            // A matching header is already the destination. Never keep sampling
            // its content. Some releases keep the mini-program name in the tree.
            val title = labels.any {
                val b=it.box()
                it.isVisibleToUser && !b.isEmpty && b.centerY() in 44..264 && b.centerX() in 300..780
            }
            val peers = payment && has("身份码") && has("电子钱包")
            if(mini && payment && (title || !peers)){
                // A reused mini-program can briefly expose the previous title.
                // Never request frames while a payment screen might be visible.
                val now=SystemClock.elapsedRealtime()
                if(paymentSeenAt==0L)paymentSeenAt=now
                if(now-paymentSeenAt>=650L){timing("payment window present");stop()}
                return null
            }
            paymentSeenAt=0L
            // The mini-program can expose the payment button on its home page.
            // Its presence alone does not prove that the destination is already open.
            // Still require the visual title plus all three adjacent menu labels.
            mini && (school || peers)
        } else false
        val ok=when(phase){
            Step.CODE->codeHome
            Step.SCHOOL->has("嘉兴大学校园卡") && has("校园服务") && has("消费码")
            Step.MENU->has("校园卡充值") && has("校园卡续期")
            Step.CARD->windowClass==RecentRecharge.WEB && has("webapp.xiaofubao.com")
        }
        val bounds=Rect()
        root.window?.getBoundsInScreen(bounds) ?: root.getBoundsInScreen(bounds)
        if(phase==Step.CARD && ok){
            // Do not spend the screenshot interval on a blank/loading page.
            // Wait for the school title, then require all visual neighbours.
            val amountTitle=root.findAccessibilityNodeInfosByText("卡充值").any {
                it.isVisibleToUser && it.box().centerY() in 44..264
            }
            if(amountTitle){stop();return null}
            if(!has("嘉兴大学"))return null
        }
        if(!ok || (phase==Step.MENU && bounds.width()<400))return null
        if(phase!=Step.MENU && (bounds.left!=0 || bounds.right!=1080 || bounds.top!=0))return null
        if(phase==Step.SCHOOL && retry.pending && !retry.permits(root.windowId,collapsed(root)))return null
        return root
    }
    private fun valid(ticket:Long,phase:Step)=serial==ticket && step==phase && SystemClock.elapsedRealtime()<until && !locked()

    private fun AccessibilityNodeInfo.box()=Rect().also { getBoundsInScreen(it) }

    // The two native menu actions can sometimes be executed directly. Never apply
    // this path to a web page, amount selection, payment or the mini-program.
    private fun nativeMenu(root:AccessibilityNodeInfo,phase:Step,ticket:Long):Boolean {
        if(phase!=Step.SCHOOL && phase!=Step.MENU)return false
        val window=root.window ?: return false
        if(!window.isActive || window.type!=AccessibilityWindowInfo.TYPE_APPLICATION)return false
        val area=Rect().also { window.getBoundsInScreen(it) }
        fun same(n:AccessibilityNodeInfo)=n.windowId==root.windowId &&
            n.packageName?.toString()==WechatRoutes.wx && n.isVisibleToUser && n.isEnabled && !n.isEditable
        fun exact(label:String)=root.findAccessibilityNodeInfosByText(label).filter {
            same(it) && (it.text?.toString()==label || it.contentDescription?.toString()==label)
        }.singleOrNull()
        val school=phase==Step.SCHOOL
        val target=exact(if(school)"校园服务" else "校园卡充值") ?: return false
        val peer=exact(if(school)"消费码" else "校园卡续期")?.box() ?: return false
        val pos=target.box()
        if(!area.contains(pos) || !area.contains(peer) || pos.isEmpty || peer.isEmpty)return false
        if(school){
            val title=exact("嘉兴大学校园卡")?.box() ?: return false
            if(!area.contains(title) || title.bottom>area.top+area.height()/5 ||
                pos.centerY()<area.top+area.height()*4/5 || peer.centerX()<=pos.centerX() ||
                kotlin.math.abs(peer.centerY()-pos.centerY())>pos.height()/2)return false
        } else if(area.width()>720 || area.height()>1100 || area.top<1000 ||
            peer.centerY()<=pos.centerY() || kotlin.math.abs(peer.centerX()-pos.centerX())>48)return false
        var button=target
        repeat(2) { if(!button.isClickable)button=button.parent ?: return false }
        if(!button.isClickable || !same(button))return false
        val box=button.box()
        if(!area.contains(box) || !box.contains(pos.centerX(),pos.centerY()) ||
            box.contains(peer.centerX(),peer.centerY()) || box.height()>240 || box.width()>720)return false
        if(!valid(ticket,phase) || rootInActiveWindow?.windowId!=root.windowId ||
            !button.refresh() || !same(button) || button.box()!=box)return false
        if(school && retry.pending && eligible(Step.SCHOOL)?.windowId!=root.windowId){
            waitForMenu()
            return true
        }
        if(!valid(ticket,phase))return true
        if(!school)menuTime=System.currentTimeMillis()
        if(!button.performAction(AccessibilityNodeInfo.ACTION_CLICK))return false
        if(school)retry.sent(root.windowId,SystemClock.elapsedRealtime())
        timing("$phase node")
        step=if(school)Step.MENU else Step.CARD
        if(!school)windowClass=""
        again(18)
        return true
    }

    @androidx.annotation.RequiresApi(34)
    private fun inspect(){
        if(returning){
            try { checkReturn() } catch(_:RuntimeException){stop()}
            return
        }
        val phase=step ?: return
        val ticket=serial
        if(busy)return
        if(!valid(ticket,phase)){stop();return}
        // A slow card site can still be loading when the automation window ends.
        // On the next deliberate tap we can return to this specific web window.
        // The timestamp is only a candidate. Usage history AND the official title
        // must match again before a return can do anything.
        val root=try { eligible(phase) } catch(_:RuntimeException){stop();return}
        if(!valid(ticket,phase))return
        if(phase==Step.MENU && root!=null)retry.cancel()
        if(root==null){
            if(phase==Step.SCHOOL && retry.pending){waitForMenu();return}
            if(phase==Step.MENU && runCatching {
                val r=eligible(Step.SCHOOL)
                retry.observe(r?.windowId ?: -1, r!=null && collapsed(r),SystemClock.elapsedRealtime(),until)
            }.getOrElse { retry.cancel();false } && valid(ticket,phase)){
                timing("school retry eligible")
                step=Step.SCHOOL
                again(0)
                return
            }
            if(phase==Step.SCHOOL || phase==Step.CODE)schoolWindow=-1
            if(phase==Step.MENU && until-SystemClock.elapsedRealtime() in 40L..250L &&
                valid(ticket,phase) && runCatching {
                    val r=rootInActiveWindow
                    r!=null && r.packageName?.toString()==WechatRoutes.wx &&
                        r.findAccessibilityNodeInfosByText("嘉兴大学校园卡").isNotEmpty() &&
                        r.findAccessibilityNodeInfosByText("校园服务").isNotEmpty()
                }.getOrDefault(false)){
                stop()
                android.widget.Toast.makeText(this,"请点校园服务，再选校园卡充值",android.widget.Toast.LENGTH_SHORT).show()
                return
            }
            again()
            return
        }
        // WeChat may paint the school menu before its opening transition accepts
        // touches. A retry must pass the additional same-window checks above.
        if(phase==Step.SCHOOL || phase==Step.CODE){
            val window=root.window
            if(window==null || !window.isActive || !window.isFocused){
                schoolWindow=-1
                again(30)
                return
            }
            val now=SystemClock.elapsedRealtime()
            if(schoolWindow!=root.windowId){
                schoolWindow=root.windowId
                // A late first frame usually belongs to a cold launch. Allow
                // its incoming animation to settle before sending a menu tap.
                schoolReadyAt=if(phase==Step.CODE) {
                    maxOf(began+360,now+if(now-began>520L)290L else 90L)
                } else {
                    // The school menu is checked again at dispatch. Avoid paying a
                    // fixed delay when an already focused official window is ready.
                    now+if(now-began>520L)125L else 48L
                }
            }
            if(now<schoolReadyAt){again(schoolReadyAt-now);return}
        }
        if(phase==Step.CARD && !rememberedWeb && menuTime>0L &&
            windowClass==RecentRecharge.WEB && valid(ticket,phase)){
            rememberedWeb=true
            RecentRecharge.mark(this,menuTime)
        }
        if(runCatching { nativeMenu(root,phase,ticket) }.getOrElse { stop();true })return
        if(!valid(ticket,phase))return
        val wait=if(lastWindow==root.windowId) lastFrame+340-SystemClock.elapsedRealtime() else 0L
        if(wait>0){again(wait);return}
        val id=root.windowId
        val bounds=Rect()
        root.window?.getBoundsInScreen(bounds) ?: root.getBoundsInScreen(bounds)
        busy=true
        lastWindow=id
        lastFrame=SystemClock.elapsedRealtime()
        try{
            takeScreenshotOfWindow(id,mainExecutor,object:TakeScreenshotCallback {
                override fun onFailure(errorCode:Int){
                    if(!valid(ticket,phase))return
                    busy=false
                    timing("frame rejected $errorCode")
                    if(errorCode==ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT)again(240) else stop()
                }
                override fun onSuccess(result:ScreenshotResult){
                    val buffer=result.hardwareBuffer
                    if(!valid(ticket,phase) || worker.isShutdown){buffer.close();return}
                    worker.execute {
                        val hit=runCatching {
                            buffer.use {
                                val hardware=Bitmap.wrapHardwareBuffer(it,result.colorSpace) ?: return@use null
                                val bitmap=try{hardware.copy(Bitmap.Config.ARGB_8888,false)}finally{hardware.recycle()}
                                val w=bitmap.width;val h=bitmap.height
                                try {
                                    matcher.locate(phase,w,h,if(w==1080)0 else bounds.left,if(h>=2200)0 else bounds.top) {
                                        pixels,x,y,width,height -> bitmap.getPixels(pixels,0,width,x,y,width,height)
                                    }
                                } finally { bitmap.recycle() }
                            }
                        }.getOrNull()
                        main.post {
                            if(!valid(ticket,phase))return@post
                            busy=false
                            if(hit==null){again(18);return@post}
                            val current=runCatching { eligible(phase) }.getOrElse { stop();return@post }
                            if(!valid(ticket,phase))return@post
                            val fresh=Rect()
                            current?.window?.getBoundsInScreen(fresh)
                            if(current?.windowId!=id || fresh!=bounds || !bounds.contains(hit.x,hit.y)){
                                again(100);return@post
                            }
                            if(valid(ticket,phase))advance(phase,hit,id)
                        }
                    }
                }
            })
        }catch(_:RuntimeException){stop()}
    }
    private fun advance(phase:Step,hit:CardMenu.Hit,id:Int){
        if(phase==Step.SCHOOL)retry.sent(id,SystemClock.elapsedRealtime())
        timing("$phase visual")
        if(phase==Step.MENU)menuTime=System.currentTimeMillis()
        val openedAt=menuTime
        // Disarm before either final navigation. No later frame is requested on the destination.
        when(phase){Step.CODE,Step.CARD->stop();Step.SCHOOL->step=Step.MENU;Step.MENU->step=Step.CARD}
        if(phase==Step.MENU)windowClass=""
        val ticket=serial
        busy=step!=null
        val path=Path().apply{moveTo(hit.x.toFloat(),hit.y.toFloat())}
        val gesture=GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path,0,40)).build()
        if(!dispatchGesture(gesture,object:GestureResultCallback(){
            override fun onCompleted(g:GestureDescription){
                if(serial!=ticket)return
                if(phase==Step.CARD && openedAt>0L)RecentRecharge.mark(this@RechargeEntryService,openedAt)
                busy=false
                again(if(step==Step.MENU)24 else 16)
            }
            override fun onCancelled(g:GestureDescription){if(serial==ticket){timing("$phase cancelled");stop()}}
        },main))stop()
    }
    override fun onInterrupt()=stop()
    override fun onUnbind(intent:Intent?):Boolean{
        stop()
        if(instance===this){instance=null;connected.value=false}
        return super.onUnbind(intent)
    }
    override fun onDestroy(){
        stop()
        if(instance===this){instance=null;connected.value=false}
        worker.shutdown()
        super.onDestroy()
    }
}
