package dev.ryoku.hub

import dev.ryoku.hub.link.LinkException
import dev.ryoku.hub.link.OfferedBuild
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.net.URISyntaxException
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal object GithubReleases {
    private const val repo = "Ryoku-dev/ryoku-hub-companion"
    private const val index = "https://api.github.com/repos/$repo/releases?per_page=30"
    private const val number = "(0|[1-9][0-9]{0,8})"
    private val version = Regex("$number\\.$number\\.$number")
    private val filename = Regex("Ryoku-Hub-($version)\\.apk")

    fun latest(): OfferedBuild? {
        val data = ByteArrayOutputStream()
        fetch(URL(index), data, null)
        return select(data.toString("UTF-8"), BuildConfig.VERSION_NAME)
    }

    fun download(offer: OfferedBuild, target: File) {
        val url = assetUrl(offer)
        target.outputStream().use { fetch(url, it, offer.bytes) }
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
        override fun compareTo(other: Version) = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    }

    private fun parse(value: String) = version.matchEntire(value)?.destructured?.let { (major, minor, patch) ->
        Version(major.toInt(), minor.toInt(), patch.toInt())
    }

    internal fun select(data: String, installed: String): OfferedBuild? {
        try {
            val releases = JSONArray(data)
            var highest = parse(installed) ?: throw LinkException(tr("Couldn’t identify this version of Hub."))
            var selected: JSONObject? = null
            for (i in 0 until releases.length()) {
                val release = releases.getJSONObject(i)
                if (release.opt("draft") != false) continue
                val tag = release.optString("tag_name")
                if (!tag.startsWith("v")) continue
                val label = tag.drop(1)
                val candidate = parse(label) ?: continue
                if (candidate <= highest) continue
                val assets = release.getJSONArray("assets")
                for (j in 0 until assets.length()) {
                    val asset = assets.getJSONObject(j)
                    if (asset.optString("name") != "Ryoku-Hub-$label.apk") continue
                    highest = candidate
                    selected = asset
                    break
                }
            }
            val asset = selected ?: return null
            val digest = asset.optString("digest")
            val bytes = asset.opt("size")
            if (asset.optString("state") != "uploaded" || !digest.startsWith("sha256:") ||
                (bytes !is Long && bytes !is Int)) invalid()
            val offer = OfferedBuild(asset.getString("name"), digest.removePrefix("sha256:"), (bytes as Number).toLong())
            if (!validOffer(offer)) invalid()
            return offer
        } catch (_: JSONException) {
            throw LinkException(tr("Couldn’t read Ryoku Hub releases on GitHub."))
        }
    }

    private fun invalid(): Nothing = throw LinkException(tr("GitHub has no verified size or SHA-256 for this update."))

    internal fun assetUrl(offer: OfferedBuild): URL {
        val label = filename.matchEntire(offer.name)?.groupValues?.get(1)
        if (label == null || !validOffer(offer)) invalid()
        return URL("https://github.com/$repo/releases/download/v$label/${offer.name}")
    }

    internal fun redirect(location: String?): URL {
        val uri = try { URI(location.orEmpty()) } catch (_: URISyntaxException) { null }
        if (uri?.scheme != "https" || uri.rawAuthority != "release-assets.githubusercontent.com" ||
            uri.rawFragment != null || uri.rawPath.isNullOrEmpty())
            throw LinkException(tr("GitHub redirected to an unexpected address."))
        return uri.toURL()
    }

    private fun fetch(start: URL, out: OutputStream, bytes: Long?) {
        var url = start
        for (hop in 0..2) {
            val connection = url.openConnection() as HttpsURLConnection
            try {
                connection.apply {
                    instanceFollowRedirects = false
                    useCaches = false
                    connectTimeout = 8000
                    readTimeout = 15000
                    setRequestProperty("User-Agent", "Ryoku-Hub/${BuildConfig.VERSION_NAME}")
                    setRequestProperty("Accept-Encoding", "identity")
                    if (bytes == null) {
                        setRequestProperty("Accept", "application/vnd.github+json")
                        setRequestProperty("X-GitHub-Api-Version", "2026-03-10")
                    }
                }
                when (connection.responseCode) {
                    200 -> return connection.inputStream.use { copy(it, out, bytes) }
                    301, 302, 303, 307, 308 -> {
                        if (bytes == null || hop == 2) throw LinkException(tr("Unexpected redirect from GitHub."))
                        url = redirect(connection.getHeaderField("Location"))
                    }
                    403, 429 -> throw LinkException(tr("GitHub declined the request. Try again later."))
                    else -> throw LinkException(tr("Couldn’t get this release from GitHub."))
                }
            } finally {
                connection.disconnect()
            }
        }
    }

    internal fun copy(input: InputStream, out: OutputStream, bytes: Long?) {
        val limit = bytes ?: 2L * 1024 * 1024
        val duration = if (bytes == null) 30L else 300L
        val start = System.nanoTime()
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            if (Thread.currentThread().isInterrupted || System.nanoTime() - start > duration * 1_000_000_000L)
                throw LinkException(tr("The GitHub request timed out."))
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > limit) throw LinkException(tr("GitHub returned more data than expected."))
            out.write(buffer, 0, count)
        }
        if (bytes != null && total != bytes) throw LinkException(tr("The APK download was incomplete."))
    }
}
