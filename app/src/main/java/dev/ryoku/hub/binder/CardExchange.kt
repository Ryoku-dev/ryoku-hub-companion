package dev.ryoku.hub.binder

import dev.ryoku.hub.tr
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.core.content.FileProvider
import dev.ryoku.hub.link.LinkException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest

internal suspend fun Context.openCard(uri: Uri): CardImage = withContext(Dispatchers.IO) {
    val raw = contentResolver.openInputStream(uri)?.use { it.cardBytes() } ?: throw LinkException(tr("Can’t open this image."))
    val type = java.net.URLConnection.guessContentTypeFromStream(raw.inputStream())
    if (type == "image/png" || type == "image/gif")
        return@withContext CardImage(raw,picture(raw,1800))
    val image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(ByteBuffer.wrap(raw))) { decoder,info,_ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val (w,h) = info.size.run { width to height }
        val edge = maxOf(w,h)
        if (edge > 2400) decoder.setTargetSize((w*2400L/edge).toInt().coerceAtLeast(1),(h*2400L/edge).toInt().coerceAtLeast(1))
    }
    cameraCard(image)
}

internal suspend fun Context.shareCard(bytes: ByteArray, animated: Boolean) {
    val uri = withContext(Dispatchers.IO) {
        val dir = File(cacheDir,"shared-cards")
        dir.mkdirs()
        dir.listFiles()?.filter { it.lastModified() < System.currentTimeMillis() - 86_400_000 }?.forEach { it.delete() }
        val extension = if (animated) "gif" else "png"
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).take(12).joinToString("") { "%02x".format(it) }
        val file = File(dir,"Ryoku-$digest.$extension")
        if (!file.exists() || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
        else file.setLastModified(System.currentTimeMillis())
        FileProvider.getUriForFile(this@shareCard,"$packageName.photos",file)
    }
    val share = Intent(Intent.ACTION_SEND).apply {
        type = if (animated) "image/gif" else "image/png"
        putExtra(Intent.EXTRA_STREAM,uri)
        clipData = ClipData.newRawUri("Ryoku card",uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    startActivity(Intent.createChooser(share,tr("Share your card")))
}
