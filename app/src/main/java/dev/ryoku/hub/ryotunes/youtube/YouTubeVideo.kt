package dev.ryoku.hub.ryotunes.youtube

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import org.json.JSONArray

internal fun embedPage(id: String, position: Long, start: Boolean): String {
    require(video.matches(id))
    return """
        <!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
        <style>body,iframe{margin:0;width:100%;height:100%;position:fixed;border:0;background:black}</style>
        <div id="video"></div>
        <script>
        var player;
        function onYouTubeIframeAPIReady() {
          player = new YT.Player("video", {
            videoId: "$id", width:"100%", height:"100%",
            playerVars: {origin:location.origin,playsinline:1,fs:0,autoplay:${if (start) 1 else 0},
                         start:${position.coerceIn(0,1_800_000) / 1000}}
          });
        }
        function finish() {
          if (!player || !player.getPlayerState) return null;
          var state = player.getPlayerState(), time = player.getCurrentTime();
          player.pauseVideo();
          return [state,time];
        }
        </script><script src="https://www.youtube.com/iframe_api"></script>
    """.trimIndent()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun YouTubeVideo(a: RyoSession, player: RyoPlayback, modifier: Modifier, onClose: () -> Unit) {
    val song = player.current ?: return
    var option by remember(song.id) {
        mutableStateOf(song.takeIf { it.video || video.matches(it.videoId) || "ytimg.com/vi/" in it.art })
    }
    var searching by remember(song.id) { mutableStateOf(option == null) }
    LaunchedEffect(song.id) {
        if (!searching) return@LaunchedEffect
        try {
            val rows = a.youtube(YouTubeSection.Videos,"${song.title} ${song.artist}".trim()).songs
            option = song.matchingVideo(rows)
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { option = null }
        finally { searching = false }
    }
    val selected = option
    if (selected == null) {
        BackHandler { onClose() }
        VideoScreen(song,modifier,onClose,{ a.openYouTube(song) }) {
            Box(it,contentAlignment = Alignment.Center) {
                if (searching) CircularProgressIndicator() else Text("No matching video available")
            }
        }
        return
    }
    val id = selected.videoId.takeIf(video::matches) ?: selected.youtubeId ?: return
    val context = LocalContext.current
    val life = LocalLifecycleOwner.current.lifecycle
    val resume = remember(id) { player.playing || player.loading }
    val view = remember(id,context) {
        if (WebView.getCurrentWebViewPackage() == null) null else runCatching {
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.mediaPlaybackRequiresUserGesture = false
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (!request.isForMainFrame) return false
                        if (request.hasGesture()) a.openYouTube(selected)
                        return true
                    }
                }
            }
        }.getOrNull()
    }
    var closing by remember(view) { mutableStateOf(false) }
    val close = rememberUpdatedState(onClose)
    fun finish(reply: String?) {
        if (!closing) return
        closing = false
        val current = a.playback.value
        if (current.current?.id != song.id || !life.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        val result = runCatching { JSONArray(reply.orEmpty()) }.getOrNull()
        val state = result?.optInt(0,-1) ?: -1
        val seconds = result?.optDouble(1) ?: 0.0
        if (state in 1..3 && seconds.isFinite() && seconds > 0) a.seek((seconds * 1000).toLong())
        if (state == 1 || state in listOf(-1,3,5) && resume) {
            if (!current.playing && !current.loading) a.toggle()
        }
        close.value()
    }
    fun back() {
        if (view == null) return close.value()
        if (closing) return
        closing = true
        view.evaluateJavascript("typeof finish === 'function' ? finish() : null",::finish)
    }
    BackHandler { back() }
    LaunchedEffect(closing) {
        if (closing) {
            delay(800)
            finish(null)
        }
    }
    if (view != null) DisposableEffect(view,life) {
        if (resume) a.toggle()
        view.loadDataWithBaseURL("https://${context.packageName}/",embedPage(id,player.positionMs,resume),"text/html","UTF-8",null)
        val observer = LifecycleEventObserver { _,event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> {
                    view.evaluateJavascript("if (window.player && player.pauseVideo) player.pauseVideo()",null)
                    view.onPause()
                }
                Lifecycle.Event.ON_RESUME -> view.onResume()
                else -> Unit
            }
        }
        life.addObserver(observer)
        onDispose { life.removeObserver(observer) }
    }
    VideoScreen(song,modifier,::back,{ a.openYouTube(selected) }) {
        if (view != null) AndroidView({ view },it,onRelease = { browser ->
            browser.stopLoading()
            browser.destroy()
        })
        else Box(it,contentAlignment = Alignment.Center) { Text("Android System WebView is unavailable") }
    }
}
