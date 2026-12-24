package dev.ryoku.hub.stream

import dev.ryoku.hub.tr
import dev.ryoku.hub.link.LinkClient
import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.Peer
import java.io.DataOutputStream

internal suspend fun LinkClient.castVideo(peer: Peer, stream: (write: (ByteArray) -> Unit) -> Unit) {
    onDesktop(peer) {
        request("mirror/cast", "POST", write = { connection, check ->
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/vnd.ryoku.phone-avc")
            connection.setChunkedStreamingMode(16384)
            DataOutputStream(connection.outputStream).use { out ->
                stream { bytes ->
                    check()
                    if (bytes.size > 4 * 1024 * 1024) throw LinkException(tr("This video frame is too large to share."))
                    out.writeInt(bytes.size)
                    out.write(bytes)
                    out.flush()
                }
            }
        }) { _, _ -> Unit }
    }
}
