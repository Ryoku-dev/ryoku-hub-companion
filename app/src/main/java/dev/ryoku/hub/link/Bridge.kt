package dev.ryoku.hub.link

import dev.ryoku.hub.tr
import dev.ryoku.hub.ryoni.changesRead
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Proxy
import java.net.URL
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.X509TrustManager
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import dev.ryoku.hub.Pc
import dev.ryoku.hub.trf

private class DesktopTrust(pin: String) : X509TrustManager {
    private val expected = pin.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    override fun getAcceptedIssuers() = emptyArray<X509Certificate>()
    override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String): Unit =
        throw CertificateException("Client certificates are unsupported")

    fun matches(der: ByteArray) = MessageDigest.isEqual(expected, MessageDigest.getInstance("SHA-256").digest(der))

    override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) {
        val leaf = chain.firstOrNull() ?: throw CertificateException("No desktop certificate")
        leaf.checkValidity()
        if (!matches(leaf.encoded)) {
            throw CertificateException("Desktop identity changed")
        }
    }
}

internal class Bridge(val host: String, private val port: Int, pin: String, private val token: String? = null,
    private val phonePower: (() -> Pair<Int,Boolean>?)? = null
) {
    init { require(networkKind(host) != null) }
    private val trust = DesktopTrust(pin)
    private val identity = HostnameVerifier { name, session ->
        name == host && session.peerCertificates.firstOrNull()?.let { trust.matches(it.encoded) } == true
    }
    private val sockets = SSLContext.getInstance("TLS").apply {
        init(null, arrayOf(trust), null)
    }.socketFactory

    suspend fun json(path: String, body: JSONObject? = null, method: String = if (body == null) "GET" else "POST") =
        request(path, method, write = { connection, _ ->
            if (body != null) {
                val bytes = body.toString().toByteArray()
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
        }) { stream, _ -> stream.json() }

    private fun connection(path: String, method: String): HttpsURLConnection {
        val connection = URL("https", host, port, "/v1/$path").openConnection(Proxy.NO_PROXY) as HttpsURLConnection
        return connection.apply {
            sslSocketFactory = sockets
            hostnameVerifier = identity
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = if (path == "status") 2300 else 5000
            readTimeout = when {
                path == "status" -> 8000
                changesRead(path, method) -> 140_000
                path == "desk/commands" || path.startsWith("ryoni/") -> 65000
                else -> 15000
            }
            requestMethod = method
            setRequestProperty("Accept-Encoding", "identity")
            // The desktop reads this to know a Ryoni phone is asking, on every request it makes.
            setRequestProperty("X-Ryoku-Ryoni", "1")
            if (token != null) {
                setRequestProperty("Authorization", "Bearer $token")
                if (method == "GET" && (path == "status" || path == "events")) {
                    phonePower?.invoke()?.let { (level, charging) ->
                        setRequestProperty("X-Ryoku-Battery", level.toString())
                        setRequestProperty("X-Ryoku-Charging", if (charging) "1" else "0")
                    }
                }
            }
        }
    }

    fun audio(copy: String, start: Long, length: Long): HttpsURLConnection {
        require(copy.matches(validId) && start >= 0)
        val end = if (length > 0) Math.addExact(start,length-1).toString() else ""
        return connection("music/download/$copy","GET").apply { setRequestProperty("Range", "bytes=$start-$end") }
    }

    suspend fun <T> request(
        path: String,
        method: String,
        write: (HttpsURLConnection, () -> Unit) -> Unit = { _, _ -> },
        read: (InputStream, () -> Unit) -> T
    ): T = suspendCancellableCoroutine { task ->
        val connection = connection(path,method)
        task.invokeOnCancellation {
            Dispatchers.IO.dispatch(EmptyCoroutineContext) { connection.disconnect() }
        }
        val check = { if (!task.isActive) throw kotlinx.coroutines.CancellationException() }
        try {
            check()
            write(connection, check)
            val code = connection.responseCode
            if (code !in 200..299) {
                throw httpFailure(path, method, code, runCatching { connection.errorStream?.use { it.json(4096) } }.getOrNull())
            }
            task.resume(connection.inputStream.use { read(it, check) })
        } catch (error: Exception) {
            task.resumeWithException(error)
        } finally {
            connection.disconnect()
        }
    }
}

// A refused request carries a sentence and often a reason. The four named reasons keep the
// desktop's own words, because they say what to do next and our fixed text cannot.
// An older desktop sends no reason, so the locked case is recognised by its words.
internal fun httpFailure(path: String, method: String, code: Int, body: JSONObject?): LinkException {
    val sentence = body?.optString("error")?.takeIf { it.isNotBlank() }?.take(180)
    val reason = body?.optString("code").orEmpty().takeIf { it in linkReasons }
        ?: if (code == 403 && sentence?.contains("unlock your desktop", true) == true) "locked" else ""
    val text = when {
        reason != "" && sentence != null -> sentence
        path == "pair" && method == "POST" && code == 401 -> tr("That code has expired or been used. Show a new code on your computer.")
        code == 401 -> tr("This computer removed your phone. Pair it again.")
        code == 403 && sentence?.contains("sharing is off", true) != true -> trf("Unlock your computer and turn on this feature in %s.",Pc.access)
        code == 413 -> tr("This item is too large to share.")
        code == 404 -> tr("That item is no longer available.")
        else -> sentence ?: tr("The computer couldn’t finish that request.")
    }
    return LinkException(text, code, reason, true)
}

internal fun InputStream.json(limit: Int = 2 * 1024 * 1024): JSONObject {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val n = read(buffer)
        if (n < 0) break
        if (n + output.size() > limit) throw LinkException(tr("The response from the computer is too large."))
        output.write(buffer, 0, n)
    }
    return JSONObject(output.toString("UTF-8"))
}
