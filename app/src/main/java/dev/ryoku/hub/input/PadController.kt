package dev.ryoku.hub.input

import dev.ryoku.hub.tr
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.PadEvent
import dev.ryoku.hub.ui.PadState
import dev.ryoku.hub.ui.PointGesture
import kotlinx.coroutines.*
import org.json.JSONObject

internal class PadController(
    private val scope: CoroutineScope,
    private val client: LinkClient,
    private val emit: (PadState) -> Unit
) {
    private var state = PadState()
        set(value) {
            field = value
            emit(value)
        }
    private var owner: Peer? = null
    private var job: Job? = null
    private val pending = PadQueue()

    fun update(peer: Peer?, active: Boolean) {
        val next = peer.takeIf { active }
        if (owner == next) return
        job?.cancel()
        pending.clear()
        owner = next
        state = PadState()
    }

    fun dispatch(event: PadEvent) {
        val peer = owner ?: return
        if (event == PadEvent.Dismiss) {
            state = state.copy(error = null)
            return
        }
        if (state.typing && event is PadEvent.Type) return
        if (!pending.add(event)) return
        if (event is PadEvent.Type) state = state.copy(typing = true)
        if (job?.isActive == true) return
        job = scope.launch {
            while (isActive) {
                val next = pending.remove() ?: break
                val error = try {
                    withTimeout(2400) { client.onDesktop(peer) { json("input", next.body()) } }
                    null
                } catch (_: TimeoutCancellationException) {
                    tr("Input timed out. Check the computer before trying again.")
                } catch (e: LinkException) {
                    e.message ?: tr("Input unavailable.")
                }
                if (error != null) {
                    pending.clear()
                    state = state.copy(error = error, typing = false)
                    break
                }
                if (next is PadEvent.Type)
                    state = PadState(sent = state.sent + 1)
                else if (state.error != null)
                    state = state.copy(error = null)
            }
        }
    }
}

internal class PadQueue {
    private val events = ArrayDeque<PadEvent>()
    fun clear() = events.clear()
    fun remove() = events.removeFirstOrNull()

    fun add(event: PadEvent): Boolean {
        val last = events.lastOrNull()
        if (event is PadEvent.Motion && last is PadEvent.Motion && event.gesture == last.gesture) {
            events.removeLast()
            events.addLast(event.copy(
                x = (last.x + event.x).coerceIn(-2048,2048),
                y = (last.y + event.y).coerceIn(-2048,2048)
            ))
        } else if (event is PadEvent.Point && last is PadEvent.Point && event.gesture == last.gesture &&
            (event.gesture == PointGesture.Drag || event.gesture == PointGesture.Move)) {
            events.removeLast()
            events.addLast(event)
        } else {
            if (events.size >= 12 && event != PadEvent.Release) return false
            if (event == PadEvent.Release && event == last) return false
            events.addLast(event)
        }
        return true
    }
}

internal fun PadEvent.body(): JSONObject {
    val data = JSONObject()
    val action = when (this) {
        is PadEvent.Motion -> {
            data.put("x", x.coerceIn(-2048,2048)).put("y", y.coerceIn(-2048,2048))
            gesture.name.lowercase()
        }
        is PadEvent.Point -> {
            data.put("x", x.coerceIn(0,65535)).put("y", y.coerceIn(0,65535))
            "point-" + gesture.name.lowercase()
        }
        is PadEvent.Click -> if (right) "right" else "click"
        is PadEvent.Key -> { data.put("key", name); "key" }
        is PadEvent.Type -> { data.put("text", text); "text" }
        PadEvent.Release -> "release"
        PadEvent.Dismiss -> error("Local event")
    }
    return data.put("action", action)
}
