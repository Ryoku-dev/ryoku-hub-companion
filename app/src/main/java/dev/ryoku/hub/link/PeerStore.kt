package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import android.content.Context
import android.os.BatteryManager
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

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
    private val vault = AtomicFile(File(context.noBackupFilesDir, "peers.gcm"))
    private val key by lazy {
        val alias = "dev.ryoku.hub.pairing"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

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
            vault.readFully()
        } catch (_: FileNotFoundException) {
            return emptyMap()
        }
        if (raw.size < 28) throw LinkException(tr("The pairing record is damaged. Reset the app and pair again."))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, raw, 0, 12))
        val records = JSONArray(String(cipher.doFinal(raw, 12, raw.size - 12), Charsets.UTF_8))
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
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val output = vault.startWrite()
        try {
            output.write(cipher.iv)
            output.write(cipher.doFinal(data.toString().toByteArray()))
            vault.finishWrite(output)
        } catch (error: Exception) {
            vault.failWrite(output)
            throw error
        }
        connections.clear()
        cache = rows
    }
}
