package com.xingheyuzhuan.shiguangschedule

import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import com.xingheyuzhuan.shiguangschedule.ui.campus.*
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import cn.local.jxda.assistant.*

class MainActivity : ErkeHost() {
    private val catalog by lazy { cn.local.zfjw.schedule.Catalog(this, lifecycleScope) }
    private var campus: CampusController? = null
    private val lanPermission = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) campus?.refresh(true) else campus?.networkDenied()
    }
    fun requestLanPermission() { lanPermission.launch("android.permission.ACCESS_LOCAL_NETWORK") }
    override fun onResume() { super.onResume();campus?.resume() }

    override fun onDestroy() { campus?.detach();super.onDestroy() }

    private fun openSelection(i: android.content.Intent?) {
        if (i?.action == cn.local.zfjw.schedule.SHOW_COURSES) {
            i.action = null
            cn.local.zfjw.schedule.CourseJobs.openWatch.value = true
            SelectionTab.requests.value = System.nanoTime()
        }
    }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); openSelection(intent) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        if (PrivateMove.handle(this)) return
        openSelection(intent)
        runCatching {
            val jobs = cn.local.zfjw.schedule.CourseJobs
            if (jobs.active(this)) jobs.resume(this)
        }
        campus = CampusController(this).also { it.attach() }
        val hasWallet = !cn.local.zfjw.schedule.CampusProfile.XMUT && !packageName.endsWith(".qa")
        if (hasWallet) {
            RechargeEntryService.optedIn.value=getSharedPreferences("campus_card",0).getBoolean("assist",false)
            lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) { runCatching { CampusWallet.register(applicationContext) } }
        }
        setContent {
            val connected = RechargeEntryService.connected.collectAsState().value
            val optedIn=RechargeEntryService.optedIn.collectAsState().value
            val wallet = remember(connected,optedIn) { if (!hasWallet) null else CardControls(
                open = { CampusWallet.open(this, it) },
                pin = if (getSystemService(android.content.pm.ShortcutManager::class.java).isRequestPinShortcutSupported)
                    ({ action -> CampusWallet.pin(this, action) }) else null,
                configure = { CampusWallet.configure(this) },
                configureWater = { CampusWallet.configureWater(this) },
                tile = { PaymentTile.offer(this, it) },
                quickRecharge = connected && optedIn && android.os.Build.VERSION.SDK_INT>=34,
                help = { CampusWallet.help(this) }
            ) }
            CompositionLocalProvider(androidx.compose.ui.platform.LocalHapticFeedback provides QuietTouch, LocalCardControls provides wallet, ErkeTab.content provides { ErkeScreen(this@MainActivity) },
                SelectionTab.content provides { cn.local.zfjw.schedule.CourseScreen(this@MainActivity, catalog) }) { App() }
        }
    }
}
// Silence in-app Compose gestures without touching notification channels or system settings.
private object QuietTouch : androidx.compose.ui.hapticfeedback.HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: androidx.compose.ui.hapticfeedback.HapticFeedbackType) = Unit
}
