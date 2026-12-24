package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.Display
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import dev.ryoku.hub.MainActivity
import dev.ryoku.hub.R
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal data class PhoneCastState(
    val peerId: String? = null,
    val pending: Boolean = false,
    val live: Boolean = false,
    val error: String? = null
)

class PhoneCastService : Service() {
    companion object {
        private const val NOTICE = 211
        private val status = MutableStateFlow(PhoneCastState())
        internal val state = status.asStateFlow()

        internal fun start(context: Context, peer: Peer, resultCode: Int, data: Intent) {
            if (resultCode != Activity.RESULT_OK || status.value.pending || status.value.live) return
            status.value = PhoneCastState(peer.id,pending = true)
            val intent = Intent(context,PhoneCastService::class.java)
                .putExtra("id",peer.id).putExtra("pin",peer.pin)
                .putExtra("desktop",peer.name).putExtra("consent",data)
            try {
                ContextCompat.startForegroundService(context,intent)
            } catch (_: RuntimeException) {
                status.value = PhoneCastState(peer.id,error = tr("Open Hub and start sharing again."))
            }
        }

        internal fun stop(context: Context) {
            context.stopService(Intent(context,PhoneCastService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var projection: MediaProjection? = null
    private var capture: CastEncoder? = null
    private var error: String? = null
    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = stopSelf()
    }
    private val callback = object : MediaProjection.Callback() {
        override fun onStop() = stopSelf()
        override fun onCapturedContentResize(width: Int, height: Int) {
            capture?.resize(width,height)
        }
    }

    override fun onCreate() {
        super.onCreate()
        ContextCompat.registerReceiver(this,screenOff,IntentFilter(Intent.ACTION_SCREEN_OFF),
            ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getStringExtra("id")
        val consent = intent?.let { IntentCompat.getParcelableExtra(it,"consent",Intent::class.java) }
        if (id == null || consent == null || !status.value.pending || id != status.value.peerId) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (projection != null) return START_NOT_STICKY
        scope.launch {
            try {
                startForeground(NOTICE,notice(intent.getStringExtra("desktop")),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
                if (!getSystemService(PowerManager::class.java).isInteractive ||
                    getSystemService(KeyguardManager::class.java).isKeyguardLocked) {
                    throw LinkException(tr("Unlock your phone and start sharing again."))
                }
                val source = getSystemService(MediaProjectionManager::class.java)
                    .getMediaProjection(Activity.RESULT_OK,consent)
                    ?: throw LinkException(tr("Start sharing again and choose what to show."))
                projection = source
                val encoder = CastEncoder(source,resources.configuration.densityDpi)
                capture = encoder
                matchDisplay()
                source.registerCallback(callback,Handler(mainLooper))
                val client = LinkClient(this@PhoneCastService)
                val peer = client.peers().firstOrNull { it.id == id && it.pin == intent.getStringExtra("pin") }
                    ?: throw LinkException(tr("Pair this computer again."))
                val job = coroutineContext.job
                withContext(Dispatchers.IO) {
                    client.castVideo(peer) { write ->
                        var first = true
                        encoder.stream(job) { bytes ->
                            write(bytes)
                            if (first && bytes.isNotEmpty()) {
                                first = false
                                job.ensureActive()
                                status.value = PhoneCastState(id,live = true)
                            }
                        }
                    }
                }
            } catch (e: LinkException) {
                error = if (status.value.live && e.code == 0) tr("The desktop window closed or the connection was lost.") else e.message
            } catch (_: SecurityException) {
                error = tr("Android stopped sharing. Choose what to share again.")
            } catch (_: CancellationException) {
                return@launch
            } catch (_: Exception) {
                error = tr("Couldn’t capture this screen. Try sharing the full display.")
            } finally {
                if (isActive) stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    @Suppress("DEPRECATION")
    private fun matchDisplay() {
        val display = getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)
        val size = Point()
        display.getRealSize(size)
        capture?.resize(size.x,size.y)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (Build.VERSION.SDK_INT < 34) matchDisplay()
    }

    private fun notice(desktop: String?): Notification {
        getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("cast",tr("Screen sharing"),NotificationManager.IMPORTANCE_LOW))
        val stop = Intent(this,PhoneCastService::class.java).setAction("stop")
        return NotificationCompat.Builder(this,"cast")
            .setSmallIcon(R.drawable.ic_link)
            .setContentTitle(tr("Sharing your screen"))
            .setContentText(desktop)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOngoing(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this,NOTICE,Intent(this,MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE))
            .addAction(0,tr("Stop sharing"),PendingIntent.getService(this,NOTICE,stop,PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    override fun onDestroy() {
        scope.cancel()
        unregisterReceiver(screenOff)
        projection?.unregisterCallback(callback)
        projection?.stop()
        status.value = if (error == null) PhoneCastState() else PhoneCastState(status.value.peerId,error = error)
        super.onDestroy()
    }
}
