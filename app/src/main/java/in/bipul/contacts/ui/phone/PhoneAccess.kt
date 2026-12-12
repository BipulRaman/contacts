package `in`.bipul.contacts.ui.phone

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.KnownContacts
import `in`.bipul.contacts.phone.PhoneBook
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.theme.Depth
import `in`.bipul.contacts.ui.theme.LocalDarkTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.IOException

/** What moving the phone's contacts in would do, for the user to confirm. */
class MovePlan(
    val count: Int,
    /** The first few, so the user can tell they're the ones they mean. */
    val names: List<String>,
    /** How many are hidden here already: they stay hidden, so WhatsApp stops seeing them. */
    val alreadyHidden: Int,
    /** The Google accounts they're in: they're removed there too. */
    val googleAccounts: List<String>,
)

/**
 * The phone's contacts, from the UI's side: asks for access to them (to publish the open contacts so
 * WhatsApp can see them, and to move in the ones saved there before), and confirms moving them in. The
 * moving runs in the app's scope, so turning the phone or leaving the screen can't stop it halfway.
 */
@Stable
class PhoneAccess internal constructor(private val app: ContactsApplication, private val say: (String) -> Unit) {
    var plan by mutableStateOf<MovePlan?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** The user turned down access: Android may not ask again, and Settings is the way. */
    var denied by mutableStateOf(false)
        private set

    internal var ask: () -> Unit = {}
    private var afterAccess: (() -> Unit)? = null

    /** Asks for access to the phone's contacts, then does [then]. */
    fun requestAccess(then: (() -> Unit)? = null) {
        if (app.phoneBook.hasAccess()) {
            app.phone.checkAccess()
            then?.invoke()
            return
        }
        afterAccess = then
        ask()
    }

    internal fun answered() {
        val granted = app.phoneBook.hasAccess()
        denied = !granted
        app.phone.checkAccess()
        val then = afterAccess
        afterAccess = null
        if (granted) then?.invoke()
    }

    /** Works out what moving the phone's contacts in would do, then asks the user to confirm. */
    fun askMoveIn() {
        requestAccess {
            work {
                val country = app.country()
                val others = app.phoneBook.readOthers(country)
                if (others.isEmpty()) {
                    say(app.getString(R.string.move_in_none))
                } else {
                    val known = KnownContacts(app.store.current.contacts, country)
                    plan = MovePlan(
                        count = others.size,
                        names = others.map { it.contact.displayName() }.filter { it.isNotBlank() }.sortedWith(String.CASE_INSENSITIVE_ORDER),
                        alreadyHidden = others.count { known.find(it.contact)?.hidden == true },
                        googleAccounts = others.flatMap { it.accounts }.filter { it.isGoogle }.mapNotNull { it.name }.distinct(),
                    )
                }
            }
        }
    }

    fun cancel() {
        plan = null
    }

    fun confirmMoveIn() {
        plan ?: return
        plan = null
        work {
            val result = app.phone.moveIn()
            val res = app.resources
            say(
                when {
                    !result.published -> app.getString(R.string.move_in_failed)
                    result.stillThere > 0 -> res.getQuantityString(R.plurals.moved_in, result.moved, result.moved) + " · " +
                        res.getQuantityString(R.plurals.move_in_left, result.stillThere, result.stillThere)
                    else -> res.getQuantityString(R.plurals.moved_in, result.moved, result.moved)
                },
            )
        }
    }

    private fun work(block: suspend () -> Unit) {
        busy = true
        app.scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: SecurityException) {
                // Access taken back meanwhile.
                say(app.getString(R.string.phone_contacts_failed))
            } catch (e: IOException) {
                say(app.getString(R.string.phone_contacts_failed))
            } catch (e: IllegalArgumentException) {
                say(app.getString(R.string.phone_contacts_failed))
            } catch (e: UnsupportedOperationException) {
                say(app.getString(R.string.phone_contacts_failed))
            } finally {
                busy = false
            }
        }
    }
}

@Composable
fun rememberPhoneAccess(app: ContactsApplication, say: (String) -> Unit): PhoneAccess {
    val access = remember { PhoneAccess(app, say) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { access.answered() }
    access.ask = {
        try {
            permissions.launch(PhoneBook.PERMISSIONS)
        } catch (e: ActivityNotFoundException) {
            access.answered()
        }
    }
    return access
}

@Composable
fun PhoneDialogs(access: PhoneAccess) {
    access.plan?.let { MoveInDialog(it, access) }
    if (access.busy) {
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false),
            confirmButton = {},
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.width(20.dp))
                    Text(stringResource(R.string.working))
                }
            },
        )
    }
}

@Composable
private fun MoveInDialog(plan: MovePlan, access: PhoneAccess) {
    AlertDialog(
        onDismissRequest = access::cancel,
        icon = { Glyph(R.drawable.ic_download, null) },
        title = { Text(pluralStringResource(R.plurals.move_in_title, plan.count, plan.count)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val shown = plan.names.take(4)
                if (shown.isNotEmpty()) {
                    val more = plan.count - shown.size
                    Text(
                        shown.joinToString(", ") + if (more > 0) " +$more" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(stringResource(R.string.move_in_text))
                if (plan.googleAccounts.isNotEmpty()) Text(stringResource(R.string.move_in_accounts, plan.googleAccounts.joinToString(", ")))
                if (plan.alreadyHidden > 0) Text(pluralStringResource(R.plurals.move_in_hidden, plan.alreadyHidden, plan.alreadyHidden))
            }
        },
        confirmButton = { TextButton(onClick = access::confirmMoveIn) { Text(stringResource(R.string.move_in_action)) } },
        dismissButton = { TextButton(onClick = access::cancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/**
 * Where a contact is kept, under its name: "Hidden · only in this app", "Open · other apps can see it",
 * or — for a number nobody has — "Not in your contacts".
 */
@Composable
fun ContactStatus(contact: Contact?, modifier: Modifier = Modifier) {
    val (icon, text, color) = when {
        contact == null -> Triple(R.drawable.ic_person_outline, stringResource(R.string.not_in_contacts), MaterialTheme.colorScheme.onSurfaceVariant)
        contact.hidden -> Triple(R.drawable.ic_visibility_off, stringResource(R.string.status_hidden), Depth.Hidden)
        else -> Triple(R.drawable.ic_visibility, stringResource(R.string.status_open), MaterialTheme.colorScheme.primary)
    }
    val tint = if (LocalDarkTheme.current && contact?.hidden == true) lerp(color, Color.White, 0.45f) else color
    Surface(modifier, shape = CircleShape, color = tint.copy(alpha = 0.12f), contentColor = tint) {
        Row(Modifier.padding(start = 10.dp, end = 14.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
