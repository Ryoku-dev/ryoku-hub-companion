package dev.ryoku.hub

import dev.ryoku.hub.link.OfferedBuild
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.IOException

class GithubReleasesTest {
    private val hash = "ab".repeat(32)
    private fun release(version: String, asset: JSONObject.() -> Unit = {}) = JSONObject()
        .put("tag_name", "v$version")
        .put("draft", false)
        .put("prerelease", true)
        .put("assets", JSONArray().put(JSONObject()
            .put("name", "Ryoku-Hub-$version.apk")
            .put("digest", "sha256:$hash")
            .put("size", 24)
            .put("state", "uploaded")
            .apply(asset)))

    private fun choose(vararg releases: JSONObject) =
        GithubReleases.select(JSONArray(releases.toList()).toString(), "0.5.0")

    @Test fun newerNumericTagsIncludePublicPreviewsAndIgnoreDrafts() {
        val next = choose(release("0.5.10"), release("0.5.2"), release("1.0.0").put("draft", true))
        assertEquals(OfferedBuild("Ryoku-Hub-0.5.10.apk", hash, 24), next)
        assertEquals("Ryoku-Hub-1.0.0.apk", choose(release("0.10.0"), release("1.0.0"))?.name)
        assertNull(choose(release("0.5.0"), release("0.4.1")))
        assertNull(choose())
    }

    @Test fun onlyTheCanonicalTagAndMatchingAssetNameQualify() {
        listOf("00.6.0", "0.6", "0.6.1-pre", "1.0.0+build", "../0.6.0", "1.0.x", "0.10.00").forEach {
            assertNull(choose(release(it)))
        }
        assertNull(choose(release("1.0.0").put("tag_name", "1.0.0")))
        assertNull(choose(release("1.0.0") { put("name", "Ryoku-Hub-2.0.0.apk") }))
    }

    @Test fun releaseMustSupplyDigestAndBoundedSize() {
        val invalid = listOf(
            release("0.6.0") { remove("digest") },
            release("0.6.0") { put("digest", "sha512:$hash") },
            release("0.6.0") { put("digest", "sha256:1234") },
            release("0.6.0") { put("state", "starter") },
            release("0.6.0") { put("size", "24") },
            release("0.6.0") { put("size", 0) },
            release("0.6.0") { put("size", 128L * 1024 * 1024 + 1) }
        )
        invalid.forEach { assertThrows(IOException::class.java) { choose(release("0.5.1"), it) } }
        assertThrows(IOException::class.java) { GithubReleases.select("invalid", "0.5.0") }
    }

    @Test fun onlyTheOfficialRepoSuppliesTheApk() {
        val offer = choose(release("0.6.0") { put("browser_download_url", "https://example.invalid/app.apk") })!!
        assertEquals("https://github.com/Ryoku-dev/ryoku-hub-companion/releases/download/v0.6.0/Ryoku-Hub-0.6.0.apk",
            GithubReleases.assetUrl(offer).toString())
        listOf("../other.apk", "Ryoku-Hub-0.6.0.apk?x", "Ryoku-Hub-0.6.0.apk/../../other").forEach {
            assertThrows(IOException::class.java) { GithubReleases.assetUrl(offer.copy(name = it)) }
        }
    }

    @Test fun redirectsAreLimitedToTheGitHubAssetCdn() {
        val host = "release-assets.githubusercontent.com"
        val signed = "https://$host/github-production-release-asset/1/a?name=a%20b&key=example"
        assertEquals(signed, GithubReleases.redirect(signed).toString())
        listOf(null, "http://$host/a", "https://$host.invalid/a", "https://$host@other.invalid/a",
            "https://other.invalid@$host/a", "https://$host:444/a", "//host/path", "https://github.com/file",
            "file:///tmp/update", "https://$host/a#fragment", "https://$host/bad path").forEach {
            assertThrows(IOException::class.java) { GithubReleases.redirect(it) }
        }
    }

    @Test fun responseLimitsApplyWhenTheServerOmitsTheContentLength() {
        fun copy(count: Int, expected: Long?) = ByteArrayOutputStream().also {
            GithubReleases.copy(ByteArray(count).inputStream(), it, expected)
        }.size()
        assertEquals(10, copy(10, 10))
        assertThrows(IOException::class.java) { copy(9, 10) }
        assertThrows(IOException::class.java) { copy(11, 10) }
        assertThrows(IOException::class.java) { copy(2 * 1024 * 1024 + 1, null) }
    }
}
