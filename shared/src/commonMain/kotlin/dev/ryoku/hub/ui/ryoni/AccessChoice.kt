package dev.ryoku.hub.ui

import dev.ryoku.hub.tr

// How much Ryoni may do on its own. The ids are the desktop's; an empty one leaves its own default.
enum class Access(val id:String) { Default(""), Ask("ask"), Full("full") }

fun accessTitle(access:Access) = when (access) {
    Access.Default -> tr("Desktop default")
    Access.Ask -> tr("Ask first")
    Access.Full -> tr("Full access")
}

fun accessNote(access:Access) = when (access) {
    Access.Default -> tr("Ryoni uses the access set on your computer.")
    Access.Ask -> tr("Ryoni asks before it runs a command or changes a file.")
    Access.Full -> tr("Ryoni runs commands and changes files without asking.")
}
