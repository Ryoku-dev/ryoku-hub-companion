package dev.ryoku.hub.ryotunes.youtube

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.*
import java.io.EOFException
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

internal fun streamLength(size: Long, start: Long, length: Long): Long {
    if (start !in 0..size) throw EOFException()
    return if (length < 0L) size - start else minOf(length,size - start)
}

internal fun nextRange(remaining: Long) = remaining.coerceAtMost(512 * 1024L)

@OptIn(UnstableApi::class)
internal class SongDataSource(
    private var pinned: PlaybackStream? = null,
    private val renew: (String, PlaybackStream) -> PlaybackStream = songs::resolve
) : DataSource {
    private val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(4500).setReadTimeoutMs(7000).createDataSource()
    private lateinit var stream: PlaybackStream
    private var request: DataSpec? = null
    private var offset = 0L
    private var remaining = 0L
    private var chunk = 0L
    private var refreshed = false

    override fun addTransferListener(listener: TransferListener) = http.addTransferListener(listener)
    override fun getUri(): Uri? = request?.uri

    override fun open(dataSpec: DataSpec): Long {
        stream = pinned ?: songs.resolve(dataSpec.uri.toString())
        remaining = streamLength(stream.size,dataSpec.position,dataSpec.length)
        request = dataSpec
        offset = 0
        chunk = 0
        refreshed = false
        if (remaining > 0) retryRange { openRange() }
        return remaining
    }

    private fun openRange() {
        val spec = checkNotNull(request).withUri(Uri.parse(stream.uri))
        val length = nextRange(remaining)
        http.open(spec.subrange(offset,length))
        chunk = length
    }

    private inline fun <T> retryRange(read: () -> T): T {
        try { return read() }
        catch (error: IOException) {
            if (refreshed || Thread.currentThread().isInterrupted ||
                error is InterruptedIOException && error !is SocketTimeoutException) throw error
            refreshed = true
            http.close()
            chunk = 0
            stream = renew(checkNotNull(request).uri.toString(),stream)
            if (pinned != null) pinned = stream
            return read()
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        return retryRange {
            if (chunk == 0L) {
                http.close()
                openRange()
            }
            val count = http.read(buffer,offset,minOf(length,chunk.toInt()))
            if (count == C.RESULT_END_OF_INPUT) throw EOFException()
            chunk -= count
            remaining -= count
            this.offset += count
            count
        }
    }

    override fun close() {
        request = null
        http.close()
    }
}
