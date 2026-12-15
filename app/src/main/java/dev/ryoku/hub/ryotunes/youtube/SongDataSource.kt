package dev.ryoku.hub.ryotunes.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import java.io.EOFException

internal fun streamLength(size: Long, start: Long, length: Long): Long {
    if (start !in 0..size) throw EOFException()
    return if (length < 0L) size - start else minOf(length,size - start)
}

internal fun nextRange(remaining: Long) = remaining.coerceAtMost(512 * 1024L)

@OptIn(UnstableApi::class)
internal class SongDataSource : DataSource {
    private val http = DefaultHttpDataSource.Factory().createDataSource()
    private var request: DataSpec? = null
    private var offset = 0L
    private var remaining = 0L
    private var chunk = 0L
    private var watchPage: Uri? = null

    override fun addTransferListener(listener: TransferListener) = http.addTransferListener(listener)
    override fun getUri(): Uri? = watchPage

    override fun open(dataSpec: DataSpec): Long {
        val stream = resolveSong(dataSpec.uri.toString())
        watchPage = dataSpec.uri
        remaining = streamLength(stream.size,dataSpec.position,dataSpec.length)
        request = dataSpec.withUri(Uri.parse(stream.uri))
        offset = 0
        chunk = 0
        if (remaining > 0) openRange()
        return remaining
    }

    private fun openRange() {
        // The media server serves bounded byte ranges. Media3 still sees one seekable song.
        chunk = nextRange(remaining)
        http.open(checkNotNull(request).subrange(offset,chunk))
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (chunk == 0L) {
            http.close()
            openRange()
        }
        val count = http.read(buffer,offset,minOf(length,chunk.toInt()))
        if (count == C.RESULT_END_OF_INPUT) throw EOFException()
        chunk -= count
        remaining -= count
        this.offset += count
        return count
    }

    override fun close() {
        request = null
        watchPage = null
        http.close()
    }
}
