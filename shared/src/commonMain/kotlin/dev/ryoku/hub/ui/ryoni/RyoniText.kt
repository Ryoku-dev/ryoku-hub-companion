package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

private val emphasis = Regex("""\*\*([^*\n]+)\*\*|`([^`\n]+)`""")

internal fun prose(text: String) = buildAnnotatedString {
    var start = 0
    for (match in emphasis.findAll(text)) {
        append(text.substring(start,match.range.first))
        val code = match.groups[2] != null
        withStyle(if (code) SpanStyle(fontFamily = FontFamily.Monospace) else SpanStyle(fontWeight = FontWeight.Bold)) {
            append(match.groupValues[if (code) 2 else 1])
        }
        start = match.range.last + 1
    }
    append(text.substring(start))
}

@Composable
fun RyoniText(text: String) {
    val parts = remember(text) { text.split("```",limit = 40) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        parts.forEachIndexed { i, part ->
            if (i%2 == 1) {
                val code = part.substringAfter('\n',part).trimEnd()
                Box(Modifier.fillMaxWidth().clip(form.panel).background(colors.surfaceContainerHighest)) {
                    Text(code,Modifier.horizontalScroll(rememberScrollState()).padding(12.dp),softWrap = false,
                        style = type.bodySmall.copy(fontFamily = FontFamily.Monospace),color = colors.onSurface)
                }
            } else if (part.isNotBlank()) {
                Text(remember(part) { prose(part.trim()) },style = type.bodyLarge)
            }
        }
    }
}
