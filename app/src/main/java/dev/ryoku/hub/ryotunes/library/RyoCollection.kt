package dev.ryoku.hub.ryotunes.library

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.ryoku.hub.ui.RyoLibrary
import dev.ryoku.hub.ui.RyoLine
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.desktopCopyId
import dev.ryoku.hub.ui.youtubeId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal class RyoCollection(context: Context, scope: CoroutineScope) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val artwork = AlbumArt(app)
    private val serial = Dispatchers.IO.limitedParallelism(1)
    private val worker = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) + serial)
    private val downloads by lazy { SongDownloads(app) }
    private val prefs by lazy { app.getSharedPreferences("ryotunes.library", Context.MODE_PRIVATE) }
    private val current = MutableStateFlow(RyoLibrary())
    val state = current.asStateFlow()
    private var saved: LibraryRecords? = null
    private val records get() = saved ?: LibraryRecords.decode(prefs.getString("records", null)).also { saved = it }
    private val originals by lazy { Originals(app) }
    private var poll: Job? = null
    private var visible = false
    private var device = emptyList<RyoTrack>()
    private var local = emptyList<RyoTrack>()
    private val documents = mutableMapOf<Uri, RyoTrack>()
    private var observing = false
    private var pending: Job? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            pending?.cancel()
            pending = worker.launch {
                delay(500)
                artwork.clear()
                refresh()
            }
        }
    }

    @Synchronized
    private fun watchMusic(enable: Boolean) {
        if (observing == enable) return
        if (enable) {
            if (!worker.isActive) return
            resolver.registerContentObserver(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, true, observer)
        } else {
            resolver.unregisterContentObserver(observer)
            artwork.clear()
        }
        observing = enable
    }

    private var scannedWithAccess: Boolean? = null

    fun refresh(force: Boolean = true) {
        worker.launch {
            val allowed = app.canReadMusic()
            if (!force && scannedWithAccess == allowed) return@launch
            if (local.isEmpty()) current.update { it.copy(loading = true) }
            try {
                val scanned = try {
                    watchMusic(allowed)
                    if (allowed) app.deviceMusic() else emptyList()
                } catch (_: SecurityException) {
                    watchMusic(false)
                    emptyList()
                }
                val imported = readImports()
                device = if (imported.isEmpty()) scanned else (scanned + imported).distinctBy { it.id }
                updateDownloads()
                scannedWithAccess = allowed
            } catch (e: Exception) {
                ensureActive()
                scannedWithAccess = null
                failure("Couldn’t read your music. Check file access and try again.")
            }
        }
    }

    fun visible(active: Boolean) {
        worker.launch {
            visible = active
            if (!active) poll?.cancel()
            else {
                if (current.value.downloading.isNotEmpty() || downloads.count > 0) updateDownloads()
                if (downloads.count > 0) startDownloads()
            }
        }
    }

    fun downloadAll(tracks: List<RyoTrack>) {
        worker.launch {
            val existing = local.mapTo(current.value.downloading.keys.toMutableSet()) { it.id }
            val fresh = downloadSelection(tracks,existing)
            if (fresh.isEmpty()) return@launch
            try {
                downloads.enqueue(fresh)
                updateDownloads()
                if (downloads.count > 0) startDownloads()
                for (track in fresh) if (track.youtubeId == null) originals.start(track)
                updateDownloads()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failure("Couldn’t start the download. Check available storage.") }
        }
    }

    private fun startDownloads() {
        try { app.startForegroundService(Intent(app,MusicDownloadService::class.java)) }
        catch (_: RuntimeException) { failure("Reopen Hub to resume your downloads.") }
    }

    suspend fun processDownloads(notify: (String,Int) -> Unit) = withContext(serial) {
        while (isActive) {
            val track = downloads.first ?: break
            if (local.none { it.id == track.id }) {
                try {
                    notify(track.title,downloads.count)
                    downloads.save(track) { amount ->
                        current.update { state ->
                            if (track.id !in state.downloading) state
                            else state.copy(downloading = state.downloading + (track.id to amount))
                        }
                    }
                } catch (cancelled: CancellationException) { ensureActive() }
                catch (_: Exception) { failure("Couldn’t save ${track.title}. Check your connection or storage.") }
            }
            if (downloads.first === track) downloads.remove(track.id)
            updateDownloads()
        }
    }

    fun cancelDownload(track: RyoTrack) {
        worker.launch {
            try {
                if (track.youtubeId != null) downloads.remove(track.id) else originals.cancel(track)
                updateDownloads()
            }
            catch (_: Exception) { failure("Check the download in Android’s Downloads app.") }
        }
    }

    fun removeDownload(track: RyoTrack) {
        worker.launch {
            if (!track.downloaded || local.none { it.id == track.id && it.uri == track.uri }) return@launch
            try {
                when {
                    track.youtubeId != null -> downloads.files.remove(track)
                    track.desktopCopyId != null -> DesktopCopies(app).remove(track)
                    else -> originals.remove(track)
                }
                change(listOf(track)) { this }
                refresh()
            } catch (_: Exception) { failure("Couldn’t remove the download. Check Music/RyoTunes on this phone.") }
        }
    }

    suspend fun findAlbums() = withContext(serial) {
        var found = 0
        try {
            for (track in local) {
                if (!track.downloaded || track.youtubeId == null || track.album.isNotBlank()) continue
                val updated = downloads.credits(track)
                if (updated.album.isNotBlank() && downloads.files.updateCredits(updated)) found++
            }
        } finally {
            if (found > 0) updateDownloads()
        }
        found
    }

    private fun updateDownloads() {
        poll?.cancel()
        val copies = try { originals.read() } catch (_: Exception) {
            failure("Couldn’t check downloads.")
            Copies()
        }
        val desktop = try { DesktopCopies(app).read() } catch (_: SecurityException) { Copies() }
        val saved = try { downloads.files.read() } catch (_: SecurityException) { Copies() }
        val files = desktop.files + saved.files + copies.files
        val indexed = copies.mediaIds + desktop.mediaIds + saved.mediaIds
        local = if (files.isEmpty()) device else files + device.filterNot { it.id in indexed }
        val queued = downloads.tracks
        current.update { state ->
            val progress = queued.associate { it.id to (state.downloading[it.id] ?: -1) }
            records.publish(state.copy(downloading = copies.progress + progress, pending = copies.pending + queued),local)
        }
        if (copies.failed) failure("Couldn’t save the original. Check the connection and available storage.")
        if (visible && copies.progress.isNotEmpty()) poll = worker.launch {
            delay(1400)
            updateDownloads()
        }
    }

    private fun readImports(): List<RyoTrack> {
        val files = prefs.getStringSet("files", null).orEmpty()
        if (files.isEmpty()) return emptyList()
        val allowed = resolver.persistedUriPermissions.filter { it.isReadPermission && it.uri.toString() in files }
        documents.keys.retainAll(allowed.map { it.uri }.toSet())
        return allowed.mapNotNull { permission ->
            val uri = permission.uri
            try {
                val cached = documents[uri]
                if (cached == null) {
                    app.documentTrack(uri, permission.persistedTime / 1000L).also { documents[uri] = it }
                } else {
                    val columns = arrayOf(OpenableColumns.DISPLAY_NAME)
                    cached.takeIf { resolver.query(uri, columns, null, null, null)?.use { it.moveToFirst() } == true }
                }
            } catch (_: Exception) { null }
        }
    }

    fun importFiles(uris: List<Uri>) {
        worker.launch {
            current.update { it.copy(loading = true, error = null) }
            val files = prefs.getStringSet("files", null).orEmpty().toMutableSet()
            var failed = false
            for (uri in uris.distinct()) {
                ensureActive()
                try {
                    val track = app.documentTrack(uri, System.currentTimeMillis() / 1000L)
                    resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    documents[uri] = track
                    files.add(uri.toString())
                } catch (_: Exception) { failed = true }
            }
            prefs.edit().putStringSet("files", files).apply()
            if (failed) failure("Couldn’t add every song. Choose audio files you can keep on this phone.")
            refresh()
        }
    }

    suspend fun artwork(track: RyoTrack, size: Int) = artwork.load(track, size)

    private val lyricCache by lazy { LyricCache(app.cacheDir) }

    suspend fun lyrics(track: RyoTrack): List<RyoLine> = runInterruptible(Dispatchers.IO) {
        val local = try { app.trackLyrics(track) } catch (_: Exception) { emptyList() }
        local.ifEmpty { lyricCache.lookup(track) }
    }

    private fun change(tracks: List<RyoTrack> = emptyList(), edit: LibraryRecords.() -> LibraryRecords) {
        worker.launch {
            try {
                val next = records.edit().remember(tracks)
                prefs.edit().putString("records", next.encode()).apply()
                saved = next
                current.update { next.publish(it, local) }
            } catch (_: Exception) { failure("Couldn’t save the change to your library.") }
        }
    }

    fun like(track: RyoTrack) = change(listOf(track)) { like(track.id) }
    fun played(track: RyoTrack) = change(listOf(track)) { played(track.id) }
    fun create(name: String, tracks: List<RyoTrack>) = change(tracks) { create(name, tracks.map { it.id }) }
    fun rename(id: String, name: String) = change { edit(id) { if (name.isBlank()) this else copy(name = name.trim()) } }
    fun delete(id: String) = change { edit(id) { null } }
    fun add(id: String, tracks: List<RyoTrack>) = change(tracks) {
        edit(id) { copy(tracks = (this.tracks + tracks.map { it.id }).distinct()) }
    }
    fun remove(id: String, trackId: String) = change { edit(id) { copy(tracks = tracks - trackId) } }
    fun clearError() = current.update { it.copy(error = null) }
    private fun failure(message: String) = current.update { it.copy(loading = false, error = message) }

    fun release() {
        worker.cancel()
        watchMusic(false)
        artwork.clear()
    }
}
