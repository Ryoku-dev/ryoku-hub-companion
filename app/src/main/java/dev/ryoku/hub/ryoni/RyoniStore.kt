package dev.ryoku.hub.ryoni

import android.content.Context
import android.security.keystore.KeyPermanentlyInvalidatedException
import dev.ryoku.hub.link.GcmVault
import dev.ryoku.hub.link.keystoreKey
import dev.ryoku.hub.link.newDataKey
import dev.ryoku.hub.link.validId
import dev.ryoku.hub.link.writeBytes
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.GeneralSecurityException
import java.security.ProviderException
import javax.crypto.AEADBadTagException
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec

// The desktop's own JSON, plus the moment the phone wrote it.
internal data class Saved(val body: JSONObject, val savedAt: Long)

private const val dataAlias = "dev.ryoku.hub.ryoni"
private const val threadKeep = 60

// What the phone remembers of one computer, so Ryoni opens with words on the screen instead of a
// spinner. Every file holds the desktop's answer as it arrived, sealed, and is read back by the same
// parsers as a live answer, so there is one format. A file that cannot be opened is deleted and
// counts as never saved, so no answer here can crash the app. With no data key the store keeps
// nothing: reads answer as if it never met this computer, writes say they did not happen.
internal class RyoniStore private constructor(private val root: File, private val seal: GcmVault?) {
    // False when the phone would not give its key. A later call may get one.
    val holds: Boolean
        get() = seal != null

    fun open(peer: String): Saved? {
        val file = File(folder(peer), "index.gcm")
        return file.json()?.let { Saved(it, file.lastModified()) }
    }

    fun saveIndex(peer: String, body: JSONObject): Boolean = write(File(folder(peer), "index.gcm"), body.toString())

    fun engines(peer: String): JSONObject? = File(folder(peer), "engines.gcm").json()

    fun saveEngines(peer: String, body: JSONObject): Boolean = write(File(folder(peer), "engines.gcm"), body.toString())

    // The page as it was written, with the moment it was written.
    fun thread(peer: String, id: String): Saved? {
        val file = threadFile(peer, id)
        return file.json()?.let { Saved(it, file.lastModified()) }
    }

    fun usage(peer: String): Saved? {
        val file = File(folder(peer), "usage.gcm")
        return file.json()?.let { Saved(it, file.lastModified()) }
    }

    fun saveUsage(peer: String, body: JSONObject): Boolean = write(File(folder(peer), "usage.gcm"), body.toString())

    // Only the newest page of a thread is kept, and only of the sixty threads written last.
    fun saveThread(peer: String, id: String, body: JSONObject): Boolean {
        val file = threadFile(peer, id)
        if (!write(file, body.toString())) return false
        val dir = file.parentFile ?: return true
        dir
            .listFiles { item -> item.isFile && item.name.endsWith(".gcm") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(threadKeep)
            ?.forEach { it.delete() }
        return true
    }

    fun dropThread(peer: String, id: String) {
        threadFile(peer, id).delete()
    }

    // What the person last chose for a new thread. The phone's own, like a draft.
    fun choice(peer: String): JSONObject? = File(folder(peer), "choice.gcm").json()

    fun saveChoice(peer: String, body: JSONObject): Boolean = write(File(folder(peer), "choice.gcm"), body.toString())

    // One file holds every draft: the key is a thread id, or empty for the new task box.
    fun drafts(peer: String): Map<String, String> =
        File(folder(peer), "drafts.gcm").json()?.let { box -> box.keys().asSequence().associateWith { box.optString(it) } }
            ?: emptyMap()

    fun saveDrafts(peer: String, rows: Map<String, String>): Boolean = write(File(folder(peer), "drafts.gcm"), JSONObject(rows).toString())

    // Files picked in a box and not yet sent, by thread id, empty for the new task box.
    fun files(peer: String): Map<String, List<Attachment>> =
        File(folder(peer), "files.gcm").json()?.let { box -> box.keys().asSequence().associateWith { filesFrom(box.optJSONArray(it)) } }
            ?: emptyMap()

    fun saveFiles(peer: String, rows: Map<String, List<Attachment>>): Boolean {
        val file = File(folder(peer), "files.gcm")
        if (rows.isEmpty()) return file.delete() || !file.exists()
        return write(file, JSONObject().also { box -> rows.forEach { (thread, files) -> box.put(thread, files.filesJson()) } }.toString())
    }

    // A job is on disk before the caller is told it is queued, so a crash cannot lose an order. The
    // folder says whose it is: one still written for an older pairing was moved here and not rewritten.
    fun jobs(peer: String): List<OutboxJob> =
        File(folder(peer), "jobs")
            .listFiles()
            ?.mapNotNull { file ->
                file.name
                    .removeSuffix(".gcm")
                    .takeIf { it.matches(validId) }
                    ?.let { file.json() }
                    // Words that are not a job never become one, so the file goes.
                    ?.let { jobFrom(it.toString()).also { job -> if (job == null) file.delete() } }
                    ?.let { if (it.peer == peer) it else repaired(it, peer) }
            }?.sortedBy { it.created } ?: emptyList()

    // Every computer the phone still holds orders for, so the outbox shows at startup.
    fun remembered(): List<String> = root.list()?.filter { it.matches(validId) && File(root, it).isDirectory } ?: emptyList()

    fun allJobs(): List<OutboxJob> = remembered().flatMap { jobs(it) }

    fun saveJob(job: OutboxJob): Boolean = write(jobFile(job.peer, job.id), job.json().toString())

    fun dropJob(peer: String, id: String) {
        jobFile(peer, id).delete()
    }

    // A shared file waiting for its computer, sealed a piece at a time so it never sits whole in memory.
    // Gives the bytes kept, -1 when it is over the limit, or null when it could not be read or written.
    fun saveBlob(peer: String, id: String, source: InputStream, limit: Long): Long? {
        val vault = seal ?: return null
        val file = blobFile(peer, id)
        val temp = File(file.path + ".tmp")
        try {
            val dir = file.parentFile ?: return null
            if (!dir.isDirectory && !dir.mkdirs() && !dir.isDirectory) return null
            var total = 0L
            FileOutputStream(temp).use { out ->
                val buffer = ByteArray(pieceBytes)
                while (true) {
                    var filled = 0
                    while (filled < buffer.size) {
                        val n = source.read(buffer, filled, buffer.size - filled)
                        if (n < 0) break
                        filled += n
                    }
                    if (filled == 0) break
                    total += filled
                    if (total > limit) return -1
                    val sealed = vault.seal(buffer.copyOf(filled))
                    DataOutputStream(out).writeInt(sealed.size)
                    out.write(sealed)
                }
                out.fd.sync()
            }
            return if (temp.renameTo(file)) total else null
        } catch (error: IOException) {
            return null
        } catch (error: SecurityException) {
            return null
        } catch (error: GeneralSecurityException) {
            return null
        } finally {
            temp.delete()
        }
    }

    fun openBlob(peer: String, id: String): InputStream? {
        val vault = seal ?: return null
        val file = blobFile(peer, id)
        return if (file.isFile) Pieces(vault, DataInputStream(file.inputStream())) else null
    }

    fun dropBlob(peer: String, id: String) {
        blobFile(peer, id).delete()
    }

    // A copy no order names is left from a phone that died between the two. An order this moment cannot
    // read may still name one, so then nothing is touched.
    fun sweepBlobs(peer: String) {
        val orders = File(folder(peer), "jobs").listFiles()?.count { it.name.endsWith(".gcm") } ?: 0
        val named = jobs(peer)
        if (seal == null || named.size != orders) return
        val keep = named.mapTo(HashSet()) { "${it.blob}.gcm" }
        File(folder(peer), "files").listFiles()?.filterNot { it.name in keep }?.forEach { it.delete() }
    }

    // A send may have been lost with its answer, so jobs and drafts stay; the rest is not worth keeping.
    fun clearContent(peer: String) {
        File(folder(peer), "index.gcm").delete()
        File(folder(peer), "engines.gcm").delete()
        File(folder(peer), "usage.gcm").delete()
        File(folder(peer), "threads").deleteRecursively()
    }

    // Everything of one computer goes over to the id a new pairing gave it: drafts, picked files and kept
    // copies as they are, each order rewritten for its new address.
    fun move(from: String, to: String): Boolean {
        if (!folder(from).renameTo(folder(to))) return false
        jobs(to).forEach { saveJob(repaired(it, to)) }
        return true
    }

    fun forget(peer: String) {
        folder(peer).deleteRecursively()
    }

    private fun folder(peer: String): File {
        require(peer.matches(validId)) { "peer id must be 32 hex" }
        return File(root, peer)
    }

    private fun threadFile(peer: String, id: String): File = File(folder(peer), "threads").resolve(item(id))

    private fun blobFile(peer: String, id: String): File = File(folder(peer), "files").resolve(item(id))

    private fun jobFile(peer: String, id: String): File = File(folder(peer), "jobs").resolve(item(id))

    private fun item(id: String): String {
        require(id.matches(validId)) { "item id must be 32 hex" }
        return "$id.gcm"
    }

    private fun File.json(): JSONObject? {
        val text = read(this) ?: return null
        val box = runCatching { JSONObject(text) }.getOrNull()
        if (box == null) delete()
        return box
    }

    private fun read(file: File): String? {
        val vault = seal ?: return null
        val bytes =
            try {
                if (!file.isFile) return null
                file.readBytes()
            } catch (error: IOException) {
                return null
            } catch (error: SecurityException) {
                return null
            }
        return try {
            String(vault.open(bytes))
        } catch (error: GeneralSecurityException) {
            file.delete() // bytes this key cannot open are not a file anyone can use
            null
        } catch (error: IllegalArgumentException) {
            file.delete() // sealed bytes of the wrong shape
            null
        } catch (error: ProviderException) {
            null // a provider that threw is a bad moment, not a broken file
        }
    }

    // Sealed, then written beside the file, synced and renamed over it. A rename that cannot happen,
    // from a full disk or a folder that will not take it, leaves what was there exactly as it was.
    private fun write(file: File, text: String): Boolean {
        val vault = seal ?: return false
        val bytes =
            try {
                vault.seal(text.toByteArray())
            } catch (error: GeneralSecurityException) {
                return false
            }
        return writeBytes(file, bytes)
    }

    companion object {
        // master is the phone's own key, or null when the keystore would not answer. A key.gcm that no
        // key of ours opens is worn: a fresh data key takes its place, and files sealed with the old one
        // read as damaged and go away. Anything else, a folder that will not take a write or a keystore
        // that is tired, touches no file and keeps nothing for now, so a bad moment on the way home
        // cannot empty the memory and the next call may get a key again.
        internal fun made(root: File, master: SecretKey?): RyoniStore {
            if (master == null) return RyoniStore(root, null)
            val vault = GcmVault(master)
            val marker = File(root, keyName)
            val held = held(vault, marker)
            if (held.tired) return RyoniStore(root, null)
            if (held.data != null) return RyoniStore(root, GcmVault(held.data))
            val fresh = newDataKey()
            val bytes =
                try {
                    vault.seal(fresh.encoded)
                } catch (error: Exception) {
                    // The keystore would not seal this key, so nothing is kept for now and no file is
                    // touched: a later call may get a key.
                    return RyoniStore(root, null)
                }
            // A key that never reached the disk would strand every file written with it.
            if (!writeBytes(marker, bytes)) return RyoniStore(root, null)
            return RyoniStore(root, GcmVault(fresh))
        }

        private class Held(val data: SecretKey?, val tired: Boolean)

        private fun held(vault: GcmVault, marker: File): Held {
            if (!marker.isFile) return Held(null, false)
            val bytes =
                try {
                    marker.readBytes()
                } catch (error: IOException) {
                    return Held(null, true)
                } catch (error: SecurityException) {
                    return Held(null, true)
                }
            val raw =
                try {
                    vault.open(bytes)
                } catch (error: GeneralSecurityException) {
                    return Held(null, !wornOut(error))
                } catch (error: RuntimeException) {
                    // A provider that threw, or a keystore in a bad mood, says nothing about the key.
                    return Held(null, true)
                }
            return if (raw.size != keyBytes) Held(null, false) else Held(SecretKeySpec(raw, "AES"), false)
        }
    }
}

private const val pieceBytes = 256 * 1024

// The pieces of a kept file, opened one after the other as they are read.
private class Pieces(private val vault: GcmVault, private val source: DataInputStream) : InputStream() {
    private var piece = ByteArray(0)
    private var at = 0

    override fun read(): Int {
        val one = ByteArray(1)
        return if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff
    }

    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        while (at == piece.size) {
            val first = source.read()
            if (first < 0) return -1
            val size = (first shl 24) or (source.readUnsignedByte() shl 16) or source.readUnsignedShort()
            if (size !in 1..pieceBytes + 64) throw IOException("damaged piece")
            val sealed = ByteArray(size).also { source.readFully(it) }
            piece = try {
                vault.open(sealed)
            } catch (error: GeneralSecurityException) {
                throw IOException(error)
            }
            at = 0
        }
        val n = minOf(len, piece.size - at)
        piece.copyInto(buffer, off, at, at + n)
        at += n
        return n
    }

    override fun close() = source.close()
}

// Whether a sealed data key is worn out or only resting. A key that cannot open what it sealed is worn:
// a fresh one takes its place, and what the old one sealed reads as damaged and goes. Everything else,
// a block size nobody expected or a provider that threw, means the phone is confused right now: touch no
// file, keep nothing for now, and let the next call ask again.
internal fun wornOut(error: Throwable) = error is AEADBadTagException || error is KeyPermanentlyInvalidatedException

private const val keyName = "key.gcm"
private const val keyBytes = 32

// The store is one per process: a screen and the link code must not seal with two different keys. A
// phone that would not give its key is not kept as the answer, so a later call can get one.
private val sharedLock = Any()
private var shared: RyoniStore? = null

// On the disk Android keeps out of backups. The random data key sits sealed in ryoni/key.gcm beside
// the per computer folders, so deleting one folder ends what the phone remembered of that computer,
// and a copy of these files on another machine is a bag of bytes nobody can open.
internal fun ryoniStore(context: Context): RyoniStore {
    val kept = shared
    if (kept != null) return kept
    return synchronized(sharedLock) {
        val made = RyoniStore.made(File(context.noBackupFilesDir, "ryoni"), keystore())
        if (made.holds) shared = made
        made
    }
}

// Asked on first use, off the main thread by every caller we have.
private fun keystore(): SecretKey? =
    try {
        keystoreKey(dataAlias)
    } catch (error: Exception) { // a keystore that will not answer, provider trouble included
        null
    }


