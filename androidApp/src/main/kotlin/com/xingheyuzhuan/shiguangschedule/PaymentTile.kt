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

class WaterTile : PaymentTile() {
    override val action = CardAction.WATER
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
            val request = PendingIntent.getActivity(this, 83110 + action.ordinal, target, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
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
            val (label, type, icon) = when (action) {
                CardAction.CODE -> Triple("校园付款码", PaymentTile::class.java, R.drawable.tile_code)
                CardAction.RECHARGE -> Triple("校园卡充值", RechargeTile::class.java, R.drawable.tile_recharge)
                CardAction.WATER -> Triple("洗澡热水", WaterTile::class.java, R.drawable.tile_water)
            }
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
