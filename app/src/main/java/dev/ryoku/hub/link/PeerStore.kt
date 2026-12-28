package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import android.content.Context
import android.os.BatteryManager
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

internal class PeerStore private constructor(context: Context) {
    companion object {
        private var instance: PeerStore? = null
        @Synchronized fun get(context: Context) = instance ?: PeerStore(context).also { instance = it }
    }

    private val battery = context.getSystemService(BatteryManager::class.java)
    private fun power(): Pair<Int,Boolean>? {
        val level = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        return if (level in 0..100) level to battery.isCharging else null
    }

    private val connections = mutableMapOf<Pair<String, String>, Bridge>()
    private val file = AtomicFile(File(context.noBackupFilesDir, "peers.gcm"))
    private val seal by lazy { GcmVault(keystoreKey("dev.ryoku.hub.pairing")) }

    @Synchronized fun peers() = records().keys.toList()
    private fun stored(peer: Peer) = records().entries.find { it.key.id == peer.id && it.key.pin == peer.pin }
        ?: throw LinkException(tr("Pair this computer again."), 401)

    @Synchronized fun addresses(peer: Peer): List<String> {
        val saved = stored(peer).key
        return verifiedRoutes(saved.host, saved.alternatives)
    }

    @Synchronized fun bridge(peer: Peer, host: String? = null): Bridge {
        val (saved, token) = stored(peer)
        val address = host ?: saved.host
        require(address == saved.host || address in saved.alternatives)
        return connections.getOrPut(saved.id to address) { Bridge(address, saved.port, saved.pin, token, ::power) }
    }

    @Synchronized fun connected(peer: Peer, host: String, advertised: List<String>) {
        val (saved, token) = stored(peer)
        val routes = verifiedRoutes(host, advertised.ifEmpty { addresses(peer) })
        val updated = saved.copy(host = host, alternatives = routes.drop(1))
        if (saved != updated) put(updated, token)
    }

    @Synchronized fun pairing(invite: Invitation): Bridge {
        val previous = records().entries.firstOrNull { it.key.pin == invite.pin }?.value
        return Bridge(invite.host, invite.port, invite.pin, previous)
    }

    @Synchronized fun put(peer: Peer, token: String) {
        val updated = records().filterKeys { it.pin != peer.pin } + (peer to token)
        save(updated)
    }

    @Synchronized fun forget(peer: Peer) = save(records() - stored(peer).key)

    private var cache: Map<Peer, String>? = null
    private fun records(): Map<Peer, String> = cache ?: load().also { cache = it }

    private fun load(): Map<Peer, String> {
        val raw = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return emptyMap()
        }
        if (raw.size < 28) throw LinkException(tr("The pairing record is damaged. Reset the app and pair again."))
        val records = JSONArray(String(seal.open(raw), Charsets.UTF_8))
        return (0 until records.length()).associate {
            val row = records.getJSONObject(it)
            val routes = row.optJSONArray("alternatives") ?: JSONArray()
            Peer(row.getString("id"), row.getString("name"), row.getString("host"),
                row.getInt("port"), row.getString("pin"), List(routes.length()) { i -> routes.getString(i) }) to row.getString("token")
        }
    }

    private fun save(rows: Map<Peer, String>) {
        val data = JSONArray()
        for ((peer, token) in rows) {
            data.put(JSONObject().put("id", peer.id).put("host", peer.host).put("port", peer.port)
                .put("alternatives", JSONArray(peer.alternatives))
                .put("name", peer.name).put("pin", peer.pin).put("token", token))
        }
        val output = file.startWrite()
        try {
            output.write(seal.seal(data.toString().toByteArray()))
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
        connections.clear()
        cache = rows
    }
}
