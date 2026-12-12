package `in`.bipul.contacts.ui.screens

import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.backup.BackupProblem
import `in`.bipul.contacts.backup.SyncResult
import `in`.bipul.contacts.backup.SyncReview
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactSync
import `in`.bipul.contacts.data.SyncedContact
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.Avatar
import `in`.bipul.contacts.ui.components.ConfirmDialog
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.theme.Depth

/**
 * What needs the user about the backup file: changes from another phone to review before syncing, a
 * file that can't be read any more, or one from a newer app version.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncReviewScreen() {
    val app = LocalAppState.current
    val backup by app.app.backup.states.collectAsState()
    val review by app.app.backup.reviews.collectAsState()
    LaunchedEffect(Unit) { if (review == null) app.app.backup.check(force = true) }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.sync_title)) },
                navigationIcon = { IconButton(onClick = { app.nav.pop() }) { Glyph(R.drawable.ic_arrow_back, stringResource(R.string.cd_back)) } },
            )
        },
    ) { padding ->
        val current = review
        when {
            current != null -> ChangesReview(current, padding)
            !backup.on -> Explained(padding, R.drawable.ic_backup, R.string.backup_off, R.string.backup_off_text, choose = R.string.backup_choose)
            backup.problem == BackupProblem.DAMAGED -> DamagedFile(padding)
            backup.problem == BackupProblem.NEWER_APP -> Explained(padding, R.drawable.ic_warning, R.string.sync_newer_title, R.string.sync_newer_text)
            backup.problem == BackupProblem.NOT_A_BACKUP ->
                Explained(padding, R.drawable.ic_warning, R.string.sync_not_backup_title, R.string.backup_problem_not_backup, choose = R.string.backup_change)
            backup.problem == BackupProblem.UNREACHABLE ->
                Explained(padding, R.drawable.ic_warning, R.string.backup_failed_title, R.string.backup_problem_unreachable, choose = R.string.backup_change)
            backup.problem == BackupProblem.CHANGED -> Checking(padding)
            else -> Explained(padding, R.drawable.ic_cloud_done, R.string.sync_up_to_date_title, R.string.sync_up_to_date_text)
        }
    }
}

@Composable
private fun ChangesReview(review: SyncReview, padding: PaddingValues) {
    val app = LocalAppState.current
    val resources = LocalResources.current
    val a = review.analysis
    val choices = remember(review) { mutableStateMapOf<String, ContactSync.Side>() }
    var understood by remember(review) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var askKeep by remember { mutableStateOf(false) }
    val keptThisPhone = rememberKeptThisPhone()
    val writer = review.writer.ifBlank { stringResource(R.string.sync_other_phone) }
    val incomingTitle = stringResource(R.string.sync_incoming_title, writer)
    val incomingText = stringResource(R.string.sync_incoming_text)
    val outgoingTitle = stringResource(R.string.sync_outgoing_title)
    val outgoingText = stringResource(R.string.sync_outgoing_text)

    Column(Modifier.fillMaxSize().padding(top = padding.calculateTopPadding())) {
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "intro") { Intro(review) }
            if (a.rollback) item(key = "rollback") { Notice(R.drawable.ic_warning, R.string.sync_rollback_title, stringResource(R.string.sync_rollback_text), danger = true) }
            if (a.massRemoval) {
                item(key = "mass") {
                    Notice(R.drawable.ic_warning, R.string.sync_mass_title, pluralStringResource(R.plurals.sync_mass_text, a.removals, a.removals, a.activeHere), danger = true) {
                        Row(
                            Modifier.fillMaxWidth().selectable(selected = understood, role = Role.Checkbox, onClick = { understood = !understood }),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = understood, onCheckedChange = null)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.sync_mass_confirm), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            }
            if (!a.hasBase) item(key = "first") { Notice(R.drawable.ic_info, R.string.sync_first_title, stringResource(R.string.sync_first_text)) }
            if (a.incoming.isNotEmpty() || a.labelsChanged) {
                section(key = "in", title = incomingTitle, subtitle = incomingText, changes = a.incoming) {
                    if (a.labelsChanged) item(key = "in-labels") { NoteRow(R.drawable.ic_label, stringResource(R.string.sync_labels_changed)) }
                }
            }
            if (a.conflicts.isNotEmpty()) {
                item(key = "both-title") { SectionHeading(stringResource(R.string.sync_both_title), stringResource(R.string.sync_both_text)) }
                items(a.conflicts, key = { "both-" + it.uid }) { c ->
                    ConflictCard(c, choices[c.uid] ?: c.suggested, writer) { choices[c.uid] = it }
                }
            }
            if (a.outgoing.isNotEmpty()) section(key = "out", title = outgoingTitle, subtitle = outgoingText, changes = a.outgoing)
        }
        Surface(tonalElevation = 3.dp) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = {
                        busy = true
                        app.launch {
                            when (app.app.backup.applySync(review, choices.toMap())) {
                                SyncResult.DONE -> {
                                    app.say(resources.getString(R.string.sync_done))
                                    app.nav.pop()
                                }
                                SyncResult.FILE_CHANGED -> app.say(resources.getString(R.string.sync_changed_again))
                                SyncResult.FAILED -> app.say(resources.getString(R.string.backup_failed))
                            }
                            busy = false
                        }
                    },
                    enabled = !busy && (!a.massRemoval || understood),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (busy) {
                        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                    } else {
                        Glyph(R.drawable.ic_sync, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.sync_apply))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { askKeep = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text(stringResource(R.string.sync_keep_this_phone), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { app.nav.pop() }, enabled = !busy) { Text(stringResource(R.string.sync_not_now)) }
                }
            }
        }
    }
    if (askKeep) {
        ConfirmDialog(
            title = stringResource(R.string.sync_keep_this_phone),
            text = stringResource(R.string.sync_keep_text),
            confirm = stringResource(R.string.sync_keep_confirm),
            destructive = true,
            onConfirm = {
                busy = true
                app.launch {
                    keptThisPhone(app.app.backup.keepThisPhone(review))
                    busy = false
                }
            },
            onDismiss = { askKeep = false },
        )
    }
}

/** What replacing the backup file with this phone's contacts came to: done (back to where the user was), or why not. */
@Composable
private fun rememberKeptThisPhone(): (SyncResult) -> Unit {
    val app = LocalAppState.current
    val resources = LocalResources.current
    return { result ->
        when (result) {
            SyncResult.DONE -> {
                app.say(resources.getString(R.string.sync_replaced))
                app.nav.pop()
            }
            SyncResult.FILE_CHANGED -> app.say(resources.getString(R.string.sync_changed_again))
            SyncResult.FAILED -> app.say(resources.getString(R.string.backup_failed))
        }
    }
}

/** A titled list of changes, with any extra rows ([more]) after them. */
private fun LazyListScope.section(key: String, title: String, subtitle: String, changes: List<ContactSync.Change>, more: LazyListScope.() -> Unit = {}) {
    item(key = "$key-title") { SectionHeading(title, subtitle, changes) }
    items(changes, key = { "$key-" + it.uid }) { ChangeRow(it) }
    more()
}

@Composable
private fun Intro(review: SyncReview) {
    Card(shape = RoundedCornerShape(24.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
        Column(Modifier.fillMaxWidth().padding(20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(R.drawable.ic_sync, null, Modifier.size(28.dp), tint = MaterialTheme.colorScheme.onSecondaryContainer)
                Spacer(Modifier.width(12.dp))
                Text(stringResource(R.string.sync_intro_title), style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            }
            Spacer(Modifier.height(8.dp))
            Text(stringResource(R.string.sync_intro_text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSecondaryContainer)
            if (review.writer.isNotBlank() && review.written > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.sync_last_saved_by, review.writer, relative(review.written)),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }
    }
}

@Composable
private fun Notice(@DrawableRes icon: Int, title: Int, text: String, danger: Boolean = false, extra: @Composable () -> Unit = {}) {
    val container = if (danger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (danger) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface
    Card(shape = RoundedCornerShape(20.dp), colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Glyph(icon, null, Modifier.size(22.dp), tint = content)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(title), style = MaterialTheme.typography.titleSmall)
            }
            Spacer(Modifier.height(6.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium)
            extra()
        }
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, detail: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onClick).padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, modifier = Modifier.padding(horizontal = 8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!detail.isNullOrBlank()) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SectionHeading(title: String, subtitle: String, changes: List<ContactSync.Change> = emptyList()) {
    Column(Modifier.padding(top = 8.dp, start = 4.dp, end = 4.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val counts = ContactSync.ChangeType.entries.mapNotNull { type ->
            val n = changes.count { it.type == type }
            if (n == 0) null else pluralStringResource(countLabel(type), n, n)
        }
        if (counts.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(counts.joinToString(" · "), style = MaterialTheme.typography.labelLarge)
        }
    }
}

@Composable
private fun ContactLine(contact: Contact, detail: String, detailColor: Color) {
    val name = contact.displayName().ifEmpty { stringResource(R.string.no_name) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Avatar(contact, name, 40.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall, color = detailColor)
        }
    }
}

@Composable
private fun ChangeRow(change: ContactSync.Change) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            ContactLine(change.contact, changeText(change), changeColor(change.type))
        }
    }
}

@Composable
private fun NoteRow(@DrawableRes icon: Int, text: String) {
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ConflictCard(c: ContactSync.Conflict, side: ContactSync.Side, writer: String, onChoose: (ContactSync.Side) -> Unit) {
    val differs = if (c.local != null && c.remote != null) ContactSync.fields(c.local, c.remote) else emptySet()
    Card(shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.fillMaxWidth().padding(12.dp)) {
            ContactLine(
                c.contact,
                if (differs.isEmpty()) "" else stringResource(R.string.sync_differs, fieldList(differs)),
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(Modifier.padding(vertical = 6.dp), color = MaterialTheme.colorScheme.outlineVariant)
            Choice(side == ContactSync.Side.THIS_PHONE, stringResource(R.string.sync_keep_mine), versionText(c.local)) { onChoose(ContactSync.Side.THIS_PHONE) }
            Choice(side == ContactSync.Side.OTHER, stringResource(R.string.sync_keep_theirs, writer), versionText(c.remote)) { onChoose(ContactSync.Side.OTHER) }
        }
    }
}

@Composable
private fun versionText(item: SyncedContact?): String {
    val c = item?.contact ?: return stringResource(R.string.sync_version_deleted)
    return when {
        c.inTrash -> stringResource(R.string.sync_version_trash, relative(c.deleted))
        c.updated > 0 -> stringResource(R.string.sync_version_edited, relative(c.updated))
        else -> ""
    }
}

/** "5 minutes ago", "2 days ago", "3 Dec 2025". */
private fun relative(time: Long): String =
    DateUtils.getRelativeTimeSpanString(time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun DamagedFile(padding: PaddingValues) {
    val app = LocalAppState.current
    val keptThisPhone = rememberKeptThisPhone()
    var ask by remember { mutableStateOf(false) }
    Explained(padding, R.drawable.ic_warning, R.string.sync_damaged_title, R.string.sync_damaged_text, choose = R.string.backup_change) {
        Button(onClick = { ask = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.sync_replace_damaged)) }
    }
    if (ask) {
        ConfirmDialog(
            title = stringResource(R.string.sync_replace_damaged),
            text = stringResource(R.string.sync_replace_damaged_text),
            confirm = stringResource(R.string.sync_keep_confirm),
            destructive = true,
            onConfirm = { app.launch { keptThisPhone(app.app.backup.keepThisPhone(null)) } },
            onDismiss = { ask = false },
        )
    }
}

@Composable
private fun Checking(padding: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(padding), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.sync_checking), style = MaterialTheme.typography.bodyLarge)
    }
}

/** A short explanation with an icon, any [actions], and (with [choose], its label) the way to the Backup screen to pick a file. */
@Composable
private fun Explained(
    padding: PaddingValues,
    @DrawableRes icon: Int,
    title: Int,
    text: Int,
    choose: Int? = null,
    actions: @Composable () -> Unit = {},
) {
    val app = LocalAppState.current
    Column(Modifier.fillMaxSize().padding(padding).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Glyph(icon, null, Modifier.size(40.dp), tint = MaterialTheme.colorScheme.primary)
        Text(stringResource(title), style = MaterialTheme.typography.titleLarge)
        Text(stringResource(text), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(4.dp))
        actions()
        if (choose != null) {
            OutlinedButton(
                onClick = {
                    // Back to the Backup screen when it's the one this came from, rather than a second copy of it.
                    if (app.nav.stack.getOrNull(app.nav.stack.size - 2) == Screen.Backup) app.nav.pop() else app.nav.replace(Screen.Backup)
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(stringResource(choose)) }
        }
    }
}

/** The banner on the Contacts tab when the backup file needs the user (changes to review, damage, a newer app's file). */
@Composable
fun BackupAlert(modifier: Modifier = Modifier) {
    val app = LocalAppState.current
    val backup by app.app.backup.states.collectAsState()
    val review by app.app.backup.reviews.collectAsState()
    val (title, text) = when (backup.problem) {
        BackupProblem.CHANGED -> {
            val r = review ?: return
            val n = r.analysis.incoming.size + r.analysis.conflicts.size + (if (r.analysis.labelsChanged) 1 else 0)
            stringResource(R.string.alert_changed_title, r.writer.ifBlank { stringResource(R.string.sync_other_phone) }) to
                if (n > 0) pluralStringResource(R.plurals.alert_changed_text, n, n) else stringResource(R.string.sync_rollback_title)
        }
        BackupProblem.DAMAGED -> stringResource(R.string.sync_damaged_title) to stringResource(R.string.alert_damaged_text)
        BackupProblem.NEWER_APP -> stringResource(R.string.sync_newer_title) to stringResource(R.string.alert_newer_text)
        else -> return
    }
    val danger = backup.problem == BackupProblem.DAMAGED
    Card(
        onClick = { app.nav.push(Screen.SyncReview) },
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (danger) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = if (danger) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onTertiaryContainer,
        ),
        modifier = modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Glyph(if (danger) R.drawable.ic_warning else R.drawable.ic_sync, null, Modifier.size(24.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(text, style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.sync_review), style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

@Composable
private fun changeText(change: ContactSync.Change): String = when (change.type) {
    ContactSync.ChangeType.ADDED -> stringResource(R.string.sync_added)
    ContactSync.ChangeType.EDITED ->
        if (change.fields.isEmpty()) stringResource(R.string.sync_edited) else stringResource(R.string.sync_edited_fields, fieldList(change.fields))
    ContactSync.ChangeType.TRASHED -> stringResource(R.string.sync_trashed)
    ContactSync.ChangeType.RESTORED -> stringResource(R.string.sync_restored)
    ContactSync.ChangeType.DELETED -> stringResource(R.string.sync_deleted)
}

@Composable
private fun changeColor(type: ContactSync.ChangeType): Color = when (type) {
    ContactSync.ChangeType.ADDED, ContactSync.ChangeType.RESTORED -> Depth.Success
    ContactSync.ChangeType.TRASHED, ContactSync.ChangeType.DELETED -> MaterialTheme.colorScheme.error
    ContactSync.ChangeType.EDITED -> MaterialTheme.colorScheme.onSurfaceVariant
}

private fun countLabel(type: ContactSync.ChangeType) = when (type) {
    ContactSync.ChangeType.ADDED -> R.plurals.sync_count_added
    ContactSync.ChangeType.EDITED -> R.plurals.sync_count_edited
    ContactSync.ChangeType.TRASHED -> R.plurals.sync_count_trashed
    ContactSync.ChangeType.RESTORED -> R.plurals.sync_count_restored
    ContactSync.ChangeType.DELETED -> R.plurals.sync_count_deleted
}

@Composable
private fun fieldList(fields: Set<ContactSync.Field>): String = fields.sorted().map { stringResource(fieldLabel(it)) }.joinToString(", ")

private fun fieldLabel(f: ContactSync.Field) = when (f) {
    ContactSync.Field.NAME -> R.string.sync_field_name
    ContactSync.Field.PHONE -> R.string.sync_field_phone
    ContactSync.Field.EMAIL -> R.string.sync_field_email
    ContactSync.Field.ADDRESS -> R.string.sync_field_address
    ContactSync.Field.WORK -> R.string.sync_field_work
    ContactSync.Field.WEBSITE -> R.string.sync_field_website
    ContactSync.Field.DATES -> R.string.sync_field_dates
    ContactSync.Field.RELATION -> R.string.sync_field_relation
    ContactSync.Field.NOTES -> R.string.sync_field_notes
    ContactSync.Field.LABELS -> R.string.sync_field_labels
    ContactSync.Field.FAVORITE -> R.string.sync_field_favorite
    ContactSync.Field.HIDDEN -> R.string.sync_field_hidden
    ContactSync.Field.PHOTO -> R.string.sync_field_photo
}
