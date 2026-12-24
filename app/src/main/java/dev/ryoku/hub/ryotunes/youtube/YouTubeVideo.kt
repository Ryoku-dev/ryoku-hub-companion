package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.tr
import android.content.pm.ActivityInfo
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import dev.ryoku.hub.ryotunes.playback.RyoPlayer
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.CancellationException

private fun validVideoId(id: String) = video.matches(id)

internal suspend fun RyoTrack.videoForPlayback(search: suspend () -> List<RyoTrack>): String? {
    if (youtubeId == null || durationMs > 1_800_000L) return null
    if (validVideoId(videoId)) return videoId
    if (video) return youtubeId
    return matchingVideo(search())?.youtubeId ?: youtubeId?.takeIf { "/vi/$it/" in art }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun YouTubeVideo(a: RyoSession, controller: RyoPlayer, player: RyoPlayback, modifier: Modifier, onClose: () -> Unit) {
    val song = player.current ?: return
    val service by controller.boundService.collectAsState()
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val active = lifecycle.isAtLeast(Lifecycle.State.STARTED)
    var engine by remember(song.id) { mutableStateOf<Player?>(null) }
    var error by remember(song.id) { mutableStateOf<String?>(null) }
    var attempt by remember(song.id) { mutableIntStateOf(0) }
    var fullscreen by remember(song.id) { mutableStateOf(false) }
    LaunchedEffect(song.id, service, active, attempt) {
        if (!active) return@LaunchedEffect
        val session = service ?: return@LaunchedEffect
        error = null
        try {
            val id = song.videoForPlayback {
                a.youtube(YouTubeSection.Videos,"${song.title} ${song.artist}".trim()).songs
            }
            if (id == null) error = tr("No matching video for this song.")
            else session.watch(song,id) { engine = it }
        } catch (e: CancellationException) { throw e }
        catch (e: SongUnavailable) {
            error = if (e.requiresConfirmation) tr("YouTube needs confirmation to play this video.")
                else tr("This video is unavailable.")
        } catch (_: Exception) { error = tr("Couldn’t load this video.") }
        finally { engine = null }
    }
    val picture = engine
    if (picture == null) {
        Column(modifier,verticalArrangement = Arrangement.Center,horizontalAlignment = Alignment.CenterHorizontally) {
            val reason = error
            if (reason == null) CircularProgressIndicator()
            else {
                Text(reason,Modifier.padding(12.dp),style = MaterialTheme.typography.bodyLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(if (player.error == null) onClose else { { onClose(); a.toggle() } }) {
                        Text(if (player.error == null) tr("Song") else tr("Retry audio"))
                    }
                    TextButton({ attempt++ }) { Text(tr("Retry video")) }
                    FilledTonalButton({ a.openYouTube(song) }) { Text("YouTube") }
                }
            }
        }
        return
    }
    @Composable fun Frame(size: Modifier) {
        val view = LocalView.current
        DisposableEffect(view,player.playing) {
            val wasAwake = view.keepScreenOn
            if (player.playing) view.keepScreenOn = true
            onDispose { view.keepScreenOn = wasAwake }
        }
        RyoVideoFrame(a,player,size,fullscreen,{ fullscreen = !fullscreen }) {
            ContentFrame(picture,it,surfaceType = SURFACE_TYPE_TEXTURE_VIEW)
        }
    }
    val activity = LocalActivity.current
    if (fullscreen && activity != null && !activity.isInMultiWindowMode) DisposableEffect(activity,picture) {
        val saved = activity.requestedOrientation
        if (picture.videoSize.width > picture.videoSize.height) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
        onDispose { activity.requestedOrientation = saved }
    }
    if (fullscreen) Dialog({ fullscreen = false },properties = DialogProperties(
        usePlatformDefaultWidth = false,decorFitsSystemWindows = false
    )) {
        val view = LocalView.current
        DisposableEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window
            val bars = window?.let { WindowCompat.getInsetsController(it,view) }
            bars?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars?.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { bars?.show(WindowInsetsCompat.Type.systemBars()) }
        }
        Frame(Modifier.fillMaxSize())
    } else Frame(modifier)
}
