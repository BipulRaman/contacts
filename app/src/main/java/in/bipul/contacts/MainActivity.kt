package `in`.bipul.contacts

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableStateListOf
import androidx.core.content.IntentCompat
import `in`.bipul.contacts.ui.ContactsApp
import `in`.bipul.contacts.ui.Request

/**
 * The only activity. Besides the app itself it receives .vcf files opened or shared from other
 * apps (they're offered for import) and Caller ID taps (they open the caller's contact).
 */
class MainActivity : ComponentActivity() {

    private val requests = mutableStateListOf<Request>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handle(intent)
        addOnNewIntentListener(::handle)
        setContent { ContactsApp(contactsApp, requests, ::applySystemBars) }
    }

    /** Status and navigation bar icons follow the app's theme, which can differ from the system's. */
    private fun applySystemBars(dark: Boolean) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
        )
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        when (intent.action) {
            ACTION_OPEN_CONTACT -> intent.getStringExtra(EXTRA_CONTACT_UID)?.let { requests += Request.OpenContact(it) }
            Intent.ACTION_VIEW -> intent.data?.takeIf(::isContent)?.let { requests += Request.Import(listOf(it)) }
            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.takeIf(::isContent)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.takeIf { it.contains("BEGIN:VCARD", ignoreCase = true) }
                when {
                    stream != null -> requests += Request.Import(listOf(stream))
                    text != null -> requests += Request.ImportText(text)
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streams = IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java).orEmpty().filter(::isContent)
                if (streams.isNotEmpty()) requests += Request.Import(streams)
            }
        }
    }

    /** Only content:// shares are read: a file:// path could point into the app's own private files. */
    private fun isContent(uri: Uri) = uri.scheme == "content"

    companion object {
        const val ACTION_OPEN_CONTACT = "in.bipul.contacts.action.OPEN_CONTACT"
        const val EXTRA_CONTACT_UID = "in.bipul.contacts.extra.CONTACT_UID"

        // The scrims androidx.activity uses behind 3-button navigation.
        private val LIGHT_SCRIM = Color.argb(0xE6, 0xFF, 0xFF, 0xFF)
        private val DARK_SCRIM = Color.argb(0x80, 0x1B, 0x1B, 0x1B)
    }
}
