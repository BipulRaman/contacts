package `in`.bipul.contacts.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import android.content.Intent
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Directory
import `in`.bipul.contacts.data.Duplicates
import `in`.bipul.contacts.data.Entry
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.Avatar
import `in`.bipul.contacts.ui.components.ContactRow
import `in`.bipul.contacts.ui.components.EmptyState
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.InfoCard
import `in`.bipul.contacts.ui.components.PhoneAction
import `in`.bipul.contacts.ui.components.QuickButton
import `in`.bipul.contacts.ui.components.SectionHeader
import `in`.bipul.contacts.ui.components.TextInputDialog
import `in`.bipul.contacts.ui.screens.backupSummary
import `in`.bipul.contacts.ui.screens.rememberNeedsScreenLock
import `in`.bipul.contacts.ui.theme.Depth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

/** A birthday or other date coming up, [days] from today. */
private class Upcoming(val contact: Contact, val event: Event, val date: LocalDate, val days: Long)

private fun upcoming(contacts: List<Contact>, today: LocalDate, window: Long = 30): List<Upcoming> =
    contacts.flatMap { c ->
        c.events.map { e ->
            val next = e.date.nextOccurrence(today)
            Upcoming(c, e, next, ChronoUnit.DAYS.between(today, next))
        }
    }.filter { it.days <= window }.sortedBy { it.days }

@Composable
private fun TabTitle(text: String) {
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp))
}

@Composable
internal fun HighlightsTab(state: ContactsState, prefs: Preferences, padding: PaddingValues) {
    val app = LocalAppState.current
    val today = remember { LocalDate.now() }
    val favourites = remember(state.contacts, prefs) { Directory.build(state.contacts.filter { it.starred }, prefs) }
    val coming = remember(state.contacts, today) { upcoming(state.contacts, today) }
    val recent = remember(state.contacts) {
        val since = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
        state.contacts.filter { it.created > since }.sortedByDescending { it.created }.take(8)
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp),
    ) {
        item { TabTitle(stringResource(R.string.tab_highlights)) }
        if (favourites.isEmpty() && coming.isEmpty() && recent.isEmpty()) {
            item { EmptyState(stringResource(R.string.highlights_empty_title), stringResource(R.string.highlights_empty_text)) }
        }
        if (favourites.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.favourites)) }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(favourites, key = { it.contact.id }) { FavouriteTile(it) }
                }
            }
        }
        if (coming.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.coming_up)) }
            items(coming, key = { "${it.contact.id}-${it.event.label}-${it.event.date}" }) { UpcomingRow(it, prefs) }
        }
        if (recent.isNotEmpty()) {
            item { SectionHeader(stringResource(R.string.recently_added)) }
            items(recent, key = { "r" + it.id }) { c ->
                ContactRow(c, c.displayName(prefs.lastNameFirst), null, app.actions, onClick = { app.nav.push(Screen.Details(c.id)) })
            }
        }
    }
}

/** A favourite: a big raised avatar (tap for the contact) with one-tap Call and WhatsApp below. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FavouriteTile(entry: Entry) {
    val app = LocalAppState.current
    val c = entry.contact
    Column(
        Modifier
            .width(104.dp)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(onClick = { app.nav.push(Screen.Details(c.id)) })
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Avatar(c, entry.name, 68.dp, Modifier.shadow(6.dp, CircleShape))
        Spacer(Modifier.height(8.dp))
        Text(
            entry.name,
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        if (c.phones.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                QuickButton(
                    R.drawable.ic_call, stringResource(R.string.cd_call, entry.name), Depth.Call,
                    onClick = { app.actions.call(c) }, onLongClick = { app.actions.pick(c, PhoneAction.CALL) },
                )
                QuickButton(
                    R.drawable.ic_whatsapp, stringResource(R.string.cd_whatsapp, entry.name), Depth.WhatsApp,
                    onClick = { app.actions.whatsApp(c) }, onLongClick = { app.actions.pick(c, PhoneAction.WHATSAPP) },
                )
            }
        }
    }
}

@Composable
private fun UpcomingRow(u: Upcoming, prefs: Preferences) {
    val app = LocalAppState.current
    val name = u.contact.displayName(prefs.lastNameFirst)
    val whenText = when (u.days) {
        0L -> stringResource(R.string.today)
        1L -> stringResource(R.string.tomorrow)
        else -> pluralStringResource(R.plurals.in_days, u.days.toInt(), u.days.toInt())
    }
    val years = u.event.date.year?.let { u.date.year - it }?.takeIf { it > 0 }
    val extra = when {
        years == null -> null
        u.event.label == Labels.BIRTHDAY -> stringResource(R.string.turns, years)
        else -> pluralStringResource(R.plurals.years_since, years, years)
    }
    val subtitle = listOfNotNull(Labels.name(u.event.label), whenText, extra).joinToString(" · ")
    ContactRow(u.contact, name, subtitle, actions = null, onClick = { app.nav.push(Screen.Details(u.contact.id)) }) {
        if (u.contact.phones.isNotEmpty()) {
            QuickButton(
                R.drawable.ic_whatsapp, stringResource(R.string.cd_send_wishes, name), Depth.WhatsApp,
                onClick = { app.actions.whatsApp(u.contact) },
                onLongClick = { app.actions.pick(u.contact, PhoneAction.WHATSAPP) },
            )
        }
    }
}

@Composable
internal fun OrganiseTab(state: ContactsState, prefs: Preferences, padding: PaddingValues) {
    val app = LocalAppState.current
    var creating by rememberSaveable { mutableStateOf(false) }
    var moveHelp by rememberSaveable { mutableStateOf(false) }
    val duplicates by produceState(0, state.contacts, prefs.dismissedDuplicates) {
        value = withContext(Dispatchers.Default) { Duplicates.groups(state.contacts, app.country(), prefs.dismissedDuplicates).size }
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 16.dp),
    ) {
        item { TabTitle(stringResource(R.string.tab_organise)) }
        item { InfoCard(R.drawable.ic_shield, stringResource(R.string.privacy_banner)) }
        item {
            OrganiseItem(
                R.drawable.ic_merge, stringResource(R.string.merge_and_fix),
                if (duplicates > 0) pluralStringResource(R.plurals.duplicates_found, duplicates, duplicates) else stringResource(R.string.no_duplicates),
            ) { app.nav.push(Screen.Merge) }
        }
        item { SectionHeader(stringResource(R.string.labels)) }
        items(state.labels, key = { "label-$it" }) { label ->
            val count = remember(state.contacts, label) { state.withLabel(label).size }
            OrganiseItem(R.drawable.ic_label, label, trailing = count.toString()) { app.nav.push(Screen.Label(label)) }
        }
        item { OrganiseItem(R.drawable.ic_new_label, stringResource(R.string.create_label)) { creating = true } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 24.dp)) }
        item {
            val backup by app.app.backup.values.collectAsState()
            OrganiseItem(R.drawable.ic_backup, stringResource(R.string.backup), backupSummary(backup, rememberNeedsScreenLock())) {
                app.nav.push(Screen.Backup)
            }
        }
        item {
            OrganiseItem(R.drawable.ic_download, stringResource(R.string.import_from_file), stringResource(R.string.import_detail)) {
                app.transfer.pickImport()
            }
        }
        item {
            OrganiseItem(R.drawable.ic_upload, stringResource(R.string.export_to_file), stringResource(R.string.export_detail)) {
                app.transfer.export(state.contacts)
            }
        }
        item {
            OrganiseItem(R.drawable.ic_smartphone, stringResource(R.string.move_from_phone), stringResource(R.string.move_detail)) {
                moveHelp = true
            }
        }
        item {
            OrganiseItem(R.drawable.ic_delete, stringResource(R.string.trash), trailing = state.trash.size.takeIf { it > 0 }?.toString()) {
                app.nav.push(Screen.Trash)
            }
        }
        item { OrganiseItem(R.drawable.ic_settings, stringResource(R.string.settings)) { app.nav.push(Screen.Settings) } }
    }
    if (creating) {
        val taken = stringResource(R.string.label_exists)
        TextInputDialog(
            title = stringResource(R.string.create_label),
            initial = "",
            hint = stringResource(R.string.label_hint),
            confirm = stringResource(R.string.ok),
            onConfirm = { name -> app.launch { app.store.createLabel(name) } },
            onDismiss = { creating = false },
            error = { name -> taken.takeIf { state.labels.any { it.equals(name, ignoreCase = true) } } },
        )
    }
    if (moveHelp) MoveFromPhoneDialog { moveHelp = false }
}

/** A row of the Organise tab, its icon on a soft tinted disc. */
@Composable
private fun OrganiseItem(icon: Int, title: String, detail: String? = null, trailing: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(
                    Brush.linearGradient(
                        listOf(MaterialTheme.colorScheme.primaryContainer, lerp(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.primary, 0.2f)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) { Glyph(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) {
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (trailing != null) {
            Text(trailing, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** How to move contacts in without any contacts permission: share them from the phone's Contacts app. */
@Composable
internal fun MoveFromPhoneDialog(onDismiss: () -> Unit) {
    val app = LocalAppState.current
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Glyph(R.drawable.ic_smartphone, null) },
        title = { Text(stringResource(R.string.move_title)) },
        text = { Text(stringResource(R.string.move_text)) },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.got_it)) } },
        dismissButton = {
            TextButton(onClick = {
                onDismiss()
                app.actions.open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS))
            }) { Text(stringResource(R.string.open_contacts_app)) }
        },
    )
}
