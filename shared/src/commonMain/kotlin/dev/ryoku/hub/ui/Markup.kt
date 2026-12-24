package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

class MarkupStroke(val path: Path, val color: Color, val width: Float)

class MarkupDocument(val name: String, val image: ImageBitmap) {
    internal val lines = mutableStateListOf<MarkupStroke>()
    val strokes get() = lines.toList()
}

@Composable
internal fun Markup(doc: MarkupDocument, s: HubState, a: Actions) {
    var discard by remember(doc) { mutableStateOf(false) }
    var clear by remember(doc) { mutableStateOf(false) }
    var ink by remember(doc) { mutableStateOf(Sun) }
    val edited = doc.lines.isNotEmpty()
    val busy = s.progress != null
    fun close() {
        if (edited) discard = true else a.discardMarkup()
    }
    Dialog({ if (!busy) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Column(Modifier.systemBarsPadding().padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(::close, enabled = !busy) { Icon(icons.Close, tr("Close markup")) }
                    Text(doc.name, Modifier.weight(1f).padding(horizontal = 8.dp), style = type.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    IconButton({ doc.lines.removeLastOrNull() }, enabled = edited && !busy) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, tr("Undo last stroke"))
                    }
                    IconButton({ clear = true }, enabled = edited && !busy) { Icon(icons.DeleteSweep, tr("Clear marks")) }
                }
                Drawing(Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp), doc, ink, !busy)
                if (busy) Transfer(s, a)
                else {
                    s.notice?.let { Text(it, Modifier.padding(horizontal = 20.dp), style = type.bodyMedium) }
                    Pens(ink) { ink = it }
                    Button(a::sendMarkup, Modifier.padding(horizontal = 20.dp, vertical = 8.dp).fillMaxWidth()
                        .heightIn(min = 56.dp), shape = form.action, enabled = edited && s.desktop?.files == true) {
                        Icon(icons.Upload, null)
                        Text(trf("Send copy to %s",s.selected?.name.orEmpty()), Modifier.padding(start = 10.dp),
                            style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        if (discard) Confirm(tr("Discard markup?"), tr("Your original stays in Downloads."), tr("Discard"), { discard = false }, accept = a::discardMarkup)
        if (clear) Confirm(tr("Clear all marks?"), tr("This removes every stroke."), tr("Clear"), { clear = false }) { doc.lines.clear() }
    }
}

@Composable
private fun Pens(ink: Color, choose: (Color) -> Unit) {
    val palette = listOf(tr("Vermilion") to Sun, tr("Jade") to Jade, tr("Ivory") to Ivory, tr("Ink") to Ink,
        tr("Accent") to colors.primary).distinctBy { it.second }
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        for ((name, color) in palette) {
            Box(Modifier.size(52.dp).clip(form.action).selectable(ink == color, role = Role.RadioButton) { choose(color) }
                .semantics { contentDescription = name }, contentAlignment = Alignment.Center) {
                Box(Modifier.size(34.dp).background(color, CircleShape).border(1.dp, colors.outline, CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (ink == color) Icon(icons.Check, null, Modifier.size(21.dp), tint = if (color.luminance() > .18f) Ink else Ivory)
                }
            }
        }
    }
}

@Composable
private fun Drawing(modifier: Modifier, doc: MarkupDocument, ink: Color, enabled: Boolean) {
    val image = doc.image
    var draft by remember(doc) { mutableStateOf<MarkupStroke?>(null, neverEqualPolicy()) }
    Canvas(modifier.semantics { contentDescription = trf("Draw on %s",doc.name) }.pointerInput(doc, ink, enabled) {
        if (!enabled) return@pointerInput
        awaitEachGesture {
            val down = awaitFirstDown()
            val fit = minOf(size.width.toFloat() / image.width, size.height.toFloat() / image.height)
            if (fit <= 0) return@awaitEachGesture
            val left = (size.width - image.width * fit) / 2
            val top = (size.height - image.height * fit) / 2
            fun local(point: Offset) = (point - Offset(left, top)) / fit
            val start = local(down.position)
            if (start.x !in 0f..image.width.toFloat() || start.y !in 0f..image.height.toFloat()) return@awaitEachGesture
            down.consume()
            val path = Path().apply {
                moveTo(start.x, start.y)
                lineTo(start.x + .01f, start.y)
            }
            val stroke = MarkupStroke(path, ink, 4.dp.toPx() / fit)
            draft = stroke
            try {
                val complete = drag(down.id) { change ->
                    change.consume()
                    val point = local(change.position)
                    path.lineTo(point.x, point.y)
                    draft = stroke
                }
                if (complete) doc.lines.add(stroke)
            } finally { draft = null }
        }
    }) {
        val fit = minOf(size.width / image.width, size.height / image.height)
        translate((size.width - image.width * fit) / 2, (size.height - image.height * fit) / 2) {
            scale(fit, pivot = Offset.Zero) {
                clipRect(0f, 0f, image.width.toFloat(), image.height.toFloat()) {
                    drawImage(image)
                    for (line in doc.lines) drawStroke(line)
                    draft?.let { drawStroke(it) }
                }
            }
        }
    }
}

private fun DrawScope.drawStroke(line: MarkupStroke) {
    drawPath(line.path, line.color, style = Stroke(line.width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}
