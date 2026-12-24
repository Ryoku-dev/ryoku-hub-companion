package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*

private fun gb(value: Long): String {
    val tenth = (value.coerceAtLeast(0) * 10.0 / 1073741824).toLong()
    return trf("%d.%d GiB",tenth / 10,tenth % 10)
}

private fun percent(value: Long, total: Long) =
    if (total <= 0) -1 else (100.0 * value / total).toInt().coerceIn(0,100)

@Composable
internal fun Meters(stats: Vitals) {
    var expanded by remember { mutableStateOf(false) }
    val memory = percent(stats.memoryUsed,stats.memoryTotal)
    val disk = percent(stats.diskUsed,stats.diskTotal)
    val stack = LocalDensity.current.fontScale > 1.2f
    Column(Modifier.fillMaxWidth().clip(form.panel)
        .semantics { stateDescription = if (expanded) tr("Expanded") else tr("Collapsed") }
        .clickable(role = Role.Button, onClickLabel = if (expanded) tr("Hide system details") else tr("Show system details")) {
            expanded = !expanded
        }.padding(top = 4.dp, bottom = 11.dp)) {
        if (stack) {
            Resource("CPU", reading(stats.cpu))
            Resource(tr("Memory"), reading(memory))
            Resource(tr("Storage"), reading(disk))
        } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Meter("CPU", stats.cpu, stats.history)
            Meter(tr("Memory"), memory)
            Meter(tr("Storage"), disk)
        }
        AnimatedVisibility(expanded) {
            Column(Modifier.fillMaxWidth().padding(top = 18.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (memory >= 0) Resource(tr("RAM in use"), gb(stats.memoryUsed) + " / " + gb(stats.memoryTotal))
                if (disk >= 0) Resource(tr("Free on disk"),gb(stats.diskTotal-stats.diskUsed) + " / " + gb(stats.diskTotal))
            }
        }
    }
}

@Composable
private fun Resource(label: String, value: String) {
    if (LocalDensity.current.fontScale > 1.2f && value.length > 8) {
        Text(label, style = type.bodyMedium, color = colors.onSurfaceVariant)
        Text(value, style = type.bodyMedium)
    } else Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), style = type.bodyMedium, color = colors.onSurfaceVariant)
        Text(value, style = type.bodyMedium)
    }
}

private fun reading(value: Int) = if (value < 0) "…" else "$value%"

@Composable
private fun RowScope.Meter(label: String, value: Int, history: List<Int>? = null) {
    val color = colors.primary
    val dim = colors.outlineVariant
    val fraction by animateFloatAsState(value.coerceIn(0,100) / 100f,tween(form.duration,easing = form.curve))
    Column(Modifier.weight(1f)) {
        Text(label,style = type.bodyMedium,color = colors.onSurfaceVariant)
        Text(reading(value), style = type.headlineSmall,
            modifier = Modifier.padding(top = 3.dp,bottom = 8.dp))
        Canvas(Modifier.fillMaxWidth().height(25.dp)) {
            val w = size.width
            val h = size.height
            if (history != null) {
                val count = history.size.coerceAtLeast(2)
                val dx = (w - 5.dp.toPx()) / (count - 1)
                val chart = Path()
                val shade = Path()
                val start = (count - history.size) * dx
                drawLine(dim,Offset(0f,h),Offset(w,h),1.dp.toPx())
                if (history.isEmpty()) return@Canvas
                shade.moveTo(start,h)
                history.forEachIndexed { i, sample ->
                    val x = start + i * dx
                    val y = (1 - sample/100f) * h
                    if (i == 0) chart.moveTo(x,y) else chart.lineTo(x,y)
                    shade.lineTo(x,y)
                }
                shade.lineTo(w-5.dp.toPx(),h)
                shade.close()
                drawPath(shade,Brush.verticalGradient(listOf(color.copy(.45f),color.copy(.02f))))
                drawPath(chart,color,style = Stroke(1.8.dp.toPx(),cap = StrokeCap.Round,join = StrokeJoin.Round))
                drawCircle(color,3.dp.toPx(),Offset(w-5.dp.toPx(),h*(1-history.last()/100f)))
            } else {
                val step = w/22
                repeat(22) { i ->
                    val x = step * (i+.5f)
                    val top = if (i % 5 == 0) .15f else .35f
                    drawLine(if (i < fraction*22) color else dim,Offset(x,h*top),Offset(x,h),
                        step*.56f,cap = StrokeCap.Round)
                }
            }
        }
    }
}
