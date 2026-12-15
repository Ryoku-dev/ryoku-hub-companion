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
import dev.ryoku.hub.HubModel
import dev.ryoku.hub.library.musicPath
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*

internal class PhoneYouTubeAccount(
    private val activity: ComponentActivity, private val hub: HubModel
) : YouTubeAccount {
    private val client by lazy { Identity.getAuthorizationClient(activity) }
    private val prefs by lazy { activity.getSharedPreferences("youtube-access",0) }
    private var access: String? = null
    override var signedIn by mutableStateOf(false)
        private set
    override var authorizing by mutableStateOf(false)
        private set
    override var message by mutableStateOf<String?>(null)
        private set
    override val desktop get() = hub.state.selected?.takeIf { hub.state.desktop?.music == true }
    private val consent = activity.registerForActivityResult(StartIntentSenderForResult()) { result ->
        val data = result.data
        if (result.resultCode != Activity.RESULT_OK || data == null) {
            authorizing = false
            return@registerForActivityResult
        }
        try {
            accept(client.getAuthorizationResultFromIntent(data))
        } catch (error: ApiException) { failed(error) }
    }

    override fun restore() {
        if (prefs.getBoolean("linked",false) && !signedIn) authorize(false)
    }

    override fun signIn() = authorize(true)

    private fun authorize(interactive: Boolean) {
        if (authorizing) return
        if (GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) != ConnectionResult.SUCCESS) {
            message = "Google Play services are needed on this phone. You can still use your desktop library."
            return
        }
        authorizing = true
        message = null
        val builder = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/youtube.readonly")))
            .setOptOutIncludingGrantedScopes(true)
        if (interactive) builder.setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
        client.authorize(builder.build()).addOnSuccessListener { result ->
            if (activity.isDestroyed || activity.isFinishing) return@addOnSuccessListener
            val pending = result.pendingIntent
            when {
                !result.hasResolution() -> accept(result)
                !interactive || pending == null -> authorizing = false
                else -> try {
                    consent.launch(IntentSenderRequest.Builder(pending).build())
                } catch (error: RuntimeException) { failed(error) }
            }
        }.addOnFailureListener(::failed)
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
            CommonStatusCodes.DEVELOPER_ERROR -> "This build isn’t registered for Google sign-in yet."
            CommonStatusCodes.NETWORK_ERROR -> "Check your connection and try again."
            else -> "Google couldn’t sign you in. Try again or use your desktop library."
        }
    }

    override fun signOut() {
        val previous = access
        access = null
        signedIn = false
        message = null
        prefs.edit().remove("linked").apply()
        if (previous != null) client.clearToken(ClearTokenRequest.builder().setToken(previous).build())
    }

    override suspend fun library(computer: Computer?, shelf: Shelf, playlist: String?, cursor: String?): YouTubeLibrary {
        if (computer != null) {
            val peer = checkNotNull(hub.peer?.takeIf { it.id == computer.id && desktop == computer })
            val offset = cursor?.toInt() ?: 0
            return hub.client.onDesktop(peer) {
                desktopLibrary(json(musicPath(shelf,playlist,offset)),offset)
            }
        }
        val token = checkNotNull(access)
        try {
            return runInterruptible(Dispatchers.IO) { youtubeLibrary(token,shelf,playlist,cursor) }
        } catch (error: YouTubeAccessExpired) {
            if (token == access) {
                signOut()
                message = "Sign in again to refresh your YouTube access."
            }
            throw error
        }
    }
}
