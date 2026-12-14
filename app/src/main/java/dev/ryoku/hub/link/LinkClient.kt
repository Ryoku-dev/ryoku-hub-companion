package dev.ryoku.hub.link

import android.content.Context
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import javax.net.ssl.SSLException

class LinkClient(context: Context) {
    private val app = context.applicationContext
    private val store by lazy { PeerStore.get(app) }

    suspend fun peers(): List<Peer> = io { store.peers() }
    suspend fun forget(peer: Peer): Unit = io {
        val desktop = store.bridge(peer)
        store.forget(peer)
        try {
            desktop.json("pair", method = "DELETE")
        } catch (_: IOException) { }
    }

    suspend fun pair(uri: String, name: String = Build.MODEL): Peer = io {
        val invite = invitation(uri)
        val desktop = store.pairing(invite)
        val body = JSONObject().put("code", invite.code).put("name", name.trim().take(40).ifBlank { "Android" })
        val result = desktop.json("pair", body)
        val token = result.getString("token")
        val peer = Peer(result.getString("id"), result.getString("name"), invite.host, invite.port, invite.pin)
        if (!validSecret.matches(token) || !validId.matches(peer.id)) {
            throw LinkException("This pairing code isn’t compatible with Ryoku Hub.")
        }
        store.put(peer, token)
        peer
    }

    suspend fun status(peer: Peer): Status = io {
        val data = store.bridge(peer).json("status")
        val inbox = data.optJSONArray("inbox")
        Status(
            name = data.getString("name"),
            style = data.optString("style", "material"),
            dark = data.optBoolean("dark", true),
            accent = data.optString("accent"),
            clipboard = data.optBoolean("clipboard"),
            files = data.optBoolean("files"),
            controls = data.optBoolean("controls"),
            volume = data.optInt("volume").coerceIn(0, 100),
            muted = data.optBoolean("muted"),
            battery = data.optInt("battery", -1).coerceIn(-1, 100),
            nowPlaying = data.optString("nowPlaying"),
            artist = data.optString("artist"),
            playing = data.optBoolean("playing"),
            inbox = if (inbox == null) emptyList() else List(inbox.length()) { index ->
                val row = inbox.getJSONObject(index)
                RemoteFile(row.getString("id"), safeName(row.getString("name")), row.getLong("size"))
            }
        )
    }

    suspend fun clipboard(peer: Peer): String = io {
        val text = store.bridge(peer).json("clipboard").getString("text")
        checkClipboard(text)
        text
    }

    suspend fun setClipboard(peer: Peer, text: String): Unit = io {
        checkClipboard(text)
        store.bridge(peer).json("clipboard", JSONObject().put("text", text))
    }

    suspend fun control(peer: Peer, action: String, value: Int = 0): Unit = io {
        store.bridge(peer).json("control", JSONObject().put("action", action).put("value", value))
    }

    suspend fun send(peer: Peer, uri: Uri, progress: Progress = { _, _ -> }): String = io {
        store.bridge(peer).upload(app.contentResolver, uri, progress)
    }

    suspend fun receive(peer: Peer, file: RemoteFile, progress: Progress = { _, _ -> }): Uri = io {
        store.bridge(peer).download(app, file, null, progress)
    }

    suspend fun receiveTo(peer: Peer, file: RemoteFile, uri: Uri, progress: Progress = { _, _ -> }): Uri = io {
        store.bridge(peer).download(app, file, uri, progress)
    }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (error: LinkException) {
            throw error
        } catch (_: SSLException) {
            throw LinkException("Couldn’t verify this computer. Check the pairing code.")
        } catch (_: GeneralSecurityException) {
            throw LinkException("Unlock your phone to access paired computers.")
        } catch (_: SecurityException) {
            throw LinkException("Access was denied. Check permissions and try again.")
        } catch (_: IllegalArgumentException) {
            throw LinkException("That item is unavailable. Choose it again.")
        } catch (_: FileNotFoundException) {
            throw LinkException("That file is no longer available.")
        } catch (_: SocketTimeoutException) {
            throw LinkException("The computer took too long to respond.")
        } catch (_: JSONException) {
            throw LinkException("The computer sent an unreadable response.")
        } catch (_: IOException) {
            throw LinkException("Check that both devices are on the same network and Hub is enabled.")
        }
    }
}

internal fun checkClipboard(text: String) {
    if (text.length > MAX_CLIP || text.toByteArray().size > MAX_CLIP) {
        throw LinkException("Select less text. The clipboard limit is 256 KB.")
    }
}
