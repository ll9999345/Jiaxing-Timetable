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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** A launch request carries only the choice of screen. The issuer owns the payment UI. */
enum class CardAction(val title: String) { CODE("付款码"), RECHARGE("卡充值"), WATER("热水") }

class CardControls(
    val open: (CardAction) -> Unit,
    val pin: ((CardAction) -> Unit)?,
    val tile: (CardAction) -> Unit,
    val configure: (() -> Unit)?,
    val configureWater: () -> Unit,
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
private fun ShowerGlyph() {
    val ink = LocalContentColor.current
    Canvas(Modifier.size(22.dp)) {
        val u = size.minDimension / 24
        fun line(x: Float, y: Float, xx: Float, yy: Float) =
            drawLine(ink, Offset(x*u, y*u), Offset(xx*u, yy*u), 1.8f*u, StrokeCap.Round)
        val stroke = Stroke(1.8f*u, cap = StrokeCap.Round)
        line(3f, 21f, 3f, 7f)
        drawArc(ink, 180f, 180f, false, Offset(3*u, 2*u), Size(10*u, 10*u), style = stroke)
        drawArc(ink, 180f, 180f, false, Offset(8*u, 7*u), Size(10*u, 10*u), style = stroke)
        line(7f, 12f, 19f, 12f)
        for (x in 9..17 step 4) {
            line(x.toFloat(), 15.5f, x.toFloat(), 16.5f)
            line(x.toFloat(), 20f, x.toFloat(), 21f)
        }
    }
}

@Composable
fun CampusCardPanel() {
    val card = LocalCardControls.current ?: return
    var options by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("校园服务", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = { options = !options }) { Text(if (options) "收起" else "设置") }
            }
            BoxWithConstraints {
                val scale = androidx.compose.ui.platform.LocalDensity.current.fontScale
                val stacked = maxWidth.value < 142 + 132 * scale
                @Composable fun actionButton(action: CardAction, modifier: Modifier) {
                    Button(onClick = { card.open(action) }, modifier = modifier.heightIn(min = 50.dp),
                        shape = MaterialTheme.shapes.medium,
                        colors = if (action == CardAction.CODE) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors(),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 10.dp)) {
                        when (action) {
                            CardAction.CODE -> CodeGlyph()
                            CardAction.RECHARGE -> RechargeGlyph()
                            CardAction.WATER -> ShowerGlyph()
                        }
                        Spacer(Modifier.width(5.dp))
                        Text(action.title, style = MaterialTheme.typography.titleSmall)
                    }
                }
                if (stacked) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardAction.entries.forEach { actionButton(it, Modifier.fillMaxWidth()) }
                } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CardAction.entries.forEach { actionButton(it, Modifier.weight(1f)) }
                }
            }
            androidx.compose.animation.AnimatedVisibility(options) {
                Column {
                    Text(if(card.quickRecharge) "校园卡已开启菜单识别" else "校园卡需手动进入微信菜单",
                        style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                    card.configure?.let { configure ->
                        TextButton(onClick = configure) { Text("微信校园卡 · 连接与直达") }
                    }
                    TextButton(onClick = card.configureWater) { Text("洗澡热水 · 连接趣智校园") }
                    HorizontalDivider()
                    CardAction.entries.forEach { action ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(action.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            TextButton(onClick = { card.tile(action) }, modifier = Modifier.semantics { contentDescription = action.title + "加到下拉面板" }) { Text("加到下拉面板") }
                            card.pin?.let { pin ->
                                TextButton(onClick = { pin(action) }, modifier = Modifier.semantics { contentDescription = action.title + "加到桌面" }) { Text("加到桌面") }
                            }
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
