package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*

@Composable
internal fun ShelfTitle(shelf: RyoShelf,open: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = open).padding(start = 18.dp,end = 14.dp,top = 9.dp,bottom = 13.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(shelf.label,Modifier.weight(1f).semantics { heading() },style = type.headlineSmall)
        Icon(icons.ChevronRight,"All ${shelf.label.lowercase()}",tint = colors.onSurfaceVariant)
    }
}

@Composable
internal fun Covers(tracks: List<RyoTrack>,a: RyoSession,choose: (Int) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 18.dp),horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        itemsIndexed(tracks.take(12),key = { _,t -> t.id }) { i,track ->
            Column(Modifier.width(136.dp).clip(form.panel).clickable { choose(i) }.padding(bottom = 8.dp)) {
                RyoCover(track,a,Modifier.size(136.dp).clip(form.panel))
                Text(track.title,Modifier.padding(top = 8.dp),
                    style = type.titleMedium,maxLines = 1,overflow = TextOverflow.Ellipsis)
                Text(track.byline(),style = type.bodyMedium,color = colors.onSurfaceVariant,maxLines = 1,overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
