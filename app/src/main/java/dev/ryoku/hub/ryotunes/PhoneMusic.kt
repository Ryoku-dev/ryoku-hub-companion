package dev.ryoku.hub.ryotunes

import dev.ryoku.hub.tr
import android.Manifest
import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import java.security.KeyStore
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.runtime.*
import dev.ryoku.hub.ryotunes.library.RyoCollection
import dev.ryoku.hub.ryotunes.library.canReadMusic
import dev.ryoku.hub.ryotunes.playback.RyoPlayer
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine

class HubApp : Application() {
    override fun onCreate() {
        super.onCreate()
        dev.ryoku.hub.loadTranslations(resources)
        scope.launch(Dispatchers.IO) { dropGoogleAccess() }
        // A message that waits goes out while the app sits closed. The booking follows the outbox, and the
        // saved queue is read once before it is watched, because the app's copy is empty until something
        // opens it: judged on that empty start the phone would say it owes nothing and take down a notice
        // that is still true. A word the computer refused or never answered is worth saying out loud
        // whenever it lands, which includes a run that happened with the app closed.
        scope.launch(Dispatchers.IO) {
            val alerts = dev.ryoku.hub.HubAlerts(this@HubApp)
            ryoni.wake()
            // Kept shares are owed like any message, so they book the same wake.
            ryoni.jobs.combine(ryoni.shares) { own, shared -> own to shared }.collect { (own, shared) ->
                dev.ryoku.hub.ryoni.RyoniWake.update(this@HubApp, own + shared)
                alerts.unsent(own)
            }
        }
    }
    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (dev.ryoku.hub.loadTranslations(resources,newConfig)) dev.ryoku.hub.ryotunes.widget.RyoWidget.redraw(this)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val ryoni by lazy { dev.ryoku.hub.ryoni.ryoniDesk(this,dev.ryoku.hub.link.LinkClient(this)) }
    internal val collection by lazy { RyoCollection(this,scope) }
    internal val player by lazy { RyoPlayer(this,scope,collection::played) }

    // The old RyoTunes sign-in left a Google refresh token and the key that sealed it.
    private fun dropGoogleAccess() {
        val stored = getSharedPreferences("youtube-access",0)
        val keys = legacyGoogleKeys(stored.all.keys)
        if (keys.isEmpty()) return
        stored.edit().apply { keys.forEach { remove(it) } }.apply()
        runCatching {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias("dev.ryoku.hub.youtube")) store.deleteEntry("dev.ryoku.hub.youtube")
        }
    }
}

internal fun legacyGoogleKeys(stored: Set<String>) = listOf("linked","refresh").filter { it in stored }

internal class PhoneMusic(
    private val activity: ComponentActivity,
    private val hub: dev.ryoku.hub.HubModel,
    private val app: HubApp = activity.application as HubApp
) : RyoSession, RyoControls by app.player {
    private val catalog = app.collection
    private val youtubeMusic = dev.ryoku.hub.ryotunes.youtube.YouTubeMusic()
    private val prefs = app.getSharedPreferences("ryotunes-access",0)
    private val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    override val playback = app.player.state
    override val levels = app.player.levels
    override val library = catalog.state
    override val sheets = RyoSheets()
    override val desktopLibrary = DesktopMusic(hub,app,sheets,::connectDevices)
    override var access by mutableStateOf(app.canReadMusic())
        private set

    private val request = activity.registerForActivityResult(RequestPermission()) { granted ->
        prefs.edit().putBoolean("denied",!granted).apply()
        if (!granted) sheets.message = tr("You can still pick individual songs.")
        refresh()
    }
    private val audio = activity.registerForActivityResult(OpenMultipleDocuments()) {
        if (it.isNotEmpty()) catalog.importFiles(it)
    }
    init { app.player.connect() }

    fun visible(active: Boolean) = catalog.visible(active)

    override fun loadLibrary() {
        access = activity.canReadMusic()
        catalog.refresh(force = false)
    }

    override fun refresh() {
        access = activity.canReadMusic()
        catalog.refresh()
    }

    override fun allowMusic() = launch {
        if (!access && prefs.getBoolean("denied",false) && !activity.shouldShowRequestPermissionRationale(permission)) {
            activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package",activity.packageName,null)))
        } else request.launch(permission)
    }

    private inline fun launch(block: () -> Unit) {
        try { block() }
        catch (_: ActivityNotFoundException) { sheets.message = tr("No app is available for this action.") }
        catch (_: SecurityException) { sheets.message = tr("Android blocked access. Check permissions in Settings.") }
    }

    override fun chooseOutput() = launch {
        val opened = Build.VERSION.SDK_INT >= 34 && runCatching {
            android.media.MediaRouter2.getInstance(activity).showSystemOutputSwitcher()
        }.getOrDefault(false)
        if (!opened) activity.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
    }

    override fun share(track: RyoTrack) = launch { activity.shareMusic(track) }
    override fun shareList(name: String, tracks: List<RyoTrack>) = launch { activity.shareMusicList(name,tracks) }
    override fun sendToDesktop(track: RyoTrack) {
        sheets.reset()
        if (hub.state.desktop?.locked == true) { sheets.message = tr("Unlock the computer for handoff."); return }
        if (track.canContinue) desktopLibrary.resume(track)
        else if (!track.online) hub.offer(listOf(Uri.parse(track.uri)),null,external = false,song = track)
    }

    private val treePicker = activity.registerForActivityResult(OpenDocumentTree()) { it?.let(catalog::watchFolder) }
    private val listPicker = activity.registerForActivityResult(OpenDocument()) { it?.let(catalog::importPlaylist) }
    private var exporting: List<RyoTrack>? = null
    private val saveList = activity.registerForActivityResult(CreateDocument("audio/x-mpegurl")) { uri ->
        val rows = exporting
        exporting = null
        if (uri != null && rows != null) catalog.exportPlaylist(uri,rows)
        else if (uri != null) sheets.message = tr("Choose the playlist again.")
    }
    override fun pickFolder() = launch { treePicker.launch(null) }
    override fun pickPlaylist() = launch { listPicker.launch(arrayOf("*/*")) }
    override fun excludeFolder(path: String?) = catalog.excludeFolder(path)
    override fun forgetFolder(uri: String) = catalog.forgetFolder(uri)
    override fun exportPlaylist(tracks: List<RyoTrack>) {
        if (tracks.isEmpty() || tracks.any { it.online }) { sheets.message = tr("Select a local playlist."); return }
        exporting = tracks.toList()
        launch { saveList.launch("playlist.m3u8") }
    }

    override fun pickMusic() = launch { audio.launch(arrayOf("audio/*")) }
    override fun download(track: RyoTrack) = catalog.downloadAll(listOf(track))
    override fun downloadAll(tracks: List<RyoTrack>) = catalog.downloadAll(tracks)
    override fun cancelDownload(track: RyoTrack) = catalog.cancelDownload(track)
    override fun removeDownload(track: RyoTrack) = catalog.removeDownload(track)
    override suspend fun findAlbums() = catalog.findAlbums()
    override fun playlistId(url: String) = dev.ryoku.hub.ryotunes.youtube.playlistId(url)
    override suspend fun youtubeCollection(id: String) = youtubeMusic.collection(id)
    @Composable override fun Video(player: RyoPlayback, modifier: androidx.compose.ui.Modifier, onClose: () -> Unit) =
        dev.ryoku.hub.ryotunes.youtube.YouTubeVideo(this,app.player,player,modifier,onClose)
    override fun cachedYouTube(section: YouTubeSection, value: String) = youtubeMusic.cached(section,value)
    override suspend fun youtube(section: YouTubeSection, value: String) = youtubeMusic.load(section,value)
    override fun openYouTube(track: RyoTrack) = launch {
        track.youtubeUrl?.let { activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(it))) }
    }

    override suspend fun browse(source: RyoSource, query: String, genre: String?) = discover(source,query,genre)
    override suspend fun artwork(track: RyoTrack, size: Int) = catalog.artwork(track,size)
    override suspend fun lyrics(track: RyoTrack) = catalog.lyrics(track)
    override fun dismissError() { catalog.clearError() }
    override fun like(track: RyoTrack) { catalog.like(track) }
    override fun create(name: String, tracks: List<RyoTrack>) { catalog.create(name,tracks) }
    override fun rename(id: String, name: String) { catalog.rename(id,name) }
    override fun delete(id: String) { catalog.delete(id) }
    override fun add(id: String, tracks: List<RyoTrack>) { catalog.add(id,tracks) }
    override fun remove(id: String, trackId: String) { catalog.remove(id,trackId) }
}
