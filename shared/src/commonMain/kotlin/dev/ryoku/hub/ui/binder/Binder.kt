package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.*
import androidx.compose.ui.unit.*

data class BinderEntry(val id: String, val name: String, val added: String, val verified: Boolean)
enum class BinderTab { Card, Friends, Scan, Review, Detail }
enum class BinderEvent { Back, Reload, Mine, Friends, Scan, Pick, Add, Motion, Share }
data class BinderView(
    val tab: BinderTab = BinderTab.Card,
    val cards: List<BinderEntry>? = null,
    val selected: BinderEntry? = null,
    val image: ImageBitmap? = null,
    val moving: Boolean = false,
    val picked: Boolean = false,
    val busy: String? = null,
    val message: String? = null,
    val error: String? = null
)

@Composable
internal fun BinderLink(open: () -> Unit) {
    Surface(shape = form.panel,color = colors.surfaceContainer,modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.clickable(role = Role.Button,onClick = open).padding(16.dp,12.dp),
            verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(15.dp)) {
            CardFan(Modifier.size(54.dp,52.dp))
            Column(Modifier.weight(1f)) {
                Text(tr("Binder"), style = type.titleMedium)
                Text(tr("System card and collection"),style = type.bodyMedium,color = colors.onSurfaceVariant)
            }
            Icon(icons.ChevronRight,null,tint = colors.onSurfaceVariant)
        }
    }
}

@Composable
private fun CardFan(modifier: Modifier) {
    val style = form
    val enter = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        enter.animateTo(1f,if (style.style == Design.Material) spring(.72f,270f)
            else tween(style.duration,easing = style.curve))
    }
    BoxWithConstraints(modifier,contentAlignment = Alignment.Center) {
        val shape = style.shape((style.tile / 2).coerceAtMost(6))
        for (i in -1..1) {
            val front = i == 1
            Box(Modifier.graphicsLayer {
                transformOrigin = TransformOrigin(.5f,1f)
                rotationZ = (i*17f - 5f) * enter.value
                translationX = (i * size.width * .1f) * enter.value
            }.height(maxHeight*.79f).aspectRatio(630f/880f)
                .background(if (front) colors.primary else colors.primaryContainer,shape)
                .border(1.dp,if (front) colors.onPrimary.copy(.22f) else colors.primary.copy(.6f),shape),
                contentAlignment = Alignment.Center) {
                if (front) Icon(icons.AutoAwesome,null,Modifier.fillMaxWidth(.57f),tint = colors.onPrimary)
            }
        }
    }
}

@Composable
internal fun BinderAccess(s: HubState,a: Actions) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Header(tr("Binder"),a::back)
        if (s.desktop == null) {
            ConnectionHint(s,a)
            return@Column
        }
        CardFan(Modifier.size(168.dp,164.dp))
        Text(tr("Bring your cards along"),style = type.headlineSmall,textAlign = TextAlign.Center)
        Text(tr("Show your system card, share a still or an animation, and scan a friend’s card into your collection."),
            style = type.bodyLarge,color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
        Panel {
            Item(icons.CollectionsBookmark,tr("Turn on Card Binder"),
                trf("On %s, open Super + K → Phone → Access → Share. Unlock the desktop to use your cards.",s.desktop.name))
        }
        Action(tr("Check access"),icons.Refresh,onClick = a::refresh)
    }
}

@Composable
fun BinderAlbum(
    book: BinderView, action: (BinderEvent) -> Unit, open: (BinderEntry) -> Unit,
    preview: suspend (String) -> ImageBitmap?, camera: @Composable (Modifier) -> Unit,
    animation: @Composable (Modifier) -> Unit
) {
    val mine = book.tab == BinderTab.Card
    val friends = book.tab == BinderTab.Friends
    val ready = book.busy == null
    val name = when (book.tab) {
        BinderTab.Card, BinderTab.Friends -> tr("Binder")
        BinderTab.Scan -> tr("Scan a card")
        BinderTab.Review -> tr("Add this card?")
        BinderTab.Detail -> book.selected?.name ?: tr("Collected card")
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp).padding(bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Header(name,{ action(BinderEvent.Back) }) {
            if (mine || friends || book.tab == BinderTab.Detail)
                Glyph(icons.Refresh,tr("Refresh cards")) { action(BinderEvent.Reload) }
            if (mine || friends) {
                FilledTonalButton({ action(BinderEvent.Scan) },shape = form.action,
                    contentPadding = PaddingValues(horizontal = 14.dp)) {
                    Icon(icons.DocumentScanner,null,Modifier.size(20.dp))
                    Text(tr("Scan"),Modifier.padding(start = 8.dp),style = type.labelLarge)
                }
            }
        }
        if (mine || friends) {
            val count = book.cards?.size
            Sections(listOf(tr("My card"),if (count == null) tr("Collection") else trf("Collection  ·  %d",count)),if (mine) 0 else 1) {
                action(if (it == 0) BinderEvent.Mine else BinderEvent.Friends)
            }
        }
        book.message?.let {
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icons.CheckCircle,null,tint = colors.primary,modifier = Modifier.size(18.dp))
                Text(it,style = type.labelLarge,color = colors.onSurface)
            }
        }
        book.error?.let {
            Text(it,style = type.bodyMedium,color = colors.error,textAlign = TextAlign.Center,
                modifier = Modifier.heightIn(max = 90.dp).verticalScroll(rememberScrollState()))
        }
        Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment = Alignment.Center) {
            when (book.tab) {
                BinderTab.Scan -> camera(Modifier.fillMaxSize())
                BinderTab.Friends -> {
                    if (book.cards?.isNotEmpty() == true) CardCollection(book.cards,preview,open)
                    else if (ready && book.error == null) EmptyBinder()
                }
                BinderTab.Review -> book.image?.let { Image(it,tr("Review picture"),Modifier.fillMaxSize().clip(form.panel)) }
                else -> book.image?.let {
                    BinderFace(it,book.selected?.name ?: tr("My system card"),book.moving,animation)
                }
            }
            book.busy?.let {
                Surface(shape = form.panel,color = colors.surfaceContainerHigh) {
                    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(23.dp),strokeWidth = 2.dp)
                        Text(it,style = type.labelLarge)
                    }
                }
            }
            if (ready && book.image == null && book.error != null && (mine || friends || book.tab == BinderTab.Detail))
                FilledTonalButton({ action(BinderEvent.Reload) },shape = form.action) { Text(tr("Try again")) }
        }
        when (book.tab) {
            BinderTab.Card -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f)) {
                    Action(if (book.moving) tr("Still\u0004image") else tr("Animate"),if (book.moving) icons.Image else icons.PlayArrow,
                        false,ready && book.image != null) { action(BinderEvent.Motion) }
                }
                Box(Modifier.weight(1.18f)) {
                    Action(if (book.moving) tr("Share GIF") else tr("Share PNG"),icons.Share,enabled = ready && book.image != null) {
                        action(BinderEvent.Share)
                    }
                }
            }
            BinderTab.Friends, BinderTab.Scan -> Action(tr("Open image"),icons.PhotoLibrary,filled = false) { action(BinderEvent.Pick) }
            BinderTab.Review -> {
                Text(tr("Your computer checks the card ID with Ryoku. If you already have this card, it’ll be updated."),
                    style = type.bodySmall,color = colors.onSurfaceVariant)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(.76f)) {
                        Action(if (book.picked) tr("Choose") else tr("Retake"),filled = false,enabled = ready) {
                            action(if (book.picked) BinderEvent.Pick else BinderEvent.Scan)
                        }
                    }
                    Box(Modifier.weight(1.24f)) { Action(tr("Add to Binder"),icons.Add,enabled = ready) { action(BinderEvent.Add) } }
                }
            }
            BinderTab.Detail -> {
                Text(if (book.selected?.verified == true) tr("Verified card") else tr("Collected card"),style = type.titleMedium)
                Text(trf("Added %s",book.selected?.added.orEmpty()),style = type.bodyMedium,color = colors.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EmptyBinder() {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CardFan(Modifier.size(145.dp,140.dp))
        Text(tr("Your first trade"),style = type.headlineSmall)
        Text(tr("Scan a friend’s full card or open the image they shared. It’ll appear here and on your desktop."),
            style = type.bodyLarge,color = colors.onSurfaceVariant,textAlign = TextAlign.Center)
    }
}
