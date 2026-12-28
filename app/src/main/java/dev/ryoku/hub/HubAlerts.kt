package dev.ryoku.hub

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.core.app.NotificationCompat
import dev.ryoku.hub.link.Events
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ryoni.JobState
import dev.ryoku.hub.ryoni.OutboxJob

// Which threads stopped working between two answers from the desktop. The first answer after a connect only
// records, because a phone that was elsewhere cannot know what finished while it was gone. A thread that
// waits for an answer is kept in the desktop's working set, so one that leaves it has really ended. The
// thread on the screen needs no shout about it.
internal fun finishedSince(
    last: Set<String>?,
    now: Set<String>?,
    showing: String?,
): Set<String> = if (last == null || now == null) emptySet() else (last - now).filter { it != showing }.toSet()

// What a queue list changes about the unsent notice: the messages to say, what to keep for the next list,
// and whether the notice goes away. The first list a process sees only records what stopped before it, and
// takes nothing away: a refusal the phone already knew about belongs to the notice that may still be up,
// and a start that finds nothing refused cannot tell that from a notice that is still true.
internal class UnsentNews(
    val says: List<String>,
    val remembers: Set<String>,
    val clears: Boolean,
)

internal fun unsentNews(
    stopped: List<String>,
    told: Set<String>,
    first: Boolean,
): UnsentNews =
    when {
        first -> UnsentNews(emptyList(), stopped.toSet(), false)
        stopped.isEmpty() -> UnsentNews(emptyList(), emptySet(), true)
        else -> UnsentNews(stopped.filter { it !in told }, stopped.toSet(), false)
    }

// The one unsent notice carries one computer. Forgetting that one must not take the word about the others.
internal fun unsentLeft(stopped: List<OutboxJob>, forgotten: String, showing: String?): List<OutboxJob> =
    stopped.filter { it.peer != forgotten && it.thread != showing }

// The answers kept between two polls, so the next one can be compared with the last. A desktop that does not
// say who is busy leaves the answer alone: a phone that wrote it down as idle would go quiet about the rest.
internal class DeskBeat {
    private var working: Set<String>? = null

    // Threads that took words from this phone, told before the next question goes out. An answer shorter
    // than the gap between two questions is never seen at work, and its end would pass unsaid.
    fun sent(threads: Set<String>) {
        if (threads.isNotEmpty()) working = working.orEmpty() + threads
    }

    fun read(
        events: Events,
        showing: String?,
    ): Set<String> {
        val gone = finishedSince(working, events.working, showing)
        working = events.working ?: working
        return gone
    }
}

internal class HubAlerts(
    private val context: Context,
) {
    companion object {
        const val SESSION = 201
        const val SHOW_CAMERA = "dev.ryoku.hub.CAMERA_REQUEST"
        const val SHOW_FILES = "dev.ryoku.hub.INBOX"
        const val SHOW_REVIEWS = "dev.ryoku.hub.REVIEW"
        const val SHOW_THREAD = "dev.ryoku.hub.RYONI_THREAD"
        const val THREAD = "dev.ryoku.hub.THREAD"

        // The thread the person is reading, which the app keeps honest. A notice never repeats what is
        // already in front of them, and a phone lying on the table has nothing on its screen.
        internal var showing: String? = null

        // What the queue last held that did not go, for whichever part of the app has to say it again.
        @Volatile private var stopped = emptyList<OutboxJob>()
        private const val REVIEWS = 204
        private const val DONE = 205
        private const val UNSENT = 206
        private const val UPDATES = "ryoni_updates"
        private const val REQUESTS = "ryoni"
        private const val CAMERA = 202
        private const val FILES = 203
        private const val LINK = "desktop"
        private const val OFFERS = "offers"
        private const val COMPUTER = "dev.ryoku.hub.COMPUTER"
    }

    private val manager = context.getSystemService(NotificationManager::class.java)
    private var camera: String? = null
    private var told = emptySet<String>()
    private var starting = true
    private var reviews = emptySet<String>()
    private var inbox = emptyList<String>()

    init {
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(LINK, tr("Desktop connection"), NotificationManager.IMPORTANCE_LOW),
                NotificationChannel(REQUESTS, tr("Ryoni requests"), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(OFFERS, tr("Incoming files and photos"), NotificationManager.IMPORTANCE_HIGH),
                NotificationChannel(UPDATES, tr("Ryoni updates"), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    private fun notification(
        channel: String,
        code: Int,
        action: String? = null,
        peer: String? = null,
        thread: String? = null,
    ): NotificationCompat.Builder {
        val open =
            Intent(context, MainActivity::class.java)
                .setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        if (peer != null) open.putExtra(Intent.EXTRA_SHORTCUT_ID, peer)
        if (thread != null) open.putExtra(THREAD, thread)
        return NotificationCompat
            .Builder(context, channel)
            .setSmallIcon(R.drawable.ic_link)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setContentIntent(
                PendingIntent.getActivity(context, code, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
            )
    }

    // Each notice carries its computer, so forgetting one takes all of its notices back, whichever
    // part of the app posted them.
    private fun post(computer: String, code: Int, notice: NotificationCompat.Builder) =
        manager.notify(code, notice.addExtras(Bundle().apply { putString(COMPUTER, computer) }).build())

    fun forget(computer: String) {
        val gone = manager.activeNotifications.filter { it.notification.extras.getString(COMPUTER) == computer }
        gone.forEach { manager.cancel(it.tag, it.id) }
        if (gone.any { it.id == UNSENT }) tellUnsent(unsentLeft(stopped, computer, showing), quiet = true)
    }

    fun session(
        name: String,
        detail: String,
    ): Notification {
        val stop = Intent(context, StayConnected::class.java).setAction(StayConnected.STOP)
        return notification(LINK, SESSION)
            .setContentTitle(name)
            .setContentText(detail)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .addAction(0, tr("Disconnect"), PendingIntent.getService(context, 0, stop, PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    fun update(
        peer: Peer,
        events: Events,
    ) {
        if (reviews != events.reviews) {
            val added = events.reviews.any { it !in reviews }
            reviews = events.reviews
            if (reviews.isEmpty()) {
                manager.cancel(REVIEWS)
            } else if (added) {
                post(
                    peer.id,
                    REVIEWS,
                    notification(REQUESTS, REVIEWS, SHOW_REVIEWS, peer.id)
                        .setContentTitle(tr("Ryoni needs you"))
                        .setContentText(trf("Review requests on %s", peer.name))
                        .setAutoCancel(true),
                )
            }
        }
        val capture = events.capture
        if (camera != capture?.id) {
            camera = capture?.id
            if (capture == null) {
                manager.cancel(CAMERA)
            } else {
                post(
                    peer.id,
                    CAMERA,
                    notification(OFFERS, CAMERA, SHOW_CAMERA)
                        .setContentTitle(trf("Take a photo for %s", peer.name))
                        .setContentText(trf("Review before sending to %s", capture.folder))
                        .setTimeoutAfter(300_000)
                        .setAutoCancel(true),
                )
            }
        }
        val files = events.inbox.map { it.id }
        if (files != inbox) {
            val added = files.any { it !in inbox }
            inbox = files
            if (files.isEmpty()) {
                manager.cancel(FILES)
            } else {
                val tune = events.inbox.singleOrNull()?.tune
                val title =
                    when {
                        tune != null -> tr("Continue listening on your phone")
                        files.size == 1 -> trf("File from %s", peer.name)
                        else -> trf("%d files from %s", files.size, peer.name)
                    }
                post(
                    peer.id,
                    FILES,
                    notification(OFFERS, FILES, SHOW_FILES)
                        .setContentTitle(title)
                        .setSilent(!added)
                        .setContentText(tune?.title ?: events.inbox.singleOrNull()?.name ?: tr("Tap to choose what to save"))
                        .setAutoCancel(true),
                )
            }
        }
    }

    // Threads that stopped working while the phone was elsewhere. Many at once is still one line, and the
    // lock screen gets the news without the name of anybody's thread.
    fun finished(
        peer: Peer,
        ids: List<String>,
        titles: Map<String, String>,
    ) {
        if (ids.isEmpty()) return
        val said = tr("Ryoni finished")
        val one = ids.singleOrNull()?.let { titles[it].orEmpty().ifEmpty { peer.name } }
        post(
            peer.id,
            DONE,
            notification(UPDATES, DONE, SHOW_THREAD, peer.id, ids.first())
                .setContentTitle(said)
                .setContentText(one ?: trf("%d threads are done", ids.size))
                .setPublicVersion(notification(UPDATES, DONE).setContentTitle(said).build())
                .setAutoCancel(true),
        )
    }

    // A message the computer refused or never answered, said once however much the queue moves after it.
    // Words that got through are silent: they simply leave.
    fun unsent(jobs: List<OutboxJob>) {
        stopped = jobs.filter { it.state == JobState.Failed || it.state == JobState.Unsure }
        val news = unsentNews(stopped.map { it.id }, told, starting)
        starting = false
        told = news.remembers
        if (news.clears) manager.cancel(UNSENT)
        tellUnsent(stopped.filter { it.id in news.says && it.thread != showing })
    }

    private fun tellUnsent(fresh: List<OutboxJob>, quiet: Boolean = false) {
        val head = fresh.firstOrNull() ?: return
        val said = tr("A message was not sent")
        post(
            head.peer,
            UNSENT,
            notification(UPDATES, UNSENT, SHOW_THREAD, head.peer, head.thread.ifEmpty { null })
                .setContentTitle(said)
                .setContentText(
                    if (fresh.size == 1) head.threadTitle.ifEmpty { head.projectName } else trf("%d messages were not sent", fresh.size),
                ).setPublicVersion(notification(UPDATES, UNSENT).setContentTitle(said).build())
                .setSilent(quiet)
                .setAutoCancel(true),
        )
    }

    fun clear() {
        manager.cancel(FILES)
        manager.cancel(REVIEWS)
        reviews = emptySet()
        manager.cancel(CAMERA)
        camera = null
        inbox = emptyList()
    }
}
