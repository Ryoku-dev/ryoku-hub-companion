package dev.ryoku.hub.ryotunes.library

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadataRetriever as Tags
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.MediaStore.Audio.Media as Audio
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.link.uploadInfo
import dev.ryoku.hub.ui.RyoTrack
import java.util.UUID

internal fun Context.canReadMusic(): Boolean {
    val permission = if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE
    return checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
}

internal fun Context.deviceMusic(): List<RyoTrack> {
    val columns = mutableListOf(Audio._ID, Audio.TITLE, Audio.ARTIST, Audio.ALBUM, Audio.ALBUM_ID,
        Audio.DURATION, Audio.DATE_ADDED, Audio.TRACK, Audio.RELATIVE_PATH, Audio.YEAR,
        Audio.VOLUME_NAME, Audio.DISPLAY_NAME)
    if (Build.VERSION.SDK_INT >= 30) columns.add(Audio.GENRE)
    val cursor = contentResolver.query(Audio.EXTERNAL_CONTENT_URI, columns.toTypedArray(),
        "${Audio.IS_MUSIC} != 0 AND ${Audio.IS_PENDING} = 0", null, "${Audio.TITLE} COLLATE NOCASE")
        ?: error("Music index unavailable")
    return cursor.use {
        fun text(column: Int) = it.getString(column).cleanTag()
        buildList(it.count) {
            while (it.moveToNext()) {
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
                    folder = text(8).trimEnd('/'), year = it.getInt(9),
                    genre = if (Build.VERSION.SDK_INT >= 30) text(12) else ""
                ))
            }
        }
    }
}

internal fun Context.documentTrack(uri: Uri, added: Long): RyoTrack {
    require(uri.externalContent(this))
    val name = contentResolver.uploadInfo(uri).name
    val mediaId = runCatching {
        when (uri.authority) {
            MediaStore.AUTHORITY -> uri.lastPathSegment
            "com.android.providers.media.documents" -> DocumentsContract.getDocumentId(uri).removePrefix("audio:")
            else -> MediaStore.getMediaUri(this, uri)?.lastPathSegment
        }?.toLongOrNull()
    }.getOrNull()
    val folder = if (uri.authority == "com.android.externalstorage.documents") {
        DocumentsContract.getDocumentId(uri).substringAfter(':').substringBeforeLast('/', "")
    } else ""
    return Tags().use { tags ->
        tags.setDataSource(this, uri)
        fun tag(key: Int) = tags.extractMetadata(key).cleanTag()
        require(tag(Tags.METADATA_KEY_HAS_AUDIO) == "yes")
        val album = tag(Tags.METADATA_KEY_ALBUM)
        val artist = tag(Tags.METADATA_KEY_ARTIST)
        val albumArtist = tag(Tags.METADATA_KEY_ALBUMARTIST).ifEmpty { artist }
        RyoTrack(
            id = if (mediaId != null) "audio:$mediaId" else "file:${UUID.nameUUIDFromBytes(uri.toString().toByteArray())}",
            uri = uri.toString(), title = tag(Tags.METADATA_KEY_TITLE).ifEmpty { name.substringBeforeLast('.') },
            artist = artist, album = album, albumId = if (album.isEmpty()) "" else "$albumArtist/$album",
            durationMs = tag(Tags.METADATA_KEY_DURATION).toLongOrNull() ?: 0, added = added,
            trackNumber = tag(Tags.METADATA_KEY_CD_TRACK_NUMBER).substringBefore('/').toIntOrNull() ?: 0,
            genre = tag(Tags.METADATA_KEY_GENRE), year = tag(Tags.METADATA_KEY_YEAR).take(4).toIntOrNull() ?: 0,
            folder = folder
        )
    }
}

private fun String?.cleanTag() = orEmpty().trim().takeUnless { it == MediaStore.UNKNOWN_STRING }.orEmpty()
