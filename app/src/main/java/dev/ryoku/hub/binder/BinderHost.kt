package dev.ryoku.hub.binder

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import android.Manifest
import android.content.pm.PackageManager
import android.graphics.drawable.AnimatedImageDrawable
import android.widget.ImageView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*

@Composable
internal fun BinderHost(link: LinkClient, peer: Peer, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val client = remember { BinderClient(link,peer) }
    var view by remember { mutableStateOf(BinderView()) }
    var own by remember { mutableStateOf<CardImage?>(null) }
    var motion by remember { mutableStateOf<CardMotion?>(null) }
    var pending by remember { mutableStateOf<CardImage?>(null) }
    var task by remember { mutableStateOf<Job?>(null) }
    var from by remember { mutableStateOf(BinderTab.Card) }

    fun cancel() {
        task?.cancel()
        task = null
        view = view.copy(busy = null,error = null,message = null)
    }
    fun work(label: String,block: suspend () -> Unit) {
        cancel()
        view = view.copy(busy = label)
        task = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ensureActive()
                view = view.copy(error = (e as? LinkException)?.message ?: tr("Can’t open this image. Try another file."))
            } finally {
                if (isActive) view = view.copy(busy = null)
            }
        }
    }
    fun mine(refresh: Boolean = false) {
        cancel()
        if (refresh) { own = null; motion = null }
        view = BinderView(cards = view.cards,image = own?.image)
        if (own == null) work(tr("Drawing your card…")) {
            own = client.still()
            view = view.copy(image = own?.image)
        }
    }
    fun collection(refresh: Boolean = false) {
        cancel()
        if (refresh) client.clearPreviews()
        view = BinderView(tab = BinderTab.Friends,cards = if (refresh) null else view.cards)
        if (view.cards == null) work(tr("Opening Binder…")) {
            view = view.copy(cards = client.list())
        }
    }
    fun detail(card: BinderEntry) {
        view = BinderView(tab = BinderTab.Detail,cards = view.cards,selected = card)
        work(tr("Opening card…")) { view = view.copy(image = client.still(card.id).image) }
    }
    fun close() {
        val previous = view.tab
        cancel()
        pending = null
        when (previous) {
            BinderTab.Review, BinderTab.Scan -> if (from == BinderTab.Friends) collection() else mine()
            BinderTab.Detail -> collection()
            else -> back()
        }
    }
    fun scanner() {
        cancel()
        pending = null
        view = BinderView(tab = BinderTab.Scan,cards = view.cards)
    }
    fun review(picked: Boolean = false, load: suspend () -> CardImage) {
        work(tr("Preparing picture…")) {
            val photo = load()
            pending = photo
            view = BinderView(tab = BinderTab.Review,cards = view.cards,image = photo.image,picked = picked)
        }
    }
    val permission = rememberLauncherForActivityResult(RequestPermission()) { granted ->
        if (granted) scanner() else view = view.copy(error = tr("Allow camera access to scan, or choose Open image in Collection."))
    }
    val pick = rememberLauncherForActivityResult(OpenDocument()) { uri ->
        if (uri != null) review(picked = true) { context.openCard(uri) }
    }
    fun action(event: BinderEvent) {
        when (event) {
            BinderEvent.Back -> close()
            BinderEvent.Mine -> if (view.tab != BinderTab.Card) mine()
            BinderEvent.Friends -> if (view.tab != BinderTab.Friends) collection(true)
            BinderEvent.Reload -> when (view.tab) {
                BinderTab.Friends -> collection(true)
                BinderTab.Detail -> view.selected?.let(::detail)
                else -> mine(true)
            }
            BinderEvent.Scan -> {
                if (view.tab != BinderTab.Review) from = view.tab
                if (context.checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) scanner()
                else permission.launch(Manifest.permission.CAMERA)
            }
            BinderEvent.Pick -> {
                if (view.tab == BinderTab.Friends) from = BinderTab.Friends
                pick.launch(arrayOf("image/*"))
            }
            BinderEvent.Add -> {
                val photo = pending ?: return
                work(tr("Reading card…")) {
                    val card = client.collect(photo.bytes)
                    pending = null
                    val cards = try { client.list() } catch (_: LinkException) { view.cards.orEmpty() }
                    view = BinderView(tab = BinderTab.Friends,cards = listOf(card) + cards.filterNot { it.id == card.id },
                        message = trf("%s is in your Binder",card.name))
                }
            }
            BinderEvent.Motion -> {
                if (motion != null) view = view.copy(moving = !view.moving,error = null)
                else work(tr("Making animation…")) {
                    motion = client.animation()
                    view = view.copy(moving = true)
                }
            }
            BinderEvent.Share -> {
                val data = (if (view.moving) motion?.bytes else own?.bytes) ?: return
                work(tr("Preparing share…")) { context.shareCard(data,view.moving) }
            }
        }
    }
    LaunchedEffect(Unit) { mine() }
    BackHandler { close() }
    BinderAlbum(view,::action,::detail,
        preview = { id -> try { client.preview(id) } catch (_: LinkException) { null } },
        camera = { modifier ->
            CardCamera(modifier,{ bitmap -> review { withContext(Dispatchers.Default) { cameraCard(bitmap) } } },
                { message -> close(); view = view.copy(error = message) })
        },
        animation = { modifier -> motion?.let { MovingCard(it.drawable,modifier) } })
}

@Composable
private fun MovingCard(gif: AnimatedImageDrawable, modifier: Modifier) {
    val owner = LocalLifecycleOwner.current
    AndroidView({ context -> ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        setImageDrawable(gif)
    } },modifier)
    LaunchedEffect(owner,gif) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            gif.start()
            try { awaitCancellation() } finally { gif.stop() }
        }
    }
}
