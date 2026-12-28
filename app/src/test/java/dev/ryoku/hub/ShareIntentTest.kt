package dev.ryoku.hub

import android.content.Intent
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareIntentTest {
    private val recents = Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY

    @Test fun aShareOpenedAgainFromRecentsIsNotReadAgain() {
        for (action in listOf(Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE, Intent.ACTION_PROCESS_TEXT)) {
            assertTrue(staleShare(action, recents or Intent.FLAG_ACTIVITY_NEW_TASK))
            assertFalse(staleShare(action, Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        // The app itself comes back from recents as it always did.
        assertFalse(staleShare(Intent.ACTION_MAIN, recents))
        assertFalse(staleShare(null, recents))
    }
}
