package dev.ryoku.hub.ryotunes.youtube

import dev.ryoku.hub.tr
import dev.ryoku.hub.trf
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult
import androidx.compose.runtime.*
import androidx.lifecycle.lifecycleScope
import com.google.android.gms.auth.api.identity.*
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import dev.ryoku.hub.BuildConfig
import dev.ryoku.hub.HubModel
import dev.ryoku.hub.library.musicPath
import dev.ryoku.hub.ui.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal const val readLibrary = "https://www.googleapis.com/auth/youtube.readonly"

internal fun libraryToken(token: String?,granted: List<String>) =
    token?.takeIf { it.isNotBlank() && readLibrary in granted }

internal fun signInFailure(status: Int?,detail: String?): Pair<GoogleAccess,String> {
    val reason = detail.orEmpty().lowercase()
    val setupCode = status == 28444 || "[28444]" in reason
    if (status == CommonStatusCodes.DEVELOPER_ERROR || setupCode || "developer console is not set up" in reason ||
        "not registered to use oauth" in reason) {
        val code = if (setupCode) 28444 else status
        return GoogleAccess.Unregistered to tr("Google sign-in isn’t set up for this build. Install microG to sign in.") +
            (code?.let { " " + trf("(Google error %s)",it) } ?: "")
    }
    if (status == CommonStatusCodes.CANCELED && "reauth failed" in reason) {
        return GoogleAccess.Available to tr("Google couldn’t verify the selected account (error 16). Try another account. If all fail, Ryoku needs to check this build’s registration.")
    }
    return GoogleAccess.Available to when (status) {
        CommonStatusCodes.CANCELED -> tr("Google sign-in didn’t finish. Choose an account and allow read access.")
        CommonStatusCodes.SIGN_IN_REQUIRED,CommonStatusCodes.INVALID_ACCOUNT -> tr("Add a Google account in Android Settings or choose another account.")
        CommonStatusCodes.NETWORK_ERROR,CommonStatusCodes.TIMEOUT -> tr("Check your connection and try again.")
        CommonStatusCodes.INTERNAL_ERROR -> tr("Google sign-in isn’t available here. Install microG to sign in.") + (status?.let { " " + trf("(Google error %s)",it) } ?: "")
        else -> tr("Google couldn’t sign you in. Try again.") + (status?.let { " " + trf("(Google error %s)",it) } ?: "")
    }
}

internal class PhoneYouTubeAccount(
    private val activity: ComponentActivity, private val hub: HubModel
) : YouTubeAccount {
    private val client by lazy { Identity.getAuthorizationClient(activity) }
    private val play by lazy { GoogleApiAvailability.getInstance() }
    private val prefs by lazy { activity.getSharedPreferences("youtube-access",0) }
    private val browser by lazy { BrowserGoogleAuth(activity) }
    private val browserClientId = BuildConfig.GOOGLE_DESKTOP_CLIENT_ID
    private var browserSession = false
    private var access: String? = null
    override var channelTitle by mutableStateOf<String?>(null)
        private set
    override var session by mutableIntStateOf(0)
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
        if (data == null || data.hasExtra(StartIntentSenderForResult.EXTRA_SEND_INTENT_EXCEPTION)) {
            message = if (data == null) tr("Google sign-in didn’t finish.") else tr("Couldn’t open the Google account picker. Try again.")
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
            GoogleAccess.Missing -> if (browserClientId.isNotEmpty())
                tr("Google sign-in needs Play services or microG on this phone. You can sign in with your browser instead.")
                else tr("Google sign-in needs Google Play services. Install microG to sign in instead.")
            GoogleAccess.UpdateRequired -> tr("Enable or update Google Play services to sign in.")
            else -> null
        }
        return google == GoogleAccess.Available
    }

    override fun restore() {
        if (authorizing || signedIn || message != null) return
        val linked = prefs.getBoolean("linked",false)
        if (linked && browserClientId.isNotEmpty() && browser.storedRefresh() != null) { browserRestore(); return }
        if (available() && linked) authorize(false)
    }

    override fun signIn() {
        if (authorizing) return
        if (available()) authorize(true)
        else if (browserClientId.isNotEmpty()) browserSignIn()
        else if (google == GoogleAccess.UpdateRequired) {
            authorizing = true
            play.makeGooglePlayServicesAvailable(activity).addOnCompleteListener {
                authorizing = false
                if (it.isSuccessful && available()) authorize(true)
            }
        }
    }

    private fun request(chooseAccount: Boolean) = AuthorizationRequest.builder()
        .setRequestedScopes(listOf(Scope(readLibrary)))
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
                    !interactive || pending == null -> {
                        authorizing = false
                        message = if (interactive) tr("Couldn’t open the Google account picker. Try again.")
                            else tr("Choose your Google account again to refresh access.")
                    }
                    else -> try {
                        consent.launch(IntentSenderRequest.Builder(pending).build())
                    } catch (error: RuntimeException) { failed(error) }
                }
            }.addOnFailureListener(::failed).addOnCanceledListener {
                authorizing = false
                message = tr("Google sign-in didn’t finish.")
            }
        } catch (error: RuntimeException) { failed(error) }
    }

    private fun accept(result: AuthorizationResult) {
        val token = libraryToken(result.accessToken,result.grantedScopes)
        if (token == null) {
            message = tr("Allow read access to see your YouTube library.")
        } else {
            browserSession = false
            acceptToken(token)
        }
        authorizing = false
    }

    private fun acceptToken(token: String) {
        access = token
        session++
        channelTitle = null
        message = null
        prefs.edit().putBoolean("linked",true).apply()
        activity.lifecycleScope.launch {
            val name = runInterruptible(Dispatchers.IO) { youtubeChannel(token) }
            if (access == token) channelTitle = name
        }
    }

    private fun browserSignIn() {
        authorizing = true
        message = tr("Opening your browser to sign in with Google.")
        activity.lifecycleScope.launch {
            try {
                acceptBrowser(browser.signIn(browserClientId))
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                authorizing = false
                message = error.message ?: tr("Google couldn’t sign you in. Try again.")
            }
        }
    }

    private fun browserRestore() {
        authorizing = true
        activity.lifecycleScope.launch {
            try {
                val refresh = browser.storedRefresh()
                if (refresh == null) { authorizing = false; return@launch }
                acceptBrowser(browser.refresh(browserClientId,refresh))
            } catch (error: YouTubeAccessExpired) {
                browser.clearRefresh()
                prefs.edit().remove("linked").apply()
                authorizing = false
                message = tr("Sign in again to refresh your YouTube access.")
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                authorizing = false
                message = tr("Check your connection and try again.")
            }
        }
    }

    private fun acceptBrowser(grant: GoogleGrant) {
        val token = libraryToken(grant.access,grant.granted)
        authorizing = false
        if (token == null) {
            message = tr("Allow read access to see your YouTube library.")
            return
        }
        grant.refresh?.let { browser.saveRefresh(it) }
        browserSession = true
        acceptToken(token)
    }

    private fun failed(error: Exception) {
        authorizing = false
        val status = (error as? ApiException)?.status
        val (availability,reason) = signInFailure(status?.statusCode,status?.statusMessage)
        google = availability
        message = reason
        if (availability == GoogleAccess.Unregistered && browserClientId.isNotEmpty()) browserSignIn()
    }

    private fun clear(token: String) = client.clearToken(ClearTokenRequest.builder().setToken(token).build())

    override fun signOut() {
        val previous = access
        val wasBrowser = browserSession
        val refresh = if (wasBrowser) browser.storedRefresh() else null
        access = null
        session = 0
        channelTitle = null
        message = null
        browserSession = false
        prefs.edit().remove("linked").apply()
        browser.clearRefresh()
        if (previous != null && !wasBrowser) clear(previous)
        if (refresh != null) activity.lifecycleScope.launch { browser.revoke(refresh) }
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
        } catch (error: ApiException) {
            throw YouTubeLibraryDenied(signInFailure(error.statusCode,error.status.statusMessage).second)
        } catch (error: YouTubeAccessExpired) {
            if (token == access) {
                signOut()
                message = tr("Sign in again to refresh your YouTube access.")
            }
            throw error
        }
    }

    private suspend fun renew(token: String): String? {
        if (token != access) return null
        if (browserSession) {
            val refresh = browser.storedRefresh() ?: throw YouTubeAccessExpired()
            val grant = browser.refresh(browserClientId,refresh)
            if (token != access) return null
            grant.refresh?.let { browser.saveRefresh(it) }
            return libraryToken(grant.access,grant.granted)?.also { access = it } ?: throw YouTubeAccessExpired()
        }
        clear(token).resultOrThrow()
        if (token != access) return null
        val result = client.authorize(request(false)).resultOrThrow()
        if (token != access || result.hasResolution()) return null
        return libraryToken(result.accessToken,result.grantedScopes)?.also { access = it }
    }
}

private suspend fun <T> Task<T>.resultOrThrow(): T = suspendCancellableCoroutine { continuation ->
    addOnSuccessListener { continuation.resume(it) }
    addOnFailureListener { continuation.resumeWithException(it) }
    addOnCanceledListener { continuation.resumeWithException(java.io.IOException("Sign-in canceled")) }
}
