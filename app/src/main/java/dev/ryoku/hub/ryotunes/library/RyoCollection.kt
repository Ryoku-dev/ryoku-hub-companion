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
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

internal class RyoCollection(context: Context, scope: CoroutineScope) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver
    private val artwork = AlbumArt(app)
    private val worker = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]) +
        Dispatchers.IO.limitedParallelism(1))
    private val prefs by lazy { app.getSharedPreferences("ryotunes.library", Context.MODE_PRIVATE) }
    private val current = MutableStateFlow(RyoLibrary())
    val state = current.asStateFlow()
    private var saved: LibraryRecords? = null
    private val records get() = saved ?: LibraryRecords.decode(prefs.getString("records", null)).also { saved = it }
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

    fun refresh() {
        worker.launch {
            if (local.isEmpty()) current.update { it.copy(loading = true) }
            try {
                val scanned = try {
                    val allowed = app.canReadMusic()
                    watchMusic(allowed)
                    if (allowed) app.deviceMusic() else emptyList()
                } catch (_: SecurityException) {
                    watchMusic(false)
                    emptyList()
                }
                val imported = readImports()
                local = if (imported.isEmpty()) scanned else (scanned + imported).distinctBy { it.id }
                current.update { records.publish(it, local) }
            } catch (e: Exception) {
                ensureActive()
                failure("Couldn’t read your music. Check file access and try again.")
            }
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

    suspend fun lyrics(track: RyoTrack): List<RyoLine> = runInterruptible(Dispatchers.IO) {
        try { app.trackLyrics(track) } catch (_: Exception) { emptyList() }
    }

    fun importLyrics(track: RyoTrack, uri: Uri) {
        worker.launch {
            try {
                app.saveLyrics(track, uri)
                current.update { it.copy(lyricsRevision = it.lyricsRevision + 1, error = null) }
            } catch (_: Exception) { failure("Choose a small UTF-8 .lrc or plain text file.") }
        }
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
