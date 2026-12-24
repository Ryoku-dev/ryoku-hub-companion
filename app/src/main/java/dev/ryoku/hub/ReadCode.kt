package dev.ryoku.hub

import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import dev.ryoku.hub.link.LinkException
import kotlinx.coroutines.*

internal suspend fun readCode(context: Context, uri: Uri): String = withContext(Dispatchers.IO) {
    try {
        require(uri.scheme == "content")
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = maxOf(info.size.width, info.size.height)
            decoder.setTargetSampleSize((longest / 1200).coerceAtLeast(1))
        }
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels,0,bitmap.width,0,0,bitmap.width,bitmap.height)
        val luminance = RGBLuminanceSource(bitmap.width,bitmap.height,pixels)
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(luminance))).text
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        throw LinkException(tr("Couldn’t read that code. Choose a clear image of the entire QR code."))
    }
}
