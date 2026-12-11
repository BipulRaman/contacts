package `in`.bipul.contacts.backup

import android.app.job.JobScheduler
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.core.content.edit
import androidx.core.net.toUri
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.ContactSync
import `in`.bipul.contacts.data.SyncSnapshot
import `in`.bipul.contacts.formats.JsonBackup
import `in`.bipul.contacts.formats.NewerBackupException
import `in`.bipul.contacts.formats.UnreadableFileException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.Properties

enum class BackupProblem {
    /** The file couldn't be opened or written: its app is offline, or the permission is gone. */
    UNREACHABLE,

    /** The file holds something else, which is never overwritten. */
    NOT_A_BACKUP,

    /** The file changed outside this phone since it last synced: nothing is written until the user reviews it. */
    CHANGED,

    /** The backup this phone synced with was changed outside it and can't be read any more: damaged, or emptied. */
    DAMAGED,

    /** A newer version of Private Contacts wrote the file; it's never overwritten by this one. */
    NEWER_APP,
}

data class BackupState(
    /** The backup file (content://…); empty while automatic backup is off. */
    val uri: String = "",
    val name: String = "",
    /** The app the file is in ("Drive", "OneDrive"); empty for the phone's own storage. */
    val app: String = "",
    val lastSaved: Long = 0,
    /** How many contacts (Trash aside) the file held then. */
    val contacts: Int = 0,
    val problem: BackupProblem? = null,
    val failedAt: Long = 0,
    /** When the last sync was applied; it can be undone while this is set. */
    val undoAt: Long = 0,
    /** When a changed or damaged backup file was replaced with this phone's contacts; a copy of it is kept. */
    val replacedAt: Long = 0,
) {
    val on: Boolean get() = uri.isNotEmpty()
}

/**
 * What changed in the backup file outside this phone, for the user to review before anything is
 * synced. [writer] and [written] say which phone saved the file last, and when. It stays the same
 * object while neither the file nor this phone's contacts change, so choices made in it hold.
 */
class SyncReview internal constructor(
    val analysis: ContactSync.Analysis,
    val writer: String,
    val written: Long,
    internal val hash: String,
    internal val remote: SyncSnapshot,
    internal val base: SyncSnapshot?,
    /** This phone's contacts as reviewed ([ContactSync.fingerprint]). */
    internal val localPrint: String,
)

enum class SyncResult { DONE, FILE_CHANGED, FAILED }

/**
 * Automatic backup, and syncing phones through it: every contact (photos, labels and Trash too) saved
 * to one file the user picked (in Google Drive, OneDrive or on the phone) a few seconds after every
 * change. The file's own app (Drive, OneDrive) uploads it and brings other phones' copies down, so the
 * app itself never goes online.
 *
 * Guardrails, so a backup is never lost or silently overwritten:
 * - The SHA-256 of the file this phone last wrote or synced is kept, with a copy of that file (the base).
 *   The file is only written over when it's still exactly that file (or empty and new).
 * - A file changed elsewhere is compared three ways (base, this phone, file). Only this phone's own
 *   changes are written without asking; anything from the other phone waits for the user's review
 *   ([reviews]). A phone with no contacts yet just takes the file as it is (a restore).
 * - Applying a sync keeps a copy of this phone's contacts first (Undo last sync); replacing a changed
 *   or damaged file keeps a copy of it.
 * - Every write is read back and compared; the file is checked again right before a sync is written.
 * - Never overwritten: other files, files from newer app versions, and a synced file that can't be
 *   read any more (damaged, or emptied), until the user chooses to replace it.
 */
class AutoBackup(
    private val context: Context,
    private val store: ContactStore,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    /** This phone's name, saved in the file so the other phone can say where changes came from. */
    private val device: String = deviceName(),
    /** This phone's private sync files (kept out of Android's backups). */
    private val syncDir: File = File(context.noBackupFilesDir, "sync"),
    /** Where the file is read and written (tests run it on their own scheduler). */
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    init {
        migrateOldStatus()
    }

    private val resolver: ContentResolver get() = context.contentResolver
    private val mutex = Mutex()
    private val state = MutableStateFlow(read())
    val states: StateFlow<BackupState> = state.asStateFlow()
    val current: BackupState get() = state.value
    private val review = MutableStateFlow<SyncReview?>(null)

    /** Changes from another phone waiting for the user. */
    val reviews: StateFlow<SyncReview?> = review.asStateFlow()
    private var started = false
    private var lastCheck = 0L

    private val baseFile get() = File(syncDir, "base.json")
    private val snapshotFile get() = File(syncDir, "before-sync.json")
    private val replacedFile get() = File(syncDir, "replaced-backup.json")

    /** From now on, backs up a few seconds after every change to the contacts. Safe to call again. */
    @OptIn(FlowPreview::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            // The first loaded state is the contacts as read; every later one is a change.
            store.contacts.filter { it.loaded }.drop(1).debounce(DELAY).collect { backUp() }
        }
    }

    /** Back in the app: looks at the file again (changes from another phone, a failed backup). */
    fun check(force: Boolean = false) {
        val s = state.value
        if (!s.on) return
        val now = clock()
        if (!force && now - lastCheck < CHECK_EVERY && s.problem == null) return
        lastCheck = now
        scope.launch { backUp() }
    }

    /**
     * Backs up to [uri] from now on: a file just created, or one already there (from another phone, or
     * from before), which is synced with. False if the app can't keep writing to it.
     */
    fun turnOn(uri: Uri): Boolean {
        try {
            resolver.takePersistableUriPermission(uri, READ_WRITE)
        } catch (e: SecurityException) {
            return false
        }
        val previous = state.value.uri
        if (previous.isNotEmpty() && previous != uri.toString()) release(previous)
        if (previous != uri.toString()) forgetBase()
        save(state.value.copy(uri = uri.toString(), name = displayName(uri), app = appName(uri), lastSaved = 0, contacts = 0, problem = null, failedAt = 0))
        scope.launch { backUp() }
        return true
    }

    fun turnOff() {
        val uri = state.value.uri
        forgetBase()
        save(state.value.copy(uri = "", name = "", app = "", lastSaved = 0, contacts = 0, problem = null, failedAt = 0))
        if (uri.isNotEmpty()) release(uri)
    }

    /** Backs up now (or finds changes to review); false if nothing was written. */
    suspend fun backUp(): Boolean = mutex.withLock { sync() }

    private suspend fun sync(): Boolean {
        val s = state.value
        if (!s.on) return false
        return guarded(s) { uri ->
            val existing = read(uri)
            val local = store.syncSnapshot()
            dropStaleUndo(local)
            val lastHash = prefs.getString(LAST_HASH, null)
            when {
                // Emptied since this phone synced with it: whatever the other phone had in it is gone too.
                existing.isEmpty() -> {
                    review.value = null
                    if (lastHash != null) failed(s, BackupProblem.DAMAGED) else publish(s, uri, local, 1)
                }
                lastHash != null && sha256(existing) == lastHash -> {
                    // Still the file this phone last wrote or synced: this phone's changes, if any, go to it.
                    review.value = null
                    val mine = parseOrNull(existing)
                    if (mine != null && ContactSync.sameContents(mine, local)) succeeded(s, local) else publish(s, uri, local, (mine?.generation ?: 0) + 1)
                }
                else -> changedElsewhere(s, uri, existing, local, hadBase = lastHash != null)
            }
        }
    }

    /** The file isn't the one this phone last wrote: work out what changed, and write only if nothing needs the user. */
    private suspend fun changedElsewhere(s: BackupState, uri: Uri, existing: ByteArray, local: SyncSnapshot, hadBase: Boolean): Boolean {
        val hash = sha256(existing)
        val print = ContactSync.fingerprint(local)
        // Looked at again, unchanged on both sides: the review the user may be in the middle of stays as it is.
        review.value?.let { if (it.hash == hash && it.localPrint == print) return failed(s, BackupProblem.CHANGED) }
        val remote = try {
            JsonBackup.readSync(String(existing, Charsets.UTF_8))
        } catch (e: NewerBackupException) {
            review.value = null
            return failed(s, BackupProblem.NEWER_APP)
        } catch (e: UnreadableFileException) {
            review.value = null
            return failed(s, if (hadBase) BackupProblem.DAMAGED else BackupProblem.NOT_A_BACKUP)
        }
        val base = if (hadBase) readBase() else null
        if (base == null && local.isEmpty) {
            // Nothing here yet (a new phone, or a reinstall): the backup comes in as it is.
            val restored = store.applySync { current -> remote.takeIf { current.isEmpty } } ?: return sync()
            review.value = null
            remember(existing)
            return succeeded(s, restored.second)
        }
        val analysis = ContactSync.analyze(base, local, remote)
        if (analysis.needsReview) {
            review.value = SyncReview(analysis, remote.writer, remote.written, hash, remote, base, print)
            return failed(s, BackupProblem.CHANGED)
        }
        review.value = null
        var contacts = local
        if (analysis.twins.isNotEmpty()) {
            // The same contacts new on both phones: this phone takes the file's uids (nothing else changes), so
            // the other phone doesn't see them deleted and added again.
            contacts = store.applySync { current ->
                if (ContactSync.analyze(base, current, remote).needsReview) null else ContactSync.merge(base, current, remote)
            }?.second ?: return sync()
        }
        return if (ContactSync.sameContents(contacts, remote)) {
            // Already in step (the other phone saved the same contacts): nothing to write, so phones settle.
            remember(existing)
            succeeded(s, contacts)
        } else {
            // Only this phone's own changes: the file gets them, saved as the newest version.
            publish(s, uri, contacts, maxOf(remote.generation, base?.generation ?: 0) + 1)
        }
    }

    /**
     * Applies the changes the user reviewed ([reviewed], as shown); [choices] settles contacts changed
     * on both phones. [SyncResult.FILE_CHANGED] if there's newer to review since, which isn't applied.
     */
    suspend fun applySync(reviewed: SyncReview, choices: Map<String, ContactSync.Side>): SyncResult = mutex.withLock {
        // Only what the user saw: a newer look at the file (or none) means there's something else to review.
        if (review.value !== reviewed) return@withLock SyncResult.FILE_CHANGED
        val pending = reviewed
        val s = state.value
        if (!s.on) return@withLock SyncResult.FAILED
        var result = SyncResult.FAILED
        guarded(s) { uri ->
            val existing = read(uri)
            if (sha256(existing) != pending.hash) {
                // Changed again since the review: look again rather than apply what the user didn't see.
                review.value = null
                sync()
                result = SyncResult.FILE_CHANGED
                return@guarded false
            }
            // Merged with the contacts as they are when applying, so nothing saved meanwhile is lost, and
            // only once a copy of them is kept (Undo).
            val (_, after) = store.applySync { current ->
                writeAtomically(snapshotFile, JsonBackup.writeSync(current).toByteArray())
                ContactSync.merge(pending.base, current, pending.remote, choices)
            } ?: return@guarded false
            review.value = null
            // The file's changes are in now: it's the file this phone last synced, should writing back fail below.
            remember(existing)
            save(state.value.copy(undoAt = clock()))
            prefs.edit { putString(UNDO_HASH, ContactSync.fingerprint(after)) }
            val ok = if (ContactSync.sameContents(after, pending.remote)) {
                // Took everything from the file and added nothing: the file already is the result.
                succeeded(s, after)
            } else {
                publish(s, uri, after, maxOf(pending.remote.generation, pending.base?.generation ?: 0) + 1)
            }
            if (ok) result = SyncResult.DONE
            ok
        }
        result
    }

    /**
     * Replaces a changed file ([reviewed], as shown) or a damaged one (null) with this phone's contacts,
     * keeping a copy of the file first. [SyncResult.FILE_CHANGED]: it changed since, and wasn't replaced.
     */
    suspend fun keepThisPhone(reviewed: SyncReview?): SyncResult = mutex.withLock {
        val s = state.value
        if (!s.on) return@withLock SyncResult.FAILED
        val expected = if (reviewed != null) BackupProblem.CHANGED else BackupProblem.DAMAGED
        if (s.problem != expected || review.value !== reviewed) return@withLock SyncResult.FILE_CHANGED
        var result = SyncResult.FAILED
        guarded(s) { uri ->
            val existing = read(uri)
            // Changed since it was shown, or (damaged) fixed by the other phone since: looked at again instead.
            val moved = if (reviewed != null) sha256(existing) != reviewed.hash else !unreadable(existing)
            if (moved) {
                review.value = null
                sync()
                result = SyncResult.FILE_CHANGED
                return@guarded false
            }
            keepReplaced(existing)
            review.value = null
            // Saved as the newest version, so the other phone doesn't take it for an old copy.
            val newest = maxOf(reviewed?.remote?.generation ?: 0, readBase()?.generation ?: 0)
            val ok = publish(s, uri, store.syncSnapshot(), newest + 1)
            if (ok) result = SyncResult.DONE
            ok
        }
        result
    }

    /**
     * Puts this phone's contacts back as they were before the last sync, then backs that up. False
     * (nothing changed) once the contacts have changed since the sync: undoing would lose that.
     */
    suspend fun undoLastSync(): Boolean = mutex.withLock {
        val snapshot = readOrNull(snapshotFile)?.let(::parseOrNull)
        val hash = prefs.getString(UNDO_HASH, null)
        val undone = if (snapshot == null || hash == null) {
            null
        } else {
            store.applySync { current -> snapshot.takeIf { ContactSync.fingerprint(current) == hash } }
        }
        dropUndo()
        if (undone == null) return@withLock false
        review.value = null
        // Newer than anything synced so far, so the other phone sees the undo as changes, not as an old copy.
        sync()
        true
    }

    /** The backup file this phone replaced, to import contacts from; null once it's gone. */
    fun replacedCopy(): ByteArray? = readOrNull(replacedFile)

    fun discardReplaced() {
        replacedFile.delete()
        save(state.value.copy(replacedAt = 0))
    }

    /** Runs [block] on the file, turning the ways a document can fail into [BackupProblem.UNREACHABLE]. */
    private suspend fun guarded(s: BackupState, block: suspend (Uri) -> Boolean): Boolean = withContext(io) {
        try {
            block(s.uri.toUri())
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            failed(s, BackupProblem.UNREACHABLE)
        } catch (e: SecurityException) {
            failed(s, BackupProblem.UNREACHABLE)
        } catch (e: IllegalArgumentException) {
            failed(s, BackupProblem.UNREACHABLE)
        } catch (e: IllegalStateException) {
            failed(s, BackupProblem.UNREACHABLE)
        } catch (e: UnsupportedOperationException) {
            // The file's app can't read or write it as asked.
            failed(s, BackupProblem.UNREACHABLE)
        }
    }

    /** Writes [contacts] to the file as save number [generation], reads it back to be sure, and remembers it as the last synced file. */
    private fun publish(s: BackupState, uri: Uri, contacts: SyncSnapshot, generation: Long): Boolean {
        val now = clock()
        val bytes = JsonBackup.writeSync(contacts.saved(generation, device, now), Instant.ofEpochMilli(now)).toByteArray()
        overwrite(uri).use { it.write(bytes) }
        if (!read(uri).contentEquals(bytes)) throw IOException("The backup file didn't keep what was written")
        remember(bytes)
        return succeeded(s, contacts)
    }

    private fun succeeded(s: BackupState, saved: SyncSnapshot): Boolean {
        if (state.value.uri == s.uri) {
            save(state.value.copy(lastSaved = clock(), contacts = saved.contacts.count { !it.contact.inTrash }, problem = null, failedAt = 0))
        }
        return true
    }

    private fun failed(s: BackupState, problem: BackupProblem): Boolean {
        if (state.value.uri == s.uri) save(state.value.copy(problem = problem, failedAt = clock()))
        return false
    }

    /** [bytes] are the file as this phone last wrote or synced it: its fingerprint, and a copy to compare with. */
    private fun remember(bytes: ByteArray) {
        writeAtomically(baseFile, bytes)
        prefs.edit { putString(LAST_HASH, sha256(bytes)) }
    }

    private fun forgetBase() {
        baseFile.delete()
        prefs.edit { remove(LAST_HASH) }
        review.value = null
    }

    private fun readBase(): SyncSnapshot? {
        val bytes = readOrNull(baseFile) ?: return null
        // The copy must still be what the fingerprint says, or it isn't trusted as the base.
        if (sha256(bytes) != prefs.getString(LAST_HASH, null)) return null
        return parseOrNull(bytes)
    }

    /** Undo is offered only right after a sync: once this phone's contacts change, the copy goes. */
    private fun dropStaleUndo(local: SyncSnapshot) {
        if (state.value.undoAt > 0 && prefs.getString(UNDO_HASH, null) != ContactSync.fingerprint(local)) dropUndo()
    }

    private fun dropUndo() {
        snapshotFile.delete()
        prefs.edit { remove(UNDO_HASH) }
        if (state.value.undoAt != 0L) save(state.value.copy(undoAt = 0))
    }

    private fun keepReplaced(bytes: ByteArray) {
        if (bytes.isEmpty()) return
        writeAtomically(replacedFile, bytes)
        save(state.value.copy(replacedAt = clock()))
    }

    private fun writeAtomically(target: File, bytes: ByteArray) {
        syncDir.mkdirs()
        val tmp = File(syncDir, target.name + ".tmp")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) throw IOException("Couldn't save " + target.name)
        }
    }

    private fun readOrNull(f: File): ByteArray? = try {
        if (f.exists()) f.readBytes() else null
    } catch (e: IOException) {
        null
    }

    private fun parseOrNull(bytes: ByteArray): SyncSnapshot? = try {
        JsonBackup.readSync(String(bytes, Charsets.UTF_8))
    } catch (e: UnreadableFileException) {
        null
    } catch (e: NewerBackupException) {
        null
    }

    /** Empty, or not a backup at all (a newer app's backup is one). */
    private fun unreadable(bytes: ByteArray): Boolean = bytes.isEmpty() || try {
        JsonBackup.readSync(String(bytes, Charsets.UTF_8))
        false
    } catch (e: UnreadableFileException) {
        true
    } catch (e: NewerBackupException) {
        false
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun read(uri: Uri): ByteArray {
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        return input.use(::readLimited)
    }

    private fun readLimited(input: InputStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            // Far bigger than any contacts backup: something else, and isn't read further.
            if (out.size() > MAX_FILE) return byteArrayOf(0)
        }
        return out.toByteArray()
    }

    /** "wt" empties the old file first; providers that only take "w" replace the whole file with it. */
    private fun overwrite(uri: Uri): OutputStream {
        val truncating = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: FileNotFoundException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        } catch (e: UnsupportedOperationException) {
            null
        }
        return truncating ?: resolver.openOutputStream(uri, "w") ?: throw FileNotFoundException(uri.toString())
    }

    private fun displayName(uri: Uri): String {
        val name = try {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: FILE_NAME
    }

    /** The app the file is in, as Android names it ("Drive"); empty for the phone's own storage. */
    private fun appName(uri: Uri): String {
        val authority = uri.authority ?: return ""
        if (authority in ON_THE_PHONE) return ""
        val pm = context.packageManager
        return try {
            pm.resolveContentProvider(authority, 0)?.applicationInfo?.loadLabel(pm)?.toString().orEmpty()
        } catch (e: RuntimeException) {
            ""
        }
    }

    private fun release(uri: String) {
        try {
            resolver.releasePersistableUriPermission(uri.toUri(), READ_WRITE)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    /**
     * Versions before 1.6 noted automatic backup's file in no_backup/backup-status.properties, and
     * scheduled background syncs: the same file is backed up to from now on (synced with afresh, as
     * nothing of its last sync was kept), and the jobs go.
     */
    private fun migrateOldStatus() {
        val old = File(context.noBackupFilesDir, "backup-status.properties")
        if (!old.exists()) return
        val p = Properties()
        try {
            old.inputStream().use(p::load)
        } catch (e: IOException) {
            // Nothing to carry over.
        } catch (e: IllegalArgumentException) {
            // Nothing to carry over.
        }
        val uri = p.getProperty("auto.uri").orEmpty()
        if (uri.isNotEmpty() && prefs.getString(URI, null).isNullOrEmpty()) {
            prefs.edit {
                putString(URI, uri)
                putString(NAME, p.getProperty("auto.name").orEmpty().ifEmpty { FILE_NAME })
                putString(APP, p.getProperty("auto.where").orEmpty())
            }
        }
        context.getSystemService(JobScheduler::class.java)?.cancelAll()
        old.delete()
    }

    private fun read(): BackupState = BackupState(
        uri = prefs.getString(URI, null).orEmpty(),
        name = prefs.getString(NAME, null).orEmpty(),
        app = prefs.getString(APP, null).orEmpty(),
        lastSaved = prefs.getLong(LAST_SAVED, 0),
        contacts = prefs.getInt(CONTACTS, 0),
        problem = BackupProblem.entries.firstOrNull { it.name == prefs.getString(PROBLEM, null) },
        failedAt = prefs.getLong(FAILED_AT, 0),
        undoAt = prefs.getLong(UNDO_AT, 0),
        replacedAt = prefs.getLong(REPLACED_AT, 0),
    )

    private fun save(s: BackupState) {
        prefs.edit {
            putString(URI, s.uri)
            putString(NAME, s.name)
            putString(APP, s.app)
            putLong(LAST_SAVED, s.lastSaved)
            putInt(CONTACTS, s.contacts)
            putString(PROBLEM, s.problem?.name)
            putLong(FAILED_AT, s.failedAt)
            putLong(UNDO_AT, s.undoAt)
            putLong(REPLACED_AT, s.replacedAt)
        }
        state.value = s
    }

    companion object {
        const val FILE_NAME = "private-contacts-backup.json"
        const val MIME_TYPE = "application/json"

        /** How long to wait after a change for more of them. */
        const val DELAY = 3_000L
        private const val MAX_FILE = 64 * 1024 * 1024
        private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Places on the phone itself, rather than in a cloud app. */
        private val ON_THE_PHONE = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

        fun isOnThePhone(uri: String): Boolean = uri.toUri().authority in ON_THE_PHONE

        private const val URI = "uri"
        private const val NAME = "name"
        private const val APP = "app"
        private const val LAST_SAVED = "last_saved"
        private const val CONTACTS = "contacts"
        private const val PROBLEM = "problem"
        private const val FAILED_AT = "failed_at"
        private const val UNDO_AT = "undo_at"
        private const val REPLACED_AT = "replaced_at"
        private const val LAST_HASH = "last_hash"
        private const val UNDO_HASH = "undo_hash"

        /** How often coming back to the app looks at the file again. */
        private const val CHECK_EVERY = 15_000L
    }
}

/** This phone's name as people know it ("Samsung SM-S918B", "Google Pixel 8"), saved in the backup file. */
private fun deviceName(): String {
    val maker = Build.MANUFACTURER.orEmpty().trim().replaceFirstChar { it.titlecase() }
    val model = Build.MODEL.orEmpty().trim()
    return if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model".trim()
}
