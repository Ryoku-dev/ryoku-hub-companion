package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import android.graphics.SurfaceTexture
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import kotlinx.coroutines.*
import java.io.EOFException
import java.util.concurrent.atomic.AtomicLong

@Composable
internal fun DesktopVideo(
    client: LinkClient, peer: Peer, quality: String, modifier: Modifier,
    onSize: (Int,Int) -> Unit, onFrame: () -> Unit, onError: (String) -> Unit
) {
    val reportSize by rememberUpdatedState(onSize)
    val frame by rememberUpdatedState(onFrame)
    val reportError by rememberUpdatedState(onError)
    key(client,peer,quality) {
        val scope = rememberCoroutineScope()
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) { scope.cancel() }
        AndroidView({ context ->
            TextureView(context).apply {
                keepScreenOn = true
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    private var stream: Job? = null
                    private var rendered = false

                    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                        rendered = false
                        stream = scope.launch {
                            val surface = Surface(texture)
                            val video = coroutineContext.job
                            val activity = AtomicLong()
                            val watchdog = launch {
                                while (true) {
                                    delay(1000)
                                    val last = activity.get()
                                    if (last != 0L && SystemClock.elapsedRealtime() - last >= 6000L) {
                                        reportError(tr("The video connection stalled. Start a new session."))
                                        video.cancel()
                                        break
                                    }
                                }
                            }
                            try {
                                client.onDesktop(peer) {
                                    request("screen?quality=$quality","GET",write = { c, _ -> c.readTimeout = 95000 }) { input, check ->
                                        try {
                                            decode(input,surface,{
                                                check()
                                                activity.set(SystemClock.elapsedRealtime())
                                            }) { w,h -> launch { reportSize(w,h) } }
                                        } catch (_: EOFException) {
                                            throw LinkException(tr("Screen sharing ended on your computer."))
                                        }
                                    }
                                }
                            } catch (e: LinkException) {
                                ensureActive()
                                reportError(e.message ?: tr("Screen sharing stopped."))
                            } finally {
                                watchdog.cancel()
                                surface.release()
                            }
                        }
                    }

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
                        if (!rendered && stream?.isActive == true) {
                            rendered = true
                            frame()
                        }
                    }

                    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                        val job = stream ?: return true
                        stream = null
                        job.cancel()
                        job.invokeOnCompletion { texture.release() }
                        return false
                    }
                }
            }
        }, modifier)
    }
}
