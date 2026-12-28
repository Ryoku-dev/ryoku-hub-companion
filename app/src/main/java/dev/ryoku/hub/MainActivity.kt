package dev.ryoku.hub

import android.Manifest
import android.content.Intent
import android.content.ActivityNotFoundException
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult
import android.os.Bundle
import android.os.Build
import android.app.NotificationManager
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts.TakePicture
import dev.ryoku.hub.enhanced.EnhancedClipboard
import androidx.activity.*
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.core.content.IntentCompat
import androidx.compose.runtime.*
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import dev.ryoku.hub.ui.*
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission

class MainActivity : ComponentActivity() {
    private val model by viewModels<HubModel>()
    private lateinit var music: dev.ryoku.hub.ryotunes.PhoneMusic
    private val camera = registerForActivityResult(RequestPermission()) { model.cameraAllowed(it) }
    private val notify = registerForActivityResult(RequestPermission()) { model.connectionAllowed(it) }
    private val take = registerForActivityResult(TakePicture()) { model.cameraResult(it) }
    private val photoPermission = registerForActivityResult(RequestPermission()) { granted ->
        if (granted) openCamera() else model.cameraError(tr("Camera access is off. You can decline the request."))
    }
    private val image = registerForActivityResult(OpenDocument()) { uri ->
        if (uri != null) model.decodeCode(uri)
    }
    private val files = registerForActivityResult(OpenMultipleDocuments()) { selection ->
        if (selection.isNotEmpty()) model.offer(selection,null,external = false)
    }

    private val installPermission = registerForActivityResult(StartActivityForResult()) {
        if (packageManager.canRequestPackageInstalls() && model.state.page == Page.About) launchInstaller()
    }

    private var pendingDownload: Exchange? = null
    private val downloadPermission = registerForActivityResult(StartActivityForResult()) {
        val file = pendingDownload
        pendingDownload = null
        if (file != null && packageManager.canRequestPackageInstalls()) installDownload(file)
    }

    private fun installDownload(file: Exchange) {
        val state = model.state
        if (file !in state.recent || !Transfers.installable(file) || state.share != null ||
            !(state.page == Page.Files || state.page == Page.Kit && state.kit.tab == KitTab.Downloads)) return
        if (packageManager.canRequestPackageInstalls()) {
            launch(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(file.uri),"application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } else try {
            pendingDownload = file
            downloadPermission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")))
        } catch (_: ActivityNotFoundException) { model.systemUnavailable() }
          catch (_: SecurityException) { model.systemUnavailable() }
    }

    private fun launch(intent: Intent) {
        try { startActivity(intent) }
        catch (_: ActivityNotFoundException) { model.systemUnavailable() }
        catch (_: SecurityException) { model.systemUnavailable() }
    }

    private fun launchInstaller() {
        val apk = model.updater.installerFile() ?: return model.systemUnavailable()
        val content = FileProvider.getUriForFile(this,"$packageName.photos",apk)
        launch(Intent(Intent.ACTION_VIEW).setDataAndType(content,"application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
    }

    private fun openCamera() {
        val uri = model.newPhoto() ?: return
        try {
            take.launch(uri)
        } catch (_: ActivityNotFoundException) {
            model.cameraError(tr("Install a camera app to take a photo."))
        } catch (_: SecurityException) {
            model.cameraError(tr("Camera access was denied."))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadTranslations(resources)
        enableEdgeToEdge()
        // The floating nav bar draws the page colour under 3-button navigation; no grey scrim strip.
        window.isNavigationBarContrastEnforced = false
        music = dev.ryoku.hub.ryotunes.PhoneMusic(this,model)
        val actions = object : Actions, HubActions by model {
            override val desk = dev.ryoku.hub.desk.AndroidDesk(this@MainActivity,model)
            override val tunes: RyoSession get() = music
            override fun openSharedMusic() {
                val link = model.takeSharedMusic() ?: return
                music.sheets.reset()
                music.sheets.sharedLink = link
                setIntent(Intent(this@MainActivity,MainActivity::class.java))
            }
            @Composable
            override fun Ryoni() {
                val peer = model.peer ?: return
                // Not keyed by the Hub page's computer: Ryoni lists them all, and an open chat stays open.
                val memory = model.conversations
                val named = model.threadTarget
                if (named != null) {
                    memory.noticed(model.noticeComputer, named)
                    model.threadTarget = null
                }
                // Started, not only drawn: back from the background the open thread is on the screen again.
                LifecycleStartEffect(memory.threadId.value) {
                    HubAlerts.showing = memory.threadId.value
                    onStopOrDispose { HubAlerts.showing = null }
                }
                // A pairing made or removed shows in the state, so the page is built again with it.
                val paired = model.state.computers.mapNotNull { c -> model.peers.firstOrNull { it.id == c.id } }
                key(memory.page.intValue) {
                    dev.ryoku.hub.ryoni.WorkspaceHost(dev.ryoku.hub.ryoni.ryoniDesk(this@MainActivity,model.client),
                        model.client,paired.ifEmpty { listOf(peer) },peer.id,model.state.desktop,this,memory,
                        model.reviewTarget!=null,{ model.reviewTarget=null },
                        model.noticeComputer) { model.noticeComputer="" }
                }
            }

            @Composable
            override fun PhoneMirror(desktop: Desktop, compact: Boolean) {
                val peer = model.peer ?: return
                key(peer.id) { dev.ryoku.hub.stream.PhoneMirrorHost(model.client,peer,desktop,this,compact) }
            }

            @Composable
            override fun Binder(back: () -> Unit) {
                val peer = model.peer ?: return
                key(peer.id) { dev.ryoku.hub.binder.BinderHost(model.client,peer,back) }
            }

            @Composable
            override fun Video(quality: String, modifier: androidx.compose.ui.Modifier,
                               size: (Int,Int) -> Unit, frame: () -> Unit, error: (String) -> Unit) {
                val peer = model.peer ?: return
                dev.ryoku.hub.stream.DesktopVideo(model.client,peer,quality,modifier,size,frame,error)
            }

            override fun clock(): String = android.text.format.DateFormat.getTimeFormat(this@MainActivity).format(java.util.Date())
            override fun openTailscale() = launch(packageManager.getLaunchIntentForPackage("com.tailscale.ipn")
                ?: Intent(Intent.ACTION_VIEW,Uri.parse("https://play.google.com/store/apps/details?id=com.tailscale.ipn")))

            override fun animationSettings() = launch(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            override fun wirelessSettings() = launch(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))

            override fun installUpdate() {
                if (packageManager.canRequestPackageInstalls()) launchInstaller()
                else try {
                    installPermission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:$packageName")))
                } catch (_: ActivityNotFoundException) { model.systemUnavailable() }
                  catch (_: SecurityException) { model.systemUnavailable() }
            }

            override fun openFile(uri: String) {
                val apk = model.state.recent.firstOrNull { it.uri == uri && Transfers.installable(it) }
                if (apk != null) return installDownload(apk)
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
            override fun takePhoto() {
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera()
                else photoPermission.launch(Manifest.permission.CAMERA)
            }

            override fun connection(enable: Boolean) {
                if (!enable) StayConnected.stop(this@MainActivity)
                else if (Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                    notify.launch(Manifest.permission.POST_NOTIFICATIONS)
                else model.connectionAllowed(getSystemService(NotificationManager::class.java).areNotificationsEnabled())
            }

            override fun enhanced(enable: Boolean) = model.startSession(enable)

            override fun openShizuku() = launch(packageManager.getLaunchIntentForPackage(EnhancedClipboard.MANAGER)
                ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))

            override fun scan() = camera.launch(Manifest.permission.CAMERA)
            override fun chooseCode() = image.launch(arrayOf("image/*"))
            override fun pickFiles() = files.launch(arrayOf("*/*"))
        }
        if (savedInstanceState == null) readShare(intent)
        setContent {
            LaunchedEffect(model) {
                for (id in model.connectionRequest) {
                    if (model.peer?.id == id) actions.connection(true)
                }
            }
            LaunchedEffect(model) {
                for (file in model.installDownload) installDownload(file)
            }
            LaunchedEffect(model) {
                for (message in model.shareResult) {
                    if (intent.action in setOf(Intent.ACTION_SEND,Intent.ACTION_SEND_MULTIPLE,Intent.ACTION_PROCESS_TEXT)) {
                        if (message != null) android.widget.Toast.makeText(this@MainActivity,message,android.widget.Toast.LENGTH_SHORT).show()
                        if (intent.action == Intent.ACTION_PROCESS_TEXT || !isTaskRoot) finish()
                        else moveTaskToBack(true)
                        setIntent(Intent(this@MainActivity,MainActivity::class.java))
                    }
                }
            }
            val state = model.state
            BackHandler(state.page != Page.Home && state.page != Page.Welcome &&
                !(state.page == Page.RyoTunes && state.selected == null)) { model.back() }
            val viewer = state.page == Page.Viewer
            val awake = state.page == Page.Desk && state.desktop != null
            DisposableEffect(awake,viewer) {
                val view = window.decorView
                val bars = androidx.core.view.WindowInsetsCompat.Type.systemBars()
                val controller = WindowCompat.getInsetsController(window,view)
                val behavior = controller.systemBarsBehavior
                view.keepScreenOn = awake
                if (viewer) {
                    controller.systemBarsBehavior = androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    controller.hide(bars)
                    if (!BuildConfig.DEBUG) window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                }
                onDispose {
                    view.keepScreenOn = false
                    if (viewer) {
                        controller.systemBarsBehavior = behavior
                        controller.show(bars)
                        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
                    }
                }
            }
            SideEffect {
                WindowCompat.getInsetsController(window,window.decorView).apply {
                    isAppearanceLightStatusBars = !state.night && state.page != Page.Home && state.page != Page.Desk
                    isAppearanceLightNavigationBars = !state.night && state.page != Page.Desk
                }
            }
            Hub(state, actions) { Camera(it, model::scanned) }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action != Intent.ACTION_MAIN && intent.action != "dev.ryoku.hub.RYOTUNES") music.sheets.reset()
        readShare(intent)
    }

    private fun readShare(intent: Intent) {
        val target = intent.getStringExtra(Intent.EXTRA_SHORTCUT_ID)
        if (staleShare(intent.action,intent.flags)) return setIntent(Intent(this,MainActivity::class.java))
        when (intent.action) {
            "dev.ryoku.hub.LIBRARY" -> return model.navigate(Page.RyoTunes)
            "dev.ryoku.hub.RYOTUNES" -> {
                model.navigate(Page.RyoTunes)
                music.showPlayer()
                return
            }
            HubAlerts.SHOW_REVIEWS -> return model.showReviews(target)
            HubAlerts.SHOW_THREAD -> return model.openThread(target, intent.getStringExtra(HubAlerts.THREAD))
            HubAlerts.SHOW_CAMERA -> return model.navigate(Page.Home)
            HubAlerts.SHOW_FILES -> return model.navigate(Page.Files)
            Intent.ACTION_VIEW -> return model.navigate(Page.Home,target)
            Intent.ACTION_PROCESS_TEXT -> return model.offer(emptyList(),
                intent.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString())
            Intent.ACTION_SEND, Intent.ACTION_SEND_MULTIPLE -> if (target != null) model.navigate(Page.Home,target)
            else -> return
        }
        val items = if (intent.action == Intent.ACTION_SEND_MULTIPLE)
            IntentCompat.getParcelableArrayListExtra(intent,Intent.EXTRA_STREAM,Uri::class.java).orEmpty().filterIsInstance<Uri>()
        else listOfNotNull(IntentCompat.getParcelableExtra(intent,Intent.EXTRA_STREAM,Uri::class.java))
        val text = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()
        model.offer(items,text)
    }

    override fun onStart() {
        super.onStart()
        model.visible(true)
        music.visible(true)
        if (model.state.page == Page.RyoTunes) music.refresh()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        model.focus(hasFocus)
    }

    override fun onDestroy() {
        if (isFinishing) (application as dev.ryoku.hub.ryotunes.HubApp).player.release()
        super.onDestroy()
    }

    override fun onStop() {
        music.visible(false)
        model.visible(false)
        super.onStop()
    }
}
