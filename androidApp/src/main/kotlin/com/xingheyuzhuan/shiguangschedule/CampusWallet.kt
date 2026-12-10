package com.xingheyuzhuan.shiguangschedule

import androidx.core.net.toUri

import androidx.core.content.edit

import android.app.Activity
import android.app.AlertDialog
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.widget.Toast
import com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction
import java.security.MessageDigest
import com.xingheyuzhuan.shiguangschedule.WechatRoutes.Link

internal object CampusWallet {
    const val issuer = WechatRoutes.wx
    private const val signer = "0fe4ff85c215918396dadc7cd8ce6963339af33d37751a56e54c7206b63a3c7c"
    private const val codeGuide = "https://netcenter.zjxu.edu.cn/info/1148/1842.htm"
    private const val rechargeGuide = "https://netcenter.zjxu.edu.cn/info/1148/1258.htm"
    private var lastLaunch = -1000L

    @Suppress("DEPRECATION")
    fun trusted(context: Context): Boolean = runCatching {
        val pm = context.packageManager
        val digest = signer.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        if (Build.VERSION.SDK_INT >= 28) {
            pm.hasSigningCertificate(issuer, digest, PackageManager.CERT_INPUT_SHA256)
        } else {
            pm.getPackageInfo(issuer, PackageManager.GET_SIGNATURES).signatures.orEmpty().any {
                MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(it.toByteArray()), digest)
            }
        }
    }.getOrDefault(false)

    private fun message(c: Context, text: String) = Toast.makeText(c, text, Toast.LENGTH_SHORT).show()

    fun shortcutIntent(c: Context, action: CardAction) = Intent(c,CardShortcutActivity::class.java)
        .setAction(action.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun configure(activity: Activity) {
        val prefs=activity.getSharedPreferences("campus_card",0)
        val box=android.widget.CheckBox(activity).apply {
            text="识别微信菜单并自动进入"
            isChecked=prefs.getBoolean("assist",false)
            setOnCheckedChangeListener { _,on->
                prefs.edit { putBoolean("assist",on) }
                RechargeEntryService.optedIn.value=on
                if(!on){RechargeEntryService.cancel();RecentRecharge.clear(activity)}
            }
        }
        val settings=android.widget.LinearLayout(activity).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            val margin=(18*resources.displayMetrics.density).toInt()
            setPadding(margin,0,margin,0)
            addView(box)
            if(Build.VERSION.SDK_INT>=35)addView(android.widget.Button(activity).apply {
                fun refreshLabel(){
                    text=if(RecentRecharge.allowed(activity))"快速返回充值页 · 已允许" else "快速返回充值页 · 设置"
                }
                refreshLabel()
                viewTreeObserver.addOnWindowFocusChangeListener { focused -> if(focused)refreshLabel() }
                setOnClickListener {
                    AlertDialog.Builder(activity).setTitle("快速返回充值页")
                        .setMessage("仅在点卡充值时，请系统查询微信最近的页面类型和时间。只要系统记录和微信页面仍匹配，就优先返回上次充值页，没有固定时限。本机只保留上次导航时间与开机编号。若已换页，通常会重新进入。遇到无法确认的页面请返回课表再点一次。系统权限覆盖范围较广，课表不查询其他应用，不读取聊天。关闭使用情况访问即可停用。")
                        .setPositiveButton("打开系统设置"){_,_->
                            val intent=Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS,("package:"+activity.packageName).toUri())
                            runCatching { activity.startActivity(intent) }.onFailure {
                                runCatching { activity.startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                                    .onFailure { message(activity,"请在系统设置中搜索使用情况访问") }
                            }
                        }.setNegativeButton("返回",null).show()
                }
            })
        }
        AlertDialog.Builder(activity).setTitle("微信校园卡").setView(settings)
            .setMessage("需开启系统无障碍中的「课表 · 校园卡直达」。点按后仅在本机识别微信菜单，最多等待 12 秒。若同一公众号的菜单仍未展开，仅补点一次「校园服务」。到达目标页即停，金额和付款由你确认。")
            .setPositiveButton("直达设置") { _, _ ->
                runCatching { activity.startActivity(Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure { message(activity, "请在无障碍设置的已下载应用中找「课表 · 校园卡直达」") }
            }.setNeutralButton("连接微信入口") { _, _ -> pair(activity, Link.CARD) }
            .setNegativeButton("关闭",null).show()
    }

    fun configureWater(activity: Activity) = pair(activity, Link.WATER)

    private fun pair(a: Activity, link: Link) {
        val water = link == Link.WATER
        val linked = WechatRoutes.linked(a, link)
        val name = if (water) "洗澡热水" else "校园卡"
        val source = if (water) "「趣智校园」" else "「校园e码通」和「嘉兴大学校园卡」"
        val command = "python3 tools/link-wechat.py" + if (water) " --water" else ""
        val status = if (linked) "已保存本机入口。需要更新时可重新连接。\n\n" else ""
        AlertDialog.Builder(a).setTitle(name + " · 微信")
            .setMessage(status + "从微信将" + source + "添加到桌面。点下方按钮后，在连接手机的电脑运行\n\n" +
                command + "\n\n入口加密保存在本机。" + if (water) "打开后由你选择设备并确认用水。" else "")
            .setPositiveButton("准备连接") { _, _ ->
                Thread {
                    val ready=runCatching { WechatRoutes.prepare(a, link) }.isSuccess
                    a.runOnUiThread {
                        if(a.isFinishing || a.isDestroyed) return@runOnUiThread
                        if(!ready) message(a,"无法准备连接，请重试")
                        else AlertDialog.Builder(a).setTitle("等待本机入口")
                            .setMessage("在电脑运行\n\n" + command + "\n\n提示已送达后，点「完成连接」。")
                            .setPositiveButton("完成连接"){_,_->
                                Thread {
                                    val ok=runCatching { WechatRoutes.import(a, link); if (!water) RecentRecharge.clear(a) }.isSuccess
                                    a.runOnUiThread { message(a,if(ok)name + "已连接" else "入口未送达或不匹配，请重新连接") }
                                }.start()
                            }.setNegativeButton("取消",null).show()
                    }
                }.start()
            }.apply {
                if(linked)setNeutralButton("解除连接") { _,_ ->
                    AlertDialog.Builder(a).setMessage("解除「" + name + "」的本机连接？微信和其他入口不受影响。")
                        .setPositiveButton("移除"){_,_-> WechatRoutes.forget(a, link); if (!water) RecentRecharge.clear(a); message(a,"已移除") }
                        .setNegativeButton("取消",null).show()
                }
            }.setNegativeButton("取消",null).show()
    }

    fun open(activity: Activity, action: CardAction): Boolean {
        if (activity.getSystemService(KeyguardManager::class.java).isDeviceLocked) {
            message(activity, "请解锁后再打开校园服务")
            return true
        }
        val now=SystemClock.elapsedRealtime()
        if(now-lastLaunch<500)return true
        lastLaunch=now
        RechargeEntryService.cancel()
        val water = action == CardAction.WATER
        if(!trusted(activity)){
            if (water) {
                message(activity, "请安装官方微信，在微信中搜索「趣智校园」")
                return true
            }
            help(activity,"未找到可验证的微信，请在微信中搜索「嘉兴大学校园卡」。")
            return false
        }
        val target=runCatching { WechatRoutes.intent(activity,action) }.getOrNull()
        if(target==null){
            if (water) {
                if (activity is CardShortcutActivity) {
                    message(activity, "请先在课表的「我的」点「热水」连接趣智校园")
                    return true
                }
                configureWater(activity)
                return false
            }
            AlertDialog.Builder(activity).setTitle("连接微信校园卡")
                .setMessage("请在「我的 → 校园服务 → 设置 → 微信校园卡」连接本机入口。也可在微信搜索「嘉兴大学校园卡」，点消费码或校园服务。")
                .setPositiveButton("打开微信"){_,_-> activity.packageManager.getLaunchIntentForPackage(issuer)?.let { activity.startActivity(it) } }
                .setNegativeButton("关闭",null)
                .setOnDismissListener { if(activity is CardShortcutActivity)activity.finish() }.show()
            return false
        }
        return try {
            if(action==CardAction.RECHARGE && RechargeEntryService.resumeIfRecent(activity))return true
            if(action==CardAction.RECHARGE)RecentRecharge.clear(activity)
            if (!water) RechargeEntryService.arm(action)
            target.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)
            activity.startActivity(target, android.app.ActivityOptions.makeCustomAnimation(activity,0,0).toBundle())
            true
        } catch (_: RuntimeException) {
            RechargeEntryService.cancel()
            if (water) {
                message(activity, "请在微信搜索「趣智校园」，或在校园服务设置中重新连接热水")
                return true
            }
            help(activity,"微信入口不可用，请在「我的」重新连接。")
            false
        }
    }

    fun help(activity: Activity, reason: String = "微信搜索「嘉兴大学校园卡」。出示时点「消费码」，充值在「校园服务」里。") {
        fun guide(url: String) {
            runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) }
                .onFailure { message(activity, "请在浏览器打开嘉兴大学信息技术中心的一卡通栏目") }
        }
        AlertDialog.Builder(activity).setTitle("嘉兴大学校园卡").setMessage(reason)
            .setPositiveButton("消费码说明") { _, _ -> guide(codeGuide) }
            .setNeutralButton("微信充值说明") { _, _ -> guide(rechargeGuide) }
            .setNegativeButton("关闭", null)
            .setOnDismissListener { if (activity is CardShortcutActivity) activity.finish() }.show()
    }

    private fun shortcut(c: Context, action: CardAction): ShortcutInfo {
        val icon = when (action) {
            CardAction.CODE -> R.drawable.wallet_code
            CardAction.RECHARGE -> R.drawable.wallet_recharge
            CardAction.WATER -> R.drawable.wallet_water
        }
        return ShortcutInfo.Builder(c, "campus_card_" + action.name)
            .setShortLabel(action.title)
            .setLongLabel(if (action == CardAction.WATER) "洗澡热水" else "校园卡 · " + action.title)
            .setIcon(Icon.createWithResource(c, icon))
            .setActivity(android.content.ComponentName(c, MainActivity::class.java))
            .setIntent(shortcutIntent(c,action).putExtra("launcher",true))
            .setRank(action.ordinal).build()
    }

    fun register(c: Context) {
        val manager = c.getSystemService(ShortcutManager::class.java)
        val old=manager.dynamicShortcuts.associateBy { it.id }
        val desired=CardAction.entries.map { shortcut(c,it) }
        if(desired.any { next ->
            val previous=old[next.id]?.intent
            previous?.component!=next.intent?.component || previous?.action!=next.intent?.action || previous?.getBooleanExtra("launcher",false)!=true
        }) {
            manager.updateShortcuts(desired)
            manager.addDynamicShortcuts(desired)
        }
        if(WechatRoutes.linked(c, Link.WATER))runCatching { WechatRoutes.intent(c,CardAction.WATER) }
        if(WechatRoutes.linked(c))runCatching { WechatRoutes.intent(c,CardAction.CODE) }
    }

    fun pin(c: Context, action: CardAction) {
        val offered = runCatching {
            c.getSystemService(ShortcutManager::class.java).requestPinShortcut(shortcut(c, action), null)
        }.getOrDefault(false)
        if (!offered) message(c, "桌面暂不支持固定，可长按「课表」选择校园服务")
    }
}

// Shortcuts launch this private, transient activity. A restored task must never
// reopen a payment screen. The fallback guide can remain until dismissed.
class CardShortcutActivity : Activity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val action = CardAction.entries.firstOrNull { it.name == intent.action }
        if (state != null || action == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) {
            finish()
            return
        }
        if (CampusWallet.open(this, action)) {
            // Report only a launcher shortcut, never the menu or quick settings tile.
            if (intent.getBooleanExtra("launcher",false)) {
                val app = applicationContext
                java.util.concurrent.ForkJoinPool.commonPool().execute {
                    runCatching { app.getSystemService(ShortcutManager::class.java)
                        .reportShortcutUsed("campus_card_" + action.name) }
                }
            }
            finish()
        }
    }
    override fun onStop() {
        super.onStop()
        finish()
    }
}
