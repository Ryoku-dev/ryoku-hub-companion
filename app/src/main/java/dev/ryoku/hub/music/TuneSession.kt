package dev.ryoku.hub.music

import dev.ryoku.hub.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import dev.ryoku.hub.HubAlerts
import dev.ryoku.hub.MainActivity
import dev.ryoku.hub.R

internal class TuneSession(private val context: Context, callback: MediaSession.Callback) {
    private val session = MediaSession(context, "RyoTunes")
    private val open = PendingIntent.getActivity(context, 210,
        Intent(context, MainActivity::class.java).setAction(HubAlerts.SHOW_FILES)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE)

    init {
        context.getSystemService(NotificationManager::class.java).createNotificationChannel(
            NotificationChannel("tunes", "RyoTunes", NotificationManager.IMPORTANCE_LOW))
        session.setCallback(callback)
        session.setSessionActivity(open)
        session.isActive = true
    }

    fun update(track: Playback) {
        val actions = if (track.preparing) PlaybackState.ACTION_STOP else PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_SEEK_TO
        val state = when {
            track.preparing -> PlaybackState.STATE_BUFFERING
            track.playing -> PlaybackState.STATE_PLAYING
            else -> PlaybackState.STATE_PAUSED
        }
        session.setPlaybackState(PlaybackState.Builder().setActions(actions)
            .setState(state, track.positionMs, if (track.playing) 1f else 0f).build())
    }

    fun notification(track: Playback): Notification {
        session.setMetadata(MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
            .putLong(MediaMetadata.METADATA_KEY_DURATION, track.durationMs)
            .build())
        val builder = Notification.Builder(context, "tunes")
            .setSmallIcon(R.drawable.ic_link).setContentTitle(track.title)
            .setContentText(if (track.preparing) tr("Connecting to RyoTunes…") else track.artist)
            .setContentIntent(open).setVisibility(Notification.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true).setShowWhen(false).setOngoing(track.playing || track.preparing)
            .setCategory(Notification.CATEGORY_TRANSPORT)
        @Suppress("DEPRECATION")
        fun action(icon: Int, title: String, command: String) {
            val control = Intent(context, TunePlayer::class.java).setAction(command)
                .putExtra("id", track.transferId)
            val pending = PendingIntent.getService(context, track.transferId.hashCode(), control,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            builder.addAction(Notification.Action.Builder(icon, title, pending).build())
        }
        val style = Notification.MediaStyle().setMediaSession(session.sessionToken)
        if (!track.preparing) {
            if (track.playing) action(android.R.drawable.ic_media_pause, tr("Pause"), "pause")
            else action(android.R.drawable.ic_media_play, tr("Play"), "play")
            style.setShowActionsInCompactView(0, 1)
        } else style.setShowActionsInCompactView(0)
        action(android.R.drawable.ic_menu_close_clear_cancel, tr("Stop"), "stop")
        return builder.setStyle(style).build()
    }

    fun release() = session.release()
}
