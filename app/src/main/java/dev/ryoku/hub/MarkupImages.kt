package dev.ryoku.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.ui.Exchange
import dev.ryoku.hub.ui.MarkupDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlin.math.sqrt

internal object MarkupImages {
    suspend fun open(context: Context, file: Exchange): MarkupDocument = imageWork(tr("Couldn’t open this image for markup.")) {
        val uri = Uri.parse(file.uri ?: throw IOException())
        if (uri.scheme != "content") throw IOException()
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val image = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val w = info.size.width
            val h = info.size.height
            if (info.isAnimated || w !in 1..32768 || h !in 1..32768) throw IOException()
            val pixels = minOf(8_388_608L, Runtime.getRuntime().maxMemory() / 24)
            val scale = minOf(1.0, 4096.0 / maxOf(w,h), sqrt(pixels.toDouble() / w / h))
            decoder.setTargetSize((w * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        }
        MarkupDocument(file.name, image.asImageBitmap())
    }

    suspend fun render(context: Context, doc: MarkupDocument): File {
        val lines = doc.strokes
        if (lines.isEmpty()) throw LinkException(tr("Draw on the image first."))
        var pending: File? = null
        try {
            val output = imageWork(tr("Couldn’t save your markup. Check available space.")) {
                val bitmap = doc.image.asAndroidBitmap().copy(Bitmap.Config.ARGB_8888, true) ?: throw IOException()
                try {
                    val canvas = Canvas(bitmap)
                    val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeCap = Paint.Cap.ROUND
                        strokeJoin = Paint.Join.ROUND
                    }
                    for (line in lines) {
                        pen.strokeWidth = line.width
                        pen.color = line.color.toArgb()
                        canvas.drawPath(line.path.asAndroidPath(), pen)
                    }
                    val dir = File(context.cacheDir, "camera").apply { mkdirs() }
                    val base = doc.name.substringBeforeLast('.').take(48).filter { it.isLetterOrDigit() || it in "_- " }
                        .trim().ifBlank { "Screenshot" }
                    val file = File(dir, "$base-marked-${UUID.randomUUID().toString().take(8)}.png")
                    if (!file.createNewFile()) throw IOException()
                    pending = file
                    file.outputStream().use {
                        if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) throw IOException()
                    }
                    file
                } finally { bitmap.recycle() }
            }
            pending = null
            return output
        } finally { pending?.delete() }
    }

    private suspend fun <T> imageWork(message: String, block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (_: IOException) {
            throw LinkException(message)
        } catch (_: IllegalArgumentException) {
            throw LinkException(message)
        } catch (_: SecurityException) {
            throw LinkException(tr("Image access was lost. Receive it again."))
        } catch (_: OutOfMemoryError) {
            throw LinkException(tr("This image is too large for markup on this phone."))
        }
    }
}
