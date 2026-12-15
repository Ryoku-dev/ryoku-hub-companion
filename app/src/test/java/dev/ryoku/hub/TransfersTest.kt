package dev.ryoku.hub

import dev.ryoku.hub.ui.Exchange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TransfersTest {
    @Test fun boundsHistoryAndKeepsDirections() {
        val items = listOf(Exchange("Saved", "content://media/external/downloads/72")) +
            List(50) { Exchange("Sent $it") }
        assertEquals(items.take(Transfers.limit),Transfers.decode(Transfers.encode(items)))
    }

    @Test fun dropsInvalidHistoryAndForeignUris() {
        assertTrue(Transfers.decode("broken").isEmpty())
        assertTrue(Transfers.decode("""[{"name":"bad","uri":"content://other/1"}]""").isEmpty())
    }
}
