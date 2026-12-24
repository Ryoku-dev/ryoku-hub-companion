package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.tr
import dev.ryoku.hub.tr
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.activity.ComponentActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

private const val tokenEndpoint = "https://oauth2.googleapis.com/token"
private const val revokeEndpoint = "https://oauth2.googleapis.com/revoke"

internal data class GoogleGrant(val access: String,val refresh: String?,val expiresIn: Long,val granted: List<String>)

internal fun randomToken(random: SecureRandom): String =
    Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(32).also(random::nextBytes))

internal fun pkceChallenge(verifier: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
    return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
}

private fun encode(value: String) = URLEncoder.encode(value,"UTF-8")

internal fun googleAuthUrl(clientId: String,redirectUri: String,challenge: String,state: String) =
    "https://accounts.google.com/o/oauth2/v2/auth?client_id=${encode(clientId)}" +
        "&redirect_uri=${encode(redirectUri)}&response_type=code&scope=${encode(readLibrary)}" +
        "&code_challenge=${encode(challenge)}&code_challenge_method=S256&state=${encode(state)}" +
        "&access_type=offline&prompt=consent"

internal fun formBody(vararg fields: Pair<String,String>) =
    fields.joinToString("&") { (key,value) -> "${encode(key)}=${encode(value)}" }

internal fun exchangeForm(clientId: String,code: String,verifier: String,redirectUri: String) = formBody(
    "client_id" to clientId,"code" to code,"code_verifier" to verifier,
    "grant_type" to "authorization_code","redirect_uri" to redirectUri)

internal fun refreshForm(clientId: String,refreshToken: String) = formBody(
    "grant_type" to "refresh_token","refresh_token" to refreshToken,"client_id" to clientId)

// Only the loopback redirect path carries the answer; anything else (favicon probes, stray apps) is ignored.
internal fun redirectQuery(requestLine: String): Map<String,String>? {
    val parts = requestLine.trim().split(" ")
    if (parts.size < 2 || parts[0] != "GET") return null
    val target = parts[1]
    if (target.substringBefore('?') != "/") return null
    val query = target.substringAfter('?',"")
    if (query.isEmpty()) return null
    return query.split("&").mapNotNull { pair ->
        val i = pair.indexOf('=')
        if (i <= 0) null
        else URLDecoder.decode(pair.substring(0,i),"UTF-8") to URLDecoder.decode(pair.substring(i+1),"UTF-8")
    }.toMap()
}

internal fun redirectCode(query: Map<String,String>,expectedState: String): String {
    if (query["state"] != expectedState) throw IOException(tr("Google sign-in didn’t finish."))
    val error = query["error"]
    if (error != null) throw IOException(
        if (error == "access_denied") tr("Google sign-in didn’t finish.") else tr("Google couldn’t sign you in. Try again."))
    return query["code"]?.takeIf { it.isNotBlank() } ?: throw IOException(tr("Google sign-in didn’t finish."))
}

// A browser may open a probe connection and stay silent; a read timeout keeps that
// from hanging the flow while the real redirect is still waiting in the backlog.
internal fun acceptRedirect(server: ServerSocket,state: String,readTimeoutMs: Int = 15_000): String {
    while (true) {
        val socket = try { server.accept() }
            catch (_: SocketTimeoutException) { throw IOException(tr("Google sign-in timed out. Try again.")) }
        socket.use {
            it.soTimeout = readTimeoutMs
            val line = try { it.getInputStream().bufferedReader().readLine() }
                catch (_: SocketTimeoutException) { return@use }
            val query = line?.let(::redirectQuery) ?: return@use
            val code = redirectCode(query,state)
            val body = ("<!doctype html><html><body><p>" +
                tr("Signed in to Ryoku Hub. You can close this tab and return to the app.") + "</p></body></html>").toByteArray(Charsets.UTF_8)
            val head = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                "Content-Length: ${body.size}\r\nConnection: close\r\n\r\n"
            it.getOutputStream().apply { write(head.toByteArray(Charsets.US_ASCII)); write(body); flush() }
            return code
        }
    }
}

internal fun parseGrant(body: String): GoogleGrant? {
    val json = runCatching { JSONObject(body) }.getOrNull() ?: return null
    val access = json.optString("access_token").takeIf { it.isNotBlank() } ?: return null
    return GoogleGrant(access,json.optString("refresh_token").takeIf { it.isNotBlank() },
        json.optLong("expires_in",0),json.optString("scope").split(" ").filter { it.isNotBlank() })
}

internal fun grantError(body: String): String? =
    runCatching { JSONObject(body).optString("error").takeIf { it.isNotBlank() } }.getOrNull()

internal fun grantExpired(body: String) = grantError(body) == "invalid_grant"

private fun tokenPost(url: String,body: String): Pair<Int,String> {
    val connection = URL(url).openConnection() as HttpsURLConnection
    try {
        connection.connectTimeout = 5000
        connection.readTimeout = 10000
        connection.instanceFollowRedirects = false
        connection.requestMethod = "POST"
        connection.doOutput = true
        val bytes = body.toByteArray(Charsets.UTF_8)
        connection.setFixedLengthStreamingMode(bytes.size)
        connection.setRequestProperty("Content-Type","application/x-www-form-urlencoded")
        connection.outputStream.use { it.write(bytes) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        return status to stream?.bufferedReader()?.use { it.readText() }.orEmpty()
    } finally { connection.disconnect() }
}

// Google blocks loopback redirects for Android-type OAuth clients, so this uses a Desktop-app client
// in the external browser. The refresh token is the only credential kept on disk, encrypted like PeerStore.
internal class BrowserGoogleAuth(private val activity: ComponentActivity) {
    private val prefs by lazy { activity.getSharedPreferences("youtube-access",0) }
    private val key by lazy {
        val alias = "dev.ryoku.hub.youtube"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias,null) as? SecretKey ?: KeyGenerator.getInstance("AES","AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    fun storedRefresh(): String? {
        val raw = prefs.getString("refresh",null) ?: return null
        return try {
            val blob = Base64.getDecoder().decode(raw)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,blob,0,12))
            String(cipher.doFinal(blob,12,blob.size - 12),Charsets.UTF_8)
        } catch (_: Exception) { null }
    }

    fun saveRefresh(token: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE,key)
        val blob = cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        prefs.edit().putString("refresh",Base64.getEncoder().encodeToString(blob)).apply()
    }

    fun clearRefresh() { prefs.edit().remove("refresh").apply() }

    suspend fun signIn(clientId: String): GoogleGrant {
        val random = SecureRandom()
        val verifier = randomToken(random)
        val state = randomToken(random)
        val server = ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))
        try {
            server.soTimeout = 180_000
            val redirectUri = "http://127.0.0.1:${server.localPort}"
            val url = googleAuthUrl(clientId,redirectUri,pkceChallenge(verifier),state)
            withContext(Dispatchers.Main) {
                try {
                    activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: ActivityNotFoundException) {
                    throw IOException(tr("No browser available."))
                }
            }
            val code = withContext(Dispatchers.IO) { acceptRedirect(server,state) }
            return withContext(Dispatchers.IO) { exchange(clientId,code,verifier,redirectUri) }
        } finally { server.close() }
    }

    private fun exchange(clientId: String,code: String,verifier: String,redirectUri: String): GoogleGrant {
        val (status,body) = tokenPost(tokenEndpoint,exchangeForm(clientId,code,verifier,redirectUri))
        if (status != 200) throw IOException(tr("Google couldn’t sign you in. Try again."))
        return parseGrant(body) ?: throw IOException(tr("Google couldn’t sign you in. Try again."))
    }

    suspend fun refresh(clientId: String,refreshToken: String): GoogleGrant = withContext(Dispatchers.IO) {
        val (status,body) = tokenPost(tokenEndpoint,refreshForm(clientId,refreshToken))
        if (status != 200) {
            if (grantExpired(body)) throw YouTubeAccessExpired()
            throw IOException(tr("Check your connection and try again."))
        }
        parseGrant(body) ?: throw IOException(tr("Check your connection and try again."))
    }

    suspend fun revoke(refreshToken: String) {
        withContext(Dispatchers.IO) { runCatching { tokenPost(revokeEndpoint,formBody("token" to refreshToken)) } }
    }
}
