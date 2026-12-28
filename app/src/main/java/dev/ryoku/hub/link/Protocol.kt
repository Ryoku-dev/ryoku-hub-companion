package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.URI
import java.net.UnknownHostException
import java.security.GeneralSecurityException
import java.security.cert.CertificateException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.SSLPeerUnverifiedException

data class Peer(val id: String, val name: String, val host: String, val port: Int, val pin: String, val alternatives: List<String> = emptyList())
data class Track(val title: String, val artist: String, val positionMs: Long, val youtubeId: String = "")
data class RemoteFile(val id: String, val name: String, val size: Long, val tune: Track? = null)
data class OfferedBuild(val name: String, val digest: String, val bytes: Long)
data class Status(
    val name: String = "",
    val style: String = "material",
    val dark: Boolean = true,
    val accent: String = "",
    val clipboard: Boolean = false,
    val files: Boolean = false,
    val music: Boolean = false,
    val binder: Boolean = false, val mirror: Boolean = false,
    val ryoni: Boolean = false, val reviews: Boolean = false,
    val screen: Boolean = false, val directTouch: Boolean = false,
    val input: Boolean = false,
    val downloads: Boolean = false,
    val bots: Boolean = false,
    val updates: Boolean = false,
    val tailscale: Boolean = false,
    val build: OfferedBuild? = null,
    val controls: Boolean = false,
    val volume: Int = 0,
    val muted: Boolean = false,
    val battery: Int = -1,
    val nowPlaying: String = "",
    val artist: String = "",
    val playing: Boolean = false,
    val inbox: List<RemoteFile> = emptyList(),
    val route: String = "",
    val hasPlayer: Boolean = false,
    val canLaunchTunes: Boolean = false,
    val preview: Boolean = false,
    val wallpaper: String = "",
    val cpu: Int = -1,
    val memoryUsed: Long = 0,
    val memoryTotal: Long = 0,
    val diskUsed: Long = 0,
    val diskTotal: Long = 0,
    val capture: Request? = null,
    val screenPhase: String = "",
    val locked: Boolean = false
)

// code is the HTTP status, or 0 when there was no answer. reason names why a request was refused:
// locked, denied, offline or uncertain. reached says whether the request may have arrived, which is
// the difference between "never connected" and "sent, no answer".
class LinkException(message: String, val code: Int = 0, val reason: String = "", val reached: Boolean = false) : IOException(message)

internal val linkReasons = setOf("locked", "denied", "offline", "uncertain", "approvals", "busy")

// A name, route or certificate failure happened before any byte of the request went out; a read
// timeout happened after the desktop had it.
internal fun reachedBy(error: Throwable): Boolean =
    when {
        error is SocketTimeoutException -> error.message?.contains("connect", ignoreCase = true) != true
        error is UnknownHostException || error is ConnectException || error is NoRouteToHostException -> false
        error is SSLHandshakeException || error is SSLPeerUnverifiedException -> false
        error.sealedByCertificate() || error is GeneralSecurityException -> false
        else -> true
    }

// The handshake reports a rejected certificate wrapped in another error, so the whole chain is asked.
private fun Throwable.sealedByCertificate(): Boolean {
    var cause = cause
    while (cause != null) {
        if (cause is CertificateException) return true
        cause = cause.cause
    }
    return false
}

internal const val MAX_FILE = 512L * 1024 * 1024
internal const val MAX_CLIP = 256 * 1024
internal val validId = Regex("[a-f0-9]{32}")
internal val validSecret = Regex("[A-Za-z0-9_-]{43}")
private val validPin = Regex("[a-f0-9]{64}")

internal class Invitation(val host: String, val port: Int, val pin: String, val code: String)

internal fun invitation(input: String): Invitation {
    fun invalid(): Nothing = throw LinkException(tr("Scan a fresh Ryoku Hub code from your computer."))
    if (input.length > 1024) invalid()
    val uri = runCatching { URI(input.trim()) }.getOrNull() ?: invalid()
    if (uri.scheme != "ryokuhub" || uri.rawAuthority != "pair" ||
        uri.rawPath !in listOf("", "/") || uri.rawFragment != null) invalid()
    val parts = uri.rawQuery?.split('&') ?: invalid()
    if (parts.size != 4) invalid()
    val fields = parts.associate { it.substringBefore('=') to it.substringAfter('=', "") }
    val host = fields["host"] ?: invalid()
    if (networkKind(host) == null) invalid()
    val port = fields["port"]?.toIntOrNull()?.takeIf { it in 1..65535 } ?: invalid()
    val pin = fields["pin"]?.takeIf(validPin::matches) ?: invalid()
    val code = fields["code"]?.takeIf(validSecret::matches) ?: invalid()
    return Invitation(host, port, pin, code)
}

internal fun safeName(name: String): String {
    val leaf = name.substringAfterLast('/').substringAfterLast('\\')
        .filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
        .trim().trim('.').trim()
    return leaf.ifBlank { "Shared file" }
}

internal fun checkSize(size: Long) {
    if (size > MAX_FILE) throw LinkException(tr("Choose a file up to 512 MB."))
    if (size < 0) throw LinkException(tr("Missing file size. Refresh and try again."))
}
