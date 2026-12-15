package dev.ryoku.hub

import dev.ryoku.hub.ui.Exchange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class TransfersTest {
    @Test fun boundsHistoryAndKeepsDirections() {
        val items = listOf(Exchange("Saved", "content://media/external/downloads/72")) +
            List(50) { Exchange("Sent $it") }
        assertEquals(items.take(Transfers.limit),Transfers.decode(Transfers.encode(items)))
    }

    @Test fun kitInstallerOnlyOpensLocalApksWithTheirOwnResultId() {
        val apk = Exchange("Example.APK","content://media/external_primary/downloads/72","ac".repeat(16))
        assertEquals(apk,Transfers.decode(Transfers.encode(listOf(apk))).single())
        assertTrue(Transfers.installable(apk))
        assertFalse(Transfers.installable(apk.copy(name="app.apk.zip")))
        assertFalse(Transfers.installable(apk.copy(uri="content://example/files/app.apk")))
        assertFalse(Transfers.installable(apk.copy(uri=null)))
        assertFalse(Transfers.installable(apk.copy(downloadId=null)))
        assertFalse(Transfers.installable(apk.copy(downloadId="../clipboard")))
    }

    @Test fun dropsInvalidHistoryAndForeignUris() {
        assertTrue(Transfers.decode("broken").isEmpty())
        assertTrue(Transfers.decode("""[{"name":"bad","uri":"content://other/1"}]""").isEmpty())
    }
}
