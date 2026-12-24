package dev.ryoku.hub.ui

import dev.ryoku.hub.tr
import androidx.compose.ui.graphics.ImageBitmap

data class DeskItem(val key: String, val name: String, val page: Page? = null) {
    val kind get() = key.substringBefore(':')
    val id get() = key.substringAfter(':')
}

val deskTools get() = listOf(
    DeskItem("tool:trackpad", tr("Trackpad"), Page.Trackpad),
    DeskItem("tool:files", tr("Files"), Page.Files),
    DeskItem("tool:mirror", tr("Mirror"), Page.Mirror),
    DeskItem("tool:kit", tr("Kit"), Page.Kit),
    DeskItem("tool:tunes", "RyoTunes", Page.RyoTunes),
    DeskItem("tool:ryoni", "Ryoni", Page.Ryoni),
    DeskItem("tool:binder", tr("Binder"), Page.Binder)
)

data class DeskPack(
    val name: String = "My desk",
    val pins: List<String> = deskTools.take(3).map { it.key },
    val style: Design? = null, val accent: String? = null, val dark: Boolean? = null
)

interface DeskActions {
    fun load(pc: String): DeskPack
    fun save(pc: String, pack: DeskPack)
    suspend fun apps(pc: String): List<DeskItem>
    suspend fun phone(): List<DeskItem>
    suspend fun icon(item: DeskItem): ImageBitmap?
    suspend fun launch(pc: String, item: DeskItem)
    suspend fun create(pc: String, name: String, command: String): DeskItem
    suspend fun remove(pc: String, item: DeskItem)
    suspend fun importPack(): DeskPack?
    suspend fun exportPack(pack: DeskPack): Boolean
    fun submit()
}
