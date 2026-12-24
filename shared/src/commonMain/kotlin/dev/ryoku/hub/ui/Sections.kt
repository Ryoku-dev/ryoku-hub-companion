package dev.ryoku.hub.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlin.math.abs

@Composable
internal fun Sections(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val track = Modifier.fillMaxWidth().selectableGroup().onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
        val index = when (event.key) {
            Key.DirectionLeft -> selected - 1
            Key.DirectionRight -> selected + 1
            Key.MoveHome -> 0
            Key.MoveEnd -> labels.lastIndex
            else -> return@onPreviewKeyEvent false
        }
        onSelect(index.coerceIn(labels.indices))
        true
    }
    if (form.style == Design.Lithic) {
        LithicSections(track,labels,selected,onSelect)
        return
    }
    val material = form.style == Design.Material
    Row(track, horizontalArrangement = Arrangement.spacedBy(if (material) 2.dp else 5.dp)) {
        labels.forEachIndexed { index, label ->
            val selectedHere = selected == index
            val source = remember { MutableInteractionSource() }
            val down by source.collectIsPressedAsState()
            val radius by animateDpAsState(when {
                down -> 4.dp
                selectedHere -> 22.dp
                else -> 8.dp
            }, spring(.6f,800f))
            val start = if (index == 0) 22.dp else radius
            val end = if (index == labels.lastIndex) 22.dp else radius
            val shape = if (material) RoundedCornerShape(start,end,end,start) else form.action
            val fill by animateColorAsState(if (selectedHere) colors.primary else colors.surfaceContainer,
                if (material) spring(1f,1600f) else tween(form.press))
            Box(Modifier.weight(1f).heightIn(min = 48.dp).selectable(selectedHere,source,null,role = Role.RadioButton) {
                if (!selectedHere) onSelect(index)
            }.padding(vertical = 4.dp).clip(shape).background(fill).indication(source, LocalIndication.current)
                .padding(horizontal = 3.dp, vertical = 10.dp),contentAlignment = Alignment.Center) {
                Text(label, style = type.labelLarge, color = if (fill.luminance() > .18f) Color.Black else Color.White,
                    textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun LithicSections(track: Modifier, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val transition = updateTransition(selected)
    val curve = form.curve
    @Composable fun edge(start: Boolean) = transition.animateFloat(transitionSpec = {
        val delay = if ((targetState > initialState) == start) 60 else 0
        val total = 320 + ((abs(targetState-initialState) - 1)*50).coerceIn(0,100)
        tween(total - delay,delay,curve)
    }) { it.toFloat() + if (start) 0 else 1 }
    val left = edge(true)
    val right = edge(false)
    val fill = colors.primary
    val cut = form.panel
    Box(track) {
        Box(Modifier.matchParentSize().padding(vertical = 6.dp).background(colors.surfaceVariant,cut)
            .border(1.dp,colors.outlineVariant,cut))
        @Composable fun Labels(tint: Color, modifier: Modifier, active: Boolean) {
            Row(modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                labels.forEachIndexed { index, label ->
                    val choose = if (active) Modifier.selectable(selected == index,role = Role.RadioButton) {
                        if (selected != index) onSelect(index)
                    } else Modifier
                    Box(Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).then(choose)
                        .padding(horizontal = 3.dp,vertical = 12.dp),contentAlignment = Alignment.Center) {
                        Text(label, style = type.labelLarge, color = tint,textAlign = TextAlign.Center)
                    }
                }
            }
        }
        Box(Modifier.padding(horizontal = 4.dp)) {
            Labels(colors.onSurfaceVariant,Modifier,true)
            Labels(colors.onPrimary,Modifier.clearAndSetSemantics {}.drawWithContent {
                val step = size.width / labels.size
                val x = if (layoutDirection == LayoutDirection.Ltr) left.value * step else size.width - right.value * step
                val end = x + (right.value - left.value) * step
                val top = 10.dp.toPx()
                val bottom = size.height - top
                val c = 5.dp.toPx()
                val mask = Path().apply {
                    moveTo(x + c,top); lineTo(end - c,top); lineTo(end,top + c); lineTo(end,bottom - c)
                    lineTo(end - c,bottom); lineTo(x + c,bottom); lineTo(x,bottom - c); lineTo(x,top + c); close()
                }
                drawPath(mask,fill)
                clipPath(mask) { this@drawWithContent.drawContent() }
            },false)
        }
    }
}
