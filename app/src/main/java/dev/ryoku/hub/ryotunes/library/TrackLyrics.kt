package dev.ryoku.hub.ryotunes.library

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import androidx.media3.inspector.MetadataRetriever
import dev.ryoku.hub.externalContent
import dev.ryoku.hub.ui.RyoLine
import dev.ryoku.hub.ui.RyoTrack
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit

private fun Context.lyricFile(id: String) =
    AtomicFile(File(filesDir, "ryotunes/${UUID.nameUUIDFromBytes(id.toByteArray())}.lrc"))

internal fun Context.saveLyrics(track: RyoTrack, uri: Uri) {
    require(uri.externalContent(this))
    val text = contentResolver.openInputStream(uri)?.use { it.lyricText() } ?: error("No lyrics")
    require(parseLyrics(text).isNotEmpty())
    val file = lyricFile(track.id)
    val out = file.startWrite()
    try {
        out.write(text.toByteArray())
        file.finishWrite(out)
    } catch (e: Exception) {
        file.failWrite(out)
        throw e
    }
}

private val names = setOf("LYRICS", "UNSYNCEDLYRICS", "SYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCED LYRICS")

@OptIn(UnstableApi::class)
internal fun Context.trackLyrics(track: RyoTrack): List<RyoLine> {
    val file = lyricFile(track.id)
    if (file.baseFile.exists()) return file.openRead().use { parseLyrics(it.lyricText()) }
    val uri = Uri.parse(track.uri)
    if (track.online || !uri.externalContent(this)) return emptyList()
    val source = ProgressiveMediaSource.Factory(DataSource.Factory { ContentDataSource(this) })
    val reader = MetadataRetriever.Builder(this, MediaItem.fromUri(uri)).setMediaSourceFactory(source).build()
    return reader.use {
        val groups = it.retrieveTrackGroups().get(8, TimeUnit.SECONDS)
        var fallback = emptyList<RyoLine>()
        for (g in 0 until groups.length) {
            val tags = groups[g].getFormat(0).metadata ?: continue
            for (i in 0 until tags.length()) {
                val lines = when (val frame = tags[i]) {
                    is BinaryFrame -> id3Lyrics(frame.id, frame.data)
                    is VorbisComment -> if (frame.key.uppercase() in names) parseLyrics(frame.value) else continue
                    is TextInformationFrame -> if (frame.description?.uppercase() in names)
                        parseLyrics(frame.values.joinToString("\n")) else continue
                    else -> continue
                }
                if (lines.firstOrNull()?.timeMs != null) return lines
                if (fallback.isEmpty()) fallback = lines
            }
        }
        fallback
    }
}
