package com.xingheyuzhuan.shiguangschedule

import com.xingheyuzhuan.shiguangschedule.ui.campus.CardAction
import android.app.Activity
import android.app.PendingIntent
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class RechargeTile : PaymentTile() {
    override val action = CardAction.RECHARGE
}

open class PaymentTile : TileService() {
    protected open val action = CardAction.CODE

    override fun onStartListening() {
        qsTile?.apply {
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        if (isLocked) unlockAndRun { openCard() } else openCard()
    }

    private fun openCard() {
        val target = CampusWallet.shortcutIntent(this,action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val request = PendingIntent.getActivity(this, if (action == CardAction.CODE) 83110 else 83111, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(request)
        } else openBeforeAndroid14(target)
    }

    // Android 8–13 have only the Intent overload. Android 14+ always takes the
    // immutable PendingIntent branch above.
    @android.annotation.SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun openBeforeAndroid14(target: Intent) {
        check(Build.VERSION.SDK_INT < 34)
        startActivityAndCollapse(target)
    }

    companion object {
        fun offer(activity: Activity, action: CardAction) {
            val payment = action == CardAction.CODE
            val label = if (payment) "校园付款码" else "校园卡充值"
            val type = if (payment) PaymentTile::class.java else RechargeTile::class.java
            val icon = if (payment) R.drawable.tile_code else R.drawable.tile_recharge
            fun message(s: String) = Toast.makeText(activity, s, Toast.LENGTH_SHORT).show()
            fun manual() = message("下拉快捷面板，点编辑，添加「" + label + "」")
            if (Build.VERSION.SDK_INT < 33) return manual()
            runCatching {
                activity.getSystemService(StatusBarManager::class.java).requestAddTileService(
                    ComponentName(activity, type), label, Icon.createWithResource(activity, icon), activity.mainExecutor
                ) { result ->
                    when (result) {
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> message("快捷面板已添加" + label)
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> message("下拉快捷面板即可打开" + label)
                        StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> Unit
                        else -> manual()
                    }
                }
            }.onFailure { manual() }
        }
    }
}
