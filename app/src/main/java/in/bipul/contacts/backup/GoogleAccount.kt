package `in`.bipul.contacts.backup

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * The user's Google account, for backups to its Drive: Google's own account chooser and consent
 * screen to link it (through Google Play services), then access tokens without asking again.
 */
object GoogleAccount {

    /** Only the app's own hidden folder of the user's Drive, none of their files (a non-sensitive scope). */
    private val DRIVE_APP_DATA = Scope("https://www.googleapis.com/auth/drive.appdata")
    private const val ACCOUNT_TYPE = "com.google"

    /** Google Play services, which link the account, are on this phone and up to date. */
    fun available(context: Context): Boolean = try {
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS
    } catch (e: RuntimeException) {
        false
    }

    /** Starts linking: Google's account chooser, and its consent screen the first time. @throws ApiException */
    suspend fun request(context: Context): AuthorizationResult = Identity.getAuthorizationClient(context).authorize(
        AuthorizationRequest.builder()
            .setRequestedScopes(listOf(DRIVE_APP_DATA))
            .setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT)
            .build(),
    ).await()

    /** What the user chose on Google's screens. @throws ApiException */
    fun result(context: Context, data: Intent?): AuthorizationResult =
        Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)

    /** The user let the app use its Drive folder (Google's consent screen lets them untick it). */
    fun granted(result: AuthorizationResult): Boolean = DRIVE_APP_DATA.scopeUri in result.grantedScopes

    /** The user's way out when Drive access went wrong: "invalid account" or "sign in" codes need them. */
    fun needsUser(e: ApiException): Boolean =
        e.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED || e.statusCode == CommonStatusCodes.INVALID_ACCOUNT

    /** Access to [email]'s Drive folder in the background, for as long as the user doesn't take it back. */
    fun auth(context: Context, email: String): DriveAuth = object : DriveAuth {
        override suspend fun token(): String {
            if (!available(context)) throw IOException("Google Play services unavailable")
            val result = try {
                Identity.getAuthorizationClient(context).authorize(
                    AuthorizationRequest.builder()
                        .setRequestedScopes(listOf(DRIVE_APP_DATA))
                        .setAccount(Account(email, ACCOUNT_TYPE))
                        .build(),
                ).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: ApiException) {
                if (needsUser(e)) throw RelinkException(e)
                throw IOException(e)
            } catch (e: RuntimeException) {
                throw IOException(e)
            }
            // Asking for the user's consent again means it was taken back.
            if (result.hasResolution() || !granted(result)) throw RelinkException()
            return result.accessToken ?: throw RelinkException()
        }

        override suspend fun refused(token: String) {
            try {
                Identity.getAuthorizationClient(context).clearToken(ClearTokenRequest.builder().setToken(token).build()).await()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Expired tokens leave Google's cache by themselves anyway.
            }
        }
    }
}

/** Waits for a Google Play services task. */
private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> continuation.resumeWithException(error)
            task.isCanceled -> continuation.cancel()
            else -> continuation.resume(task.result)
        }
    }
}
