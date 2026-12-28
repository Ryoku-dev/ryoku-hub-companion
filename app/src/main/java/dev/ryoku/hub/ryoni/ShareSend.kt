package dev.ryoku.hub.ryoni

import android.content.Context
import dev.ryoku.hub.Transfers
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Progress
import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.Exchange
import java.io.InputStream
import dev.ryoku.hub.Pc

// The most one kept file may weigh. A bigger one still goes straight from where it is while the computer answers.
internal const val keepLimit = 100L * 1024 * 1024

// Whether what was shared is kept before it goes. What is not goes straight from where it is.
// The copies need room of their own, with some to spare for everything else the phone writes.
internal fun keepable(sizes: List<Long>, free: Long) = sizes.all { it in 0..keepLimit } && sizes.sum() < free - spare

private const val spare = 32L * 1024 * 1024

// The Files page lists what this phone sent, whether the open app or the background sent it.
internal fun listSent(context: Context): (OutboxJob) -> Unit = { job ->
    val prefs = context.getSharedPreferences("hub", 0)
    val key = "files-${job.peer}"
    prefs.edit().putString(key, Transfers.encode(listOf(Exchange(job.text)) + Transfers.decode(prefs.getString(key, null)))).apply()
}

// What becomes of the card's copy when something is learned about its computer. asking: no status has
// answered yet. aside: the copy was made then, and the sender is not to have it yet.
internal enum class CardCopy { Leave, Keep, KeepAside, Hand, Drop }

internal fun cardCopy(open: Boolean, asking: Boolean, kept: Boolean, aside: Boolean) = when {
    aside && open -> CardCopy.Drop // the card asks for Send, as it always did
    aside && !asking -> CardCopy.Hand
    aside || kept || open -> CardCopy.Leave
    asking -> CardCopy.KeepAside
    else -> CardCopy.Keep
}

// Said about a file that is too big to keep, of the several shared at once.
internal fun overLimit(name: String, computer: String, among: Int) =
    if (among > 1) trf("%s is over the 100 MB this phone keeps, so none of these are kept. Send them while %s is on.", name, computer)
    else trf("%s is over the 100 MB this phone keeps. Send it while %s is on.", name, computer)

// Hands one kept share to its computer. landing is called just before the computer may have it: a
// failure before that left nothing there, so it is safe to try again.
internal typealias ShareSend = suspend (job: OutboxJob, file: () -> InputStream?, progress: Progress, landing: () -> Unit) -> Unit

internal fun shareSend(link: LinkClient): ShareSend = { job, file, progress, landing ->
    val peer = link.peers().firstOrNull { it.id == job.peer } ?: throw LinkException(tr("Pair this computer again."), 401)
    // Asked first: it finds the address that answers and says whether the computer takes this now.
    val status = link.status(peer)
    if (!(if (job.sharedText) status.clipboard else status.files))
        throw LinkException(trf("Unlock %s and turn on %s.", peer.name, if (job.sharedText) Pc.clipboard else Pc.files), 403, reached = true)
    if (job.sharedText) {
        landing()
        link.setClipboard(peer, job.text)
    } else link.upload(peer, job.text, job.size, file, progress, landing)
}
