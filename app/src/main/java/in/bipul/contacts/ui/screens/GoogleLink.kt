package `in`.bipul.contacts.ui.screens

import android.app.Activity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import `in`.bipul.contacts.R
import `in`.bipul.contacts.backup.DriveAuth
import `in`.bipul.contacts.backup.DriveFiles
import `in`.bipul.contacts.backup.GoogleAccount
import `in`.bipul.contacts.ui.LocalAppState
import kotlinx.coroutines.launch
import java.io.IOException

/**
 * Links the user's Google account for backups to its Drive, like WhatsApp: Google's account chooser
 * and consent screen, then the account's email (from Drive itself), then the first sync, which also
 * brings back a backup that's there already. Returns the function that starts it.
 */
@Composable
fun rememberLinkGoogle(): () -> Unit {
    val app = LocalAppState.current
    val context = LocalContext.current
    val resources = LocalResources.current
    fun say(id: Int, vararg args: Any) = app.say(resources.getString(id, *args))

    suspend fun finish(result: AuthorizationResult) {
        val token = result.accessToken
        if (!GoogleAccount.granted(result) || token == null) {
            say(R.string.drive_link_needs_access)
            return
        }
        val email = try {
            DriveFiles(object : DriveAuth {
                override suspend fun token() = token
            }).email()
        } catch (e: IOException) {
            say(R.string.drive_link_offline)
            return
        }
        app.app.autoBackup.linkDrive(email)
        say(R.string.drive_linked, email)
    }

    fun failed(e: ApiException) = say(
        when (e.statusCode) {
            // No Android OAuth client for this package and signing key in the app's Google Cloud project.
            CommonStatusCodes.DEVELOPER_ERROR -> R.string.drive_link_not_set_up
            CommonStatusCodes.NETWORK_ERROR -> R.string.drive_link_offline
            else -> R.string.drive_link_failed
        },
    )

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { reply ->
        // Backed out of Google's screens: nothing to say.
        if (reply.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val result = try {
            GoogleAccount.result(context, reply.data)
        } catch (e: ApiException) {
            failed(e)
            return@rememberLauncherForActivityResult
        }
        app.launch { finish(result) }
    }
    // Asking Google is cancelled with the screen, whose launcher for Google's screens goes with it.
    val asking = rememberCoroutineScope()

    return {
        if (!GoogleAccount.available(context)) {
            say(R.string.drive_link_no_play)
        } else {
            asking.launch {
                val result = try {
                    GoogleAccount.request(context)
                } catch (e: ApiException) {
                    failed(e)
                    return@launch
                }
                val pending = result.pendingIntent
                if (result.hasResolution() && pending != null) {
                    consent.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                } else {
                    app.launch { finish(result) }
                }
            }
        }
    }
}
