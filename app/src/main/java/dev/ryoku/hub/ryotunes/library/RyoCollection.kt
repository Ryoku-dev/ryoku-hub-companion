package dev.ryoku.hub.ryotunes.library

import dev.ryoku.hub.tr
import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.database.Cursor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.MediaStore
import android.provider.OpenableColumns
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.ui.RyoFolder
import dev.ryoku.hub.ui.RyoLibrary
import dev.ryoku.hub.ui.RyoLine
import dev.ryoku.hub.ui.RyoTrack
import dev.ryoku.hub.ui.desktopCopyId
import dev.ryoku.hub.ui.youtubeId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream

internal fun hiddenFolder(folder: String, excluded: Set<String>) =
    folder.isNotBlank() && excluded.any {
        it.isNotBlank() && (folder == it || folder.startsWith(if (it.indexOf(':') == it.lastIndex) it else "$it/"))
    }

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
    private var scanned = emptyList<RyoTrack>()
    private var imported = emptyList<RyoTrack>()
    private var picked = emptyMap<String, List<RyoTrack>>()
    private var physical = emptyList<RyoTrack>()
    private var local = emptyList<RyoTrack>()
    private var hidden = emptySet<String>()
    private val documents = mutableMapOf<Uri, RyoTrack>()
    private var observing = false
    private var pending: Job? = null
    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            worker.launch {
                if (!visible) return@launch
                pending?.cancel()
                pending = worker.launch {
                    delay(500)
                    if (visible) scan(force = true)
                }
            }
        }
    }

    private val treeObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) = observer.onChange(selfChange)
    }
    private var registeredTrees = false
    private var requested = emptySet<String>()
    private val treeCursors = mutableListOf<Cursor>()

    private fun watchTrees(trees: Set<String>) {
        if (requested == trees) return
        requested = trees
        if (registeredTrees) resolver.unregisterContentObserver(treeObserver)
        registeredTrees = false
        for (cursor in treeCursors) runCatching { cursor.close() }
        treeCursors.clear()
        for (raw in trees.sorted()) {
            if (!worker.isActive) break
            try {
                val tree = Uri.parse(raw)
                val root = app.treeDocumentId(tree)
                // Nested document notifications share the tree prefix, not the root document prefix.
                try {
                    resolver.registerContentObserver(tree, true, treeObserver)
                    registeredTrees = true
                } catch (_: SecurityException) { /* Some providers only notify their cursors. */ }
                // shortcut: AOSP watches only open directory cursors; keep a bounded set of roots, rescan deeper folders on resume.
                if (tree.authority?.substringAfterLast('@') == storageProvider && treeCursors.size < 16) {
                    val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root)
                    val cursor = resolver.query(children, arrayOf(Document.COLUMN_DOCUMENT_ID), null, null, null) ?: continue
                    var retained = false
                    try {
                        if (cursor.count > 20000) continue
                        cursor.registerContentObserver(treeObserver)
                        treeCursors.add(cursor)
                        retained = true
                    } finally {
                        if (!retained) cursor.close()
                    }
                }
            } catch (_: RuntimeException) { /* Retry on resume. */ }
        }
    }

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

    init {
        worker.coroutineContext.job.invokeOnCompletion {
            watchTrees(emptySet())
            watchMusic(false)
            artwork.clear()
        }
    }

    private fun roots() = prefs.getStringSet("trees", null).orEmpty().toSet()
    private fun ownedGrants() = prefs.getStringSet("ownedTreeGrants", null).orEmpty().toSet()
    private fun readGrants() = resolver.persistedUriPermissions.asSequence().filter { it.isReadPermission }
        .map { it.uri.toString() }.toSet()
    private fun ignoredPlaylists() = prefs.getStringSet("ignoredM3u", null).orEmpty()
    private fun folderName(root: String) = root.substringAfterLast('/').substringAfterLast(':').ifBlank { "Music" }
    private fun scannedFolders() = roots().sorted().mapNotNull { raw ->
        try { RyoFolder(folderName(app.treeDocumentId(Uri.parse(raw))), raw) } catch (_: Exception) { null }
    }
    private fun scannedPlaylists(raw: String, scan: FolderScan) = scan.playlists.map {
        ScannedPlaylist(scannedPlaylistId(raw, it.id), it.name, it.tracks.map { track -> track.id })
    }
    private fun publish(state: RyoLibrary, next: LibraryRecords = records) =
        next.publish(state, local, hidden).copy(folders = scannedFolders())

    private fun releaseRead(uri: Uri) {
        try { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        catch (_: SecurityException) { /* Already revoked. */ }
    }

    fun watchFolder(uri: Uri) {
        worker.launch {
            scans.withLock {
                val raw = uri.toString()
                var acquired = false
                try {
                    app.treeDocumentId(uri)
                    if (raw !in readGrants()) {
                        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        acquired = true
                    }
                    val scan = app.scanFolder(uri, picked[raw].orEmpty().associateBy { it.uri })
                    ensureActive()
                    val trees = roots() + raw
                    val next = records.scanTree(raw, scannedPlaylists(raw, scan), ignoredPlaylists())
                    val owned = if (acquired) ownedGrants() + raw else ownedGrants()
                    saveManaged(next, trees, owned)
                    acquired = false
                    picked = picked + (raw to scan.songs)
                    if (visible) watchTrees(trees.intersect(readGrants()))
                    artwork.clear()
                    updateDownloads()
                } catch (_: Exception) {
                    ensureActive()
                    failure(tr("Choose a readable music folder that’s within the scan limit."))
                } finally {
                    if (acquired) releaseRead(uri)
                }
            }
        }
    }

    private var scannedWithAccess: Boolean? = null
    private val scans = Mutex()

    fun refresh(force: Boolean = true) {
        worker.launch { scan(force) }
    }

    private suspend fun scan(force: Boolean) = scans.withLock {
        val allowed = app.canReadMusic()
        if (!force && scannedWithAccess == allowed) return@withLock
        if (local.isEmpty()) current.update { it.copy(loading = true) }
        try {
            if (force) {
                documents.clear()
                artwork.clear()
            }
            var mediaUnavailable = false
            try { watchMusic(visible && allowed) } catch (_: SecurityException) { /* No automatic updates. */ }
            val nextScanned = try {
                if (allowed) app.deviceMusic() else emptyList()
            } catch (_: SecurityException) {
                watchMusic(false)
                emptyList()
            } catch (_: Exception) {
                currentCoroutineContext().ensureActive()
                mediaUnavailable = true
                scanned
            }
            val nextImported = readImports()
            val trees = roots()
            val granted = trees.intersect(readGrants())
            watchTrees(if (visible) granted else emptySet())
            val nextPicked = mutableMapOf<String, List<RyoTrack>>()
            var next = records
            val ignored = ignoredPlaylists()
            for (raw in trees - granted) next = next.forgetTree(raw)
            var unavailable = trees != granted
            for (raw in granted.sorted()) {
                currentCoroutineContext().ensureActive()
                val tree = Uri.parse(raw)
                try {
                    app.treeDocumentId(tree)
                    val folder = app.scanFolder(tree, picked[raw].orEmpty().associateBy { it.uri })
                    next = next.scanTree(raw, scannedPlaylists(raw, folder), ignored)
                    nextPicked[raw] = folder.songs
                } catch (_: SecurityException) {
                    unavailable = true
                } catch (_: Exception) {
                    currentCoroutineContext().ensureActive()
                    unavailable = true
                    picked[raw]?.let { nextPicked[raw] = it }
                }
            }
            currentCoroutineContext().ensureActive()
            if (next != records) save(next)
            scanned = nextScanned
            imported = nextImported
            picked = nextPicked
            updateDownloads()
            scannedWithAccess = allowed
            if (unavailable) failure(tr("A folder is unavailable. Select it again to restore access."))
            else if (mediaUnavailable) failure(tr("Couldn’t refresh the device music index. Try again."))
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            scannedWithAccess = null
            failure(tr("Couldn’t read your music. Check file access and try again."))
        }
    }

    fun visible(active: Boolean) {
        worker.launch {
            val resumed = active && !visible
            visible = active
            if (!active) {
                poll?.cancel()
                pending?.cancel()
                watchTrees(emptySet())
                watchMusic(false)
            }
            else {
                if (resumed) scan(force = true)
                else if (current.value.downloading.isNotEmpty() || downloads.count > 0) updateDownloads()
                if (downloads.count > 0) startDownloads()
            }
        }
    }

    fun downloadAll(tracks: List<RyoTrack>) {
        worker.launch {
            val existing = physical.mapTo(current.value.downloading.keys.toMutableSet()) { it.id }
            val fresh = downloadSelection(tracks,existing)
            if (fresh.isEmpty()) return@launch
            try {
                downloads.enqueue(fresh)
                updateDownloads()
                if (downloads.count > 0) startDownloads()
                for (track in fresh) if (track.youtubeId == null) originals.start(track)
                updateDownloads()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { failure(tr("Couldn’t start the download. Check available storage.")) }
        }
    }

    private fun startDownloads() {
        try { app.startForegroundService(Intent(app,MusicDownloadService::class.java)) }
        catch (_: RuntimeException) { failure(tr("Reopen Hub to resume your downloads.")) }
    }

    suspend fun processDownloads(notify: (String,Int) -> Unit) = withContext(serial) {
        while (isActive) {
            val track = downloads.take() ?: break
            if (physical.none { it.id == track.id }) {
                try {
                    notify(track.title,downloads.count)
                    downloads.save(track) { amount ->
                        current.update { state ->
                            if (track.id !in state.downloading) state
                            else state.copy(downloading = state.downloading + (track.id to amount))
                        }
                    }
                } catch (cancelled: CancellationException) { ensureActive() }
                catch (e: Exception) {
                    val fault = downloadFault(e)
                    downloads.fail(track.id,fault)
                    failure(downloadNotice(track.title,fault))
                }
            }
            downloads.done(track)
            updateDownloads()
        }
    }

    fun cancelDownload(track: RyoTrack) {
        worker.launch {
            try {
                if (track.youtubeId != null) downloads.remove(track.id) else originals.cancel(track)
                updateDownloads()
            }
            catch (_: Exception) { failure(tr("Check the download in Android’s Downloads app.")) }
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
            } catch (_: Exception) { failure(tr("Couldn’t remove the download. Check Music/RyoTunes on this phone.")) }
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

    fun excludeFolder(path: String?) {
        worker.launch {
            val old = prefs.getStringSet("excluded", null).orEmpty()
            if (path != null && (path.isBlank() || physical.none { it.folder == path })) return@launch
            val next = if (path == null) emptySet() else old + path
            prefs.edit().putStringSet("excluded", next).apply()
            updateDownloads()
        }
    }
    private fun updateDownloads() {
        poll?.cancel()
        val copies = try { originals.read() } catch (_: Exception) {
            failure(tr("Couldn’t check downloads."))
            Copies()
        }
        val desktop = try { DesktopCopies(app).read() } catch (_: Exception) { Copies() }
        val saved = try { downloads.files.read() } catch (_: Exception) { Copies() }
        // Hub writes downloads to primary storage; older records keep only the relative path.
        val files = (desktop.files + saved.files + copies.files).map {
            if (it.folder.isBlank() || ':' in it.folder) it else it.copy(folder = "primary:${it.folder}")
        }
        val indexed = copies.mediaIds + desktop.mediaIds + saved.mediaIds
        val device = (scanned + imported + picked.toSortedMap().values.flatten()).distinctBy { it.id }
        physical = (files + device.filterNot { it.id in indexed }).distinctBy { it.id }
        val excluded = prefs.getStringSet("excluded", null).orEmpty()
        hidden = if (excluded.isEmpty()) emptySet() else (files.asSequence() + device.asSequence())
            .filter { hiddenFolder(it.folder, excluded) }.map { it.id }.toSet()
        local = if (hidden.isEmpty()) physical else physical.filterNot { it.id in hidden }
        val queued = downloads.tracks
        val broken = downloads.failed
        current.update { state ->
            val progress = queued.filterNot { it.id in broken }.associate { it.id to (state.downloading[it.id] ?: -1) }
            publish(state.copy(downloading = copies.progress + progress, pending = copies.pending + queued,
                failed = copies.failed + broken))
        }
        // The row keeps saying it, so the message is only for one that has just failed.
        if (prefs.newFailure(copies.failed.keys)) failure(tr("Couldn’t save the original. Check the connection and available storage."))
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
            if (failed) failure(tr("Couldn’t add every song. Choose audio files you can keep on this phone."))
            refresh()
        }
    }

    private fun displayName(uri: Uri): String? {
        require(uri.externalContent(app) && uri.authority?.substringAfterLast('@') != app.packageName)
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME)
        return resolver.query(uri, columns, null, null, null)?.use {
            val column = it.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (column >= 0 && it.moveToFirst()) it.getString(column)?.takeIf(::validPlaylistFileName) else null
        }
    }

    private fun playlistName(uri: Uri): String {
        require(uri.query == null && uri.fragment == null && DocumentsContract.isDocumentUri(app, uri))
        return requireNotNull(displayName(uri)).also {
            require(it.substringAfterLast('.', "").lowercase() in setOf("m3u", "m3u8"))
        }
    }

    fun importPlaylist(uri: Uri) {
        worker.launch {
            try {
                val name = playlistName(uri)
                val bytes = requireNotNull(resolver.openInputStream(uri)).use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(8192)
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        require(n > 0 && out.size() + n <= playlistLimit)
                        out.write(buf, 0, n)
                    }
                    out.toByteArray()
                }
                val paths = readM3u(bytes)
                val names = paths.mapTo(hashSetOf()) { it.substringAfterLast('/') }
                val files = mutableMapOf<String, MutableList<RyoTrack>>()
                for (track in local) {
                    ensureActive()
                    val file = displayName(Uri.parse(track.uri)) ?: continue
                    if (file in names) files.getOrPut(file) { mutableListOf() }.add(track)
                }
                val songs = resolveM3u(paths, files)
                ensureActive()
                val next = records.create(name.substringBeforeLast('.').ifBlank { "Imported playlist" }, songs.map { it.id })
                save(next)
                current.update { publish(it, next) }
            } catch (_: Exception) {
                ensureActive()
                failure(tr("Check the playlist format and scan missing or ambiguous files first."))
            }
        }
    }

    fun exportPlaylist(uri: Uri, tracks: List<RyoTrack>) {
        worker.launch {
            try {
                playlistName(uri)
                require(tracks.size in 1..maxPlaylistEntries && physical.none { Uri.parse(it.uri) == uri })
                val type = resolver.getType(uri)?.lowercase()
                require(type != Document.MIME_TYPE_DIR && (type?.startsWith("audio/") != true ||
                    type in setOf("audio/x-mpegurl", "audio/mpegurl", "audio/vnd.apple.mpegurl")))
                val indexed = local.associateBy { it.id }
                val names = tracks.map {
                    ensureActive()
                    val row = requireNotNull(indexed[it.id])
                    require(!row.online && row.uri == it.uri)
                    requireNotNull(displayName(Uri.parse(row.uri)))
                }
                require(names.distinct().size == names.size)
                val bytes = writeM3u(names)
                ensureActive()
                requireNotNull(resolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            } catch (_: Exception) {
                ensureActive()
                failure(tr("Choose local music with unique file names and a writable destination."))
            }
        }
    }

    suspend fun artwork(track: RyoTrack, size: Int) = artwork.load(track, size)

    private val lyricCache by lazy { LyricCache(app.cacheDir) }

    suspend fun lyrics(track: RyoTrack): List<RyoLine> = runInterruptible(Dispatchers.IO) {
        val local = try { app.trackLyrics(track) } catch (_: Exception) { emptyList() }
        local.ifEmpty { lyricCache.lookup(track) }
    }

    private fun save(next: LibraryRecords) {
        prefs.edit().putString("records", next.encode()).apply()
        saved = next
    }

    private fun saveManaged(next: LibraryRecords, trees: Set<String>, grants: Set<String>) {
        val beforeTrees = roots()
        val beforeGrants = ownedGrants()
        val beforeRecords = prefs.getString("records", null)
        // Persist together before releasing access that Android cannot give back.
        if (!prefs.edit().putStringSet("trees", trees).putStringSet("ownedTreeGrants", grants)
                .putString("records", next.encode()).commit()) {
            prefs.edit().putStringSet("trees", beforeTrees).putStringSet("ownedTreeGrants", beforeGrants)
                .putString("records", beforeRecords).apply()
            error(tr("Library changes were not saved"))
        }
        saved = next
    }

    private fun change(tracks: List<RyoTrack> = emptyList(), edit: LibraryRecords.() -> LibraryRecords) {
        worker.launch {
            try {
                val next = records.edit().remember(tracks)
                save(next)
                current.update { publish(it, next) }
            } catch (_: Exception) { failure(tr("Couldn’t save the change to your library.")) }
        }
    }

    fun like(track: RyoTrack) = change(listOf(track)) { like(track.id) }
    fun played(track: RyoTrack) = change(listOf(track)) { played(track.id) }
    fun create(name: String, tracks: List<RyoTrack>) = change(tracks) { create(name, tracks.map { it.id }) }
    fun rename(id: String, name: String) = change { edit(id) { if (name.isBlank()) this else copy(name = name.trim()) } }
    fun delete(id: String) {
        worker.launch {
            scans.withLock {
                try {
                    val next = records.edit(id) { null }.remember(emptyList())
                    if (id.startsWith("m3u:")) prefs.edit().putStringSet("ignoredM3u", ignoredPlaylists() + id).apply()
                    save(next)
                    current.update { publish(it, next) }
                } catch (_: Exception) {
                    ensureActive()
                    failure(tr("Couldn’t save the change to your library."))
                }
            }
        }
    }

    fun forgetFolder(raw: String) {
        worker.launch {
            scans.withLock {
                try {
                    val trees = roots()
                    if (raw !in trees) return@withLock
                    val owned = ownedGrants()
                    val remaining = trees - raw
                    val next = records.forgetTree(raw)
                    saveManaged(next, remaining, owned - raw)
                    val prefix = playlistTreePrefix(raw)
                    val ignored = ignoredPlaylists().filterNot { it.startsWith(prefix) }.toSet()
                    prefs.edit().putStringSet("ignoredM3u", ignored).apply()
                    picked = picked - raw
                    if (raw in owned && raw !in prefs.getStringSet("files", null).orEmpty()) releaseRead(Uri.parse(raw))
                    if (visible) watchTrees(remaining.intersect(readGrants()))
                    updateDownloads()
                } catch (_: Exception) {
                    ensureActive()
                    failure(tr("Couldn’t save the change to your library."))
                }
            }
        }
    }

    fun add(id: String, tracks: List<RyoTrack>) {
        if (id.startsWith("m3u:")) return
        change(tracks) { edit(id) { copy(tracks = (this.tracks + tracks.map { it.id }).distinct()) } }
    }
    fun remove(id: String, trackId: String) {
        if (id.startsWith("m3u:")) return
        change { edit(id) { copy(tracks = tracks - trackId) } }
    }
    fun clearError() = current.update { it.copy(error = null) }
    private fun failure(message: String) = current.update { it.copy(loading = false, error = message) }

    fun release() {
        worker.cancel()
    }
}
