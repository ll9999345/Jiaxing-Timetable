package com.xingheyuzhuan.shiguangschedule.ui.campus

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** A launch request carries only the choice of screen. The issuer owns the payment UI. */
enum class CardAction(val title: String) { CODE("付款码"), RECHARGE("卡充值") }

class CardControls(
    val open: (CardAction) -> Unit,
    val pin: ((CardAction) -> Unit)?,
    val tile: (CardAction) -> Unit,
    val configure: (() -> Unit)?,
    val quickRecharge: Boolean,
    val help: () -> Unit
)

val LocalCardControls = staticCompositionLocalOf<CardControls?> { null }

@Composable
private fun CodeGlyph() {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(20.dp)) {
        val u = size.minDimension / 20
        for ((x, y) in listOf(2 to 2, 12 to 2, 2 to 12)) {
            drawRect(ink, Offset(x*u, y*u), Size(6*u, 6*u), style = Stroke(1.8f*u))
            drawRect(ink, Offset((x+2)*u, (y+2)*u), Size(2*u, 2*u))
        }
        drawRect(ink, Offset(11*u, 11*u), Size(3*u, 3*u))
        drawRect(ink, Offset(16*u, 11*u), Size(3*u, 6*u))
        drawRect(ink, Offset(11*u, 16*u), Size(5*u, 3*u))
    }
}

@Composable
private fun RechargeGlyph() {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(22.dp)) {
        val u = size.minDimension / 24
        drawRoundRect(ink, Offset(2*u, 4*u), Size(20*u, 16*u), CornerRadius(3*u), Stroke(1.8f*u))
        drawLine(ink, Offset(3*u, 9*u), Offset(21*u, 9*u), 1.8f*u)
        drawLine(ink, Offset(13*u, 14.5f*u), Offset(18*u, 14.5f*u), 1.7f*u, StrokeCap.Round)
        drawLine(ink, Offset(15.5f*u, 12*u), Offset(15.5f*u, 17*u), 1.7f*u, StrokeCap.Round)
    }
}

@Composable
fun CampusCardPanel() {
    val card = LocalCardControls.current ?: return
    var options by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("校园卡", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { options = !options }) { Text(if (options) "收起" else "设置") }
            }
            BoxWithConstraints {
                val stacked = maxWidth.value / androidx.compose.ui.platform.LocalDensity.current.fontScale < 240
                @Composable fun actionButton(action: CardAction, modifier: Modifier) {
                    Button(onClick = { card.open(action) }, modifier = modifier.heightIn(min = 50.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = if (action == CardAction.CODE) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp)) {
                        if (action == CardAction.CODE) CodeGlyph() else RechargeGlyph()
                        Spacer(Modifier.width(9.dp))
                        Text(action.title, style = MaterialTheme.typography.titleSmall)
                    }
                }
                if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardAction.entries.forEach { actionButton(it, Modifier.fillMaxWidth()) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CardAction.entries.forEach { actionButton(it, Modifier.weight(1f)) }
                }
            }
            androidx.compose.animation.AnimatedVisibility(options) {
                Column {
                    Text(if(card.quickRecharge) "微信 · 已开启菜单识别" else "微信 · 手动进入",
                        style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                    card.configure?.let { configure ->
                        TextButton(onClick = configure) { Text("微信入口与直达设置") }
                    }
                    CardAction.entries.forEach { action ->
                        TextButton(onClick = { card.tile(action) }) { Text("添加「" + action.title + "」到下拉快捷面板") }
                    }
                    card.pin?.let { pin ->
                        CardAction.entries.forEach { action ->
                            TextButton(onClick = { pin(action) }) { Text("添加「" + action.title + "」到桌面") }
                        }
                    }
                    TextButton(onClick = card.help) { Text("学校消费码与微信充值说明") }
                }
            }
        }
    }
}

@Composable
fun DelayedProgress(busy: Boolean) {
    var visible by remember(busy) { mutableStateOf(false) }
    LaunchedEffect(busy) {
        if (busy) {
            kotlinx.coroutines.delay(220)
            visible = true
        }
    }
    Box(Modifier.fillMaxWidth().height(3.dp)) {
        if (visible) LinearProgressIndicator(Modifier.fillMaxSize())
    }
}
