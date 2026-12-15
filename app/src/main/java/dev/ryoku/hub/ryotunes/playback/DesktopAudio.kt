package dev.ryoku.hub.ryotunes.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import dev.ryoku.hub.link.PeerStore
import java.io.IOException
import java.io.InputStream
import javax.net.ssl.HttpsURLConnection

private val preview = Regex("ryoku-preview://([a-f0-9]{32})/([a-f0-9]{32})")

internal fun desktopPreview(uri: String): Pair<String,String>? =
    preview.matchEntire(uri)?.destructured?.let { (peer, id) -> peer to id }

@OptIn(UnstableApi::class)
internal class DesktopAudio(context: Context) : BaseDataSource(true) {
    private val store = PeerStore.get(context.applicationContext)
    private var connection: HttpsURLConnection? = null
    private var input: InputStream? = null
    private var address: Uri? = null

    override fun getUri() = address

    override fun open(dataSpec: DataSpec): Long {
        transferInitializing(dataSpec)
        val (owner,id) = desktopPreview(dataSpec.uri.toString()) ?: throw IOException("Invalid desktop song")
        val peer = store.peers().firstOrNull { it.id == owner } ?: throw IOException("Reconnect to the computer")
        val request = store.bridge(peer).audio(id,dataSpec.position,dataSpec.length)
        connection = request
        try {
            if (request.responseCode != 206 ||
                request.getHeaderField("Content-Range")?.startsWith("bytes ${dataSpec.position}-") != true)
                throw IOException("Refresh desktop downloads")
            input = request.inputStream
            address = dataSpec.uri
            transferStarted(dataSpec)
            return request.contentLengthLong
        } catch (e: IOException) {
            close()
            throw e
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val count = input?.read(buffer,offset,length) ?: C.RESULT_END_OF_INPUT
        if (count > 0) bytesTransferred(count)
        return count
    }

    override fun close() {
        try { input?.close() } finally {
            connection?.disconnect()
            connection = null
            input = null
            if (address != null) transferEnded()
            address = null
        }
    }
}
