package dev.ryoku.hub.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

@Composable
internal fun Explore(data: RyoLibrary,a: RyoSession,active: String?) {
    var source by rememberSaveable { mutableStateOf(RyoSource.Audius) }
    val live = source == RyoSource.Radio
    var query by rememberSaveable(source) { mutableStateOf("") }
    var search by rememberSaveable(source) { mutableStateOf("") }
    var request by remember { mutableIntStateOf(0) }
    var tracks by remember { mutableStateOf(emptyList<RyoTrack>()) }
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val list = rememberLazyListState()
    val songs = remember(tracks,data.tracks) {
        val saved = data.tracks.filter { it.downloaded }.associateBy { it.id }
        tracks.map { saved[it.id] ?: it }
    }
    LaunchedEffect(source,search,request) {
        loading = true
        tracks = emptyList()
        error = false
        try {
            val result = a.browse(source,search)
            ensureActive()
            tracks = result
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
        loading = false
    }
    fun submit() {
        search = query.trim()
        request++
    }
    Column {
        Column(Modifier.padding(horizontal = 18.dp).padding(top = 6.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp),verticalAlignment = Alignment.CenterVertically) {
                RyoSource.entries.forEach { item ->
                    val radio = item == RyoSource.Radio
                    FilterChip(source == item,{ source = item },shape = form.action,
                        label = { Text(if (radio) "Live radio" else "Audius") },
                        leadingIcon = { Icon(if (radio) icons.Radio else icons.GraphicEq,null,Modifier.size(19.dp)) })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    MusicSearch(query,if (live) "Station name" else "Artist or song",{
                        query = it
                        if (it.isEmpty()) search = ""
                    },submit = ::submit)
                }
                FilledIconButton(::submit,Modifier.size(48.dp),shape = form.action) {
                    Icon(icons.Search,"Search ${source.name}")
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically,modifier = Modifier.padding(top = 16.dp,bottom = 6.dp)) {
                Text(if (search.isNotEmpty()) "Results" else if (live) "Popular stations" else "Trending",
                    Modifier.weight(1f),style = type.titleLarge)
                Text(if (live) "Radio Browser" else "Audius",style = type.labelMedium,color = colors.onSurfaceVariant)
            }
        }
        when {
            loading -> Box(Modifier.fillMaxWidth().padding(46.dp),contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(29.dp),strokeWidth = 3.dp)
            }
            error || tracks.isEmpty() -> Column(Modifier.padding(20.dp)) {
                Text(if (error) "Couldn’t reach ${if (live) "Radio Browser" else "Audius"}. Check your connection."
                    else "No matches. Try another name.",style = type.bodyLarge)
                if (error) TextButton(::submit) { Text("Retry") }
            }
            else -> LazyColumn(Modifier.fillMaxSize(),state = list,contentPadding = PaddingValues(bottom = 20.dp)) {
                itemsIndexed(songs,key = { _,track -> track.id }) { i,track ->
                    SongRow(track,data,a,active) { a.listen(songs,i) }
                }
            }
        }
    }
}
