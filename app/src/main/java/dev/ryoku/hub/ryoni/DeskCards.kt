package dev.ryoku.hub.ryoni

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import dev.ryoku.hub.Pc

// What a computer's state means, said in one place, so the sheet, the empty list, a request and a
// button that is off never tell the person different things.
internal fun deskSentence(link: DeskLink, name: String): String = when (link) {
    DeskLink.Connecting -> trf("Waiting for %s", name)
    DeskLink.Live -> trf("%s is connected.", name)
    DeskLink.Away -> trf("%s is away.", name)
    DeskLink.Locked -> trf("%s is locked.", name)
    DeskLink.Denied -> trf("Ryoni is off for this phone on %s.", name)
    DeskLink.Unpaired -> trf("%s removed this phone.", name)
    DeskLink.EngineDown -> trf("Ryoni isn’t running on %s.", name)
}

internal fun deskAdvice(link: DeskLink, name: String): String = when (link) {
    DeskLink.Away -> trf("Messages and new tasks wait on this phone and go out when %s answers.", name)
    DeskLink.Locked -> trf("To use Ryoni while %s is locked, unlock it once and turn on %s.", name, Pc.ryoniLocked)
    DeskLink.Denied -> trf("Turn on %s for this phone.", Pc.ryoni)
    DeskLink.EngineDown -> trf("Open Ryoni on %s, then try again.", name)
    DeskLink.Connecting, DeskLink.Live, DeskLink.Unpaired -> ""
}

internal fun deskMoves(link: DeskLink): List<ComputerMove> = when (link) {
    DeskLink.Away -> listOf(ComputerMove.Retry, ComputerMove.Tailscale)
    DeskLink.EngineDown -> listOf(ComputerMove.Retry)
    DeskLink.Unpaired -> listOf(ComputerMove.Pair)
    DeskLink.Connecting, DeskLink.Live, DeskLink.Locked, DeskLink.Denied -> emptyList()
}

// Why a control that needs the computer is off. Nothing while it answers.
internal fun offReason(link: DeskLink, name: String): String = if (link == DeskLink.Live) "" else deskSentence(link, name)

// Waiting orders and typed words are shown in their threads. With no list of threads left (the right
// taken, the phone removed, or the copies deleted and the computer quiet) the sheet is the only place
// they can be read or taken back, so it lists every one of them.
internal fun keptWords(link: DeskLink, listed: Boolean, jobs: List<OutboxJob>, drafts: Map<String, String>,
                       peer: String): List<KeptWords> {
    val lost = link == DeskLink.Denied || link == DeskLink.Unpaired
    if (!lost && (listed || link == DeskLink.Connecting || link == DeskLink.Live)) return emptyList()
    return jobs.filter { it.peer == peer }.sortedWith(compareBy({ it.created }, { it.id })).map {
        KeptWords(it.id, if (it.kind == JobKind.Task) KeptKind.Task else KeptKind.Message, it.text, it.attachments.size,
            // The same rule as the waiting row in a thread.
            doubt = it.state == JobState.Unsure || it.state == JobState.Waiting && it.asked,
            // A pairing that is gone does not come back by itself.
            waits = link != DeskLink.Unpaired && (it.state == JobState.Waiting || it.state == JobState.Sending))
    } + drafts.filterValues { it.isNotBlank() }.map { (thread, text) -> KeptWords(thread, KeptKind.Draft, text) }
}

internal fun keptSummary(rows: List<KeptWords>): String {
    fun count(kind: KeptKind, waits: Boolean, one: String, many: String): String {
        val n = rows.count { it.kind == kind && it.waits == waits }
        return if (n == 0) "" else if (n == 1) tr(one) else trf(many, n)
    }
    return listOf(
        count(KeptKind.Message, true, "1 message waiting to send", "%d messages waiting to send"),
        count(KeptKind.Task, true, "1 task waiting to send", "%d tasks waiting to send"),
        count(KeptKind.Message, false, "1 message not sent", "%d messages not sent"),
        count(KeptKind.Task, false, "1 task not sent", "%d tasks not sent"),
        count(KeptKind.Draft, false, "1 draft", "%d drafts"),
    ).filter { it.isNotEmpty() }.joinToString(", ")
}

// Why this phone cannot answer a request now, or nothing when it can. refused is the desktop's own
// "approvals" answer, which can arrive before the next status says the right is gone. reviews is null
// while no status has answered, which is not the same as a right turned off.
internal fun answerBlock(link: DeskLink, reviews: Boolean?, refused: Boolean, name: String): String = when {
    link == DeskLink.Denied || link == DeskLink.Unpaired || link == DeskLink.EngineDown -> deskSentence(link, name)
    link == DeskLink.Locked -> trf("You can answer when %s is unlocked.", name)
    link != DeskLink.Live -> trf("You can answer when %s is on.", name)
    refused || reviews == false -> trf("Turn on %s for this phone.", Pc.approvals)
    reviews == null -> trf("Checking what this phone may do on %s.", name)
    else -> ""
}

// What an empty list says while the computer is not answering, with the one thing to do, instead of an
// invitation whose button is off. Nothing while it answers or is being asked: that list is just empty.
internal fun emptyThreads(link: DeskLink, saved: Boolean, name: String): ThreadsBlank? {
    val move = when (link) {
        DeskLink.Connecting, DeskLink.Live -> return null
        DeskLink.Unpaired -> ComputerMove.Pair
        else -> ComputerMove.Retry
    }
    val detail = when (link) {
        DeskLink.Unpaired -> tr("Pair it again to see your threads.")
        DeskLink.Away -> if (saved) tr("No threads are saved on this phone.") else trf("Nothing saved from %s yet.", name)
        else -> deskAdvice(link, name)
    }
    // A computer that shut this phone out will not take a new thread later either.
    return ThreadsBlank(deskSentence(link, name), detail, move,
        write = link != DeskLink.Unpaired && link != DeskLink.Denied)
}

// What Tasks and Review say instead of "nothing here" while no computer answers: an empty page then is
// only what the phone holds. Null while one of them answers or is being asked.
internal fun emptyWork(links: List<DeskLink>, saved: Boolean, name: String): ThreadsBlank? {
    if (links.any { it == DeskLink.Live || it == DeskLink.Connecting }) return null
    val link = links.first()
    return emptyThreads(link, saved, name)?.let { if (saved && link == DeskLink.Away) it.copy(detail = deskAdvice(link, name)) else it }
}

// live names the computers that answered as their copies went: each saves a new one straight away.
internal fun deletedNote(live: List<String>): String = when (live.size) {
    0 -> tr("Deleted")
    1 -> trf("Deleted. A new copy is saved while %s answers.", live[0])
    else -> tr("Deleted. A new copy is saved while your computers answer.")
}

internal fun computerCard(peer: String, name: String, page: DeskState?, jobs: List<OutboxJob> = emptyList(),
                          drafts: Map<String, String> = emptyMap()): ComputerCard {
    val link = page?.link ?: DeskLink.Connecting
    val seen = page?.seen ?: 0L
    val kept = keptWords(link, page?.index != null, jobs, drafts, peer)
    return ComputerCard(peer, name, deskSentence(link, name),
        if (link != DeskLink.Live && seen > 0L) trf("Last seen %s", savedClock(seen)) else "",
        deskAdvice(link, name), deskMoves(link), keptSummary(kept), kept,
        // They go over to the new pairing. A reply named its thread by the old one, so it may be refused
        // there and has to be sent again by hand.
        if (link == DeskLink.Unpaired && kept.isNotEmpty()) tr("These stay on this phone. After pairing again, some may need sending again.") else "")
}

// Every paired computer with what is true about it, and which of them the page lists. current is the one
// the page's own pages show; the others are asked once when the sheet opens and on "Try again".
@Composable
internal fun Computers(desk: RyoniDesk, link: LinkClient, current: Peer, selected: String, actions: Actions,
                       reload: () -> Unit, cleared: () -> Unit, dropped: (String) -> Unit, chosen: String,
                       choose: (String) -> Unit, dismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    val pages by desk.state.collectAsState()
    var peers by remember { mutableStateOf(listOf(current)) }
    var deleted by remember { mutableStateOf("") }
    var problem by remember { mutableStateOf("") }
    val jobs by desk.jobs.collectAsState()
    val drafts = remember { mutableStateMapOf<String, Map<String, String>>() }
    val context = LocalContext.current
    fun ask(id: String) {
        if (id == current.id) reload() else scope.launch { desk.open(id); desk.refresh(id) }
    }
    LaunchedEffect(current.id) {
        peers = try { link.peers() } catch (e: LinkException) { listOf(current) }
        for (peer in peers) {
            drafts[peer.id] = desk.drafts(peer.id)
            if (peer.id != current.id) ask(peer.id)
        }
    }
    ComputersSheet(peers.map { computerCard(it.id, it.name, pages[it.id], jobs, drafts[it.id].orEmpty()) }, problem, deleted,
        move = { id, step ->
            when (step) {
                ComputerMove.Retry -> ask(id)
                ComputerMove.Tailscale -> { dismiss(); if (id != selected) actions.select(id); actions.open(Page.Network) }
                ComputerMove.Pair -> { dismiss(); actions.open(Page.Pair) }
            }
        },
        copy = { words -> context.copy(words.text) },
        remove = { id, words ->
            scope.launch {
                problem = ""
                try {
                    if (words.kind != KeptKind.Draft) desk.remove(id, words.id)
                    else {
                        desk.setDraft(id, words.id, "")
                        desk.flush()
                        drafts[id] = desk.drafts(id)
                        dropped(ownKey(id, words.id))
                    }
                } catch (e: CancellationException) { throw e }
                catch (e: LinkException) { problem = e.message.orEmpty() }
            }
        },
        pair = { dismiss(); actions.open(Page.Pair) },
        clear = {
            scope.launch {
                val live = peers.filter { pages[it.id]?.link == DeskLink.Live }
                peers.forEach { desk.clearCopies(it.id) }
                deleted = deletedNote(live.map { it.name })
                cleared()
                live.filter { it.id != current.id }.forEach { desk.refresh(it.id) }
            }
        },
        chosen = chosen, choose = choose, dismiss = dismiss)
}

private fun android.content.Context.copy(text: String) =
    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Ryoni", text))
