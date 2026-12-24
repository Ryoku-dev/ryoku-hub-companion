package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.selection.DisableSelection
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private val inline=Regex(
    """`([^`\n]+)`|\*\*([^*\n]+)\*\*|__([^_\n]+)__|\*([^*\n]+)\*|\b_([^_\n]+)_\b|~~([^~\n]+)~~|""" +
    """!?\[([^\]\n]{1,512})]\(([^)\s]{1,4096})\)|https://[^\s<>"`]+"""
)

internal fun prose(text:String,accent:Color,chip:Color) = buildAnnotatedString {
    var start=0
    for (match in inline.findAll(text)) {
        append(text.substring(start,match.range.first))
        val g=match.groupValues
        val token=match.value
        when {
            g[1]!="" -> withStyle(SpanStyle(fontFamily=FontFamily.Monospace,background=chip)) { append(g[1]) }
            g[2]!="" || g[3]!="" -> withStyle(SpanStyle(fontWeight=FontWeight.Bold)) { append(g[2]+g[3]) }
            g[4]!="" || g[5]!="" -> withStyle(SpanStyle(fontStyle=FontStyle.Italic)) { append(g[4]+g[5]) }
            g[6]!="" -> withStyle(SpanStyle(textDecoration=TextDecoration.LineThrough)) { append(g[6]) }
            else -> {
                val bare=g[7].isEmpty()
                val url=if (bare) token.trimEnd('.',',',':',';',')',']','!','?') else g[8]
                if (webLink(url)) {
                    val style=TextLinkStyles(SpanStyle(color=accent,textDecoration=TextDecoration.Underline))
                    withLink(LinkAnnotation.Url(url,style)) { append(if (bare) url else g[7]) }
                    if (bare) append(token.drop(url.length))
                } else append(token)
            }
        }
        start=match.range.last+1
    }
    append(text.substring(start))
}

@Composable
private fun RichLine(text:String,style:TextStyle,modifier:Modifier=Modifier) {
    val accent=colors.primary
    val chip=colors.surfaceContainerHighest
    Text(remember(text,accent,chip) { prose(text,accent,chip) },modifier,style=style)
}

@Composable
fun RyoniText(text:String) {
    val blocks=remember(text) { messageBlocks(text) }
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(13.dp)) {
        for (part in blocks) MarkdownPart(part)
    }
}

@Composable
internal fun MarkdownPart(part:MessageBlock) {
    val body=type.bodyLarge.copy(fontSize=16.sp,lineHeight=26.sp)
    when(part) {
            is MessageBlock.Code -> CodeSample(part)
            is MessageBlock.Table -> MessageTable(part.rows)
            is MessageBlock.Body -> when {
                part.level>0 -> RichLine(part.text,when(part.level) {
                    1 -> type.headlineSmall
                    2 -> type.titleLarge
                    else -> type.titleMedium
                },Modifier.semantics { heading() })
                part.marker!="" -> Row(Modifier.padding(start=(part.indent*7).dp),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(part.marker,color=colors.primary,style=type.bodyLarge)
                    RichLine(part.text,body)
                }
                part.quote -> Row(Modifier.height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Spacer(Modifier.width(3.dp).fillMaxHeight().background(colors.primary,form.action))
                    RichLine(part.text,body.copy(color=colors.onSurfaceVariant))
                }
                else -> RichLine(part.text,body)
            }
    }
}

@Composable
@Suppress("DEPRECATION")
private fun CodeSample(block:MessageBlock.Code) {
    val clipboard=LocalClipboardManager.current
    var copied by remember(block.text) { mutableStateOf(false) }
    if (copied) LaunchedEffect(block.text) { delay(1600); copied=false }
    Surface(Modifier.fillMaxWidth(),shape=form.panel,color=colors.surfaceContainer) {
        Column {
            DisableSelection {
                Row(Modifier.fillMaxWidth().background(colors.surfaceContainerHighest).padding(start=14.dp,end=4.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    Text(block.language.ifBlank { tr("Code") },Modifier.weight(1f),style=type.labelLarge,maxLines=1)
                    TextButton({
                        clipboard.setText(AnnotatedString(block.text))
                        copied=true
                    },shape=form.action,enabled=block.text.isNotEmpty()) {
                        Icon(if (copied) icons.Check else icons.ContentCopy,null,Modifier.size(16.dp))
                        Text(if (copied) tr("Copied") else tr("Copy"),Modifier.padding(start=6.dp))
                    }
                }
            }
            Text(block.text,Modifier.horizontalScroll(rememberScrollState()).padding(14.dp),
                softWrap=false,style=type.bodyMedium.copy(fontFamily=FontFamily.Monospace))
        }
    }
}

@Composable
private fun MessageTable(rows:List<List<String>>) {
    val widths=remember(rows) {
        rows.first().indices.map { col -> (24+8*rows.maxOf { it[col].length }.coerceIn(8,26)).dp }
    }
    Surface(Modifier.fillMaxWidth(),shape=form.panel,color=colors.surfaceContainer) {
        BoxWithConstraints {
        val extra=((maxWidth-widths.fold(0.dp) { acc,w -> acc+w })/widths.size).coerceAtLeast(0.dp)
        Column(Modifier.horizontalScroll(rememberScrollState())) {
            rows.forEachIndexed { i,row ->
                val fill=when {
                    i==0 -> colors.secondaryContainer
                    i%2==0 -> colors.surfaceContainerHigh
                    else -> colors.surfaceContainer
                }
                Row(Modifier.background(fill)) {
                    row.forEachIndexed { j,cell ->
                        val style=if (i==0) type.titleSmall.copy(color=colors.onSecondaryContainer) else type.bodyMedium
                        RichLine(cell,style,Modifier.width(widths[j]+extra).padding(horizontal=12.dp,vertical=10.dp))
                    }
                }
            }
        }
        }
    }
}
