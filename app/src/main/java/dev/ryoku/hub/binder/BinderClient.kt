package dev.ryoku.hub.binder

import dev.ryoku.hub.tr
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.BinderEntry
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

internal const val cardLimit = 16 * 1024 * 1024
internal data class CardImage(val bytes: ByteArray, val image: ImageBitmap)
internal data class CardMotion(val bytes: ByteArray, val drawable: AnimatedImageDrawable)

internal fun JSONObject.entry(): BinderEntry {
    val id = getString("id")
    if (!id.matches(Regex("[a-f0-9]{16}"))) throw LinkException(tr("Invalid Binder entry."))
    val date = try {
        Instant.parse(getString("added")).atZone(ZoneId.systemDefault()).toLocalDate()
            .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
    } catch (_: DateTimeParseException) {
        throw LinkException(tr("Invalid date on this card."))
    }
    return BinderEntry(id,optString("name").take(64).ifBlank { "Ryoku" },date,optBoolean("verified"))
}

internal fun InputStream.cardBytes(check: () -> Unit = {}): ByteArray {
    val out = ByteArrayOutputStream()
    val buf = ByteArray(32768)
    while (true) {
        check()
        val n = read(buf)
        if (n < 0) break
        if (out.size() + n > cardLimit) throw LinkException(tr("Choose an image under 16 MB."))
        out.write(buf,0,n)
    }
    if (out.size() == 0) throw LinkException(tr("The picture is empty."))
    return out.toByteArray()
}

internal fun picture(bytes: ByteArray, maxEdge: Int): ImageBitmap {
    val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
    return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        val (w,h) = info.size.run { width to height }
        if (w.toLong()*h > 64_000_000) throw LinkException(tr("Choose a smaller image."))
        if (maxOf(w,h) > maxEdge) {
            val scale = maxEdge.toFloat()/maxOf(w,h)
            decoder.setTargetSize((w*scale).toInt().coerceAtLeast(1),(h*scale).toInt().coerceAtLeast(1))
        }
    }.asImageBitmap()
}

internal fun cameraCard(input: Bitmap): CardImage {
    val edge = maxOf(input.width,input.height)
    val bmp = if (edge <= 2400) input else Bitmap.createScaledBitmap(input,
        input.width*2400/edge,input.height*2400/edge,true)
    val out = ByteArrayOutputStream()
    if (!bmp.compress(Bitmap.CompressFormat.JPEG,98,out) || out.size() > cardLimit)
        throw LinkException(tr("Couldn’t prepare that picture."))
    return CardImage(out.toByteArray(),bmp.asImageBitmap())
}

internal class BinderClient(private val link: LinkClient, private val peer: Peer) {
    private val render = Semaphore(1)
    private val previews = LruCache<String,ImageBitmap>(24)
    fun clearPreviews() = previews.evictAll()

    suspend fun list(): List<BinderEntry> = link.onDesktop(peer) {
        request("binder","GET",{ c,_ -> c.readTimeout = 45000 }) { input,_ ->
            val cards = input.json().getJSONArray("cards")
            List(cards.length()) { cards.getJSONObject(it).entry() }
        }
    }

    suspend fun collect(bytes: ByteArray): BinderEntry = link.onDesktop(peer) {
        request("binder","POST",write = { c,check ->
            c.readTimeout = 65000
            c.doOutput = true
            c.setRequestProperty("Content-Type","application/octet-stream")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { check(); it.write(bytes) }
        }) { input, _ -> input.json().entry() }
    }.also { previews.remove(it.id) }

    private suspend fun Bridge.download(path: String): ByteArray = request("binder/$path","GET",
        { c,_ -> c.readTimeout = 105000 }) { input,check -> input.cardBytes(check) }

    suspend fun still(id: String = "own") = render.withPermit {
        link.onDesktop(peer) {
            val data = download(id)
            CardImage(data,picture(data,2048))
        }
    }

    suspend fun preview(id: String): ImageBitmap = previews.get(id) ?: render.withPermit {
        previews.get(id) ?: link.onDesktop(peer) { picture(download(id),540) }.also { previews.put(id,it) }
    }

    suspend fun animation() = render.withPermit {
        link.onDesktop(peer) {
            val raw = download("own?format=gif")
            val animation = ImageDecoder.decodeDrawable(ImageDecoder.createSource(ByteBuffer.wrap(raw))) { _,info,_ ->
                if (info.size.width > 2048 || info.size.height > 2880) throw LinkException(tr("This animation is too large."))
            } as? AnimatedImageDrawable ?: throw LinkException(tr("Couldn’t play this animation."))
            CardMotion(raw,animation)
        }
    }
}
