package cn.local.zfjw.schedule

import com.xingheyuzhuan.shiguangschedule.RechargeHistory
import com.xingheyuzhuan.shiguangschedule.RechargeVisit
import org.junit.Assert.*
import org.junit.Test

class RecentRechargeTest {
    private val visit=RechargeVisit(1000,3200,5000,12)
    private fun valid()=RechargeHistory(visit).apply {
        event(900,true,false)
        event(1100,false,false)
        event(1210,true,true)
        event(1250,false,false)
        event(4340,false,true)
    }
    @Test fun matchedVisitCanReturn(){assertTrue(valid().reusable())}
    @Test fun noHistoryOrNoPauseForcesNormalRoute(){
        val h=RechargeHistory(visit)
        assertFalse(h.reusable())
        h.event(1300,true,true)
        assertFalse(h.reusable())
    }
    @Test fun anyInterveningScreenInvalidatesEvenWhenReturningToWeb(){
        val h=valid()
        h.event(4500,true,false)
        h.event(4700,true,true)
        h.event(4900,false,true)
        assertFalse(h.reusable())
    }
    @Test fun anotherWebPageAlsoInvalidates(){
        assertFalse(valid().apply { event(5400,true,true);event(5500,false,true) }.reusable())
    }
    @Test fun prematurePauseOrUnorderedEventsCannotQualify(){
        assertFalse(RechargeHistory(visit).apply { event(1300,true,true);event(1450,false,true) }.reusable())
        assertFalse(valid().apply { event(4000,false,true) }.reusable())
    }
    @Test fun unrelatedLateWindowCannotQualify(){
        assertFalse(RechargeHistory(visit).apply { event(4600,true,true);event(5000,false,true) }.reusable())
    }
    @Test fun rejectAmbiguousClockOrBoot(){
        assertTrue(visit.valid(4300,6100,12))
        assertFalse(visit.valid(900,6100,12))
        assertFalse(visit.valid(14000,6100,12))
        assertFalse(visit.valid(4300,100,12))
        assertFalse(visit.valid(4300,6100,13))
        assertFalse(visit.copy(boot=-1).valid(4300,6100,-1))
    }
    @Test fun ageAloneIsNeverAReasonToDiscardAContinuousVisit(){
        for (delta in listOf(600001L,660000L,86400000L,2592000000L))
            assertTrue(visit.valid(3200+delta,5000+delta,12))
    }
    @Test fun separateMiniProgramDoesNotReplaceTheVerifiedMainWindow() {
        val h=valid()
        h.window(4600,true,"com.tencent.mm.plugin.base.stub.WXShortcutEntryActivity")
        h.window(4610,true,"com.tencent.mm.plugin.appbrand.ui.AppBrandUI00")
        h.window(4650,false,"com.tencent.mm.plugin.appbrand.ui.AppBrandUI00")
        assertTrue(h.reusable())
        h.window(4700,true,"com.tencent.mm.ui.LauncherUI")
        assertFalse(h.reusable())
    }
    @Test fun lookalikesAndMissingHistoryNeverRelaxTheCheck() {
        for(name in listOf(null,"com.tencent.mm.plugin.appbrand.ui.AppBrandUI00Other","com.tencent.mm.ui.chatting.ChattingUI")) {
            assertFalse(valid().apply { window(5000,true,name) }.reusable())
        }
        assertFalse(RechargeHistory(visit).apply {
            window(1300,true,"com.tencent.mm.plugin.appbrand.ui.AppBrandUI01")
        }.reusable())
    }

    private fun viaLauncher(confirmed:Boolean=true,pause:Boolean=true,web:Long=1320,twice:Boolean=false):RechargeHistory {
        val launcher="com.tencent.mm.ui.LauncherUI"
        return RechargeHistory(visit.copy(confirmedReturn=confirmed)).apply {
            window(1050,true,launcher)
            if(pause)window(1290,false,launcher)
            if(twice){window(1300,true,launcher);window(1310,false,launcher)}
            window(web,true,"com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI")
            window(4300,false,"com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI")
        }
    }
    @Test fun verifiedReturnToleratesItsOwnShortLauncherPrefix(){
        val h=viaLauncher()
        assertTrue(h.reusable())
        h.window(4400,true,"com.tencent.mm.plugin.appbrand.ui.AppBrandUI00")
        assertTrue(h.reusable())
        h.window(4500,true,"com.tencent.mm.ui.LauncherUI")
        assertFalse(h.reusable())
    }
    @Test fun unprovenSlowOrRepeatedLauncherCannotQualify(){
        assertFalse(viaLauncher(confirmed=false).reusable())
        assertFalse(viaLauncher(pause=false).reusable())
        assertFalse(viaLauncher(web=2600).reusable())
        assertFalse(viaLauncher(twice=true).reusable())
        assertFalse(viaLauncher(web=1200).reusable())
    }

    @Test fun systemResumeCanTrailTheVerifiedTitleOnlyBriefly(){
        fun validAt(time:Long):Boolean {
            val h=RechargeHistory(visit.copy(reached=1200,confirmedReturn=true))
            h.window(1080,true,"com.tencent.mm.ui.LauncherUI")
            h.window(1210,false,"com.tencent.mm.ui.LauncherUI")
            h.window(time,true,"com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI")
            h.window(1800,false,"com.tencent.mm.plugin.webview.ui.tools.MMWebViewUI")
            return h.reusable()
        }
        assertTrue(validAt(1250))
        assertTrue(validAt(1450))
        assertFalse(validAt(1451))
    }
}
