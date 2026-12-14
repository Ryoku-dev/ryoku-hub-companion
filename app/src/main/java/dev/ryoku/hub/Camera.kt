package dev.ryoku.hub

import androidx.activity.ComponentActivity
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.*

@Composable
internal fun ComponentActivity.Camera(modifier: Modifier, result: (String?) -> Unit) {
    val onResult by rememberUpdatedState(result)
    val view = remember {
        BarcodeView(this).apply {
            setUseTextureView(true)
            setMarginFraction(.03)
            decoderFactory = DefaultDecoderFactory(listOf(BarcodeFormat.QR_CODE))
            addStateListener(object : CameraPreview.StateListener {
                override fun cameraError(error: Exception) = onResult(null)
                override fun previewStarted() = Unit
                override fun previewStopped() = Unit
                override fun previewSized() = Unit
                override fun cameraClosed() = Unit
            })
        }
    }
    AndroidView({ view }, modifier)
    DisposableEffect(view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    view.decodeSingle { onResult(it.text) }
                    view.resume()
                }
                Lifecycle.Event.ON_PAUSE -> view.pause()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            view.stopDecoding()
            view.pause()
        }
    }
}
