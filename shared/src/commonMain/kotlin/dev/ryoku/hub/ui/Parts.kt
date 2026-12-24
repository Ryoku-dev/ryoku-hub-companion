package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import dev.ryoku.hub.art.*
import org.jetbrains.compose.resources.painterResource

internal val icons = Icons.Outlined

@Composable
internal fun Cover(modifier: Modifier, fade: Color = Ink) {
    Box(modifier) {
        Image(painterResource(Res.drawable.cranes), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Ink.copy(.36f), .24f to Color.Transparent, .56f to Color.Transparent, 1f to fade)))
    }
}

@Composable
internal fun Mark(size: Int = 31) {
    Image(painterResource(Res.drawable.mark), null, Modifier.size(size.dp))
}

@Composable
internal fun Action(
    label: String, icon: ImageVector? = null, filled: Boolean = true, enabled: Boolean = true,
    onClick: () -> Unit
) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val round by animateFloatAsState(
        (if (down) form.pressed else form.button).coerceAtMost(28).toFloat(),
        if (form.style == Design.Material) spring(.6f,800f) else tween(form.press, easing = form.curve))
    val scale by animateFloatAsState(if (down && form.style == Design.Adwaita) .97f else 1f, tween(form.press))
    val sink by animateDpAsState(if (down && form.style == Design.Lithic) 1.dp else 0.dp, tween(90))
    val shape = if (form.style == Design.Lithic) CutCornerShape(round.dp) else RoundedCornerShape(round.dp)
    Surface(
        modifier = Modifier.fillMaxWidth().scale(scale).alpha(if (enabled) 1f else .5f).heightIn(min = 56.dp),
        color = if (filled) colors.primary else colors.surfaceVariant,
        contentColor = if (filled) colors.onPrimary else colors.onSurface,
        shape = shape,
        border = if (form.style == Design.Fluent) BorderStroke(1.dp,colors.outlineVariant) else null,
        shadowElevation = if (form.style == Design.Adwaita) 2.dp else 0.dp
    ) {
        Row(Modifier.clickable(source, LocalIndication.current, enabled, role = Role.Button, onClick = onClick)
            .offset(y = sink).padding(horizontal = 16.dp, vertical = 14.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(21.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(label, style = type.titleMedium)
        }
    }
}

@Composable
internal fun Glyph(icon: ImageVector, label: String, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (down) .85f else 1f, if (form.style == Design.Material)
        spring(.6f,800f) else tween(form.press,easing = form.curve))
    Box(Modifier.size(48.dp).clip(form.action).background(colors.surfaceVariant)
        .clickable(source, LocalIndication.current, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(22.dp).scale(scale))
    }
}

@Composable
internal fun Header(title: String, back: (() -> Unit)? = null, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (back != null) Glyph(Icons.AutoMirrored.Outlined.ArrowBack, tr("Back"), back)
        Text(title, Modifier.weight(1f), style = if (back != null) type.titleLarge else type.headlineLarge)
        trailing()
    }
}

@Composable
internal fun Section(label: String) {
    Text(label.uppercase(), Modifier.padding(top = 12.dp, bottom = 2.dp), style = type.labelSmall, color = colors.onSurfaceVariant)
}

@Composable
internal fun Panel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val edged = form.style == Design.Fluent || form.style == Design.Lithic
    Surface(modifier.fillMaxWidth(), color = colors.surface, shape = form.panel,
        shadowElevation = if (form.style == Design.Adwaita) 2.dp else 0.dp,
        border = if (edged) BorderStroke(1.dp, colors.outlineVariant) else null) { Column(content = content) }
}

@Composable
internal fun Item(
    icon: ImageVector, text: String, detail: String = "", action: (() -> Unit)? = null,
    trailing: @Composable () -> Unit = { if (action != null) Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant) }
) {
    Row(Modifier.fillMaxWidth().then(if (action != null) Modifier.clickable(onClick = action) else Modifier)
        .padding(horizontal = 16.dp, vertical = 17.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Icon(icon, null, Modifier.size(22.dp), tint = colors.primary)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(text, style = type.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = type.bodyMedium, color = colors.onSurfaceVariant)
        }
        trailing()
    }
}

@Composable
internal fun Toggle(icon: ImageVector, text: String, detail: String, checked: Boolean, toggle: (Boolean) -> Unit) {
    Item(icon,text,detail,{ toggle(!checked) }) {
        if (form.style == Design.Material) Switch(checked, null)
        else {
            val w = if (form.style == Design.Adwaita) 48 else 42
            val pos by animateFloatAsState(if (checked) 1f else 0f,tween(form.duration,easing = form.curve))
            val shape = if (form.style == Design.Lithic) form.panel else CircleShape
            Box(Modifier.size(w.dp,24.dp).semantics {
                stateDescription = if (checked) tr("On") else tr("Off"); role = Role.Switch
            }.background(if (checked) colors.primary else colors.outline, shape)) {
                Box(Modifier.offset(x = (3 + (w-24)*pos).dp,y = 3.dp).size(18.dp)
                    .background(if (checked) colors.onPrimary else colors.surface,shape))
            }
        }
    }
}

@Composable
internal fun ScrollPage(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp)
        .padding(bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}
