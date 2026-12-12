package `in`.bipul.contacts.ui.details

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.actions.WhatsApp
import `in`.bipul.contacts.calls.CallHistory
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.ageOn
import `in`.bipul.contacts.ui.calls.CallLine
import `in`.bipul.contacts.ui.components.Avatar
import `in`.bipul.contacts.ui.components.ConfirmDialog
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.GlossyAction
import `in`.bipul.contacts.ui.components.PhoneAction
import `in`.bipul.contacts.ui.components.QuickButton
import `in`.bipul.contacts.ui.formatDate
import `in`.bipul.contacts.ui.formatDay
import `in`.bipul.contacts.ui.phone.HiddenSwitch
import `in`.bipul.contacts.ui.theme.Depth

/** A contact's page: photo and name, one-tap actions, whether other apps can see it, details and recent calls. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsScreen(contact: Contact?, prefs: Preferences) {
    val app = LocalAppState.current
    if (contact == null || contact.inTrash) {
        LaunchedEffect(Unit) { app.nav.pop() }
        return
    }
    val name = contact.displayName(prefs.lastNameFirst)
    val country = remember(prefs.country) { app.country() }
    val phone by app.app.phone.states.collectAsState()
    var menu by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = { IconButton(onClick = { app.nav.pop() }) { Glyph(R.drawable.ic_arrow_back, stringResource(R.string.cd_back)) } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
                actions = {
                    IconButton(onClick = { app.launch { app.store.setStarred(listOf(contact.id), !contact.starred) } }) {
                        if (contact.starred) {
                            Glyph(R.drawable.ic_star, stringResource(R.string.action_remove_favourite), tint = Depth.Star)
                        } else {
                            Glyph(R.drawable.ic_star_outline, stringResource(R.string.action_add_favourite))
                        }
                    }
                    IconButton(onClick = { app.nav.push(Screen.Edit(contact.id)) }) { Glyph(R.drawable.ic_edit, stringResource(R.string.edit)) }
                    Box {
                        IconButton(onClick = { menu = true }) { Glyph(R.drawable.ic_more_vert, stringResource(R.string.cd_more)) }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            MenuItem(R.string.action_share, R.drawable.ic_share) {
                                menu = false
                                app.actions.share(listOf(contact))
                            }
                            MenuItem(R.string.action_export, R.drawable.ic_upload) {
                                menu = false
                                app.transfer.export(listOf(contact))
                            }
                            MenuItem(R.string.action_delete, R.drawable.ic_delete) {
                                menu = false
                                confirmDelete = true
                            }
                        }
                    }
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item { Header(contact, name) }
            item { Actions(contact) }
            item { HiddenSwitch(contact.hidden, published = phone.access, onChange = { app.setHidden(listOf(contact.id), it) }) }
            item { ContactInfo(contact, country) }
            item { RecentCalls(contact, country) }
            item { About(contact) }
            if (contact.notes.isNotBlank()) {
                item {
                    Card {
                        CardTitle(stringResource(R.string.notes))
                        Text(contact.notes, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 16.dp))
                    }
                }
            }
            if (contact.created != 0L) {
                item {
                    Text(
                        stringResource(R.string.added_on, formatDay(contact.created)),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
    }
    if (confirmDelete) {
        ConfirmDialog(
            title = pluralStringResource(R.plurals.delete_title, 1, 1),
            text = stringResource(R.string.delete_text),
            confirm = stringResource(R.string.action_delete),
            destructive = true,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                val id = contact.id
                app.nav.pop()
                app.launch {
                    app.store.moveToTrash(listOf(id))
                    app.undoable(app.app.resources.getQuantityString(R.plurals.moved_to_trash, 1, 1), app.app.getString(R.string.undo)) {
                        app.store.restore(listOf(id))
                    }
                }
            },
        )
    }
}

@Composable
private fun MenuItem(text: Int, icon: Int, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(stringResource(text)) }, leadingIcon = { Glyph(icon, null) }, onClick = onClick)
}

/** The latest calls with any of the contact's numbers, once the app may read the call history. */
@Composable
private fun RecentCalls(contact: Contact, country: String) {
    val app = LocalAppState.current
    val history by app.app.calls.states.collectAsState()
    if (!history.access) return
    val keys = remember(contact.phones, country) {
        contact.phones.associateBy { CallHistory.keyOf(it.number, country) }.filterKeys { it.isNotEmpty() }
    }
    val calls = remember(history.calls, keys) { if (keys.isEmpty()) emptyList() else history.calls.filter { it.key in keys }.take(MAX_RECENT_CALLS) }
    if (calls.isEmpty()) return
    Card {
        CardTitle(stringResource(R.string.recent_calls))
        for (call in calls) {
            // Which number, when there's more than one.
            val detail = if (contact.phones.size > 1) keys[call.key]?.let { Labels.name(it.label) } else null
            CallLine(call, detail = detail)
        }
    }
}

private const val MAX_RECENT_CALLS = 8

@Composable
private fun Header(contact: Contact, name: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val glow = Depth.avatarColor(contact.uid.ifEmpty { name })
        Avatar(contact, name, 120.dp, Modifier.shadow(14.dp, CircleShape, ambientColor = glow, spotColor = glow))
        Spacer(Modifier.height(16.dp))
        Text(name.ifBlank { stringResource(R.string.no_name) }, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
        val work = listOf(contact.jobTitle, contact.company).filter { it.isNotBlank() }.joinToString(", ")
        val lines = listOfNotNull(
            contact.nickname.takeIf { it.isNotBlank() && it != name }?.let { "“$it”" },
            work.takeIf { it.isNotBlank() && it != name },
            contact.department.takeIf { it.isNotBlank() },
        )
        for (line in lines) {
            Text(line, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Actions(contact: Contact) {
    val actions = LocalAppState.current.actions
    val hasPhone = contact.phones.isNotEmpty()
    val email = contact.emails.firstOrNull { it.primary } ?: contact.emails.firstOrNull()
    Row(Modifier.fillMaxWidth().padding(vertical = 20.dp, horizontal = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
        GlossyAction(
            R.drawable.ic_call, stringResource(R.string.call), Depth.Call, hasPhone,
            onClick = { actions.call(contact) }, onLongClick = { actions.pick(contact, PhoneAction.CALL) },
        )
        GlossyAction(
            R.drawable.ic_whatsapp, stringResource(R.string.whatsapp), Depth.WhatsApp, hasPhone,
            onClick = { actions.whatsApp(contact) }, onLongClick = { actions.pick(contact, PhoneAction.WHATSAPP) },
        )
        GlossyAction(
            R.drawable.ic_message, stringResource(R.string.message), Depth.Message, hasPhone,
            onClick = { contact.callPhone?.let { actions.message(it.number) } }, onLongClick = { actions.pick(contact, PhoneAction.MESSAGE) },
        )
        GlossyAction(
            R.drawable.ic_email, stringResource(R.string.email), Depth.Email, email != null,
            onClick = { email?.let { actions.email(it.address) } },
        )
    }
}

@Composable
private fun Card(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) { Column(Modifier.padding(vertical = 4.dp)) { content() } }
}

@Composable
private fun CardTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 4.dp),
    )
}

/** One line of a card: icon column (only on a section's first line), text, optional buttons. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun InfoRow(
    icon: Int?,
    text: String,
    detail: String?,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(enabled = onClick != null || onLongClick != null, onClick = onClick ?: {}, onLongClick = onLongClick)
            .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(40.dp)) { if (icon != null) Glyph(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        Column(Modifier.weight(1f)) {
            Text(text, style = MaterialTheme.typography.bodyLarge)
            if (!detail.isNullOrBlank()) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        trailing()
    }
}

@Composable
private fun ContactInfo(contact: Contact, country: String) {
    if (contact.phones.isEmpty() && contact.emails.isEmpty() && contact.addresses.isEmpty()) return
    val actions = LocalAppState.current.actions
    Card {
        CardTitle(stringResource(R.string.contact_info))
        contact.phones.forEachIndexed { i, phone -> PhoneRow(contact, phone, if (i == 0) R.drawable.ic_call else null, country) }
        if (contact.emails.isNotEmpty() && contact.phones.isNotEmpty()) Divider()
        contact.emails.forEachIndexed { i, e ->
            InfoRow(
                if (i == 0) R.drawable.ic_email else null, e.address, Labels.name(e.label),
                onClick = { actions.email(e.address) }, onLongClick = { actions.copy(e.address) },
            )
        }
        if (contact.addresses.isNotEmpty() && (contact.phones.isNotEmpty() || contact.emails.isNotEmpty())) Divider()
        contact.addresses.forEachIndexed { i, a ->
            InfoRow(
                if (i == 0) R.drawable.ic_place else null, a.formatted(), Labels.name(a.label),
                onClick = { actions.map(a) }, onLongClick = { actions.copy(a.formatted()) },
            )
        }
    }
}

@Composable
private fun Divider() = HorizontalDivider(Modifier.padding(start = 60.dp, end = 20.dp), color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

/** A number: tap to call; WhatsApp and Message buttons; long-press to copy it, make it the default or block it. */
@Composable
private fun PhoneRow(contact: Contact, phone: Phone, icon: Int?, country: String) {
    val app = LocalAppState.current
    val actions = app.actions
    var menu by remember { mutableStateOf(false) }
    val formatted = PhoneNumbers.format(phone.number, country)
    val detail = Labels.name(phone.label) + if (phone.primary) " · " + stringResource(R.string.default_number) else ""
    Box {
        InfoRow(icon, formatted, detail, onClick = { actions.call(phone.number) }, onLongClick = { menu = true }) {
            QuickButton(R.drawable.ic_whatsapp, stringResource(R.string.cd_whatsapp, formatted), Depth.WhatsApp, onClick = { actions.whatsApp(phone.number) })
            Spacer(Modifier.width(8.dp))
            QuickButton(R.drawable.ic_message, stringResource(R.string.cd_message, formatted), Depth.Message, onClick = { actions.message(phone.number) })
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.copy)) },
                leadingIcon = { Glyph(R.drawable.ic_copy, null) },
                onClick = {
                    menu = false
                    actions.copy(phone.number)
                },
            )
            if (contact.phones.size > 1) {
                DropdownMenuItem(
                    text = { Text(stringResource(if (phone.primary) R.string.remove_default else R.string.set_default)) },
                    leadingIcon = { Glyph(R.drawable.ic_check, null) },
                    onClick = {
                        menu = false
                        val phones = contact.phones.map { it.copy(primary = !phone.primary && it == phone) }
                        app.launch { app.store.save(contact.copy(phones = phones)) }
                    },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.block_number)) },
                leadingIcon = { Glyph(R.drawable.ic_block, null) },
                onClick = {
                    menu = false
                    actions.block(phone.number)
                },
            )
            if (actions.hasWhatsAppBusiness()) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.open_in_whatsapp_business)) },
                    leadingIcon = { Glyph(R.drawable.ic_whatsapp, null) },
                    onClick = {
                        menu = false
                        actions.whatsApp(phone.number, WhatsApp.BUSINESS)
                    },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.open_in_whatsapp)) },
                    leadingIcon = { Glyph(R.drawable.ic_whatsapp, null) },
                    onClick = {
                        menu = false
                        actions.whatsApp(phone.number, WhatsApp.MESSENGER)
                    },
                )
            }
        }
    }
}

/** Dates, relations, websites and labels (a label chip opens the label). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun About(contact: Contact) {
    if (contact.events.isEmpty() && contact.relations.isEmpty() && contact.websites.isEmpty() && contact.labels.isEmpty()) return
    val app = LocalAppState.current
    Card {
        CardTitle(stringResource(R.string.about_contact))
        val events = contact.events.sortedBy { if (it.label == Labels.BIRTHDAY) 0 else 1 }
        events.forEachIndexed { i, e ->
            val date = formatDate(e.date)
            val age = if (e.label == Labels.BIRTHDAY) ageOn(e.date) else null
            val text = if (age != null) stringResource(R.string.date_with_age, date, age) else date
            InfoRow(
                if (i == 0) (if (e.label == Labels.BIRTHDAY) R.drawable.ic_cake else R.drawable.ic_event) else null,
                text, Labels.name(e.label),
            )
        }
        contact.relations.forEachIndexed { i, r ->
            InfoRow(if (i == 0) R.drawable.ic_people else null, r.name, Labels.name(r.label), onLongClick = { app.actions.copy(r.name) })
        }
        contact.websites.forEachIndexed { i, w ->
            InfoRow(
                if (i == 0) R.drawable.ic_link else null, w.url, Labels.name(w.label),
                onClick = { app.actions.web(w.url) }, onLongClick = { app.actions.copy(w.url) },
            )
        }
        if (contact.labels.isNotEmpty()) {
            Row(Modifier.padding(start = 20.dp, end = 12.dp, top = 6.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(40.dp)) { Glyph(R.drawable.ic_label, null, tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (label in contact.labels) {
                        AssistChip(onClick = { app.nav.push(Screen.Label(label)) }, label = { Text(label) })
                    }
                }
            }
        }
    }
}
