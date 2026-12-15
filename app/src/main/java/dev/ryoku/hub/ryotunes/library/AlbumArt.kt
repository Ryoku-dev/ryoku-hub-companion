package dev.ryoku.hub.ryotunes.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import android.util.Size
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.ui.RyoTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.nio.ByteBuffer
import javax.net.ssl.HttpsURLConnection

internal class AlbumArt(private val context: Context) {
    private val slots = Semaphore(3)
    private val cache = object : LruCache<String, Bitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.allocationByteCount
    }

    fun clear() = cache.evictAll()

    suspend fun load(track: RyoTrack, size: Int): ImageBitmap? {
        val edge = size.coerceIn(64, 1024)
        val remote = track.online || track.id.startsWith("cover:") || (track.downloaded && track.art.isNotEmpty())
        if (remote && track.art.isBlank()) return null
        val key = "$remote:$edge:${track.art.ifBlank { track.uri }}"
        cache.get(key)?.let { return it.asImageBitmap() }
        return slots.withPermit {
            cache.get(key)?.let { return@withPermit it.asImageBitmap() }
            runInterruptible(Dispatchers.IO) {
                val bitmap = try {
                    val embedded = if (!remote || track.downloaded) localArt(Uri.parse(track.uri), edge) else null
                    embedded ?: if (remote) remoteArt(track.art,edge) else null
                } catch (_: Exception) { null }
                bitmap?.also { cache.put(key, it) }?.asImageBitmap()
            }
        }
    }

    private fun localArt(uri: Uri, edge: Int): Bitmap? {
        if (!uri.externalContent(context)) return null
        fun thumbnail() = runCatching {
            val bitmap = context.contentResolver.loadThumbnail(uri, Size(edge, edge), null)
            if (bitmap.config == Bitmap.Config.HARDWARE) bitmap.copy(Bitmap.Config.ARGB_8888, false) else bitmap
        }.getOrNull()
        if (edge <= 512) thumbnail()?.let { return it }
        val embedded = runCatching {
            MediaMetadataRetriever().use {
                it.setDataSource(context, uri)
                it.embeddedPicture?.let { bytes -> decode(bytes, edge) }
            }
        }.getOrNull()
        return embedded ?: if (edge > 512) thumbnail() else null
    }
}

private fun decode(data: ByteArray, edge: Int): Bitmap? {
    if (data.size !in 1..(12 * 1024 * 1024)) return null
    return ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(data))) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val ratio = maxOf(info.size.width, info.size.height).toFloat() / edge
        if (ratio > 1) decoder.setTargetSize(
            (info.size.width / ratio).toInt().coerceAtLeast(1),
            (info.size.height / ratio).toInt().coerceAtLeast(1)
        )
    }
}

private val artPath = Regex("""/content/[a-zA-Z0-9]{20,128}/(?:150x150|480x480|1000x1000)\.jpg""")

internal fun coverAddress(art: String, edge: Int): URI? {
    val uri = runCatching { URI(art) }.getOrNull() ?: return null
    val host = uri.host ?: return null
    if (uri.scheme == "https" && uri.rawAuthority == host && uri.rawFragment == null) {
        if (host in setOf("yt3.googleusercontent.com","lh3.googleusercontent.com","yt3.ggpht.com") && uri.rawQuery == null) {
            val size = if (edge <= 320) 320 else 544
            return URI(art.replace(Regex("=w[0-9]+-h[0-9]+"),"=w$size-h$size"))
        }
        if (host in setOf("i.ytimg.com","i1.ytimg.com") && uri.path.startsWith("/vi")) return uri
    }
    if (uri.scheme != "https" || uri.rawAuthority != host || '.' !in host || !host.last().isLetter() ||
        uri.rawQuery != null || uri.rawFragment != null || !artPath.matches(uri.rawPath)) return null
    return if (edge <= 480) uri.resolve("480x480.jpg") else uri
}

private fun remoteArt(art: String, edge: Int): Bitmap? {
    val address = coverAddress(art, edge) ?: return null
    if (InetAddress.getAllByName(address.host).any {
            it.isSiteLocalAddress || it.isLoopbackAddress || it.isLinkLocalAddress || it.isAnyLocalAddress ||
                it.isMulticastAddress || (it.address.size == 16 && (it.address[0].toInt() and 254) == 252)
        }) return null
    val connection = address.toURL().openConnection() as HttpsURLConnection
    return try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 4000
        connection.readTimeout = 5000
        val limit = 3 * 1024 * 1024
        if (connection.responseCode != 200 || connection.contentLengthLong > limit ||
            connection.contentType?.startsWith("image/") != true) return null
        connection.inputStream.use { input ->
            val bytes = ByteArrayOutputStream()
            val buffer = ByteArray(16384)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (bytes.size() + count > limit) return null
                bytes.write(buffer, 0, count)
            }
            decode(bytes.toByteArray(), edge)
        }
    } finally {
        connection.disconnect()
    }
}
