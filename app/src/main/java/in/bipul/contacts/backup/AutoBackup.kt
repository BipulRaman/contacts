package `in`.bipul.contacts.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.ContactsState
import `in`.bipul.contacts.data.Settings
import `in`.bipul.contacts.data.SyncSnapshot
import `in`.bipul.contacts.formats.JsonBackup
import `in`.bipul.contacts.formats.UnreadableFileException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.TimeUnit

/**
 * Automatic backup and sync: every contact (with photos and labels) kept in one file the user picked
 * once, in Google Drive, OneDrive or on the phone, or in their Google Drive's hidden app folder once
 * they link their Google account. Each sync reads the backup, brings in what the user's other phones
 * changed there, and writes back what this phone has. Syncs run a few seconds after any change, on
 * coming back to the app, and hourly in the background; never waiting for the charger. With mobile
 * data turned off for backups, they wait for Wi-Fi instead.
 *
 * A picked file is read and written by its own app (Drive, OneDrive), so the app needs no internet for
 * it; a linked Google account is reached over HTTPS ([DriveFiles]).
 */
class AutoBackup(
    private val context: Context,
    private val store: ContactStore,
    private val settings: Settings,
    private val status: BackupStatus,
    private val scope: CoroutineScope,
    private val onWifi: () -> Boolean = { onUnmeteredNetwork(context) },
    private val clock: () -> Long = System::currentTimeMillis,
    /** The linked account's Drive folder. */
    private val drive: (email: String) -> DriveFiles = { DriveFiles(GoogleAccount.auth(context, it)) },
    /** Where a sync the user starts runs: never the main thread, which reading and writing the backup would stall. */
    private val work: CoroutineDispatcher = Dispatchers.IO,
) {
    private val syncing = Mutex()
    private var watching: Job? = null

    /** The contacts as of the last sync: what that sync itself changed needs no sync of its own. */
    @Volatile
    private var synced: ContactsState? = null

    @Volatile
    private var lastSync = 0L

    /** From now on, syncs a few seconds after every change (once the contacts are loaded). Safe to call again. */
    fun start() {
        if (watching != null) return
        if (status.current.autoOn) scheduleHourly(replace = false)
        watching = scope.launch {
            store.contacts.filter { it.loaded }.collectLatest { state ->
                if (!status.current.autoOn || state === synced) return@collectLatest
                // More changes coming (an import, a few quick edits) start the wait again.
                delay(DELAY)
                if (state === synced) return@collectLatest
                withContext(NonCancellable) { syncOrWait() }
            }
        }
    }

    /** Back in the app: brings in what the other phones changed meanwhile (at most once a minute). */
    fun syncSoon() {
        if (!status.current.autoOn || clock() - lastSync < MIN_GAP) return
        scope.launch { syncOrWait() }
    }

    /**
     * Backs up to, and syncs with, [uri]: a file just created, or ([existing]) the one the user's other
     * phone already uses. False if that place won't let the app write to the file later.
     */
    fun turnOn(uri: Uri, existing: Boolean): Boolean {
        try {
            context.contentResolver.takePersistableUriPermission(uri, READ_WRITE)
        } catch (e: SecurityException) {
            return false
        }
        val previous = status.current.autoUri
        status.startAuto(uri.toString(), displayName(uri), appName(uri), existing)
        if (previous.isNotEmpty() && previous != uri.toString()) release(previous)
        synced = null
        scheduleHourly(replace = true)
        scope.launch { syncOrWait() }
        return true
    }

    fun turnOff() {
        val uri = status.current.autoUri
        status.stopAuto()
        jobs()?.cancel(WAIT_JOB)
        jobs()?.cancel(HOURLY_JOB)
        if (uri.isNotEmpty()) release(uri)
    }

    /**
     * Backs up to, and syncs with, [email]'s Google Drive from now on, instead of a file: what's there
     * already (from another phone, or before a reinstall) comes in, and this phone's contacts go up.
     */
    fun linkDrive(email: String) {
        val previous = status.current.autoUri
        status.startDrive(email)
        if (previous.isNotEmpty()) release(previous)
        synced = null
        scheduleHourly(replace = true)
        scope.launch { syncOrWait() }
    }

    /** Stops backing up to Google Drive on this phone; the backup stays there, and other phones linked to the account carry on. */
    fun unlinkDrive() = turnOff()

    /** Backs up now, as the user asked (off the main thread): false if it failed or waits for Wi-Fi. */
    suspend fun backUpNow(): Boolean = withContext(work) {
        if (!status.current.autoOn) return@withContext false
        if (!store.current.loaded) store.load()
        if (!canSyncNow()) {
            waitForWifi()
            return@withContext false
        }
        jobs()?.cancel(WAIT_JOB)
        sync()
    }

    /** The mobile data choice changed: the hourly sync follows it, and changes waiting for Wi-Fi go now if they may. */
    fun mobileDataChanged() {
        if (!status.current.autoOn) return
        scheduleHourly(replace = true)
        if (settings.current.backupOverMobileData && status.current.autoWaiting) scope.launch { syncOrWait() }
    }

    /** The background jobs' work (Wi-Fi came, or the hourly sync); this process may not have read the contacts yet. */
    suspend fun syncFromJob() {
        if (!status.current.autoOn) return
        if (!store.current.loaded) store.load()
        sync()
    }

    private suspend fun syncOrWait() {
        if (!status.current.autoOn) return
        if (!store.current.loaded) store.load()
        if (canSyncNow()) {
            jobs()?.cancel(WAIT_JOB)
            sync()
        } else {
            waitForWifi()
        }
    }

    private fun canSyncNow(): Boolean {
        val auto = status.current
        return settings.current.backupOverMobileData || (!auto.onDrive && isOnThePhone(auto.autoUri)) || onWifi()
    }

    /**
     * One sync: reads the backup, brings in its changes, and writes back every contact here unless the
     * backup holds exactly that already. False if it couldn't be read or written. Its result only
     * counts for the place it synced with, should backups have moved elsewhere meanwhile.
     */
    internal suspend fun sync(): Boolean = syncing.withLock {
        val auto = status.current
        val target = auto.autoTarget
        if (!auto.autoOn) return@withLock true
        lastSync = clock()
        try {
            if (auto.onDrive) syncDrive(auto, drive(auto.driveAccount)) else syncFile(auto)
            true
        } catch (e: UnreadableFileException) {
            // Another kind of file: it's left as it is.
            failed(target, notBackup = true)
        } catch (e: RelinkException) {
            failed(target, relink = true)
        } catch (e: DriveException) {
            failed(target, relink = e.needsRelink, full = e.full)
        } catch (e: IOException) {
            failed(target)
        } catch (e: SecurityException) {
            // The file's permission is gone: revoked, or restored from another phone.
            failed(target)
        } catch (e: IllegalArgumentException) {
            failed(target)
        }
    }

    private suspend fun syncFile(auto: BackupState) {
        val uri = auto.autoUri.toUri()
        val text = read(uri)
        // A file synced before, or picked as the other phone's, is never empty: if it reads so, it
        // wasn't reachable, and writing this phone's contacts alone would drop the other phone's.
        if (text.isBlank() && (auto.autoSynced || auto.autoExisting)) throw IOException("Empty read")
        val remote = if (text.isBlank()) null else JsonBackup.readSync(text)
        if (remote != null) store.applySync(remote)
        val state = store.current
        val local = store.syncSnapshot()
        if (remote == null || fingerprint(local) != fingerprint(remote)) {
            val bytes = JsonBackup.writeSync(local).toByteArray()
            overwrite(uri).use { it.write(bytes) }
        }
        synced = state
        status.recordAutoSave(clock(), state.contacts.size, auto.autoTarget)
    }

    /**
     * The same with the backup in Google Drive. Drive answers for sure whether it's there (no backup
     * yet, or the user deleted the app's hidden data), so there's no empty read to guard against.
     * Unchanged since this phone's last sync (same MD5), it isn't downloaded again: only this phone's
     * own changes, if any, go up. Two phones starting at once may each create one: all come in, the
     * newest is kept, the rest deleted.
     */
    private suspend fun syncDrive(auto: BackupState, drive: DriveFiles) {
        val files = drive.find(FILE_NAME)
        val known = files.singleOrNull()?.takeIf { auto.driveChecksum.isNotEmpty() && it.md5 == auto.driveChecksum }
        if (known != null) {
            val state = store.current
            val local = store.syncSnapshot()
            val print = fingerprint(local)
            var checksum = known.md5
            if (print != auto.driveFingerprint) checksum = upload(drive, known.id, local)
            synced = state
            status.recordAutoSave(clock(), state.contacts.size, auto.autoTarget, checksum, print)
            return
        }
        val found = files.mapNotNull { f -> drive.download(f.id)?.let { f to JsonBackup.readSync(String(it, Charsets.UTF_8)) } }
        for ((_, remote) in found) store.applySync(remote)
        val state = store.current
        val local = store.syncSnapshot()
        val print = fingerprint(local)
        var checksum = found.singleOrNull()?.first?.md5.orEmpty()
        if (found.size != 1 || print != fingerprint(found.single().second)) checksum = upload(drive, found.firstOrNull()?.first?.id, local)
        for ((file, _) in found.drop(1)) drive.delete(file.id)
        synced = state
        status.recordAutoSave(clock(), state.contacts.size, auto.autoTarget, checksum, print)
    }

    /** Writes [local] to Drive as file [id] (null: a new one), and returns its MD5, as Drive will report it. */
    private suspend fun upload(drive: DriveFiles, id: String?, local: SyncSnapshot): String {
        val bytes = JsonBackup.writeSync(local).toByteArray()
        drive.upload(id, FILE_NAME, bytes)
        return MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun failed(target: String, notBackup: Boolean = false, relink: Boolean = false, full: Boolean = false): Boolean {
        status.recordAutoFailed(clock(), target, notBackup, relink, full)
        return false
    }

    /** The same contacts, Trash, deletions and labels give the same fingerprint (photos by their bytes). */
    private fun fingerprint(s: SyncSnapshot): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(JsonBackup.writeSync(s, exported = Instant.EPOCH, photos = false).toByteArray())
        for (item in s.contacts.sortedBy { it.contact.uid }) item.photo?.let(digest::update)
        return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
    }

    private fun read(uri: Uri): String {
        val input = context.contentResolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString())
        return input.use { String(readLimited(it), Charsets.UTF_8) }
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

    /** "wt" empties the old file first; providers that only take "w" replace the whole file with it. */
    private fun overwrite(uri: Uri): OutputStream {
        val resolver = context.contentResolver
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

    private fun waitForWifi() {
        val job = JobInfo.Builder(WAIT_JOB, ComponentName(context, AutoBackupJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            // Unlike Android's own backup: no waiting for the charger.
            .setRequiresCharging(false)
            .build()
        jobs()?.schedule(job)
        status.recordAutoWaiting()
    }

    /** Picks up the other phones' changes even while the app isn't opened (for Caller ID, say). */
    private fun scheduleHourly(replace: Boolean) {
        val jobs = jobs() ?: return
        if (!replace && jobs.getPendingJob(HOURLY_JOB) != null) return
        val network = if (settings.current.backupOverMobileData) JobInfo.NETWORK_TYPE_ANY else JobInfo.NETWORK_TYPE_UNMETERED
        val job = JobInfo.Builder(HOURLY_JOB, ComponentName(context, AutoBackupJob::class.java))
            .setPeriodic(TimeUnit.HOURS.toMillis(1))
            .setRequiredNetworkType(network)
            .setRequiresCharging(false)
            .build()
        jobs.schedule(job)
    }

    private fun jobs() = context.getSystemService(JobScheduler::class.java)

    private fun displayName(uri: Uri): String {
        val name = try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: SecurityException) {
            null
        } catch (e: IllegalArgumentException) {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: FILE_NAME
    }

    /** The app the file is in, as Android names it ("Drive"); empty for the phone's own storage, or if it can't be told. */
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
            context.contentResolver.releasePersistableUriPermission(uri.toUri(), READ_WRITE)
        } catch (e: SecurityException) {
            // Already gone.
        }
    }

    companion object {
        const val FILE_NAME = "private-contacts-backup.json"
        const val MIME_TYPE = "application/json"

        /** How long to wait after a change for more of them. */
        const val DELAY = 3_000L

        /** Coming back to the app syncs at most this often. */
        private const val MIN_GAP = 60_000L
        private const val MAX_FILE = 64 * 1024 * 1024
        private const val WAIT_JOB = 4201
        private const val HOURLY_JOB = 4202
        private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Places on the phone itself: there's no upload to wait for. */
        private val ON_THE_PHONE = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

        fun isOnThePhone(uri: String): Boolean = uri.toUri().authority in ON_THE_PHONE

        fun onUnmeteredNetwork(context: Context): Boolean {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val network = connectivity.activeNetwork ?: return false
            return connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        }
    }
}
