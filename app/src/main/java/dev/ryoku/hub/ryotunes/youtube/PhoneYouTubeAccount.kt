package dev.ryoku.hub.ryotunes.youtube

import android.app.Activity
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.runtime.*
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dev.ryoku.hub.HubModel
import dev.ryoku.hub.library.musicPath
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class PhoneYouTubeAccount(
    private val activity: ComponentActivity, private val hub: HubModel
) : YouTubeAccount {
    private val client by lazy { Identity.getAuthorizationClient(activity) }
    private val play by lazy { GoogleApiAvailability.getInstance() }
    private val prefs by lazy { activity.getSharedPreferences("youtube-access",0) }
    private var access: String? = null
    override var signedIn by mutableStateOf(false)
        private set
    override var authorizing by mutableStateOf(false)
        private set
    override var google by mutableStateOf(GoogleAccess.Available)
        private set
    override var message by mutableStateOf<String?>(null)
        private set
    override val desktop get() = hub.state.selected?.takeIf { hub.state.desktop?.music == true }

    override val canOpenDesktop get() = hub.state.desktop?.controls == true
    override fun openDesktop(computer: Computer) {
        if (canOpenDesktop && computer == desktop) hub.control("openTunes")
    }

    private val consent = activity.registerForActivityResult(StartIntentSenderForResult()) { result ->
        val data = result.data
        authorizing = false
        if (data == null) {
            if (result.resultCode != Activity.RESULT_CANCELED) message = "Google didn’t return an account. Try again."
            return@registerForActivityResult
        }
        try {
            accept(client.getAuthorizationResultFromIntent(data))
        } catch (error: Exception) { failed(error) }
    }

    private fun available(): Boolean {
        val status = play.isGooglePlayServicesAvailable(activity)
        google = when (status) {
            ConnectionResult.SUCCESS -> GoogleAccess.Available
            ConnectionResult.SERVICE_VERSION_UPDATE_REQUIRED,ConnectionResult.SERVICE_DISABLED -> GoogleAccess.UpdateRequired
            else -> GoogleAccess.Missing
        }
        message = when (google) {
            GoogleAccess.Missing -> "Google sign-in needs Google Play services on this phone."
            GoogleAccess.UpdateRequired -> "Enable or update Google Play services to sign in."
            else -> null
        }
        return google == GoogleAccess.Available
    }

    override fun restore() {
        if (!authorizing && !signedIn && available() && prefs.getBoolean("linked",false)) authorize(false)
    }

    override fun signIn() {
        if (authorizing) return
        if (available()) authorize(true)
        else if (google == GoogleAccess.UpdateRequired) {
            authorizing = true
            play.makeGooglePlayServicesAvailable(activity).addOnCompleteListener {
                authorizing = false
                if (it.isSuccessful && available()) authorize(true)
            }
        }
    }

    private fun request(chooseAccount: Boolean) = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube.readonly")))
        .setOptOutIncludingGrantedScopes(true)
        .apply { if (chooseAccount) setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) }
        .build()

    private fun authorize(interactive: Boolean) {
        authorizing = true
        try {
            client.authorize(request(interactive)).addOnSuccessListener { result ->
                if (activity.isDestroyed || activity.isFinishing) return@addOnSuccessListener
                val pending = result.pendingIntent
                when {
                    !result.hasResolution() -> accept(result)
                    !interactive || pending == null -> authorizing = false
                    else -> try {
                        consent.launch(IntentSenderRequest.Builder(pending).build())
                    } catch (error: RuntimeException) { failed(error) }
                }
            }.addOnFailureListener(::failed).addOnCanceledListener { authorizing = false }
        } catch (error: RuntimeException) { failed(error) }
    }

    private fun accept(result: AuthorizationResult) {
        val token = result.accessToken?.takeIf { it.isNotBlank() }
        if (token == null) {
            message = "Allow read access to see your YouTube library."
        } else {
            access = token
            signedIn = true
            message = null
            prefs.edit().putBoolean("linked",true).apply()
        }
        authorizing = false
    }

    private fun failed(error: Exception) {
        authorizing = false
        message = when ((error as? ApiException)?.statusCode) {
            CommonStatusCodes.CANCELED -> null
            CommonStatusCodes.DEVELOPER_ERROR -> {
                google = GoogleAccess.Unregistered
                "Google sign-in isn’t registered for this build."
            }
            CommonStatusCodes.NETWORK_ERROR -> "Check your connection and try again."
            else -> "Google couldn’t sign you in. Try again or use your desktop library."
        }
    }

    private fun clear(token: String) = client.clearToken(ClearTokenRequest.builder().setToken(token).build())

    override fun signOut() {
        val previous = access
        access = null
        signedIn = false
        message = null
        prefs.edit().remove("linked").apply()
        if (previous != null) clear(previous)
    }

    override suspend fun library(computer: Computer?, shelf: Shelf, playlist: String?, cursor: String?): YouTubeLibrary {
        if (computer != null) {
            val peer = checkNotNull(hub.peer?.takeIf { it.id == computer.id && desktop == computer })
            val offset = cursor?.toInt() ?: 0
            return hub.client.onDesktop(peer) {
                desktopLibrary(json(musicPath(shelf,playlist,offset)),offset)
            }
        }
        var token = checkNotNull(access)
        try {
            return authorizedLibrary(token,{ renew(it)?.also { next -> token = next } }) { value ->
                runInterruptible(Dispatchers.IO) { youtubeLibrary(value,shelf,playlist,cursor) }
            }
        } catch (error: YouTubeAccessExpired) {
            if (token == access) {
                signOut()
                message = "Sign in again to refresh your YouTube access."
            }
            throw error
        }
    }

    private suspend fun renew(token: String): String? {
        if (token != access) return null
        clear(token).resultOrThrow()
        if (token != access) return null
        val result = client.authorize(request(false)).resultOrThrow()
        if (token != access || result.hasResolution()) return null
        return result.accessToken?.takeIf { it.isNotBlank() }?.also { access = it }
    }
}

private suspend fun <T> Task<T>.resultOrThrow(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.resumeWithException(java.io.IOException("Sign-in canceled")) }
}
