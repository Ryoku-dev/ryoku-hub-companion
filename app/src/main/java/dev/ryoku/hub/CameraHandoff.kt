package dev.ryoku.hub

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.content.FileProvider
import androidx.lifecycle.SavedStateHandle
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.ui.CaptureRequest
import dev.ryoku.hub.ui.PhotoPreview
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

internal class CameraHandoff(private val context: Context, private val saved: SavedStateHandle) {
    private val dir = File(context.cacheDir,"camera")
    val owner get() = saved.get<String>("camera.peer")
    val request get() = saved.get<String>("camera.id")
    private val nonce get() = saved.get<String>("camera.nonce")
    private val original get() = File(dir,"$nonce.jpg")
    val jpeg get() = File(context.cacheDir,"$nonce-send.jpg")
    val ready get() = saved.get<Boolean>("camera.ready") == true

    suspend fun clean() = withContext(Dispatchers.IO) {
        val cutoff = System.currentTimeMillis() - 3600_000L
        dir.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        context.cacheDir.listFiles()?.filter { it.name.endsWith("-send.jpg") && it.lastModified() < cutoff }
            ?.forEach { it.delete() }
    }

    fun begin(peer: String, capture: CaptureRequest): Uri {
        clear()
        saved["camera.peer"] = peer
        saved["camera.id"] = capture.id
        saved["camera.folder"] = capture.folder
        saved["camera.nonce"] = UUID.randomUUID().toString()
        dir.mkdirs()
        return FileProvider.getUriForFile(context,context.packageName + ".photos",original)
    }

    suspend fun preview(): PhotoPreview {
        val source = original
        val target = jpeg
        val folder = saved.get<String>("camera.folder") ?: throw LinkException(tr("Request expired."))
        val restore = ready
        val image = withContext(Dispatchers.IO) {
            try {
                if (!restore) {
                    if (source.length() !in 1..48L * 1024 * 1024) throw IOException()
                    val bitmap = ImageDecoder.decodeBitmap(ImageDecoder.createSource(source)) { decoder, info, _ ->
                        val edge = maxOf(info.size.width,info.size.height)
                        if (edge > 32768) throw IOException()
                        if (edge > 4096) decoder.setTargetSize(
                            (info.size.width * 4096 / edge).coerceAtLeast(1),
                            (info.size.height * 4096 / edge).coerceAtLeast(1))
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                    try {
                        target.outputStream().use {
                            if (!bitmap.compress(Bitmap.CompressFormat.JPEG,94,it)) throw IOException()
                        }
                    } finally { bitmap.recycle() }
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(target.path,opts)?.asImageBitmap() ?: throw IOException()
            } catch (_: IOException) {
                throw LinkException(tr("Couldn’t read this photo. Try another shot."))
            } finally { source.delete() }
        }
        if (target != jpeg) {
            target.delete()
            throw LinkException(tr("Camera request changed."))
        }
        saved["camera.ready"] = true
        return PhotoPreview(folder,image)
    }

    fun clear() {
        if (nonce == null) return
        original.delete()
        jpeg.delete()
        for (key in listOf("peer","id","folder","nonce","ready")) saved.remove<Any>("camera.$key")
    }
}
