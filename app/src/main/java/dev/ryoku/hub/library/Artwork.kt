package dev.ryoku.hub.library

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.MusicMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.io.ByteArrayOutputStream

internal class DesktopMedia(private val client: LinkClient, private val peer: Peer) : MusicMedia {
    private val slots = Semaphore(3)
    private val cache = LinkedHashMap<String, ImageBitmap?>(24, 0.75f, true)

    private var closed = false

    fun close() {
        closed = true
        cache.clear()
    }

    override suspend fun levels() = try {
        if (closed) throw CancellationException()
        client.onDesktop(peer) { json("music/levels").bands() }
    } catch (_: LinkException) {
        floatArrayOf()
    }

    override suspend fun artwork(id: String): ImageBitmap? = slots.withPermit {
        if (closed || !musicId.matches(id)) return@withPermit null
        if (cache.containsKey(id)) return@withPermit cache[id]
        val cover = try {
            client.onDesktop(peer) {
                request("music/art/$id", "GET") { input, check ->
                    val out = ByteArrayOutputStream()
                    val buffer = ByteArray(16384)
                    while (true) {
                        check()
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (out.size() + n > 2 * 1024 * 1024) return@request null
                        out.write(buffer, 0, n)
                    }
                    decodeCover(out.toByteArray())
                }
            }
        } catch (_: LinkException) { null }
        if (closed) return@withPermit null
        cache[id] = cover
        if (cache.size > 24) cache.remove(cache.keys.first())
        cover
    }
}

private fun decodeCover(bytes: ByteArray): ImageBitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    if (opts.outMimeType != "image/jpeg" || opts.outWidth !in 1..1024 || opts.outHeight !in 1..1024) return null
    opts.inJustDecodeBounds = false
    if (maxOf(opts.outWidth, opts.outHeight) > 512) opts.inSampleSize = 2
    return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
}
