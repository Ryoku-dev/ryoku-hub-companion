package dev.ryoku.hub.ryoni

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import dev.ryoku.hub.link.LinkClient
import kotlinx.coroutines.*

// What the phone still owes the outbox: a word that wants to go, or a send whose answer has not landed. A
// job that failed or came back unsure waits for a look from the person, not for the phone to get up. A send
// on the wire counts because taking the booking away while it runs stops the run before the answer is kept.
internal fun holdsWork(jobs: List<OutboxJob>, now: Long = System.currentTimeMillis()): Boolean =
    jobs.any { it.state == JobState.Waiting && !lapsed(it, now) || it.state == JobState.Sending }

private const val seconds = 1_000L
private const val minutes = 60 * seconds

// The outbox gets its turn while the app sits closed. Two bookings on one service: a quick one that starts
// again thirty seconds after a run had to give up, and a fifteen minute one for a computer that was asleep
// while the quick tries ran out. Any network counts, never unmetered only: the phone reaches its own
// computer over Tailscale on mobile data as gladly as over wifi, and holding out for wifi would sit on a
// waiting message for days.
internal object RyoniWake {
    private const val quick = 41
    private const val slow = 42

    // Asked whenever the outbox changes. An id the system already holds, running or waiting, is left alone:
    // booking the same id again stops a run, and app start is just when the system is bringing the quick run
    // up for the phone that was switched off. The list handed over is the one the app watches, and whoever
    // starts that watch reads the saved queue from the disk once first, so this asks the disk nothing: what a
    // waiting message costs here is every picture on it, taken apart again on every move of the queue.
    @Suppress("DEPRECATION")
    fun update(context: Context, jobs: List<OutboxJob>) {
        val scheduler = context.getSystemService(JobScheduler::class.java) ?: return
        if (!holdsWork(jobs)) {
            listOf(quick, slow).forEach { scheduler.cancel(it) }
            return
        }
        val send = ComponentName(context, RyoniSend::class.java)
        if (scheduler.getPendingJob(quick) == null) {
            val soon = JobInfo.Builder(quick, send)
            soon.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            soon.setPersisted(true)
            soon.setBackoffCriteria(30 * seconds, JobInfo.BACKOFF_POLICY_LINEAR)
            scheduler.schedule(soon.build())
        }
        if (scheduler.getPendingJob(slow) == null) {
            val every = JobInfo.Builder(slow, send)
            every.setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            every.setPersisted(true)
            every.setPeriodic(15 * minutes)
            scheduler.schedule(every.build())
        }
    }
}

// The run itself: the same sender the open app uses, so a message the app already put on the wire is not
// put on it twice. It ends when the queue is empty or when the system's patience runs out.
class RyoniSend : JobService() {
    private val work = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var running: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val desk = ryoniDesk(application, LinkClient(application))
        running =
            work.launch {
                // shortcut: the system stops a run at ten minutes, so the phone asks for nine and hands the
                // rest of the queue back for another window. Raise it only if the platform's cap moves.
                val left = withTimeoutOrNull(9 * minutes) { withContext(Dispatchers.IO) { desk.deliverAll() } }
                running = null
                jobFinished(params, left != false) // false is the one answer that means the phone owes nothing
            }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        running?.cancel()
        running = null
        return true // the words are still on the disk, so the system is asked to bring the run back
    }

    override fun onDestroy() {
        work.coroutineContext.cancelChildren()
        super.onDestroy()
    }
}
