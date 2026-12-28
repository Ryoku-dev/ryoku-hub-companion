package dev.ryoku.hub.ryoni

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

// The effect itself, run by the Compose runtime without a screen.
class ShutPagesTest {
    private object NoNodes : AbstractApplier<Unit>(Unit) {
        override fun insertTopDown(index: Int, instance: Unit) {}
        override fun insertBottomUp(index: Int, instance: Unit) {}
        override fun remove(index: Int, count: Int) {}
        override fun move(from: Int, to: Int, count: Int) {}
        override fun onClear() {}
    }

    private val desk = "a".repeat(32)
    private val lap = "b".repeat(32)

    @Test fun onlyTheTurnToShutClosesAPageAndOnlyThatComputersPage() {
        var owner by mutableStateOf("")
        var pages by mutableStateOf(mapOf(desk to DeskState(link = DeskLink.Live), lap to DeskState(link = DeskLink.Denied)))
        var closed = 0
        val clock = BroadcastFrameClock()
        runBlocking {
            withContext(clock) {
                val recomposer = Recomposer(coroutineContext)
                val running = launch { recomposer.runRecomposeAndApplyChanges() }
                val composition = Composition(NoNodes, recomposer)
                composition.setContent { CloseWithShut(listOf(desk, lap), owner, pages) { closed++ } }
                suspend fun settle() = repeat(10) {
                    Snapshot.sendApplyNotifications()
                    yield()
                    clock.sendFrame(0L)
                    yield()
                }
                settle()
                // Asked for on a computer that shut the phone out already: it stays, as with one computer.
                owner = lap
                settle()
                assertEquals(0, closed)
                owner = desk
                settle()
                // Another computer turning is nothing to this page.
                pages = pages + (lap to DeskState(link = DeskLink.Unpaired))
                settle()
                assertEquals(0, closed)
                pages = pages + (desk to DeskState(link = DeskLink.Unpaired))
                settle()
                assertEquals(1, closed)
                composition.dispose()
                recomposer.close()
                running.join()
            }
        }
    }
}
