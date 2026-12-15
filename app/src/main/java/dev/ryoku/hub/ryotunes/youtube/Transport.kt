package dev.ryoku.hub.ryotunes.youtube

import org.json.JSONObject
import java.io.IOException
import java.io.InterruptedIOException
import java.net.URL
import java.util.Locale
import javax.net.ssl.HttpsURLConnection

@Volatile private var visitor: String? = null
private const val musicOrigin = "https://music.youtube.com"

internal fun musicRequest(method: String, body: JSONObject, player: Boolean = false): JSONObject {
    val client = JSONObject().put("hl","en").put("gl",Locale.getDefault().country.takeIf { it.length == 2 } ?: "US")
    if (player) {
        if (visitor == null) musicRequest("browse",JSONObject().put("browseId","FEmusic_home"))
        client.put("clientName","VISIONOS").put("clientVersion","1.02").put("osName","visionOS")
            .put("osVersion","26.5.23O471").put("deviceMake","Apple").put("deviceModel","RealityDevice17,1")
    } else client.put("clientName","WEB_REMIX").put("clientVersion","1.20260213.01.00")
    val session = visitor
    session?.let { client.put("visitorData",it) }
    val bytes = body.put("context",JSONObject().put("client",client)).toString().toByteArray()
    val origin = if (player) "https://www.youtube.com" else musicOrigin
    val connection = URL("$origin/youtubei/v1/$method?prettyPrint=false").openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 5000
        connection.readTimeout = 10000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.setRequestProperty("Content-Type","application/json")
        connection.setRequestProperty("Origin",musicOrigin)
        connection.setRequestProperty("Referer","$musicOrigin/")
        connection.setRequestProperty("X-YouTube-Client-Name",if (player) "101" else "67")
        connection.setRequestProperty("X-YouTube-Client-Version",client.getString("clientVersion"))
        connection.setRequestProperty("X-Goog-Api-Format-Version","1")
        session?.let { connection.setRequestProperty("X-Goog-Visitor-Id",it) }
        if (player) connection.setRequestProperty("User-Agent",
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 15_7_3) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/26.0 Safari/605.1.15")
        connection.outputStream.use { it.write(bytes) }
        if (connection.responseCode != 200) throw IOException("YouTube Music unavailable")
        val text = connection.inputStream.bufferedReader().use { input ->
            val buffer = CharArray(8192)
            buildString {
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedIOException()
                    val n = input.read(buffer)
                    if (n < 0) break
                    if (length + n > 6_000_000) throw IOException("Response too large")
                    appendRange(buffer,0,n)
                }
            }
        }
        return JSONObject(text).also { response ->
            if (!player) response.optJSONObject("responseContext")?.optString("visitorData")
                ?.takeIf { it.isNotBlank() && it.length <= 2048 && it.all { ch -> ch.code in 33..126 } }
                ?.let { visitor = it }
        }
    } finally { connection.disconnect() }
}
