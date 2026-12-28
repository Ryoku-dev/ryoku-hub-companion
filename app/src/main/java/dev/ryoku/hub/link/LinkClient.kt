package dev.ryoku.hub.link

import dev.ryoku.hub.ryoni.ryoniDesk
import dev.ryoku.hub.tr
import android.content.Context
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import android.net.Uri
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.net.SocketTimeoutException
import java.security.GeneralSecurityException
import javax.net.ssl.SSLException

class LinkClient(context: Context) {
    private val app = context.applicationContext
    private val store by lazy { PeerStore.get(app) }

    internal suspend fun <T> onDesktop(peer: Peer, block: suspend Bridge.() -> T): T =
        io { store.bridge(peer).block() }

    suspend fun peers(): List<Peer> = io { store.peers() }
    suspend fun forget(peer: Peer): Unit = io {
        val desktop = store.bridge(peer)
        store.forget(peer)
        ryoniDesk(app, this).forget(peer.id)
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
            throw LinkException(tr("This pairing code isn’t compatible with Ryoku Hub."))
        }
        val replaced = store.peers().filter { it.pin == peer.pin && it.id != peer.id }
        store.put(peer, token)
        // The same certificate is the same computer: what it is still owed goes over to the new id.
        replaced.forEach { ryoniDesk(app, this).moved(it.id, peer.id) }
        peer
    }

    suspend fun status(peer: Peer, route: String? = null): Status = io {
        val hosts = store.addresses(peer).filter { route == null || networkKind(it) == route }
        val (host, data) = readSavedRoutes(hosts) { store.bridge(peer, it).json("status") }
        val routes = data.optJSONArray("networks")
        val advertised = routes?.let { list -> List(list.length()) { list.getJSONObject(it).optString("host") } }.orEmpty()
        val status = snapshot(data, host)
        currentCoroutineContext().ensureActive()
        store.connected(peer, host, advertised)
        status
    }

    private fun snapshot(data: JSONObject, host: String): Status {
        return Status(
            name = data.getString("name"),
            route = when {
                host == "10.0.2.2" && Build.MODEL.contains("sdk", true) -> "Emulator"
                networkKind(host) == "tailscale" -> "Tailscale"
                else -> "LAN"
            },
            hasPlayer = data.optBoolean("hasPlayer",data.optString("nowPlaying").isNotBlank()),
            canLaunchTunes = data.optBoolean("canLaunchTunes"),
            preview = data.optBoolean("preview"),
            wallpaper = data.optString("wallpaper"),
            cpu = data.optInt("cpu",-1).coerceIn(-1,100),
            memoryUsed = data.optLong("memoryUsed"),
            memoryTotal = data.optLong("memoryTotal"),
            diskUsed = data.optLong("diskUsed"),
            diskTotal = data.optLong("diskTotal"),
            style = data.optString("style", "material"),
            dark = data.optBoolean("dark", true),
            accent = data.optString("accent"),
            clipboard = data.optBoolean("clipboard"),
            files = data.optBoolean("files"),
            music = data.optBoolean("music"),
            binder = data.optBoolean("binder"), mirror = data.optBoolean("mirror"),
            ryoni = data.optBoolean("ryoni"), reviews = data.optBoolean("reviews"),
            screenPhase = data.optString("screenPhase"),
            screen = data.optBoolean("screen"), directTouch = data.optBoolean("directTouch"),
            input = data.optBoolean("input"),
            downloads = data.optBoolean("downloads"),
            bots = data.optBoolean("bots"),
            updates = data.optBoolean("updates"),
            build = data.optJSONObject("build")?.let { build ->
                OfferedBuild(safeName(build.getString("name")),build.getString("sha256"),build.getLong("bytes"))
            },
            tailscale = networkKind(host) == "tailscale" || data.optJSONArray("networks")?.let { routes ->
                (0 until routes.length()).any { networkKind(routes.getJSONObject(it).optString("host")) == "tailscale" }
            } == true,
            controls = data.optBoolean("controls"),
            locked = data.optBoolean("locked"),
            volume = data.optInt("volume").coerceIn(0, 100),
            muted = data.optBoolean("muted"),
            battery = data.optInt("battery", -1).coerceIn(-1, 100),
            nowPlaying = data.optString("nowPlaying"),
            artist = data.optString("artist"),
            playing = data.optBoolean("playing"),
            inbox = data.pending(),
            capture = if (data.optBoolean("files")) data.capture() else null
        )
    }

    internal suspend fun events(peer: Peer, revision: String, clips: Boolean): Events = io {
        val hosts = store.addresses(peer)
        val (host, events) = readSavedRoutes(hosts) { store.bridge(peer, it).events(revision, clips) }
        if (host != hosts.first()) {
            currentCoroutineContext().ensureActive()
            store.connected(peer, host, emptyList())
        }
        events
    }

    internal suspend fun decline(peer: Peer, id: String): Unit = io {
        if (validId.matches(id)) store.bridge(peer).json("capture/$id", method = "DELETE")
    }

    internal suspend fun photo(peer: Peer, id: String, file: java.io.File, progress: Progress) = io {
        store.bridge(peer).photo(id,file,progress)
    }

    internal suspend fun cacheSong(peer: Peer, file: RemoteFile, target: java.io.File, progress: Progress) = io {
        store.bridge(peer).cacheSong(file,target,progress)
    }

    internal suspend fun pauseTune(peer: Peer, id: String): Long = io {
        require(validId.matches(id))
        store.bridge(peer).json("tune/$id", JSONObject().put("action","pause")).getLong("positionMs")
    }

    internal suspend fun finishTune(peer: Peer, id: String): Unit = io {
        require(validId.matches(id))
        store.bridge(peer).json("files/$id", method = "DELETE")
    }

    suspend fun wallpaper(peer: Peer): ImageBitmap = io {
        store.bridge(peer).request("wallpaper", "GET") { input, check ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(32768)
            while (true) {
                check()
                val n = input.read(buffer)
                if (n < 0) break
                if (out.size() + n > 4 * 1024 * 1024) throw LinkException(tr("Wallpaper is too large."))
                out.write(buffer, 0, n)
            }
            val bytes = out.toByteArray()
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth !in 1..4096 || bounds.outHeight !in 1..4096 || bounds.outMimeType != "image/jpeg")
                throw LinkException(tr("Unable to display this wallpaper."))
            bounds.inJustDecodeBounds = false
            bounds.inSampleSize = (maxOf(bounds.outWidth,bounds.outHeight) / 1200).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)?.asImageBitmap()
                ?: throw LinkException(tr("Unable to display this wallpaper."))
        }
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

    suspend fun send(peer: Peer, uri: Uri, progress: Progress = { _, _ -> }, expected: UploadInfo? = null): String = io {
        store.bridge(peer).upload(app.contentResolver, uri, progress, expected)
    }

    // A file from the phone's own sealed copy.
    internal suspend fun upload(peer: Peer, name: String, size: Long, file: () -> java.io.InputStream?,
                                progress: Progress, landing: () -> Unit): Unit = io {
        store.bridge(peer).upload(name, size, progress, landing, file)
    }

    suspend fun receive(peer: Peer, file: RemoteFile, progress: Progress = { _, _ -> }): Uri = io {
        store.bridge(peer).download(app, file, null, progress)
    }

    suspend fun receiveTo(peer: Peer, file: RemoteFile, uri: Uri, progress: Progress = { _, _ -> }): Uri = io {
        store.bridge(peer).download(app, file, uri, progress)
    }

    private suspend fun <T> io(block: suspend () -> T): T = linkCall(block)
}

// What any failure on the way to a computer is told as. Outside the class so a test can reach it.
internal suspend fun <T> linkCall(block: suspend () -> T): T = withContext(Dispatchers.IO) {
    try {
        block()
    } catch (error: LinkException) {
        throw error
    } catch (error: SSLException) {
        // Also how a reset arrives after the request was sent, so it is asked whether it was.
        throw LinkException(tr("Couldn’t verify this computer. Check the pairing code."), reached = reachedBy(error))
    } catch (_: GeneralSecurityException) {
        throw LinkException(tr("Unlock your phone to access paired computers."))
    } catch (_: SecurityException) {
        throw LinkException(tr("Access was denied. Check permissions and try again."))
    } catch (_: IllegalArgumentException) {
        throw LinkException(tr("That item is unavailable. Choose it again."))
    } catch (_: FileNotFoundException) {
        throw LinkException(tr("That file is no longer available."))
    } catch (error: SocketTimeoutException) {
        throw LinkException(tr("The computer took too long to respond."), reached = reachedBy(error))
    } catch (error: JSONException) {
        throw LinkException(tr("The computer sent an unreadable response."), reached = true)
    } catch (error: IOException) {
        throw LinkException(tr("Check that Hub is on and both devices share a LAN or Tailscale network."), reached = reachedBy(error))
    }
}

internal fun checkClipboard(text: String) {
    if (text.length > MAX_CLIP || text.toByteArray().size > MAX_CLIP) {
        throw LinkException(tr("Select less text. The clipboard limit is 256 KB."))
    }
}
