package dev.ryoku.hub.music

import dev.ryoku.hub.tr
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.validId
import java.io.File
import java.io.IOException
import java.util.UUID

internal class TuneCache(private val cache: File) {
    private val directory = File(cache, "tunes")
    private val filename = Regex("[a-f0-9]{32}-[a-f0-9-]{36}\\.audio")

    fun target(id: String): File {
        require(validId.matches(id))
        if ((!directory.mkdirs() && !directory.isDirectory) || !privateDirectory())
            throw LinkException(tr("Free up some space to play this song."))
        return File(directory, "$id-${UUID.randomUUID()}.audio")
    }

    fun accepts(file: File, id: String): Boolean = runCatching {
        validId.matches(id) && filename.matches(file.name) && file.name.startsWith("$id-") &&
            file.parentFile == directory && file.canonicalFile == File(cache.canonicalFile, "tunes/${file.name}") &&
            file.isFile && file.length() in 1L..128L * 1024 * 1024
    }.getOrDefault(false)

    private fun privateDirectory() = try {
        directory.canonicalFile == File(cache.canonicalFile, "tunes")
    } catch (_: IOException) { false }

    fun discard(file: File) {
        if (file.parentFile == directory && filename.matches(file.name) && privateDirectory()) file.delete()
    }

    fun clear() {
        if (privateDirectory()) directory.listFiles()?.forEach(::discard)
    }
}
