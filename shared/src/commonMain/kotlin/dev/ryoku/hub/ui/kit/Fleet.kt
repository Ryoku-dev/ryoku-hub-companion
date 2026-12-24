package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*
import dev.ryoku.hub.art.*
import org.jetbrains.compose.resources.painterResource

private val Bot.caption: String
    get() = when (permission) {
        "full" -> trf("%s · Full access",status)
        "read-only" -> trf("%s · Read-only",status)
        "ask" -> trf("%s · Ask",status)
        else -> status
    }

@Composable
fun Fleet(k: KitState, a: Actions) {
    LazyColumn(Modifier.fillMaxSize(),contentPadding = PaddingValues(top = 8.dp,bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (k.loading) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        k.error?.let { error -> item { KitError(error,a) } }
        if (k.bots.isEmpty() && !k.loading && k.error == null) {
            item {
                Portraits()
                Text(tr("Create a bot in Ryoni on your computer."),Modifier.fillMaxWidth().padding(top = 14.dp),
                    style = type.bodyLarge,color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
            }
        }
        if (k.bots.isNotEmpty()) item {
            val busy = k.bots.count { it.state == "working" }
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Bots"),Modifier.weight(1f),style = type.headlineSmall)
                if (busy > 0) Text(trf("%d working",busy),style = type.labelLarge,color = colors.primary)
            }
        }
        items(k.bots,key = { it.id }) { bot ->
            Panel(Modifier.animateItem()) {
                Row(Modifier.fillMaxWidth().clickable(role = Role.Button,onClickLabel = tr("Open conversation")) {
                    a.kit(KitEvent.Open(bot))
                }.padding(horizontal = 14.dp,vertical = 12.dp),verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Portrait(bot.portrait,Modifier.size(58.dp).alpha(if (bot.state == "paused") .6f else 1f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(bot.name,style = type.titleLarge,maxLines = 1,overflow = TextOverflow.Ellipsis)
                        Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val ink by animateColorAsState(when (bot.state) {
                                "working","approval","review" -> colors.primary
                                "paused" -> colors.outline
                                else -> Jade
                            },tween(form.press))
                            Box(Modifier.size(8.dp).background(ink,form.action))
                            Text(bot.caption,style = type.bodyMedium,color = colors.onSurfaceVariant, maxLines = 1,overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
fun ColumnScope.Conversation(k: KitState, bot: Bot, a: Actions, review:(()->Unit)? = null,manage:(()->Unit)? = null) {
    val canSend = k.draft.isNotBlank() && !k.loading && !k.pending && k.error == null && bot.blocked.isEmpty()
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp),horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Glyph(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back to bots")) { a.kit(KitEvent.Back) }
        Portrait(bot.portrait,Modifier.size(42.dp))
        Column(Modifier.weight(1f)) {
            Text(bot.name,style = type.titleLarge,maxLines = 1,overflow = TextOverflow.Ellipsis)
            Text(bot.caption,style = type.bodyMedium,color = colors.onSurfaceVariant, maxLines = 1,overflow = TextOverflow.Ellipsis)
        }
        if (manage!=null) Glyph(icons.Tune,trf("Manage %s",bot.name),manage)
        else Glyph(icons.Refresh,tr("Refresh messages")) { a.kit(KitEvent.Refresh) }
    }
    if (k.loading || k.pending) LinearProgressIndicator(Modifier.fillMaxWidth())
    val scroll = rememberLazyListState()
    LaunchedEffect(k.messages,bot.id) {
        if (k.messages.isNotEmpty() && scroll.firstVisibleItemIndex == 0) scroll.animateScrollToItem(0)
    }
    LazyColumn(Modifier.fillMaxWidth().weight(1f),state = scroll,reverseLayout = true,
        verticalArrangement = Arrangement.spacedBy(10.dp),contentPadding = PaddingValues(vertical = 10.dp)) {
        items(k.messages.asReversed()) { line ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement = if (line.mine) Arrangement.End else Arrangement.Start) {
                SelectionContainer {
                    if (line.mine) Text(line.text,Modifier.widthIn(max=320.dp).background(colors.surfaceContainerHigh,form.panel)
                        .padding(14.dp),style=type.bodyLarge)
                    else RyoniText(line.text)
                }
            }
        }
        item {
            Text(if (k.messages.isEmpty()) tr("Current conversation in Ryoni") else tr("Recent messages from Ryoni"),
                Modifier.fillMaxWidth().padding(vertical = 14.dp),style = type.bodyMedium,
                color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
        }
    }
    if (bot.queued>0) Text(trf("%d queued",bot.queued),style=type.labelMedium,color=colors.primary)
    k.error?.let { KitError(it,a) }
    if (bot.state=="approval" && review!=null) {
        Button(review,modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),shape = form.action) {
            Text(tr("Review request"))
        }
    } else if (bot.blocked.isNotBlank()) Text(bot.blocked,Modifier.fillMaxWidth().padding(bottom = 16.dp),
        style = type.bodyMedium,color = colors.onSurfaceVariant)
    else OutlinedTextField(k.draft,{ a.kit(KitEvent.Message(it)) },Modifier.fillMaxWidth().padding(bottom = 14.dp),
        shape = form.panel,maxLines = 4,enabled = !k.pending,placeholder = { Text(trf("Message %s",bot.name)) },
        trailingIcon = {
            IconButton({ a.kit(KitEvent.Send) },enabled = canSend) {
                Icon(Icons.AutoMirrored.Outlined.Send,tr("Send message"))
            }
        })
}

@Composable
internal fun Portraits() {
    val design = form
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        slide.animateTo(1f,if (design.style == Design.Material) spring(.8f,380f)
            else tween(design.duration,easing = design.curve))
    }
    Box(Modifier.fillMaxWidth().height(150.dp),contentAlignment = Alignment.Center) {
        listOf("ghost","rocket","crown").forEachIndexed { index, key ->
            val side = when (index) { 0 -> -1; 1 -> 1; else -> 0 }
            Portrait(key,Modifier.size(if (side == 0) 112.dp else 84.dp).graphicsLayer {
                rotationZ = 14f * side * slide.value
                translationX = 73.dp.toPx() * side * slide.value
                translationY = if (side == 0) -10.dp.toPx() * slide.value else 20.dp.toPx()
            })
        }
    }
}

@Composable
internal fun Portrait(key: String, modifier: Modifier) {
    val picture = when (key) {
        "barbell" -> Res.drawable.kit_barbell
        "book" -> Res.drawable.kit_book
        "brain" -> Res.drawable.kit_brain
        "bull" -> Res.drawable.kit_bull
        "bunny" -> Res.drawable.kit_bunny
        "camera" -> Res.drawable.kit_camera
        "cat" -> Res.drawable.kit_cat
        "chat" -> Res.drawable.kit_chat
        "cloud" -> Res.drawable.kit_cloud
        "controller" -> Res.drawable.kit_controller
        "crown" -> Res.drawable.kit_crown
        "egg" -> Res.drawable.kit_egg
        "ghost" -> Res.drawable.kit_ghost
        "lightbulb" -> Res.drawable.kit_lightbulb
        "magnifier" -> Res.drawable.kit_magnifier
        "mug" -> Res.drawable.kit_mug
        "paint-brush" -> Res.drawable.kit_paint_brush
        "palette" -> Res.drawable.kit_palette
        "rocket" -> Res.drawable.kit_rocket
        "shield" -> Res.drawable.kit_shield
        "sprout" -> Res.drawable.kit_sprout
        "star" -> Res.drawable.kit_star
        "watering-can" -> Res.drawable.kit_watering_can
        "witch-hat" -> Res.drawable.kit_witch_hat
        else -> Res.drawable.kit_chat
    }
    Image(painterResource(picture),null,modifier)
}
