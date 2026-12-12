package `in`.bipul.contacts.ui.transfer

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import `in`.bipul.contacts.R
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.formats.ExportFormat
import `in`.bipul.contacts.formats.Formats
import `in`.bipul.contacts.formats.ImportFile
import `in`.bipul.contacts.formats.ImportFormat
import `in`.bipul.contacts.formats.ParsedContact
import `in`.bipul.contacts.formats.UnreadableFileException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream

/** A file read and waiting for the user to confirm the import. */
class ImportPreview(val file: ImportFile, val known: Int)

/** Import (file picker, shared .vcf files) and export (format choice, then where to save). */
@Stable
class Transfer internal constructor(
    private val context: Context,
    private val store: ContactStore,
    private val country: () -> String,
    private val wholeNames: () -> Boolean,
    private val say: (String) -> Unit,
    private val scope: CoroutineScope,
) {
    var preview by mutableStateOf<ImportPreview?>(null)
        private set
    var busy by mutableStateOf(false)
        private set

    /** Contacts waiting for the user to pick an export format. */
    var exporting by mutableStateOf<List<Contact>?>(null)
        private set

    internal var pickFile: () -> Unit = {}
    internal var createFile: (name: String, mimeType: String) -> Unit = { _, _ -> }
    internal var pendingExport: Pair<ExportFormat, List<Long>>? = null

    fun pickImport() = pickFile()

    fun importUris(uris: List<Uri>) = read { uris.map { uri -> context.contentResolver.openInputStream(uri)?.use(::readLimited) ?: throw IOException() } }

    /** A vCard shared as text rather than as a file. */
    fun importText(text: String) = read { listOf(text.toByteArray()) }

    /** A file already read (the copy of a backup file automatic backup replaced). */
    fun importBytes(bytes: ByteArray) = read { listOf(bytes) }

    private fun read(load: () -> List<ByteArray>) {
        scope.launch {
            busy = true
            try {
                val whole = wholeNames()
                val files = withContext(Dispatchers.IO) { load().map(Formats::read).map { if (whole) it.withWholeNames() else it } }
                val contacts = files.flatMap { it.contacts }
                if (contacts.isEmpty()) {
                    say(context.getString(R.string.import_none))
                } else {
                    val file = ImportFile(files.first().format, contacts, files.flatMap { it.labels }.distinct())
                    val known = withContext(Dispatchers.Default) { store.countKnown(contacts, country()) }
                    preview = ImportPreview(file, known)
                }
            } catch (e: UnreadableFileException) {
                say(context.getString(R.string.import_failed))
            } catch (e: IOException) {
                say(context.getString(R.string.import_failed))
            } catch (e: SecurityException) {
                say(context.getString(R.string.import_failed))
            } catch (e: IllegalArgumentException) {
                say(context.getString(R.string.import_failed))
            } finally {
                busy = false
            }
        }
    }

    /**
     * Imports the previewed file; [hidden] keeps its contacts from other apps (else they're open contacts,
     * which WhatsApp sees). A backup keeps each contact as it was.
     */
    fun confirmImport(skipDuplicates: Boolean, hidden: Boolean = false) {
        val p = preview ?: return
        preview = null
        scope.launch {
            busy = true
            try {
                val items = if (p.file.format == ImportFormat.BACKUP) {
                    p.file.contacts
                } else {
                    p.file.contacts.map { ParsedContact(it.contact.copy(hidden = hidden), it.photo, it.nameAsGiven) }
                }
                val result = store.import(items, p.file.labels, skipDuplicates, country())
                val res = context.resources
                val message = res.getQuantityString(R.plurals.imported, result.added, result.added) +
                    if (result.skipped > 0) " · " + res.getQuantityString(R.plurals.skipped, result.skipped, result.skipped) else ""
                say(message)
            } finally {
                busy = false
            }
        }
    }

    fun cancelImport() {
        preview = null
    }

    fun export(contacts: List<Contact>) {
        if (contacts.isNotEmpty()) exporting = contacts
    }

    fun cancelExport() {
        exporting = null
    }

    fun chooseFormat(format: ExportFormat) {
        val contacts = exporting ?: return
        exporting = null
        pendingExport = format to contacts.map { it.id }
        createFile(format.fileName(), format.mimeType)
    }

    internal fun onTarget(uri: Uri?) {
        val (format, ids) = pendingExport ?: return
        pendingExport = null
        if (uri == null) return
        scope.launch {
            busy = true
            try {
                val wanted = ids.toSet()
                val contacts = store.current.contacts.filter { it.id in wanted }
                withContext(Dispatchers.IO) {
                    val bytes = Formats.write(format, contacts, store.current.labels) { store.photos.read(it.uid) }
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: throw IOException()
                }
                say(context.resources.getQuantityString(R.plurals.exported, contacts.size, contacts.size))
            } catch (e: IOException) {
                say(context.getString(R.string.export_failed))
            } catch (e: SecurityException) {
                say(context.getString(R.string.export_failed))
            } finally {
                busy = false
            }
        }
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            if (out.size() > MAX_FILE) throw IOException("File too large")
        }
        return out.toByteArray()
    }

    private companion object {
        const val MAX_FILE = 64 * 1024 * 1024
    }
}

/** ACTION_CREATE_DOCUMENT with the file name and MIME type chosen at launch (one launcher, every format). */
internal class CreateFile : ActivityResultContract<Pair<String, String>, Uri?>() {
    override fun createIntent(context: Context, input: Pair<String, String>) =
        Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(input.second)
            .putExtra(Intent.EXTRA_TITLE, input.first)

    override fun parseResult(resultCode: Int, intent: Intent?): Uri? = intent?.data.takeIf { resultCode == Activity.RESULT_OK }
}

@Composable
fun rememberTransfer(
    store: ContactStore,
    country: () -> String,
    wholeNames: () -> Boolean,
    say: (String) -> Unit,
): Transfer {
    val context = LocalContext.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val transfer = remember(context) { Transfer(context, store, country, wholeNames, say, scope) }
    // An export waiting for the save dialog survives the app being killed behind it.
    var pending by rememberSaveable { mutableStateOf<String?>(null) }
    if (transfer.pendingExport == null && pending != null) {
        val (format, ids) = pending!!.split('|', limit = 2)
        transfer.pendingExport = ExportFormat.valueOf(format) to ids.split(',').mapNotNull { it.toLongOrNull() }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) transfer.importUris(listOf(uri))
    }
    val create = rememberLauncherForActivityResult(CreateFile()) { uri ->
        pending = null
        transfer.onTarget(uri)
    }
    transfer.pickFile = {
        try {
            open.launch(arrayOf("*/*"))
        } catch (e: ActivityNotFoundException) {
            say(resources.getString(R.string.import_failed))
        }
    }
    transfer.createFile = { name, mime ->
        pending = transfer.pendingExport?.let { (format, ids) -> format.name + "|" + ids.joinToString(",") }
        try {
            create.launch(name to mime)
        } catch (e: ActivityNotFoundException) {
            pending = null
            transfer.pendingExport = null
            say(resources.getString(R.string.export_failed))
        }
    }
    return transfer
}

@Composable
fun TransferDialogs(transfer: Transfer) {
    transfer.preview?.let { ImportDialog(it, transfer) }
    transfer.exporting?.let { ExportDialog(it, transfer) }
    if (transfer.busy) {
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
private fun formatName(format: ImportFormat) = stringResource(
    when (format) {
        ImportFormat.VCARD -> R.string.format_vcard
        ImportFormat.GOOGLE_CSV -> R.string.format_google_csv
        ImportFormat.OUTLOOK_CSV -> R.string.format_outlook_csv
        ImportFormat.CSV -> R.string.format_csv
        ImportFormat.EXCEL -> R.string.format_excel
        ImportFormat.LDIF -> R.string.format_ldif
        ImportFormat.BACKUP -> R.string.format_backup
    },
)

@Composable
private fun ImportDialog(preview: ImportPreview, transfer: Transfer) {
    val count = preview.file.contacts.size
    // A backup brings each contact back hidden or open, as it was; other files' contacts are one or the other.
    val backup = preview.file.format == ImportFormat.BACKUP
    var hidden by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = transfer::cancelImport,
        title = { Text(stringResource(R.string.import_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(pluralStringResource(R.plurals.import_found, count, count, formatName(preview.file.format)))
                if (preview.known > 0) Text(pluralStringResource(R.plurals.import_known, preview.known, preview.known))
                PreviewNames(preview.file.contacts)
                if (!backup) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(value = hidden, role = Role.Switch) { hidden = it }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(R.string.import_hidden), style = MaterialTheme.typography.bodyLarge)
                            Text(
                                stringResource(if (hidden) R.string.hidden_switch_on else R.string.hidden_switch_off),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Switch(checked = hidden, onCheckedChange = null)
                    }
                }
            }
        },
        confirmButton = {
            if (preview.known > 0) {
                TextButton(onClick = { transfer.confirmImport(skipDuplicates = true, hidden) }) { Text(stringResource(R.string.import_skip_duplicates)) }
            } else {
                TextButton(onClick = { transfer.confirmImport(skipDuplicates = false, hidden) }) { Text(stringResource(R.string.import_action)) }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = transfer::cancelImport) { Text(stringResource(R.string.cancel)) }
                if (preview.known > 0) {
                    TextButton(onClick = { transfer.confirmImport(skipDuplicates = false, hidden) }) { Text(stringResource(R.string.import_all)) }
                }
            }
        },
    )
}

/** The first few names, so the user can tell it's the right file. */
@Composable
private fun PreviewNames(contacts: List<ParsedContact>) {
    val names = contacts.take(4).map { it.contact.displayName() }.filter { it.isNotBlank() }
    if (names.isEmpty()) return
    val more = contacts.size - names.size
    Text(
        names.joinToString(", ") + if (more > 0) " +$more" else "",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 2,
    )
}

private val EXPORT_CHOICES = listOf(
    ExportFormat.VCARD to (R.string.export_vcard to R.string.export_vcard_detail),
    ExportFormat.GOOGLE_CSV to (R.string.export_google_csv to R.string.export_google_csv_detail),
    ExportFormat.OUTLOOK_CSV to (R.string.export_outlook_csv to R.string.export_outlook_csv_detail),
    ExportFormat.EXCEL to (R.string.export_excel to R.string.export_excel_detail),
    ExportFormat.JSON to (R.string.export_json to R.string.export_json_detail),
    ExportFormat.VCARD_4 to (R.string.export_vcard4 to R.string.export_vcard4_detail),
    ExportFormat.VCARD_21 to (R.string.export_vcard21 to R.string.export_vcard21_detail),
    ExportFormat.LDIF to (R.string.export_ldif to R.string.export_ldif_detail),
)

@Composable
private fun ExportDialog(contacts: List<Contact>, transfer: Transfer) {
    var choice by rememberSaveable { mutableStateOf(ExportFormat.VCARD) }
    AlertDialog(
        onDismissRequest = transfer::cancelExport,
        title = { Text(stringResource(R.string.export_title)) },
        text = {
            Column {
                Text(pluralStringResource(R.plurals.export_count, contacts.size, contacts.size), style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.heightIn(max = 380.dp).padding(top = 8.dp)) {
                    items(EXPORT_CHOICES, key = { it.first.name }) { (format, texts) ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { choice = format }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = choice == format, onClick = null)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text(stringResource(texts.first), style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    stringResource(texts.second),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
                Text(
                    stringResource(R.string.export_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { transfer.chooseFormat(choice) }) { Text(stringResource(R.string.export_action)) } },
        dismissButton = { TextButton(onClick = transfer::cancelExport) { Text(stringResource(R.string.cancel)) } },
    )
}
