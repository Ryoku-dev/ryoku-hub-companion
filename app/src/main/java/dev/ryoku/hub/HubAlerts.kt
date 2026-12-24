package dev.ryoku.hub

import android.app.*
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import dev.ryoku.hub.link.Events
import dev.ryoku.hub.link.Peer

internal class HubAlerts(private val context: Context) {
    companion object {
        const val SESSION = 201
        const val SHOW_CAMERA = "dev.ryoku.hub.CAMERA_REQUEST"
        const val SHOW_FILES = "dev.ryoku.hub.INBOX"
        const val SHOW_REVIEWS = "dev.ryoku.hub.REVIEW"
        private const val REVIEWS = 204
        private const val REQUESTS = "ryoni"
        private const val CAMERA = 202
        private const val FILES = 203
        private const val LINK = "desktop"
        private const val OFFERS = "offers"
    }

    private val manager = context.getSystemService(NotificationManager::class.java)
    private var camera: String? = null
    private var reviews = emptySet<String>()
    private var inbox = emptyList<String>()

    init {
        manager.createNotificationChannels(listOf(
            NotificationChannel(LINK, tr("Desktop connection"), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(REQUESTS, tr("Ryoni requests"), NotificationManager.IMPORTANCE_DEFAULT),
            NotificationChannel(OFFERS, tr("Incoming files and photos"), NotificationManager.IMPORTANCE_HIGH)
        ))
    }

    private fun notification(channel: String, code: Int, action: String? = null, peer:String? = null): NotificationCompat.Builder {
        val open = Intent(context, MainActivity::class.java).setAction(action)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (peer!=null) open.putExtra(Intent.EXTRA_SHORTCUT_ID,peer)
        return NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_link)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(PendingIntent.getActivity(context,code,open,PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
    }

    fun session(name: String, detail: String): Notification {
        val stop = Intent(context, StayConnected::class.java).setAction(StayConnected.STOP)
        return notification(LINK, SESSION)
            .setContentTitle(name).setContentText(detail)
            .setOngoing(true).setOnlyAlertOnce(true).setShowWhen(false)
            .addAction(0,tr("Disconnect"),PendingIntent.getService(context,0,stop,PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    fun update(peer: Peer, events: Events) {
        if (reviews!=events.reviews) {
            val added=events.reviews.any { it !in reviews }
            reviews=events.reviews
            if (reviews.isEmpty()) manager.cancel(REVIEWS)
            else if (added) manager.notify(REVIEWS,notification(REQUESTS,REVIEWS,SHOW_REVIEWS,peer.id)
                .setContentTitle(tr("Ryoni needs you"))
                .setContentText(trf("Review requests on %s",peer.name))
                .setAutoCancel(true).build())
        }
        val capture = events.capture
        if (camera != capture?.id) {
            camera = capture?.id
            if (capture == null) manager.cancel(CAMERA)
            else manager.notify(CAMERA, notification(OFFERS, CAMERA, SHOW_CAMERA)
                .setContentTitle(trf("Take a photo for %s",peer.name))
                .setContentText(trf("Review before sending to %s",capture.folder))
                .setTimeoutAfter(300_000).setAutoCancel(true).build())
        }
        val files = events.inbox.map { it.id }
        if (files != inbox) {
            val added = files.any { it !in inbox }
            inbox = files
            if (files.isEmpty()) manager.cancel(FILES)
            else {
                val tune = events.inbox.singleOrNull()?.tune
                val title = when {
                    tune != null -> tr("Continue listening on your phone")
                    files.size == 1 -> trf("File from %s",peer.name)
                    else -> trf("%d files from %s",files.size,peer.name)
                }
                manager.notify(FILES, notification(OFFERS, FILES, SHOW_FILES)
                    .setContentTitle(title).setSilent(!added)
                    .setContentText(tune?.title ?: events.inbox.singleOrNull()?.name ?: tr("Tap to choose what to save"))
                    .setAutoCancel(true).build())
            }
        }
    }

    fun clear() {
        manager.cancel(FILES)
        manager.cancel(REVIEWS)
        reviews=emptySet()
        manager.cancel(CAMERA)
        camera = null
        inbox = emptyList()
    }
}
