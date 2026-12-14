package dev.ryoku.hub.ui

import androidx.compose.ui.graphics.ImageBitmap

enum class Page { Welcome, Appearance, Pair, Scan, Home, Files, Remote, Settings }
enum class Design { Material, Lithic, Adwaita, Fluent }
data class Computer(val id: String, val name: String)
data class Exchange(val name: String, val uri: String? = null)
data class Incoming(val id: String, val name: String, val bytes: Long)
data class Vitals(
    val cpu: Int, val history: List<Int>,
    val memoryUsed: Long, val memoryTotal: Long,
    val diskUsed: Long, val diskTotal: Long
)

data class Desktop(
    val name: String, val style: Design, val dark: Boolean, val accent: String,
    val files: Boolean, val clipboard: Boolean, val controls: Boolean,
    val volume: Int, val muted: Boolean, val battery: Int, val track: String,
    val artist: String, val playing: Boolean, val inbox: List<Incoming>,
    val hasPlayer: Boolean, val canLaunchTunes: Boolean,
    val route: String, val vitals: Vitals?,
    val wallpaper: ImageBitmap?, val revision: String
)

data class HubState(
    val ready: Boolean = false,
    val page: Page = Page.Welcome,
    val onboarding: Boolean = true,
    val computers: List<Computer> = emptyList(),
    val selected: Computer? = null,
    val desktop: Desktop? = null,
    val offlineReason: String? = null,
    val design: Design = Design.Material,
    val follow: Boolean = true,
    val dark: Boolean = true,
    val syncing: Boolean = false,
    val pairing: Boolean = false,
    val share: String? = null,
    val shareText: Boolean = false,
    val recent: List<Exchange> = emptyList(),
    val progress: Float? = null,
    val notice: String? = null
) {
    val synced get() = desktop?.takeIf { follow }
    val look get() = synced?.style ?: design
    val night get() = page == Page.Welcome || (synced?.dark ?: dark)
}

interface Actions : HubActions {
    fun scan()
    fun chooseCode()
    fun pickFiles()
    fun openFile(uri: String)
}

interface HubActions {
    fun open(page: Page)
    fun back()
    fun pair(uri: String)
    fun select(id: String)
    fun forget(id: String)
    fun refresh()
    fun appearance(design: Design, dark: Boolean, follow: Boolean)
    fun clipboard(send: Boolean)
    fun sync(enable: Boolean)
    fun confirmShare()
    fun dismissShare()
    fun cancelTransfer()
    fun receive(id: String)
    fun control(action: String, value: Int = 0)
    fun clearNotice()
}
