package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.trf
import dev.ryoku.hub.tr
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.activity.ComponentActivity
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.youtubeUrl
import java.net.URI

private val privatePath = Regex("""(?i)://|(?:^|\s)(?:/[^/\s]+/|[a-z]:\\)""")

private fun String.label() = take(240).replace('\n',' ').replace('\r',' ').trim()
    .takeUnless(privatePath::containsMatchIn).orEmpty()

private fun RyoTrack.publicLink(): String? {
    youtubeUrl?.let { return it }
    val address = when {
        radio -> link.ifBlank { uri }
        id.startsWith("audius:") -> if (link.startsWith('/')) "https://audius.co$link" else link
        else -> return null
    }
    if (address.length > 1024) return null
    val url = runCatching { URI(address) }.getOrNull() ?: return null
    val host = url.host?.lowercase() ?: return null
    if (url.scheme != "https" || url.userInfo != null || url.query != null || url.fragment != null) return null
    if (radio) {
        if ('.' !in host || !host.last().isLetter() ||
            host.substringAfterLast('.') in setOf("local","localhost","internal","lan","arpa")) return null
    } else if (host != "audius.co" || url.port != -1 || url.path.split('/').size != 3 ||
        url.path.drop(1).split('/').any { it.isBlank() || it == "." || it == ".." }) return null
    return url.toASCIIString()
}

internal fun RyoTrack.shareText(): String {
    val song = listOf(title.label(),artist.label()).filter(String::isNotBlank).joinToString(" — ")
    return listOfNotNull(song.ifEmpty { "RyoTunes" },publicLink()).joinToString("\n")
}

internal fun musicListText(name: String,tracks: List<RyoTrack>) = buildString {
    append(name.label().ifBlank { "RyoTunes" })
    for ((i,track) in tracks.withIndex()) {
        val entry = "\n${i + 1}. ${track.shareText()}"
        if (length + entry.length > 32000) {
            append("\n" + trf("… %d more",tracks.size - i))
            break
        }
        append(entry)
    }
}

internal fun ComponentActivity.shareMusic(track: RyoTrack) {
    if (track.online) return shareMusicText(track.shareText())
    val audio = Uri.parse(track.uri)
    if (!audio.externalContent(this)) throw SecurityException("Invalid music source")
    val send = Intent(Intent.ACTION_SEND).apply {
        type = contentResolver.getType(audio)?.takeIf { it.startsWith("audio/") } ?: "audio/*"
        putExtra(Intent.EXTRA_STREAM,audio)
        clipData = ClipData.newRawUri("Audio",audio)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(send,tr("Share song")))
}

internal fun ComponentActivity.shareMusicList(name: String,tracks: List<RyoTrack>) =
    shareMusicText(musicListText(name,tracks))

private fun ComponentActivity.shareMusicText(text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,text)
    startActivity(Intent.createChooser(send,tr("Share music")))
}
