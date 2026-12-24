package dev.ryoku.hub.binder

import dev.ryoku.hub.tr
import android.graphics.Bitmap
import android.graphics.Matrix
import android.util.Size
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.camera.view.TapToFocusInfo
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.Observer
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ryoku.hub.ui.CardViewfinder
import kotlinx.coroutines.*

@Composable
internal fun CardCamera(modifier: Modifier, onCapture: (Bitmap) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val captured by rememberUpdatedState(onCapture)
    val error by rememberUpdatedState(onError)
    val camera = remember(context,owner,LocalConfiguration.current.orientation) {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            isAutoRotationEnabled = false
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY
            imageCaptureResolutionSelector = ResolutionSelector.Builder().setResolutionStrategy(
                ResolutionStrategy(Size(3072,2304),ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER)
            ).build()
        }
    }
    val view = remember(camera) {
        PreviewView(context).apply { implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
    }
    var ready by remember(camera) { mutableStateOf(false) }
    var taking by remember { mutableStateOf(false) }
    var focus by remember(camera) { mutableStateOf<Offset?>(null) }
    val unavailable = tr("Camera unavailable. Open a card image instead.")
    DisposableEffect(camera,view) {
        val stream = Observer<PreviewView.StreamState> { ready = it == PreviewView.StreamState.STREAMING }
        val point = Observer<TapToFocusInfo> {
            if (it.focusState == CameraController.TAP_TO_FOCUS_STARTED)
                focus = it.tapPoint?.let { p -> Offset(p.x,p.y) }
        }
        try {
            view.previewStreamState.observe(owner,stream)
            camera.tapToFocusInfoState.observe(owner,point)
            view.controller = camera
            camera.bindToLifecycle(owner)
        } catch (_: RuntimeException) {
            error(unavailable)
        }
        onDispose {
            view.previewStreamState.removeObserver(stream)
            camera.tapToFocusInfoState.removeObserver(point)
            view.controller = null
            camera.unbind()
        }
    }
    LaunchedEffect(ready,camera) {
        if (!ready) owner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            delay(8000)
            if (!ready) error(unavailable)
        }
    }
    CardViewfinder(modifier,ready,taking,focus,capture = {
        taking = true
        fun finish(bitmap: Bitmap?) {
            scope.launch {
                taking = false
                if (bitmap != null) captured(bitmap) else error(tr("Couldn’t take the photo. Try again."))
            }
        }
        try {
            camera.takePicture(Dispatchers.Default.asExecutor(),object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    finish(try { image.use { it.cardBitmap() } } catch (_: RuntimeException) { null })
                }
                override fun onError(exception: ImageCaptureException) = finish(null)
            })
        } catch (_: IllegalStateException) { finish(null) }
    }) { AndroidView({ view },it) }
}

private fun ImageProxy.cardBitmap(): Bitmap {
    val area = cropRect
    val source = toBitmap()
    val transform = Matrix().apply { setRotate(imageInfo.rotationDegrees.toFloat()) }
    val card = Bitmap.createBitmap(source,area.left,area.top,area.width(),area.height(),transform,false)
    if (source !== card) source.recycle()
    return card
}
