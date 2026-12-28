package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import dev.ryoku.hub.Pc

// What the Control page and the trackpad say while the phone may not use them, as title and detail.
// A locked computer holds the rights back itself, so then no switch is named as the fault.
internal fun controlsPaused(d: Desktop): Pair<String,String> =
    if (d.locked) trf("%s is locked",d.name) to trf("Unlock it to use these controls. To use them while it is locked, turn on %1\$s for this phone in %2\$s.",Pc.lockedControls,Pc.settings)
    else tr("Controls paused") to trf("Turn on %s.",Pc.controls)

internal fun trackpadOff(d: Desktop): Pair<String,String> =
    if (d.locked) trf("%s is locked",d.name) to trf("Unlock %s to use the trackpad and keyboard.",d.name)
    else tr("Allow trackpad and keyboard") to trf("Turn on %s.",Pc.trackpad)

internal fun trackpadHint(d: Desktop?): String = when {
    d==null || d.input -> tr("Mouse & keyboard")
    d.locked -> tr("Computer locked")
    else -> tr("Set up access")
}
