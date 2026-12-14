package dev.ryoku.hub

import android.Manifest
import android.content.Intent
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.core.content.IntentCompat
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import dev.ryoku.hub.ui.*
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission

class MainActivity : ComponentActivity() {
    private val model by viewModels<HubModel>()
    private val camera = registerForActivityResult(RequestPermission()) { model.cameraAllowed(it) }
    private val image = registerForActivityResult(OpenDocument()) { uri ->
        if (uri != null) model.decodeCode(uri)
    }
    private val files = registerForActivityResult(OpenMultipleDocuments()) { selection ->
        if (selection.isNotEmpty()) model.send(selection)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val actions = object : Actions, HubActions by model {
            override fun openFile(uri: String) {
                val file = Uri.parse(uri)
                try {
                    startActivity(Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(file, contentResolver.getType(file))
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    })
                } catch (_: ActivityNotFoundException) {
                    model.noViewer()
                } catch (_: SecurityException) {
                    model.noViewer()
                }
            }
            override fun scan() = camera.launch(Manifest.permission.CAMERA)
            override fun chooseCode() = image.launch(arrayOf("image/*"))
            override fun pickFiles() = files.launch(arrayOf("*/*"))
        }
        if (savedInstanceState == null) readShare(intent)
        setContent {
            val state = model.state
            BackHandler(state.page != Page.Home && state.page != Page.Welcome) { model.back() }
            SideEffect {
                WindowCompat.getInsetsController(window,window.decorView).apply {
                    isAppearanceLightStatusBars = !state.night && state.page != Page.Home
                    isAppearanceLightNavigationBars = !state.night
                }
            }
            Hub(state, actions) { Camera(it, model::scanned) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        readShare(intent)
    }

    private fun readShare(intent: Intent) {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val items = if (intent.action == Intent.ACTION_SEND_MULTIPLE)
            IntentCompat.getParcelableArrayListExtra(intent,Intent.EXTRA_STREAM,Uri::class.java).orEmpty().filterIsInstance<Uri>()
        else listOfNotNull(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java))
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        model.offer(items,text)
    }

    override fun onStart() {
        super.onStart()
        model.visible(true)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        model.focus(hasFocus)
    }

    override fun onStop() {
        model.visible(false)
        super.onStop()
    }
}
