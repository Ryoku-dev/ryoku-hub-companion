package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import dev.ryoku.hub.MainActivity
import dev.ryoku.hub.R
import dev.ryoku.hub.ryotunes.HubApp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class MusicDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val serial = Mutex()
    private val notices by lazy { getSystemService(NotificationManager::class.java) }
    private val notice by lazy {
        val open = Intent(this,MainActivity::class.java).setAction("dev.ryoku.hub.LIBRARY")
        Notification.Builder(this,"ryotunes.downloads").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.ryotunes)).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE))
    }

    override fun onCreate() {
        super.onCreate()
        notices.createNotificationChannel(NotificationChannel("ryotunes.downloads",tr("Music downloads"),
            NotificationManager.IMPORTANCE_LOW))
        startForeground(6140,notice.setContentText(tr("Preparing downloads…")).build())
    }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        scope.launch {
            try {
                serial.withLock {
                    (application as HubApp).collection.processDownloads { title, left ->
                        notices.notify(6140,notice.setContentText(trf("Saving %s",title)).setNumber(left).build())
                    }
                }
            } finally { stopSelfResult(startId) }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
