package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import kotlinx.coroutines.delay
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

@Composable
internal fun DeskSurface(s: HubState, a: Actions, edit: (() -> Unit)? = null, shortcuts: @Composable () -> Unit) {
    val d = s.desktop
    val time by produceState(a.clock()) {
        while (true) {
            delay(1000)
            value = a.clock()
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(Ink)) {
        if (d?.wallpaper != null) Image(d.wallpaper,null,Modifier.matchParentSize(),contentScale = ContentScale.Crop)
        else Cover(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(Ink.copy(.32f),Ink.copy(.82f)))))
        val clock = @Composable { modifier: Modifier ->
            Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Mark(28)
                    Text(d?.name ?: tr("Reconnecting…"),Modifier.padding(start = 12.dp),maxLines = 1,
                        overflow = TextOverflow.Ellipsis,color = Ivory,style = type.titleMedium)
                }
                AnimatedContent(time,transitionSpec = {
                    (slideInVertically { it/5 } + fadeIn()) togetherWith (slideOutVertically { -it/5 } + fadeOut())
                }) {
                    Text(it,style = type.displayLarge,color = Ivory,fontSize = if (it.length > 5) 53.sp else 84.sp,
                        maxLines = 1,letterSpacing = (-2).sp)
                }
                shortcuts()
            }
        }
        val controls = @Composable { modifier: Modifier ->
            Surface(modifier, color = colors.background.copy(.94f),shape = form.shape(form.dialog)) {
                Column(Modifier.padding(18.dp),verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (d == null) ConnectionHint(s,a) else {
                        d.vitals?.let { Meters(it) }
                        if (d.controls) {
                            if (d.hasPlayer) Player(d,s.cover,a) else if (d.canLaunchTunes)
                                Item(icons.GraphicEq,tr("Open RyoTunes"),action = { a.control("openTunes") })
                            Volume(d,a)
                        } else if (d.vitals == null) Text(trf("Turn on %s.",Pc.preview))
                        if (d.input) Action(tr("Trackpad"),icons.TouchApp,filled = false) { a.open(Page.Trackpad) }
                    }
                }
            }
        }
        val content = Modifier.fillMaxSize().safeDrawingPadding().padding(horizontal = 22.dp,vertical = 14.dp)
        if (maxWidth >= 650.dp && maxHeight < maxWidth) {
            Row(content,horizontalArrangement = Arrangement.spacedBy(24.dp),verticalAlignment = Alignment.CenterVertically) {
                clock(Modifier.weight(.42f).verticalScroll(rememberScrollState()).padding(top = 46.dp))
                controls(Modifier.weight(.58f).verticalScroll(rememberScrollState()))
            }
        } else Column(content.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Spacer(Modifier.weight(1f))
            clock(Modifier.fillMaxWidth().padding(top = 44.dp))
            Spacer(Modifier.weight(1f))
            controls(Modifier.fillMaxWidth())
        }
        Row(Modifier.fillMaxWidth().safeDrawingPadding().padding(horizontal = 18.dp,vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Glyph(icons.Close,tr("Exit desk mode"),a::back)
            edit?.let { Glyph(icons.Tune,tr("Customize desk"),it) }
        }
    }
}
