package `in`.bipul.contacts.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Duplicates
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.InfoCard
import `in`.bipul.contacts.ui.components.SectionHeader
import `in`.bipul.contacts.ui.components.TabTitle
import `in`.bipul.contacts.ui.components.TextInputDialog
import `in`.bipul.contacts.ui.screens.backupSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Organise: merging, labels, backup, import and export, the phone's contacts, and Trash. */
@Composable
internal fun OrganiseTab(state: ContactsState, prefs: Preferences, padding: PaddingValues) {
    val app = LocalAppState.current
    var creating by rememberSaveable { mutableStateOf(false) }
    val duplicates by produceState(0, state.contacts, prefs.dismissedDuplicates) {
        value = withContext(Dispatchers.Default) { Duplicates.groups(state.contacts, app.country(), prefs.dismissedDuplicates).size }
    }
    // Below the status bar, not scrolling under its clock and icons (as the other tabs).
    LazyColumn(
        Modifier.fillMaxSize().padding(top = padding.calculateTopPadding()),
        contentPadding = PaddingValues(bottom = padding.calculateBottomPadding() + 16.dp),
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
        if (state.labels.isNotEmpty()) {
            item(key = "untagged") {
                OrganiseItem(R.drawable.ic_label_off, stringResource(R.string.untagged), trailing = state.untagged.size.toString()) {
                    app.nav.push(Screen.Untagged)
                }
            }
        }
        item { OrganiseItem(R.drawable.ic_new_label, stringResource(R.string.create_label)) { creating = true } }
        item { HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 24.dp)) }
        item {
            val backup by app.app.backup.states.collectAsState()
            OrganiseItem(R.drawable.ic_backup, stringResource(R.string.backup), backupSummary(backup)) {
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
        item { PhoneItem() }
        item {
            OrganiseItem(R.drawable.ic_delete, stringResource(R.string.trash), trailing = state.trash.size.takeIf { it > 0 }?.toString()) {
                app.nav.push(Screen.Trash)
            }
        }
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

/**
 * The open contacts in the phone's address book: access to allow (so other apps can see them), contacts
 * still to move in, publishing that failed, or all's well.
 */
@Composable
private fun PhoneItem() {
    val app = LocalAppState.current
    val phone by app.app.phone.states.collectAsState()
    val (title, detail) = when {
        !phone.access -> stringResource(R.string.phone_allow) to stringResource(R.string.phone_allow_detail)
        phone.failed -> stringResource(R.string.phone_failed) to stringResource(R.string.phone_failed_detail)
        phone.others > 0 -> stringResource(R.string.move_in_phone) to pluralStringResource(R.plurals.move_in_detail, phone.others, phone.others)
        else -> stringResource(R.string.phone_published) to pluralStringResource(R.plurals.phone_published_detail, phone.published, phone.published)
    }
    OrganiseItem(R.drawable.ic_smartphone, title, detail) {
        when {
            !phone.access -> app.phone.requestAccess()
            phone.failed -> app.launch { app.app.phone.sync() }
            phone.others > 0 -> app.phone.askMoveIn()
            else -> Unit
        }
    }
}
