package dev.ryoku.hub.ryoni

import androidx.compose.runtime.*

// A computer that turns to shut takes the page open on it along. Only the turn does: a new thread page
// asked for on one that was shut already stays, and its words with it, as with a single computer.
@Composable
internal fun CloseWithShut(ids:List<String>, owner:String, pages:Map<String,DeskState>, close:()->Unit) {
    for (id in ids) key(id) {
        LaunchedEffect(pages[id]?.link) { if (id==owner && pages[id].shut()) close() }
    }
}
