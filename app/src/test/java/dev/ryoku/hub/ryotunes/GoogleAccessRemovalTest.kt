package dev.ryoku.hub.ryotunes

import org.junit.Assert.*
import org.junit.Test

class GoogleAccessRemovalTest {
    @Test fun aPhoneThatNeverSignedInKeepsItsOtherSettings() {
        assertEquals(emptyList<String>(),legacyGoogleKeys(setOf("denied","queue")))
    }

    @Test fun bothStoredSignInPartsAreRemoved() {
        assertEquals(listOf("linked","refresh"),legacyGoogleKeys(setOf("linked","refresh","denied")))
    }

    @Test fun aHalfFinishedSignInStillClearsWhatItStored() {
        assertEquals(listOf("linked"),legacyGoogleKeys(setOf("linked")))
        assertEquals(listOf("refresh"),legacyGoogleKeys(setOf("refresh")))
    }
}
