package dev.ryoku.hub.ryotunes.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.media.MediaMetadataRetriever as Tags
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media as Audio
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.link.uploadInfo
import dev.ryoku.hub.ui.RyoTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.util.UUID

internal const val storageProvider = "com.android.externalstorage.documents"

internal fun storagePath(id: String): String {
    val volume = id.substringBefore(':', "")
    val path = id.substringAfter(':', "")
    require(volume.isNotBlank() && '/' !in volume && '\\' !in id && id.none { it.isISOControl() })
    require(path.isEmpty() || path.splitToSequence('/').none { it.isEmpty() || it == "." || it == ".." || ':' in it })
    return "${volume.lowercase()}:$path"
}

internal fun storageChild(parent: String, id: String): String = storagePath(id).also { child ->
    val prefix = if (parent.endsWith(':')) parent else "$parent/"
    require(child.startsWith(prefix) && child.length > prefix.length && '/' !in child.substring(prefix.length))
}

internal fun Context.treeDocumentId(tree: Uri): String {
    require(tree.externalContent(this) && tree.authority?.substringAfterLast('@') != packageName &&
        tree.query == null && tree.fragment == null && DocumentsContract.isTreeUri(tree) && tree.pathSegments.size == 2)
    return DocumentsContract.getTreeDocumentId(tree).also {
        require(it.isNotBlank() && DocumentsContract.isDocumentUri(this, DocumentsContract.buildDocumentUriUsingTree(tree, it)))
    }
}

internal fun Context.canReadMusic(): Boolean {
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

internal suspend fun Context.deviceMusic(): List<RyoTrack> {
    val scan = currentCoroutineContext()
    val columns = mutableListOf(Audio._ID, Audio.TITLE, Audio.ARTIST, Audio.ALBUM, Audio.ALBUM_ID,
        Audio.DURATION, Audio.DATE_ADDED, Audio.TRACK, Audio.RELATIVE_PATH, Audio.YEAR,
        Audio.VOLUME_NAME, Audio.DISPLAY_NAME)
    if (Build.VERSION.SDK_INT >= 30) columns.add(Audio.GENRE)
    columns.add(Audio.DATE_MODIFIED)
    val cursor = contentResolver.query(Audio.EXTERNAL_CONTENT_URI, columns.toTypedArray(),
        "${Audio.IS_MUSIC} != 0 AND ${Audio.IS_PENDING} = 0", null, "${Audio.TITLE} COLLATE NOCASE")
        ?: error("Music index unavailable")
    return cursor.use {
        fun text(column: Int) = it.getString(column).cleanTag()
        buildList(it.count) {
            while (it.moveToNext()) {
                scan.ensureActive()
                val id = it.getLong(0)
                val volume = text(10).ifEmpty { MediaStore.VOLUME_EXTERNAL }
                val album = text(3)
                val albumId = if (album.isEmpty()) "" else text(4)
                add(RyoTrack(
                    id = "audio:$id",
                    uri = ContentUris.withAppendedId(Audio.getContentUri(volume), id).toString(),
                    title = text(1).ifEmpty { text(11).substringBeforeLast('.') },
                    artist = text(2), album = album,
                    albumId = if (albumId.isEmpty()) "" else "$volume:$albumId",
                    art = if (albumId.isEmpty()) "" else "content://media/$volume/audio/albumart/$albumId",
                    durationMs = it.getLong(5), added = it.getLong(6), trackNumber = it.getInt(7) % 1000,
                    folder = it.getString(8)?.let { "${volume.removePrefix("external_").lowercase()}:${it.trimEnd('/')}" }
                        .orEmpty(), year = it.getInt(9),
                    genre = if (Build.VERSION.SDK_INT >= 30) text(12) else "",
                    artRevision = it.getLong(columns.lastIndex)
                ))
            }
        }
    }
}

private class UnsupportedAudio : IllegalArgumentException()

internal fun Context.documentTrack(uri: Uri, added: Long, revision: Long? = null, name: String? = null): RyoTrack {
    require(uri.externalContent(this))
    val mediaId = runCatching {
        when (uri.authority) {
            MediaStore.AUTHORITY -> uri.lastPathSegment
            "com.android.providers.media.documents" -> DocumentsContract.getDocumentId(uri).removePrefix("audio:")
            else -> MediaStore.getMediaUri(this, uri)?.lastPathSegment
        }?.toLongOrNull()
    }.getOrNull()
    val folder = if (uri.authority?.substringAfterLast('@') == storageProvider) {
        val id = storagePath(DocumentsContract.getDocumentId(uri))
        id.substringBefore(':') + ":" + id.substringAfter(':').substringBeforeLast('/', "")
    } else ""
    return Tags().use { tags ->
        // Open via SAF before decoding so a provider read error cannot turn into a skipped row.
        val asset = contentResolver.openAssetFileDescriptor(uri, "r") ?: throw IOException()
        asset.use { fd ->
            if (fd.declaredLength < 0 && fd.parcelFileDescriptor.statSize < 0) throw IOException()
            try {
                if (fd.declaredLength < 0) tags.setDataSource(fd.fileDescriptor)
                else tags.setDataSource(fd.fileDescriptor, fd.startOffset, fd.declaredLength)
            } catch (denied: SecurityException) { throw denied }
            catch (_: RuntimeException) { throw UnsupportedAudio() }
        }
        fun tag(key: Int) = tags.extractMetadata(key).cleanTag()
        if (tag(Tags.METADATA_KEY_HAS_AUDIO) != "yes") throw UnsupportedAudio()
        val album = tag(Tags.METADATA_KEY_ALBUM)
        val artist = tag(Tags.METADATA_KEY_ARTIST)
        val albumArtist = tag(Tags.METADATA_KEY_ALBUMARTIST).ifEmpty { artist }
        val identity = if (DocumentsContract.isTreeUri(uri) && uri.pathSegments.size == 4) {
            DocumentsContract.buildDocumentUri(uri.authority, DocumentsContract.getDocumentId(uri)).toString()
        } else uri.toString()
        RyoTrack(
            id = if (mediaId != null) "audio:$mediaId" else "file:${UUID.nameUUIDFromBytes(identity.toByteArray())}",
            uri = uri.toString(), title = tag(Tags.METADATA_KEY_TITLE).ifEmpty {
                (name ?: contentResolver.uploadInfo(uri).name).substringBeforeLast('.')
            },
            artist = artist, album = album, albumId = if (album.isEmpty()) "" else "$albumArtist/$album",
            durationMs = tag(Tags.METADATA_KEY_DURATION).toLongOrNull() ?: 0, added = added,
            trackNumber = tag(Tags.METADATA_KEY_CD_TRACK_NUMBER).substringBefore('/').toIntOrNull() ?: 0,
            genre = tag(Tags.METADATA_KEY_GENRE), year = tag(Tags.METADATA_KEY_YEAR).take(4).toIntOrNull() ?: 0,
            folder = folder, artRevision = revision ?: documentRevision(uri) ?: added
        )
    }
}

internal data class FolderPlaylist(val id: String, val name: String, val tracks: List<RyoTrack>)
internal data class FolderScan(val songs: List<RyoTrack>, val playlists: List<FolderPlaylist>)

private data class FolderDir(val id: String, val folder: String, val relative: String)
private data class FolderPlaylistDraft(val id: String, val name: String, val folder: String, val paths: List<String>)

internal suspend fun Context.scanFolder(tree: Uri, previous: Map<String, RyoTrack> = emptyMap()): FolderScan {
    val root = treeDocumentId(tree)
    val storage = tree.authority?.substringAfterLast('@') == storageProvider
    val rootFolder = if (storage) storagePath(root) else "${tree.authority}:${Uri.encode(root)}"
    val dirs = ArrayDeque<FolderDir>()
    dirs.add(FolderDir(root, rootFolder, ""))
    val seen = hashSetOf(root)
    val tracks = mutableListOf<RyoTrack>()
    val byPath = hashMapOf<String, RyoTrack>()
    val drafts = mutableListOf<FolderPlaylistDraft>()
    val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
        DocumentsContract.Document.COLUMN_MIME_TYPE, DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        DocumentsContract.Document.COLUMN_DISPLAY_NAME)
    var rows = 0
    while (dirs.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val (parent, folder, relative) = dirs.removeFirst()
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent)
        val cursor = contentResolver.query(children, columns, null, null, null) ?: throw IOException()
        cursor.use {
            it.requireCompleteListing()
            while (it.moveToNext()) {
                currentCoroutineContext().ensureActive()
                require(++rows <= 20000)
                val id = it.getString(0)?.takeIf(String::isNotBlank) ?: throw IOException()
                val path = if (storage) storageChild(folder, id) else ""
                if (!seen.add(id)) continue
                val type = it.getString(1) ?: throw IOException()
                val name = it.getString(3)
                if (type == DocumentsContract.Document.MIME_TYPE_DIR) {
                    val label = name?.takeIf { n -> n.isNotBlank() && n != "." && n != ".." &&
                        n.none { ch -> ch == '/' || ch == '\\' || ch == ':' || ch.isISOControl() } }
                    val childRelative = if (storage) path.removePrefix(rootFolder).trimStart('/')
                        else folderJoin(relative, label ?: Uri.encode(id))
                    dirs.add(FolderDir(id, if (storage) path else "$folder/${label ?: Uri.encode(id)}", childRelative))
                    continue
                }
                val fileName = name ?: id
                val doc = DocumentsContract.buildDocumentUriUsingTree(tree, id)
                require(doc.authority == tree.authority && doc.externalContent(this@scanFolder))
                val fileRelative = if (storage) path.removePrefix(rootFolder).trimStart('/')
                    else folderJoin(relative, fileName)
                if (fileName.endsWith(".m3u", true) || fileName.endsWith(".m3u8", true)) {
                    val paths = try { readFolderM3u(doc) } catch (cancel: CancellationException) { throw cancel }
                        catch (_: Exception) { null }
                    if (!paths.isNullOrEmpty()) drafts.add(FolderPlaylistDraft(id,
                        fileName.substringBeforeLast('.').ifBlank { "Playlist" }, relative, paths))
                    continue
                }
                if (!type.startsWith("audio/") && !fileName.endsWith(".m4a", true)) continue
                val modified = it.getLong(2)
                val cached = previous[doc.toString()]
                val song = if (cached != null && modified > 0 && cached.artRevision == modified) cached
                else try { documentTrack(doc, modified / 1000L, modified, name) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { continue }
                val track = if (storage) song else song.copy(folder = folder)
                tracks.add(track)
                byPath.putIfAbsent(fileRelative, track)
                require(tracks.size <= 5000)
            }
            it.requireCompleteListing()
        }
    }
    val playlists = drafts.mapNotNull { draft ->
        val songs = resolveFolderM3u(draft.paths, draft.folder, byPath)
        if (songs.isEmpty()) null else FolderPlaylist(draft.id, draft.name, songs)
    }
    return FolderScan(tracks.sortedWith(compareBy({ it.folder }, { it.trackNumber }, { it.title }, { it.id })), playlists)
}

private fun folderJoin(parent: String, child: String) = if (parent.isEmpty()) child else "$parent/$child"

private suspend fun Context.readFolderM3u(uri: Uri): List<String> {
    val bytes = contentResolver.openInputStream(uri)?.use { input ->
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buf)
            if (n < 0) break
            require(n > 0 && out.size() + n <= playlistLimit)
            out.write(buf, 0, n)
        }
        out.toByteArray()
    } ?: throw IOException()
    return readM3u(bytes)
}

private fun Context.documentRevision(uri: Uri): Long? {
    if (!DocumentsContract.isDocumentUri(this, uri)) return null
    val column = DocumentsContract.Document.COLUMN_LAST_MODIFIED
    return runCatching { contentResolver.query(uri, arrayOf(column), null, null, null)?.use {
        val index = it.getColumnIndex(column)
        if (index >= 0 && it.moveToFirst()) it.getLong(index).takeIf { value -> value > 0 } else null
    } }.getOrNull()
}

private fun Cursor.requireCompleteListing() {
    val status = extras
    if (status.getBoolean(DocumentsContract.EXTRA_LOADING) || status.containsKey(DocumentsContract.EXTRA_ERROR)) throw IOException()
}

private fun String?.cleanTag() = orEmpty().trim().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
