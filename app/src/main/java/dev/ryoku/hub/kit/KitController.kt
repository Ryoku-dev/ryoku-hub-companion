package dev.ryoku.hub.kit

import dev.ryoku.hub.tr
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

internal class KitController(
    private val scope: CoroutineScope, private val client: LinkClient, private val emit: (KitState) -> Unit
) {
    private var state = KitState()
        set(value) {
            field = value
            emit(value)
        }
    private var owner: Peer? = null
    private var active = false
    private var downloads = false
    private var bots = false
    private var watch: Job? = null
    private var send: Job? = null
    private var drafts = mutableMapOf<String,String>()

    fun update(peer: Peer?, active: Boolean, downloads: Boolean, bots: Boolean) {
        if (owner == peer && this.active == active && this.downloads == downloads && this.bots == bots) return
        watch?.cancel()
        send?.cancel()
        if (owner != peer) {
            drafts.clear()
            state = KitState()
        }
        if (bots && !downloads && !this.bots && !this.downloads) state = state.copy(tab = KitTab.Bots)
        if (!bots) drafts.clear()
        owner = peer
        this.active = active
        this.bots = bots
        this.downloads = downloads
        state = state.copy(bot = state.bot?.takeIf { active && bots }, draft = if (active && bots) state.draft else "",
            jobs = emptyList(), rates = emptyList(), bots = emptyList(), messages = emptyList(), pending = false, loading = false, error = null,
            url = if (downloads) state.url else "")
        refresh()
    }

    fun dispatch(event: KitEvent) {
        if (!active || state.pending) return
        when (event) {
            is KitEvent.Switch -> {
                state = state.copy(tab = event.tab, rates = emptyList(), bot = null, messages = emptyList(), draft = "")
                refresh()
            }
            is KitEvent.Link -> {
                if (!downloads) return
                val switching = state.tab != KitTab.Downloads
                state = state.copy(tab = KitTab.Downloads, url = event.url.take(4097), bot = null,
                    messages = emptyList(), draft = "", error = null)
                if (switching) refresh()
            }
            is KitEvent.Open -> {
                if (!bots || event.bot !in state.bots) return
                state = state.copy(bot = event.bot, messages = emptyList(), draft = drafts[event.bot.thread].orEmpty())
                refresh()
            }
            is KitEvent.Message -> {
                val bot = state.bot ?: return
                state = state.copy(draft = event.text.take(4000), error = null)
                drafts[bot.thread] = state.draft
            }
            KitEvent.Back -> {
                state = state.copy(bot = null, messages = emptyList(), draft = "")
                refresh()
            }
            KitEvent.Refresh -> refresh()
            KitEvent.Send, KitEvent.Queue, is KitEvent.Pause -> submit(event)
        }
    }

    private fun failure(error: LinkException) = if (error.code == 403)
        if (state.tab == KitTab.Bots) trf("Unlock your computer and turn on %s.",Pc.bots) else trf("Unlock your computer and turn on %s.",Pc.downloads) else error.message

    private fun allowed() = if (state.tab == KitTab.Downloads) downloads else bots

    private fun refresh() {
        watch?.cancel()
        val peer = owner ?: return
        if (!active || !allowed()) {
            state = state.copy(error = null, loading = false)
            return
        }
        state = state.copy(loading = true, error = null)
        watch = scope.launch {
            while (isActive) {
                try {
                    val request = state
                    val response = client.onDesktop(peer) { readKit(request.tab, request.bot?.id) }
                    val updated = response(state)
                    val changed = updated.bot?.thread != request.bot?.thread
                    state = updated.copy(loading = false, error = null,
                        draft = if (changed) drafts[updated.bot?.thread].orEmpty() else state.draft)
                } catch (error: LinkException) {
                    state = state.copy(loading = false, error = failure(error), jobs = emptyList(), rates = emptyList(),
                        bots = emptyList(), messages = emptyList())
                    return@launch
                }
                delay(when {
                    state.bot?.state == "working" -> 1200L
                    state.jobs.any { it.state in listOf("active","resolving","queued","merging") } -> 1500L
                    else -> 4500L
                })
            }
        }
    }

    private fun submit(event: KitEvent) {
        val peer = owner ?: return
        if (!allowed() || state.loading) return
        val snapshot = state
        watch?.cancel()
        state = state.copy(pending = true, error = null)
        send = scope.launch {
            try {
                client.onDesktop(peer) { submitKit(event,snapshot) }
                if (event == KitEvent.Send) drafts.remove(snapshot.bot?.thread)
                state = state.copy(pending = false, url = if (event == KitEvent.Queue) "" else state.url,
                    draft = if (event == KitEvent.Send) "" else state.draft)
                refresh()
            } catch (error: LinkException) {
                state = state.copy(pending = false, error = failure(error))
            }
        }
    }
}
