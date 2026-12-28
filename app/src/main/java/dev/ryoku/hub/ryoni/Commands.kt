package dev.ryoku.hub.ryoni

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// What the page is telling its computers right now, one command at a time for each. A slow computer
// greys only its own rows, and a move on another one is not lost while it waits.
internal class Commands {
    private val running = mutableStateMapOf<String,Job>()
    val any get() = running.isNotEmpty()
    fun on(peer:String) = peer in running

    fun start(scope:CoroutineScope,peer:String,work:suspend CoroutineScope.()->Unit) {
        if (on(peer)) return
        // Put down before it starts: a command that ends at once must still be taken out again.
        val job=scope.launch(start=CoroutineStart.LAZY) {
            try { work() } finally { if (isActive) running.remove(peer) }
        }
        running[peer]=job
        job.start()
    }

    fun cancel() {
        running.values.toList().forEach { it.cancel() }
        running.clear()
    }
}
