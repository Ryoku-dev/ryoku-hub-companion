package dev.ryoku.hub.link

import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

class BridgeTest {
    @Test(timeout = 30_000) fun desktopRoundTrip() {
        val binary = System.getenv("RYOKU_HUB_BINARY")
        assumeTrue("Set RYOKU_HUB_BINARY to the desktop ryoku-hub executable", !binary.isNullOrBlank())
        val home = Files.createTempDirectory("hub-test").toFile()
        fun stub(name: String, command: String) = home.resolve(name).apply {
            writeText("#!/bin/sh\n$command\n")
            check(setExecutable(true))
        }
        fun launch(vararg args: String) = ProcessBuilder(binary, "mobile", *args).apply {
            environment().apply {
                clear()
                put("PATH", home.path)
                put("HOME", home.path)
            }
            directory(home)
            redirectError(ProcessBuilder.Redirect.INHERIT)
        }.start()
        fun cli(vararg args: String): JSONObject {
            val p = launch(*args)
            val text = p.inputStream.bufferedReader().use { it.readText() }
            check(p.waitFor() == 0)
            return JSONObject(text)
        }
        stub("ryoku-shell", "echo unlocked")
        stub("wpctl", "echo 'Volume: 0.25'")
        stub("wl-copy", "/bin/cat > clipboard")
        stub("wl-paste", "/bin/cat clipboard")
        val server = launch("serve", "--listen", "127.0.0.1:0")
        try {
            while (server.isAlive && !cli("status").getBoolean("running")) Thread.sleep(20)
            val invite = invitation(cli("pair", "--host", "127.0.0.1").getString("uri"))
            runBlocking {
                val wrong = Bridge(invite.host, invite.port, "00".repeat(32))
                val body = JSONObject().put("code", invite.code).put("name", "Phone")
                assertTrue(runCatching { wrong.json("pair", body) }.exceptionOrNull() is SSLException)
                val first = Bridge(invite.host, invite.port, invite.pin)
                val granted = first.json("pair", body)
                val replay = runCatching { first.json("pair", body) }.exceptionOrNull()
                assertEquals(401, (replay as LinkException).code)
                val link = Bridge(invite.host, invite.port, invite.pin, granted.getString("token"))
                assertEquals(25, link.json("status").getInt("volume"))
                val initial = link.events("",false)
                assertEquals(false,initial.clipboard)
                assertEquals(null,initial.capture)
                val album = home.resolve("Sketches").apply { mkdir() }
                val request = cli("capture",album.path)
                val requestId = request.getString("id")
                val pending = link.events(initial.revision,false)
                assertEquals("Sketches",pending.capture?.folder)
                assertEquals(requestId,pending.capture?.id)
                assertEquals(pending.capture, link.json("status").capture())
                val photo = home.resolve("example.jpg")
                photo.writeBytes(checkNotNull(javaClass.getResourceAsStream("/fixture.jpg")).use { it.readBytes() })
                val saved = link.photo(requestId,photo) { _,_ -> }
                assertArrayEquals(photo.readBytes(),album.resolve(saved).readBytes())
                val second = runCatching { link.photo(requestId,photo) { _,_ -> } }.exceptionOrNull()
                assertEquals(404,(second as LinkException).code)
                assertEquals(null,link.events(pending.revision,false).capture)
                val declined = cli("capture",album.path).getString("id")
                link.json("capture/$declined", method = "DELETE")
                assertEquals(null,link.json("status").capture())
                val clip = "text こんにちは\n"
                link.json("clipboard", JSONObject().put("text", clip))
                assertEquals(clip, link.json("clipboard").getString("text"))
                cli("allow", "clipboard", "off")
                val denied = runCatching { link.json("clipboard") }.exceptionOrNull()
                assertEquals(403, (denied as LinkException).code)
                val bytes = ByteArray(128_999) { it.toByte() }
                link.request("files?name=photo.bin", "POST", write = { connection, _ ->
                    connection.doOutput = true
                    connection.setChunkedStreamingMode(8192)
                    connection.outputStream.use { it.write(bytes) }
                }) { response, _ -> response.json() }
                val desktop = home.resolve("Downloads/Ryoku Hub/photo.bin")
                assertArrayEquals(bytes, desktop.readBytes())
                cli("send", desktop.path)
                val incoming = link.events("",false).inbox.single()
                assertEquals("photo.bin",incoming.name)
                assertEquals(bytes.size.toLong(),incoming.size)
                val fresh = invitation(cli("pair", "--host", "127.0.0.1").getString("uri"))
                val renewed = link.json("pair", body.put("code", fresh.code))
                assertEquals(granted.getString("id"), renewed.getString("id"))
                assertEquals(1, cli("status").getJSONArray("devices").length())
                val superseded = runCatching { link.json("status") }.exceptionOrNull()
                assertEquals(401, (superseded as LinkException).code)
                val active = Bridge(fresh.host, fresh.port, fresh.pin, renewed.getString("token"))
                val item = active.json("status").getJSONArray("inbox").getJSONObject(0)
                val path = "files/" + item.getString("id")
                assertArrayEquals(bytes, active.request(path, "GET") { input, _ -> input.readBytes() })
                active.json(path, method = "DELETE")
                assertEquals(0, active.json("status").getJSONArray("inbox").length())
                active.json("pair", method = "DELETE")
                val revoked = runCatching { active.json("status") }.exceptionOrNull()
                assertEquals(401, (revoked as LinkException).code)
            }
        } finally {
            server.destroy()
            if (!server.waitFor(2, TimeUnit.SECONDS)) server.destroyForcibly()
            home.deleteRecursively()
        }
    }
}
