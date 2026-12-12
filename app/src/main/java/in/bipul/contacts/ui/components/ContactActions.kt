package `in`.bipul.contacts.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.Intents
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.actions.ShareContacts
import `in`.bipul.contacts.actions.WhatsApp
import `in`.bipul.contacts.actions.start
import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Settings
import `in`.bipul.contacts.ui.theme.Depth

enum class PhoneAction { CALL, WHATSAPP, MESSAGE }

/**
 * Everything a tap on Call, WhatsApp, Message, Email, an address or a website does. Calls go out
 * directly once CALL_PHONE is granted (asked on the first call); refused, they open the dialer.
 */
@Stable
class ContactActions internal constructor(
    private val context: Context,
    private val settings: Settings,
    private val store: ContactStore,
    private val country: () -> String,
    private val say: (String) -> Unit,
    private val askCallPermission: (String) -> Unit,
) {
    /** A contact whose numbers are being offered, and what to do with the one picked. */
    var picking by mutableStateOf<Pair<Contact, PhoneAction>?>(null)

    /** A number waiting for the user to confirm blocking it. */
    var blocking by mutableStateOf<String?>(null)

    fun call(contact: Contact) {
        contact.callPhone?.let { call(it.number) }
    }

    fun whatsApp(contact: Contact) {
        contact.whatsAppPhone?.let { whatsApp(it.number) }
    }

    /** Texts the number WhatsApp would open: the default one, else the first mobile. */
    fun message(contact: Contact) {
        contact.whatsAppPhone?.let { message(it.number) }
    }

    fun call(number: String) {
        if (settings.current.directCall && !canCall()) askCallPermission(number) else place(number)
    }

    internal fun place(number: String) {
        if (settings.current.directCall && canCall() && start(context, Intents.call(number))) return
        if (!start(context, Intents.dial(number))) say(context.getString(R.string.no_app_calls))
    }

    private fun canCall() = context.checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED

    /** Opens the chat in WhatsApp (or WhatsApp Business, per Settings or [packageName]). */
    fun whatsApp(number: String, packageName: String? = WhatsApp.app(context, settings.current.whatsApp)) {
        val digits = PhoneNumbers.whatsApp(number, country())
        if (digits == null) {
            say(context.getString(R.string.whatsapp_bad_number))
            return
        }
        WhatsApp.open(context, digits, packageName)
    }

    fun hasWhatsAppBusiness() = WhatsApp.installed(context, WhatsApp.BUSINESS) && WhatsApp.installed(context, WhatsApp.MESSENGER)

    fun message(number: String) {
        if (!start(context, Intents.sms(number))) say(context.getString(R.string.no_app_sms))
    }

    fun email(address: String) {
        if (!start(context, Intents.email(address))) say(context.getString(R.string.no_app_email))
    }

    fun map(address: Address) {
        if (!start(context, Intents.map(address.formatted()))) say(context.getString(R.string.no_app_maps))
    }

    fun web(url: String) {
        if (!start(context, Intents.web(url))) say(context.getString(R.string.no_app_web))
    }

    fun open(intent: Intent) = start(context, intent)

    fun share(contacts: List<Contact>) {
        if (contacts.isEmpty()) return
        val title = context.resources.getQuantityString(R.plurals.share_title, contacts.size)
        if (!start(context, ShareContacts.intent(context, contacts, store.photos, title))) say(context.getString(R.string.no_app_share))
    }

    /** Asks to block [number] (calls and texts from it), in the phone's own block list. */
    fun block(number: String) {
        blocking = number
    }

    /**
     * Android lets only the phone and messaging apps change its block list: opens its Blocked numbers
     * screen with the number copied, ready to paste into "Add a number".
     */
    fun confirmBlock() {
        val number = blocking ?: return
        blocking = null
        copy(number)
        val intent = context.getSystemService(TelecomManager::class.java)?.createManageBlockedNumbersIntent()
        if (intent == null || !start(context, intent)) say(context.getString(R.string.no_app_block))
    }

    fun copy(text: String) {
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText(text, text))
        // Android 13+ confirms copies itself.
        if (Build.VERSION.SDK_INT < 33) say(context.getString(R.string.copied))
    }

    /** One number: act on it now; several: let the user pick. */
    fun pick(contact: Contact, action: PhoneAction) {
        when (contact.phones.size) {
            0 -> Unit
            1 -> perform(contact.phones.first(), action)
            else -> picking = contact to action
        }
    }

    fun perform(phone: Phone, action: PhoneAction) = when (action) {
        PhoneAction.CALL -> call(phone.number)
        PhoneAction.WHATSAPP -> whatsApp(phone.number)
        PhoneAction.MESSAGE -> message(phone.number)
    }
}

@Composable
fun rememberContactActions(store: ContactStore, settings: Settings, country: () -> String, say: (String) -> Unit): ContactActions {
    val context = LocalContext.current
    var pendingCall by rememberSaveable { mutableStateOf<String?>(null) }
    val holder = remember { arrayOfNulls<ContactActions>(1) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        // Granted: the call goes out; refused: the dialer opens with the number instead.
        pendingCall?.let { holder[0]?.place(it) }
        pendingCall = null
    }
    val actions = remember(context) {
        ContactActions(context, settings, store, country, say) { number ->
            pendingCall = number
            permission.launch(Manifest.permission.CALL_PHONE)
        }
    }
    holder[0] = actions
    return actions
}

/** Confirms blocking a number: the phone's Blocked numbers screen opens, with the number ready to paste. */
@Composable
fun BlockDialog(actions: ContactActions, country: String) {
    val number = actions.blocking ?: return
    AlertDialog(
        onDismissRequest = { actions.blocking = null },
        icon = { Glyph(R.drawable.ic_block, null, tint = Depth.Missed) },
        title = { Text(stringResource(R.string.block_title, PhoneNumbers.format(number, country))) },
        text = { Text(stringResource(R.string.block_text)) },
        confirmButton = { TextButton(onClick = actions::confirmBlock) { Text(stringResource(R.string.block_open)) } },
        dismissButton = { TextButton(onClick = { actions.blocking = null }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The sheet that asks which number to call, WhatsApp or message. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NumberPicker(actions: ContactActions, country: String) {
    val (contact, action) = actions.picking ?: return
    ModalBottomSheet(onDismissRequest = { actions.picking = null }) {
        Text(
            stringResource(
                when (action) {
                    PhoneAction.CALL -> R.string.choose_number_call
                    PhoneAction.WHATSAPP -> R.string.choose_number_whatsapp
                    PhoneAction.MESSAGE -> R.string.choose_number_message
                },
            ),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        val (icon, color) = when (action) {
            PhoneAction.CALL -> R.drawable.ic_call to Depth.Call
            PhoneAction.WHATSAPP -> R.drawable.ic_whatsapp to Depth.WhatsApp
            PhoneAction.MESSAGE -> R.drawable.ic_message to Depth.Message
        }
        for (phone in contact.phones) {
            val label = Labels.name(phone.label) + if (phone.primary) " · " + stringResource(R.string.default_number) else ""
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable {
                        actions.picking = null
                        actions.perform(phone, action)
                    }
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(icon, null, tint = color)
                Spacer(Modifier.width(20.dp))
                Column {
                    Text(PhoneNumbers.format(phone.number, country), style = MaterialTheme.typography.bodyLarge)
                    Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding().height(16.dp))
    }
}
