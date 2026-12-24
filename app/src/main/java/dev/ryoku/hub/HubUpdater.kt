package dev.ryoku.hub

import android.content.Context
import android.content.pm.PackageManager
import dev.ryoku.hub.link.*
import dev.ryoku.hub.ui.Release
import kotlinx.coroutines.*
import java.io.File
import java.io.IOException
import java.security.MessageDigest

internal class HubUpdater(
    private val app: Context, private val scope: CoroutineScope, private val client: LinkClient,
    private val publish: (Release) -> Unit
) {
    private val installed by lazy { File(app.applicationInfo.sourceDir).sha256() }
    private var desktop: Pair<Peer,OfferedBuild>? = null
    private var webOffer: OfferedBuild? = null
    private var job: Job? = null
    private val folder = File(app.cacheDir,"updates")
    private var current = Release(BuildConfig.VERSION_NAME,BuildConfig.VERSION_CODE,BuildConfig.BUILD_TYPE)
    private var verified: File? = null

    init { publish(current) }

    fun update(peer: Peer?, build: OfferedBuild?) {
        val next = if (peer != null && build != null && validOffer(build)) peer to build else null
        if (next == desktop) return
        desktop = next
        if (!current.github) reset()
    }

    fun source(github: Boolean) {
        if (github == current.github) return
        current = current.copy(github = github)
        reset()
    }

    private fun reset() {
        job?.cancel()
        job = null
        verified = null
        webOffer = null
        publish(current)
        if (current.github) return
        val next = desktop ?: return
        job = scope.launch {
            val offer = next.second
            val same = withContext(Dispatchers.IO) {
                folder.listFiles()?.filter { it.name != "${offer.digest}.apk" }?.forEach { it.delete() }
                try { installed == offer.digest } catch (_: IOException) { false }
            }
            publish(if (same) current.copy(checked = true) else current.copy(offer = offer.name, bytes = offer.bytes))
        }
    }

    fun check() {
        if (job?.isActive == true) return
        val peer = if (current.github) null else desktop?.first ?: return
        val offer = if (current.github) webOffer else desktop?.second
        if (offer == null) {
            if (current.github) lookup()
            return
        }
        verified = null
        val label = current.copy(offer = offer.name, bytes = offer.bytes)
        job = scope.launch {
            val target = File(folder,"${offer.digest}.apk")
            publish(label.copy(loading = true))
            try {
                val version = withContext(Dispatchers.IO) {
                    if (!folder.isDirectory && !folder.mkdirs()) throw IOException()
                    if (!target.exists() || target.sha256() != offer.digest) {
                        val temp = File.createTempFile("download-", ".part", folder)
                        try {
                            if (peer == null) GithubReleases.download(offer,temp)
                            else client.onDesktop(peer) {
                                request("update/${offer.digest}", "GET") { input, active ->
                                    temp.outputStream().use { transfer(input,it,offer.bytes,active) { _, _ -> } }
                                }
                            }
                            if (temp.sha256() != offer.digest) throw LinkException(tr("The APK changed. Check again."))
                            ensureActive()
                            if (!temp.renameTo(target)) throw IOException()
                        } finally { temp.delete() }
                    }
                    inspect(target)
                }
                if (version == null) {
                    webOffer = null
                    publish(current.copy(checked = true))
                }
                else {
                    verified = target
                    publish(label.copy(verifiedVersion = version))
                }
            } catch (error: IOException) {
                ensureActive()
                publish(label.copy(error = (error as? LinkException)?.message ?: tr("Couldn’t download this update. Check the connection and free space.")))
            } catch (_: SecurityException) {
                ensureActive()
                publish(label.copy(error = tr("Android couldn't verify this APK.")))
            }
        }
    }

    private fun lookup() {
        job = scope.launch {
            publish(current.copy(loading = true))
            try {
                val latest = withContext(Dispatchers.IO) { GithubReleases.latest() }
                webOffer = latest
                publish(if (latest == null) current.copy(checked = true)
                    else current.copy(offer = latest.name, bytes = latest.bytes))
            } catch (error: IOException) {
                ensureActive()
                publish(current.copy(error = (error as? LinkException)?.message ?: tr("Can’t reach GitHub. Try again later.")))
            }
        }
    }

    fun installerFile(): File? = verified?.takeIf { it.isFile }

    @Suppress("DEPRECATION")
    private fun inspect(file: File): String? {
        val manager = app.packageManager
        val incoming = manager.getPackageArchiveInfo(file.path,PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw LinkException(tr("This APK is damaged or unsigned."))
        val local = manager.getPackageInfo(app.packageName,PackageManager.GET_SIGNING_CERTIFICATES)
        val actual = incoming.signingInfo?.apkContentsSigners?.toSet()
        val expected = local.signingInfo?.apkContentsSigners?.toSet()
        if (incoming.packageName != app.packageName || actual.isNullOrEmpty() || actual != expected)
            throw LinkException(tr("This APK doesn’t match the app and signing key installed on this phone."))
        if (incoming.longVersionCode <= local.longVersionCode) return null
        return incoming.versionName ?: "build ${incoming.longVersionCode}"
    }
}

internal fun validOffer(build: OfferedBuild) =
    build.digest.matches(Regex("[0-9a-f]{64}")) && build.bytes in 1..(128L * 1024 * 1024)

private fun File.sha256(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteArray(65536)
    inputStream().use { stream ->
        while (true) {
            val count = stream.read(buffer)
            if (count < 0) break
            digest.update(buffer,0,count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}
