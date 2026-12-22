package dev.ryoku.hub
import dev.ryoku.hub.link.Status
import org.junit.Assert.*
import org.junit.Test
class LockedDesktopTest {
    @Test fun lockIsNotAControlGrant() {
        val old = Status(controls = true, canLaunchTunes = true).view(null)
        assertFalse(old.locked)
        val limited = Status(locked = true,controls = true,music = true,canLaunchTunes = true).view(old)
        assertTrue(limited.locked && limited.music && limited.controls)
        assertFalse(limited.canLaunchTunes)
        val denied = Status(locked = true).view(limited)
        assertFalse(denied.controls || denied.music)
        assertFalse(Status().view(denied).locked)
    }
}
