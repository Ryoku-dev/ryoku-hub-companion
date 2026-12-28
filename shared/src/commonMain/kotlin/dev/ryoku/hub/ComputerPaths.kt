package dev.ryoku.hub

// What stands on the computer's Phone page, in the computer's own words, so every text names a
// switch or a button the same way. TranslationsTest holds the list of names that exist there.
object Pc {
    fun path(vararg names: String): String =
        (listOf("Super + K", tr("Phone\u0004pc")) + names).joinToString(" → ")

    val access get() = path(tr("Access\u0004pc"))
    private fun share(name: String) = path(tr("Access\u0004pc"), tr("Share\u0004pc"), name)
    private fun remote(name: String) = path(tr("Access\u0004pc"), tr("Remote\u0004pc"), name)
    private fun tools(name: String) = path(tr("Access\u0004pc"), tr("Tools\u0004pc"), name)

    val files get() = share(tr("Files\u0004pc"))
    val clipboard get() = share(tr("Clipboard\u0004pc"))
    val binder get() = share(tr("Card Binder\u0004pc"))
    val music get() = share(tr("RyoTunes library\u0004pc"))
    val controls get() = remote(tr("Desktop controls\u0004pc"))
    val preview get() = remote(tr("Desktop preview\u0004pc"))
    val shareDesktop get() = remote(tr("Share desktop\u0004pc"))
    val mirrorPhone get() = remote(tr("Mirror phone\u0004pc"))
    val trackpad get() = remote(tr("Trackpad & keyboard\u0004pc"))
    val downloads get() = tools(tr("Downloads\u0004pc"))
    val bots get() = tools(tr("Basic bot chat\u0004pc"))
    val ryoni get() = tools(tr("Ryoni workspace\u0004pc"))
    val approvals get() = tools(tr("Ryoni approvals\u0004pc"))
    val ryoniLocked get() = tools(tr("Ryoni while locked\u0004pc"))
    val updates get() = tools(tr("App updates\u0004pc"))
    val chooseApk get() = tr("Choose APK\u0004pc")

    val sendFile get() = path(tr("Send file\u0004pc"))
    // These two are on the settings page behind the Phone page.
    val settings get() = path(tr("Phone settings\u0004pc"))
    val unpair get() = path(tr("Phone settings\u0004pc"), tr("Unpair\u0004pc"))
    val lockedControls get() = tr("Allow controls while locked\u0004pc")

    val localNetwork get() = tr("Local network\u0004pc")
    val startSharing get() = tr("Start sharing\u0004pc")
    val showCode get() = tr("Show QR code\u0004pc")

    // For a paired phone the mirroring setup stays hidden until "Control phone with scrcpy".
    val scrcpy get() = path(tr("Mirror screen\u0004pc"), tr("Control phone with scrcpy\u0004pc"))
    val pairWithCode get() = "$scrcpy → " + tr("Pair with code\u0004pc")
    val manualSetup get() = "$scrcpy → " + tr("Manual setup\u0004pc")
}
