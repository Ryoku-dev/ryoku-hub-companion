package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private fun presetLabel(preset: String) = when (preset) {
    "Popular" -> tr("Popular")
    "Liked" -> tr("Liked")
    "Jazz" -> tr("Jazz")
    "Lo-fi" -> tr("Lo-fi")
    "Rock" -> tr("Rock")
    "Ambient" -> tr("Ambient")
    "Classical" -> tr("Classical")
    "House" -> tr("House")
    else -> tr("Pop")
}

private val presets = listOf("Popular", "Liked", "Jazz", "Lo-fi", "Rock", "Ambient", "Classical", "House", "Pop")

@Composable
internal fun Explore(data: RyoLibrary, a: RyoSession, active: String?, back: () -> Unit) {
    var source by rememberSaveable { mutableStateOf(RyoSource.Radio) }
    val live = source == RyoSource.Radio
    var query by rememberSaveable(source) { mutableStateOf("") }
    var preset by rememberSaveable(source) { mutableIntStateOf(0) }
    var request by remember { mutableIntStateOf(0) }
    val search = query.trim()
    val liked = live && preset == 1
    var tracks by remember(source) { mutableStateOf(emptyList<RyoTrack>()) }
    var error by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    val list = rememberLazyListState()
    val songs = remember(tracks,data.tracks,data.likes,liked,live) {
        if (liked) data.tracks.filter { it.radio && it.id in data.likes }
        else if (live) tracks
        else {
            val saved = data.tracks.filter { it.downloaded }.associateBy { it.id }
            tracks.map { saved[it.id] ?: it }
        }
    }
    LaunchedEffect(source,search,preset,request) {
        loading = !liked
        error = false
        if (!liked) {
            if (search.isNotEmpty()) delay(350)
            val genre = if (live && preset > 1) presets[preset].lowercase().replace("-","") else null
            try {
                val result = a.browse(source,search,genre)
                ensureActive()
                tracks = result
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { error = true }
        }
        list.scrollToItem(0)
        loading = false
    }
    Column {
        Row(Modifier.padding(horizontal = 14.dp),horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Glyph(Icons.AutoMirrored.Outlined.ArrowBack,tr("Back"),back)
            for (item in listOf(RyoSource.Radio,RyoSource.Audius)) {
                val radio = item == RyoSource.Radio
                FilterChip(source == item,{ source = item },shape = form.action,
                    label = { Text(if (radio) tr("Live radio") else "Audius") },
                    leadingIcon = { Icon(if (radio) icons.Radio else icons.GraphicEq,null,Modifier.size(19.dp)) })
            }
        }
        Box(Modifier.padding(horizontal = 18.dp,vertical = 6.dp)) {
            MusicSearch(query,if (live) tr("Find a station") else tr("Artist or song"),{
                query = it
                preset = 0
            })
        }
        if (live) {
            StationDial(if (search.isBlank()) preset else -1)
            LazyRow(contentPadding = PaddingValues(horizontal = 18.dp),horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(presets) { index, label ->
                    FilterChip(index == preset && search.isBlank(),{ query = ""; preset = index },
                        label = { Text(presetLabel(label)) },shape = form.action)
                }
            }
        }
        Row(Modifier.padding(horizontal = 18.dp, vertical = 8.dp),verticalAlignment = Alignment.CenterVertically) {
            val label = when {
                search.isNotEmpty() -> tr("Results")
                !live -> tr("Trending")
                liked -> tr("Liked stations")
                else -> tr("On air")
            }
            Text(label,Modifier.weight(1f),style = type.titleLarge)
            if (loading) CircularProgressIndicator(Modifier.size(18.dp),strokeWidth = 2.dp)
            else Text(if (live) "Radio Browser" else "Audius",style = type.labelMedium,color = colors.onSurfaceVariant)
        }
        when {
            error || songs.isEmpty() && !loading -> Column(Modifier.padding(20.dp)) {
                Text(when {
                    error -> trf("Couldn’t reach %s.",if (live) "Radio Browser" else "Audius")
                    liked -> tr("Like a station in the player to find it here.")
                    else -> tr("No matches. Try another name.")
                },style = type.bodyLarge)
                if (error) TextButton({ request++ }) { Text(tr("Retry")) }
            }
            else -> LazyColumn(Modifier.fillMaxSize(),state = list,contentPadding = PaddingValues(bottom = 20.dp)) {
                itemsIndexed(songs,key = { _,track -> track.id }) { i,track ->
                    SongRow(track,data,a,active) { a.listen(songs,i) }
                }
            }
        }
    }
}

@Composable
private fun StationDial(preset: Int) {
    val needle = animateFloatAsState(if (preset < 0) .5f else (preset + .5f) / presets.size,
        if (form.style == Design.Material) spring(.72f,440f) else tween(form.duration, easing = form.curve))
    val ink = colors.primary
    val dim = colors.onSurfaceVariant.copy(alpha = .45f)
    Canvas(Modifier.fillMaxWidth().padding(horizontal = 18.dp,vertical = 5.dp).height(22.dp)) {
        val x = needle.value * size.width
        repeat(61) { i ->
            val at = i / 60f * size.width
            val proximity = (1f - kotlin.math.abs(at - x) / (size.width * .14f)).coerceAtLeast(0f)
            val height = size.height * ((if (i % 5 == 0) .55f else .28f) + .25f * proximity)
            drawLine(androidx.compose.ui.graphics.lerp(dim,ink,proximity), Offset(at,size.height - height),
                Offset(at,size.height),1.dp.toPx())
        }
        drawLine(ink,Offset(x,0f),Offset(x,size.height),3.dp.toPx())
    }
}
