package `in`.bipul.contacts.ui.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.bipul.contacts.R
import `in`.bipul.contacts.backup.AutoBackup
import `in`.bipul.contacts.backup.BackupProblem
import `in`.bipul.contacts.backup.BackupState
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.Screen
import `in`.bipul.contacts.ui.components.ConfirmDialog
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.formatWhen
import `in`.bipul.contacts.ui.theme.Depth
import `in`.bipul.contacts.ui.transfer.CreateFile

/** One line for the Organise tab and Settings: what needs the user, else the latest backup. */
@Composable
fun backupSummary(b: BackupState): String = when {
    !b.on -> stringResource(R.string.backup_off)
    b.problem == BackupProblem.CHANGED -> stringResource(R.string.backup_short_changed)
    b.problem == BackupProblem.DAMAGED -> stringResource(R.string.sync_damaged_title)
    b.problem == BackupProblem.NEWER_APP -> stringResource(R.string.sync_newer_title)
    b.problem == BackupProblem.NOT_A_BACKUP -> stringResource(R.string.sync_not_backup_title)
    b.problem != null -> stringResource(R.string.backup_failed_title)
    b.lastSaved > 0 -> stringResource(R.string.backup_summary_last, formatWhen(b.lastSaved))
    else -> stringResource(R.string.backup_never_title)
}

/**
 * Picks a backup file to restore from (a new phone, or a reinstall), which is backed up to from then
 * on. With no contacts here yet, they come back as the file has them; otherwise the two are synced.
 */
@Composable
fun rememberRestore(): () -> Unit {
    val app = LocalAppState.current
    val resources = LocalResources.current
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !app.app.backup.turnOn(uri)) app.say(resources.getString(R.string.backup_cannot_write))
    }
    return {
        try {
            // Any file type: Drive and others don't all call a .json file "application/json". It's checked before use.
            open.launch(arrayOf("*/*"))
        } catch (e: ActivityNotFoundException) {
            app.say(resources.getString(R.string.import_failed))
        }
    }
}

/**
 * Automatic backup: the file every contact is saved to a few seconds after each change, and synced
 * with the user's other phone through; what needs the user about it; and the ways back (Undo last
 * sync, a replaced file's copy).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen() {
    val app = LocalAppState.current
    val backup by app.app.backup.states.collectAsState()
    val resources = LocalResources.current
    var busy by remember { mutableStateOf(false) }
    var choosing by rememberSaveable { mutableStateOf(false) }
    var askOff by rememberSaveable { mutableStateOf(false) }
    var askUndo by rememberSaveable { mutableStateOf(false) }
    val turnOn: (Uri?) -> Unit = { uri ->
        if (uri != null && !app.app.backup.turnOn(uri)) app.say(resources.getString(R.string.backup_cannot_write))
    }
    val create = rememberLauncherForActivityResult(CreateFile(), turnOn)
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument(), turnOn)
    fun launch(picker: () -> Unit) {
        try {
            picker()
        } catch (e: ActivityNotFoundException) {
            app.say(resources.getString(R.string.export_failed))
        }
    }
    val newFile = { launch { create.launch(AutoBackup.FILE_NAME to AutoBackup.MIME_TYPE) } }
    // Any file type: Drive and others don't all call a .json file "application/json". It's checked before use.
    val existingFile = { launch { open.launch(arrayOf("*/*")) } }
    Scaffold(
        snackbarHost = { SnackbarHost(app.snackbar) },
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.backup)) },
                navigationIcon = { IconButton(onClick = { app.nav.pop() }) { Glyph(R.drawable.ic_arrow_back, stringResource(R.string.cd_back)) } },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = padding.calculateBottomPadding() + 24.dp)) {
            item { StatusHeader(backup) }
            item {
                BackupCard {
                    if (!backup.on) {
                        Text(stringResource(R.string.backup_text), style = MaterialTheme.typography.bodyMedium)
                        Button(onClick = newFile, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_choose)) }
                        OutlinedButton(onClick = existingFile, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_existing)) }
                        Text(stringResource(R.string.backup_existing_detail), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        FileRow(backup)
                        val problem = backup.problem
                        if (problem != null && problem != BackupProblem.UNREACHABLE) {
                            FilledTonalButton(onClick = { app.nav.push(Screen.SyncReview) }, modifier = Modifier.fillMaxWidth()) {
                                Text(stringResource(R.string.sync_review))
                            }
                        }
                        Button(
                            onClick = {
                                busy = true
                                app.launch {
                                    val saved = app.app.backup.backUp()
                                    val message = when {
                                        saved -> R.string.backup_done_title
                                        app.app.backup.current.problem == BackupProblem.CHANGED -> R.string.backup_short_changed
                                        else -> R.string.backup_failed
                                    }
                                    app.say(resources.getString(message))
                                    busy = false
                                }
                            },
                            enabled = !busy,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Glyph(R.drawable.ic_upload, null, Modifier.size(ButtonDefaults.IconSize))
                                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                                Text(stringResource(R.string.backup_now))
                            }
                        }
                        OutlinedButton(onClick = { choosing = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_change)) }
                        TextButton(onClick = { askOff = true }, modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.backup_turn_off)) }
                    }
                }
            }
            if (backup.undoAt > 0) {
                item {
                    SafetyCard(
                        icon = R.drawable.ic_undo,
                        title = stringResource(R.string.sync_undo_title),
                        text = stringResource(R.string.sync_undo_text, formatWhen(backup.undoAt)),
                        action = stringResource(R.string.sync_undo),
                    ) { askUndo = true }
                }
            }
            if (backup.replacedAt > 0) {
                item {
                    SafetyCard(
                        icon = R.drawable.ic_backup,
                        title = stringResource(R.string.sync_replaced_title),
                        text = stringResource(R.string.sync_replaced_text, formatWhen(backup.replacedAt)),
                        action = stringResource(R.string.sync_replaced_import),
                        secondary = stringResource(R.string.sync_replaced_delete),
                        onSecondary = { app.app.backup.discardReplaced() },
                    ) {
                        val copy = app.app.backup.replacedCopy()
                        if (copy == null) app.say(resources.getString(R.string.import_failed)) else app.transfer.importBytes(copy)
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (tip in listOf(R.string.backup_tip, R.string.backup_sync_tip, R.string.backup_plain_tip)) {
                        Text(stringResource(tip), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
    if (choosing) AutoBackupDialog(onNew = newFile, onExisting = existingFile, onDismiss = { choosing = false })
    if (askOff) {
        ConfirmDialog(
            title = stringResource(R.string.backup_turn_off),
            text = stringResource(R.string.backup_turn_off_text),
            confirm = stringResource(R.string.turn_off),
            onConfirm = { app.app.backup.turnOff() },
            onDismiss = { askOff = false },
        )
    }
    if (askUndo) {
        ConfirmDialog(
            title = stringResource(R.string.sync_undo_title),
            text = stringResource(R.string.sync_undo_confirm_text),
            confirm = stringResource(R.string.sync_undo),
            onConfirm = {
                app.launch {
                    val undone = app.app.backup.undoLastSync()
                    app.say(resources.getString(if (undone) R.string.sync_undone else R.string.sync_undo_expired))
                }
            },
            onDismiss = { askUndo = false },
        )
    }
}

private class Status(val color: Color, @param:DrawableRes val icon: Int, val title: String, val detail: String)

/** The answer at a glance: a big glossy badge, what it means, and when. */
@Composable
private fun StatusHeader(backup: BackupState) {
    val warning = R.drawable.ic_warning
    val status = when {
        !backup.on -> Status(Depth.Message, R.drawable.ic_backup, stringResource(R.string.backup_off), stringResource(R.string.backup_off_text))
        backup.problem == BackupProblem.CHANGED ->
            Status(Depth.Warning, R.drawable.ic_sync, stringResource(R.string.backup_short_changed), stringResource(R.string.backup_problem_changed))
        backup.problem == BackupProblem.DAMAGED -> Status(Depth.Warning, warning, stringResource(R.string.sync_damaged_title), stringResource(R.string.alert_damaged_text))
        backup.problem == BackupProblem.NEWER_APP -> Status(Depth.Warning, warning, stringResource(R.string.sync_newer_title), stringResource(R.string.alert_newer_text))
        backup.problem == BackupProblem.NOT_A_BACKUP ->
            Status(Depth.Warning, warning, stringResource(R.string.sync_not_backup_title), stringResource(R.string.backup_problem_not_backup))
        backup.problem != null -> Status(Depth.Warning, warning, stringResource(R.string.backup_failed_title), stringResource(R.string.backup_problem_unreachable))
        backup.lastSaved > 0 -> Status(
            Depth.Success,
            R.drawable.ic_cloud_done,
            stringResource(R.string.backup_done_title),
            stringResource(R.string.backup_summary_last, formatWhen(backup.lastSaved)) + " · " +
                pluralStringResource(R.plurals.backup_contacts, backup.contacts, backup.contacts),
        )
        else -> Status(Depth.Message, R.drawable.ic_backup, stringResource(R.string.backup_never_title), stringResource(R.string.backup_starting, backup.name))
    }
    Column(
        Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 12.dp, bottom = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(96.dp)
                .shadow(14.dp, CircleShape, ambientColor = status.color, spotColor = status.color)
                .clip(CircleShape)
                .background(Depth.gradient(status.color)),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.matchParentSize().background(Depth.gloss))
            Glyph(status.icon, null, Modifier.size(46.dp), tint = Color.White)
        }
        Spacer(Modifier.height(18.dp))
        Text(status.title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(status.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
}

/** The backup file's name, and where it is ("In Drive", "On this phone"). */
@Composable
private fun FileRow(backup: BackupState) {
    val onPhone = AutoBackup.isOnThePhone(backup.uri)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Glyph(if (onPhone) R.drawable.ic_smartphone else R.drawable.ic_backup, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        Spacer(Modifier.width(16.dp))
        Column {
            Text(backup.name, style = MaterialTheme.typography.titleSmall)
            val where = when {
                onPhone -> stringResource(R.string.backup_on_phone)
                backup.app.isNotEmpty() -> stringResource(R.string.backup_in_app, backup.app)
                else -> null
            }
            if (where != null) Text(where, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A way back after a sync: undo it, or get contacts back from a replaced file. */
@Composable
private fun SafetyCard(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    action: String,
    secondary: String? = null,
    onSecondary: () -> Unit = {},
    onAction: () -> Unit,
) {
    BackupCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(icon, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
            Text(title, style = MaterialTheme.typography.titleMedium)
        }
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onAction) { Text(action) }
            if (secondary != null) TextButton(onClick = onSecondary) { Text(secondary) }
        }
    }
}

/** A new file for this phone, or one already there: the one the user's other phone backs up to, or one from before. */
@Composable
private fun AutoBackupDialog(onNew: () -> Unit, onExisting: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Glyph(R.drawable.ic_backup, null) },
        title = { Text(stringResource(R.string.backup_change)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ChoiceRow(R.drawable.ic_add, stringResource(R.string.backup_new_file), stringResource(R.string.backup_new_file_detail)) {
                    onDismiss()
                    onNew()
                }
                ChoiceRow(R.drawable.ic_smartphone, stringResource(R.string.backup_existing_file), stringResource(R.string.backup_existing_detail)) {
                    onDismiss()
                    onExisting()
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun ChoiceRow(@DrawableRes icon: Int, title: String, detail: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(icon, null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
internal fun BackupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
