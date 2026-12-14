package dev.ryoku.hub.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.shape.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.*
import androidx.compose.ui.unit.*
import dev.ryoku.hub.art.*
import org.jetbrains.compose.resources.Font

internal data class Form(
    val style: Design, val button: Int, val pressed: Int, val tile: Int,
    val dialog: Int, val duration: Int, val press: Int, val curve: Easing
) {
    fun shape(n: Int): Shape = when {
        style == Design.Lithic -> CutCornerShape(n.dp)
        n == 999 -> CircleShape
        else -> RoundedCornerShape(n.dp)
    }
    val panel get() = shape(tile)
    val action get() = shape(button)
}

internal val Design.form get() = when (this) {
    Design.Material -> Form(this,999,8,12,28,324,175,CubicBezierEasing(.2f,0f,0f,1f))
    Design.Lithic -> Form(this,8,12,8,8,320,90,CubicBezierEasing(.2f,0f,0f,1f))
    Design.Adwaita -> Form(this,9,9,12,15,250,200,CubicBezierEasing(.25f,.46f,.45f,.94f))
    Design.Fluent -> Form(this,4,4,4,8,250,83,CubicBezierEasing(0f,0f,0f,1f))
}
internal val LocalForm = staticCompositionLocalOf { Design.Material.form }
internal val form @Composable get() = LocalForm.current
internal val colors @Composable get() = MaterialTheme.colorScheme
internal val type @Composable get() = MaterialTheme.typography
internal val Ivory = Color(0xfffaf1e6)
internal val Ink = Color(0xff12110f)
internal val Sun = Color(0xffff794b)
internal val Jade = Color(0xff7ab8a0)

internal fun accentOf(hex: String?, night: Boolean): Color {
    val rgb = hex?.takeIf { it.length == 7 && it.startsWith("#") }?.drop(1)?.toIntOrNull(16)
        ?: return if (night) Sun else Color(0xffaa390e)
    val c = Color(rgb or 0xff000000.toInt())
    return when {
        night && c.luminance() < .19f -> lerp(c, Ivory, .35f)
        !night && c.luminance() > .24f -> lerp(c, Ink, .5f)
        else -> c
    }
}

@Composable
internal fun HubTheme(state: HubState, content: @Composable () -> Unit) {
    val dark = state.night
    val accent = accentOf(state.synced?.accent, dark)
    val ink = if (dark) Ivory else Color(0xff1e1a15)
    val paper = if (dark) Ink else Color(0xfff4f1ec)
    val panel = if (dark) Color(0xff201e1b) else Color.White
    val muted = if (dark) Color(0xffbdb6ad) else Color(0xff625c54)
    val color = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = accent, onPrimary = if (accent.luminance() > .18f) Color.Black else Color.White,
        background = paper, onBackground = ink, surface = panel, onSurface = ink,
        surfaceContainer = panel, surfaceContainerHigh = panel, surfaceTint = Color.Transparent,
        primaryContainer = lerp(panel, accent, .14f), onPrimaryContainer = accent,
        surfaceVariant = lerp(panel, ink, .08f), onSurfaceVariant = muted,
        outline = lerp(panel, ink, .36f), outlineVariant = lerp(panel, ink, .13f),
        inverseSurface = ink, inverseOnSurface = paper, inversePrimary = accent,
        secondary = accent, secondaryContainer = lerp(panel, accent, .2f), onSecondaryContainer = accent
    )
    val family = FontFamily(Font(Res.font.geo_regular), Font(Res.font.geo_medium, FontWeight.Medium),
        Font(Res.font.geo_bold, FontWeight.Bold))
    fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, space: Float = 0f) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = space.sp)
    val typography = Typography(
        displayMedium = style(46,49,FontWeight.Bold,-2f), headlineLarge = style(34,38,FontWeight.Bold,-1.35f),
        headlineSmall = style(23,28,FontWeight.Medium,-.65f), titleLarge = style(20,25,FontWeight.Medium,-.4f),
        titleMedium = style(16,21,FontWeight.Medium,-.2f), bodyLarge = style(16,24),
        bodyMedium = style(14,20), bodySmall = style(12,17), labelLarge = style(15,20,FontWeight.Medium),
        labelMedium = style(12,16,FontWeight.Medium), labelSmall = style(11,16,FontWeight.Medium,1.5f)
    )
    CompositionLocalProvider(LocalForm provides state.look.form) {
        MaterialTheme(colorScheme = color, typography = typography, content = content)
    }
}
