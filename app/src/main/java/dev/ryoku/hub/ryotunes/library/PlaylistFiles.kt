package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.ui.RyoTrack

internal const val playlistLimit = 12 * 1024 * 1024
internal const val maxPlaylistEntries = 5000

internal fun validPlaylistFileName(name: String) = name.isNotBlank() && '/' !in name && '\\' !in name &&
    ':' !in name && name != "." && name != ".." && name.none { it.isISOControl() }

internal fun readM3u(bytes: ByteArray): List<String> {
    require(bytes.size <= playlistLimit)
    val names = mutableListOf<String>()
    for (line in bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF").lineSequence()) {
        val entry = line.trim()
        require(!entry.startsWith("#EXT-X-", true))
        if (entry.isEmpty() || entry.startsWith('#')) continue
        val path = entry.replace('\\', '/').removePrefix("./")
        require(names.size < maxPlaylistEntries && line.none { it.isISOControl() })
        require(path.splitToSequence('/').all(::validPlaylistFileName))
        names.add(path)
    }
    require(names.isNotEmpty())
    return names
}

internal fun resolveFolderM3u(paths: List<String>, folder: String, files: Map<String, RyoTrack>): List<RyoTrack> {
    val dir = folder.trim('/')
    val prefix = if (dir.isEmpty()) "" else "$dir/"
    return paths.mapNotNull { path -> files[prefix + path] ?: files[path] }
}

internal fun resolveM3u(paths: List<String>, files: Map<String, List<RyoTrack>>) = paths.map { path ->
    val base = path.substringAfterLast('/')
    files[base].orEmpty().single { track ->
        path == base || "/${track.folder.substringAfter(':')}/$base".endsWith("/$path")
    }
}

internal fun writeM3u(names: List<String>): ByteArray {
    require(names.size in 1..maxPlaylistEntries && names.sumOf { it.length.toLong() } <= playlistLimit)
    val result = names.joinToString("\n", "#EXTM3U\n", "\n").encodeToByteArray(throwOnInvalidSequence = true)
    require(readM3u(result) == names)
    return result
}
