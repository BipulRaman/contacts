package `in`.bipul.contacts.ui.screens

import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import `in`.bipul.contacts.R
import `in`.bipul.contacts.backup.AutoBackup
import `in`.bipul.contacts.backup.BackupProblem
import `in`.bipul.contacts.backup.BackupState
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Preferences
import `in`.bipul.contacts.ui.LocalAppState
import `in`.bipul.contacts.ui.components.ConfirmDialog
import `in`.bipul.contacts.ui.components.Glyph
import `in`.bipul.contacts.ui.components.SectionHeader
import `in`.bipul.contacts.ui.formatWhen
import `in`.bipul.contacts.ui.theme.Depth
import `in`.bipul.contacts.ui.transfer.CreateFile

/** Android 9+ encrypts its backup end to end with the screen lock; without one, the backup rules leave the contacts out. */
private fun needsScreenLock(context: Context) =
    Build.VERSION.SDK_INT >= 28 && context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure != true

/** Whether a screen lock is missing, checked again each time the user comes back (from setting one, say). */
@Composable
fun rememberNeedsScreenLock(): Boolean {
    val context = LocalContext.current
    var needs by remember { mutableStateOf(needsScreenLock(context)) }
    LifecycleResumeEffect(Unit) {
        needs = needsScreenLock(context)
        onPauseOrDispose { }
    }
    return needs
}

/** One line for the Organise tab and Settings: what's wrong, else the latest backup. */
@Composable
fun backupSummary(backup: BackupState, needsLock: Boolean): String {
    val last = maxOf(if (backup.problem == null) backup.backedUpAt else 0L, backup.fileAt, backup.driveAt)
    return when {
        backup.onDrive && backup.driveRelink -> stringResource(R.string.drive_relink_title)
        backup.onDrive && backup.driveFull -> stringResource(R.string.drive_full_title)
        backup.onDrive && backup.autoFailed -> stringResource(R.string.drive_failed_title)
        backup.autoFailed -> stringResource(R.string.auto_backup_failed_title)
        backup.autoOn && backup.autoWaiting -> stringResource(R.string.auto_backup_waiting_summary)
        // Automatic backup covers the contacts whatever Android's own backup is up to.
        backup.autoOn && last > 0 -> stringResource(R.string.backup_summary_last, formatWhen(last))
        needsLock -> stringResource(R.string.backup_summary_lock)
        backup.problem == BackupProblem.TOO_BIG -> stringResource(R.string.backup_too_big_title)
        last > 0 -> stringResource(R.string.backup_summary_last, formatWhen(last))
        else -> stringResource(R.string.backup_never_title)
    }
}

/**
 * Where the contacts are backed up: the user's Google Drive (once they link their Google account), a
 * backup file (automatically after every change, or now), and Android's own backup, with when it
 * last ran (as the backup agent noted it) or what's stopping it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupScreen(state: ContactsState, prefs: Preferences) {
    val app = LocalAppState.current
    val backup by app.app.backup.values.collectAsState()
    val needsLock = rememberNeedsScreenLock()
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
            item { StatusHeader(backup, needsLock) }
            item { SectionHeader(stringResource(R.string.drive_backup)) }
            item { DriveBackupCard(backup, prefs) }
            item { SectionHeader(stringResource(R.string.backup_file)) }
            item { FileBackupCard(backup, prefs, hasContacts = state.contacts.isNotEmpty()) }
            item { SectionHeader(stringResource(R.string.backup_phone)) }
            item { PhoneBackupCard(backup, needsLock) }
        }
    }
}

private class Status(val color: Color, @param:DrawableRes val icon: Int, val title: String, val detail: String)

/** The answer at a glance: a big glossy badge, what it means, and when. */
@Composable
private fun StatusHeader(backup: BackupState, needsLock: Boolean) {
    val done = R.drawable.ic_cloud_done
    val warning = R.drawable.ic_warning
    val status = if (backup.onDrive) driveHeader(backup) else when {
        backup.autoFailed && backup.autoNotBackup ->
            Status(Depth.Warning, warning, stringResource(R.string.auto_backup_not_backup_title), stringResource(R.string.auto_backup_not_backup_text, autoFile(backup)))
        backup.autoFailed ->
            Status(Depth.Warning, warning, stringResource(R.string.auto_backup_failed_title), stringResource(R.string.auto_backup_failed_text, autoFile(backup)))
        backup.autoOn && backup.autoWaiting ->
            Status(Depth.Message, R.drawable.ic_backup, stringResource(R.string.auto_backup_waiting_title), stringResource(R.string.auto_backup_waiting_text, autoFile(backup)))
        backup.autoOn && backup.fileAt > 0 -> Status(Depth.Success, done, stringResource(R.string.backup_done_title), lastSaved(backup))
        needsLock -> Status(Depth.Warning, warning, stringResource(R.string.backup_lock_title), stringResource(R.string.backup_lock_text))
        backup.problem == BackupProblem.TOO_BIG ->
            Status(Depth.Warning, warning, stringResource(R.string.backup_too_big_title), stringResource(R.string.backup_too_big_text))
        backup.problem == null && backup.backedUpAt > 0 -> Status(Depth.Success, done, stringResource(R.string.backup_done_title), phoneBackup(backup))
        backup.fileAt > 0 -> Status(Depth.Success, done, stringResource(R.string.backup_file_only_title), stringResource(R.string.backup_file_only_text))
        else -> Status(Depth.Message, R.drawable.ic_backup, stringResource(R.string.backup_never_title), stringResource(R.string.backup_never_text))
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

/** "Last synced: Today, 9:14 PM · 128 contacts" (or "Last saved" for a file saved by hand). */
@Composable
private fun lastSaved(backup: BackupState) =
    stringResource(if (backup.autoUri.isNotEmpty()) R.string.auto_backup_last else R.string.backup_file_last, formatWhen(backup.fileAt)) + " · " +
        pluralStringResource(R.plurals.backup_file_contacts, backup.fileContacts, backup.fileContacts)

/** "Last backup: Today, 9:14 PM · 128 contacts", to Google Drive. */
@Composable
private fun lastDriveBackup(backup: BackupState) =
    stringResource(R.string.backup_summary_last, formatWhen(backup.driveAt)) + " · " +
        pluralStringResource(R.plurals.backup_file_contacts, backup.driveContacts, backup.driveContacts)

/** The header while backups go to Google Drive. */
@Composable
private fun driveHeader(backup: BackupState): Status {
    val warning = R.drawable.ic_warning
    val email = backup.driveAccount
    return when {
        backup.driveRelink -> Status(Depth.Warning, warning, stringResource(R.string.drive_relink_title), stringResource(R.string.drive_relink, email))
        backup.driveFull -> Status(Depth.Warning, warning, stringResource(R.string.drive_full_title), stringResource(R.string.drive_full, email))
        backup.autoFailed && backup.autoNotBackup -> Status(Depth.Warning, warning, stringResource(R.string.drive_failed_title), stringResource(R.string.drive_unreadable, email))
        backup.autoFailed -> Status(Depth.Warning, warning, stringResource(R.string.drive_failed_title), stringResource(R.string.drive_failed_text, email))
        backup.autoWaiting -> Status(Depth.Message, R.drawable.ic_backup, stringResource(R.string.auto_backup_waiting_title), stringResource(R.string.drive_waiting_text, email))
        backup.driveAt > 0 -> Status(Depth.Success, R.drawable.ic_cloud_done, stringResource(R.string.backup_done_title), lastDriveBackup(backup))
        else -> Status(Depth.Message, R.drawable.ic_backup, stringResource(R.string.drive_backing_up), stringResource(R.string.drive_linked, email))
    }
}

/** "private-contacts-backup.json in Drive", "… on this phone", or just the name when the app can't be told. */
@Composable
private fun autoFile(backup: BackupState) = when {
    AutoBackup.isOnThePhone(backup.autoUri) -> stringResource(R.string.auto_backup_on_phone, backup.autoName)
    backup.autoWhere.isNotEmpty() -> stringResource(R.string.auto_backup_in, backup.autoName, backup.autoWhere)
    else -> backup.autoName
}

@Composable
private fun phoneBackup(backup: BackupState) =
    stringResource(if (backup.encrypted) R.string.backup_done_encrypted else R.string.backup_done_detail, formatWhen(backup.backedUpAt))

/**
 * Google Drive, like WhatsApp: link a Google account and the contacts go to its Drive a few seconds
 * after every change; on a new phone, linking the same account brings them back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DriveBackupCard(backup: BackupState, prefs: Preferences) {
    val app = LocalAppState.current
    val resources = LocalResources.current
    val link = rememberLinkGoogle()
    var unlinking by rememberSaveable { mutableStateOf(false) }
    BackupCard {
        if (!backup.onDrive) {
            Text(stringResource(R.string.drive_intro), style = MaterialTheme.typography.bodyMedium)
            if (backup.autoOn) {
                Text(stringResource(R.string.drive_replaces_file), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = link) {
                Glyph(R.drawable.ic_backup, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.drive_link))
            }
        } else {
            val email = backup.driveAccount
            val (line, error) = when {
                backup.driveRelink -> stringResource(R.string.drive_relink, email) to true
                backup.driveFull -> stringResource(R.string.drive_full, email) to true
                backup.autoFailed && backup.autoNotBackup -> stringResource(R.string.drive_unreadable, email) to true
                backup.autoFailed -> stringResource(R.string.drive_failed) to true
                backup.autoWaiting -> stringResource(R.string.drive_waiting) to false
                backup.driveAt > 0 -> lastDriveBackup(backup) to false
                else -> stringResource(R.string.drive_backing_up) to false
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) { Glyph(R.drawable.ic_person, null, Modifier.size(22.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer) }
                Spacer(Modifier.width(16.dp))
                Column {
                    Text(email, style = MaterialTheme.typography.titleSmall)
                    Text(line, style = MaterialTheme.typography.bodyMedium, color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (backup.driveRelink) {
                    Button(onClick = link) { Text(stringResource(R.string.drive_link_again)) }
                } else {
                    Button(onClick = {
                        app.launch {
                            val done = app.app.autoBackup.backUpNow()
                            val message = when {
                                done -> R.string.drive_backed_up
                                app.app.backup.current.autoWaiting -> R.string.drive_waiting
                                else -> R.string.drive_failed
                            }
                            app.say(resources.getString(message))
                        }
                    }) {
                        Glyph(R.drawable.ic_upload, null, Modifier.size(ButtonDefaults.IconSize))
                        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                        Text(stringResource(R.string.backup_now))
                    }
                }
                OutlinedButton(onClick = { unlinking = true }) { Text(stringResource(R.string.drive_unlink)) }
            }
            SwitchRow(
                title = stringResource(R.string.mobile_data),
                detail = stringResource(if (prefs.backupOverMobileData) R.string.mobile_data_on else R.string.mobile_data_off),
                checked = prefs.backupOverMobileData,
            ) { on ->
                app.settings.update { it.copy(backupOverMobileData = on) }
                app.app.autoBackup.mobileDataChanged()
            }
            Text(stringResource(R.string.drive_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (unlinking) {
        ConfirmDialog(
            title = stringResource(R.string.drive_unlink_title),
            text = stringResource(R.string.drive_unlink_text, backup.driveAccount),
            confirm = stringResource(R.string.drive_unlink),
            onConfirm = { app.app.autoBackup.unlinkDrive() },
            onDismiss = { unlinking = false },
        )
    }
}

/**
 * The backup file: synced automatically a few seconds after every change (over mobile data, or only
 * on Wi-Fi) with phones that use the same file, or saved now; and restoring one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FileBackupCard(backup: BackupState, prefs: Preferences, hasContacts: Boolean) {
    val app = LocalAppState.current
    val notKept = stringResource(R.string.auto_backup_not_kept)
    val cantOpen = stringResource(R.string.export_failed)
    var choosing by rememberSaveable { mutableStateOf(false) }
    val create = rememberLauncherForActivityResult(CreateFile()) { uri ->
        if (uri != null && !app.app.autoBackup.turnOn(uri, existing = false)) app.say(notKept)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !app.app.autoBackup.turnOn(uri, existing = true)) app.say(notKept)
    }
    fun launch(picker: () -> Unit) {
        try {
            picker()
        } catch (e: ActivityNotFoundException) {
            app.say(cantOpen)
        }
    }
    BackupCard {
        Text(if (backup.fileAt > 0) lastSaved(backup) else stringResource(R.string.backup_file_never), style = MaterialTheme.typography.titleSmall)
        // Automatic backups go to one place: the linked Google account takes over from a file.
        val fileFailed = backup.autoFailed && !backup.onDrive
        SwitchRow(
            title = stringResource(R.string.auto_backup),
            detail = when {
                backup.onDrive -> stringResource(R.string.drive_file_off)
                fileFailed && backup.autoNotBackup -> stringResource(R.string.auto_backup_not_backup, autoFile(backup))
                fileFailed -> stringResource(R.string.auto_backup_failed, autoFile(backup))
                backup.autoOn && backup.autoWaiting -> stringResource(R.string.auto_backup_waiting, autoFile(backup))
                backup.autoOn -> stringResource(R.string.auto_backup_on, autoFile(backup))
                else -> stringResource(R.string.auto_backup_off)
            },
            checked = backup.autoUri.isNotEmpty(),
            enabled = !backup.onDrive,
            error = fileFailed,
            onClick = if (fileFailed) { { choosing = true } } else null,
        ) { on -> if (on) choosing = true else app.app.autoBackup.turnOff() }
        if (backup.autoUri.isNotEmpty()) {
            SwitchRow(
                title = stringResource(R.string.mobile_data),
                detail = stringResource(if (prefs.backupOverMobileData) R.string.mobile_data_on else R.string.mobile_data_off),
                checked = prefs.backupOverMobileData,
            ) { on ->
                app.settings.update { it.copy(backupOverMobileData = on) }
                app.app.autoBackup.mobileDataChanged()
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Text(stringResource(R.string.backup_file_text), style = MaterialTheme.typography.bodyMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = app.transfer::backUp, enabled = hasContacts) {
                Glyph(R.drawable.ic_upload, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.backup_now))
            }
            OutlinedButton(onClick = app.transfer::pickImport) {
                Glyph(R.drawable.ic_download, null, Modifier.size(ButtonDefaults.IconSize))
                Spacer(Modifier.width(ButtonDefaults.IconSpacing))
                Text(stringResource(R.string.restore))
            }
        }
        Text(stringResource(R.string.backup_file_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    if (choosing) {
        AutoBackupDialog(
            onNew = { launch { create.launch(AutoBackup.FILE_NAME to AutoBackup.MIME_TYPE) } },
            // Any file type: Drive and others don't all call a .json file "application/json". It's checked before use.
            onExisting = { launch { open.launch(arrayOf("*/*")) } },
            onDismiss = { choosing = false },
        )
    }
}

/** A new file for this phone, or the one the user's other phone syncs with (to keep both in sync). */
@Composable
private fun AutoBackupDialog(onNew: () -> Unit, onExisting: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Glyph(R.drawable.ic_backup, null) },
        title = { Text(stringResource(R.string.auto_backup)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                ChoiceRow(R.drawable.ic_add, stringResource(R.string.auto_backup_new), stringResource(R.string.auto_backup_new_detail)) {
                    onDismiss()
                    onNew()
                }
                ChoiceRow(R.drawable.ic_smartphone, stringResource(R.string.auto_backup_existing), stringResource(R.string.auto_backup_existing_detail)) {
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

/**
 * The phone's own backup screen, which shows its Google account and has Back up now: Android's
 * Settings entry for it, else Google's screen directly, else Settings.
 */
private fun openBackupSettings(open: (Intent) -> Boolean) {
    listOf(
        Intent("com.android.settings.BACKUP_SETTINGS"),
        Intent().setComponent(ComponentName("com.google.android.gms", "com.google.android.gms.backup.component.BackupSettingsActivity")),
        Intent(Settings.ACTION_SETTINGS),
    ).firstOrNull(open)
}

/** Android's own backup: its status, how it works, and the way to the phone's backup screen. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PhoneBackupCard(backup: BackupState, needsLock: Boolean) {
    val app = LocalAppState.current
    BackupCard {
        val (status, warn) = when {
            needsLock -> stringResource(R.string.backup_phone_lock) to true
            backup.problem == BackupProblem.TOO_BIG -> stringResource(R.string.backup_too_big_title) to true
            backup.problem == null && backup.backedUpAt > 0 -> phoneBackup(backup) to false
            else -> stringResource(R.string.backup_never_title) to false
        }
        Text(status, style = MaterialTheme.typography.titleSmall, color = if (warn) Depth.Warning else Color.Unspecified)
        Text(stringResource(R.string.backup_phone_text), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.backup_phone_now), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (needsLock) {
                FilledTonalButton(onClick = { app.actions.open(Intent(DevicePolicyManager.ACTION_SET_NEW_PASSWORD)) }) {
                    Text(stringResource(R.string.set_screen_lock))
                }
            }
            OutlinedButton(onClick = { openBackupSettings(app.actions::open) }) { Text(stringResource(R.string.backup_settings)) }
        }
    }
}

/** A setting inside a card: tap the row or the switch. [onClick] replaces toggling (to fix a failure, say). */
@Composable
private fun SwitchRow(
    title: String,
    detail: String,
    checked: Boolean,
    enabled: Boolean = true,
    error: Boolean = false,
    onClick: (() -> Unit)? = null,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(enabled = enabled) { onClick?.invoke() ?: onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, color = if (enabled) Color.Unspecified else MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.width(16.dp))
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun BackupCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 1.dp,
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
