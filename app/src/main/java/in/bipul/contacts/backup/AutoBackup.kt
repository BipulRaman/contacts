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
import `in`.bipul.contacts.formats.JsonBackup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream
import java.security.MessageDigest
import java.time.Instant

/**
 * Automatic backup: a few seconds after any change, every contact (with photos and labels) goes into
 * one backup file the user picked once, in Google Drive, OneDrive or on the phone. Unlike Android's
 * own backup it never waits for the phone to charge or sit idle, and Drive or OneDrive upload the
 * file straight away. With mobile data turned off for backups, saves to the cloud wait for Wi-Fi
 * instead (a Wi-Fi-only job, still with no charging requirement).
 */
class AutoBackup(
    private val context: Context,
    private val store: ContactStore,
    private val settings: Settings,
    private val status: BackupStatus,
    private val scope: CoroutineScope,
    private val onWifi: () -> Boolean = { onUnmeteredNetwork(context) },
    private val clock: () -> Long = System::currentTimeMillis,
) {
    private val saving = Mutex()
    private var watching: Job? = null

    /** From now on, saves a few seconds after every change (once the contacts are loaded). Safe to call again. */
    fun start() {
        if (watching != null) return
        watching = scope.launch {
            store.contacts.filter { it.loaded }.collectLatest { state ->
                if (!status.current.autoOn) return@collectLatest
                // More changes coming (an import, a few quick edits) start the wait again.
                delay(DELAY)
                withContext(NonCancellable) { saveOrWait(state) }
            }
        }
    }

    /** Backs up to [uri], a file the user just created; false if that place won't let it be written again later. */
    fun turnOn(uri: Uri): Boolean {
        try {
            context.contentResolver.takePersistableUriPermission(uri, READ_WRITE)
        } catch (e: SecurityException) {
            return false
        }
        val previous = status.current.autoUri
        status.startAuto(uri.toString(), displayName(uri))
        if (previous.isNotEmpty() && previous != uri.toString()) release(previous)
        scope.launch { saveOrWait(store.current) }
        return true
    }

    fun turnOff() {
        val uri = status.current.autoUri
        status.stopAuto()
        jobs()?.cancel(JOB_ID)
        if (uri.isNotEmpty()) release(uri)
    }

    /** Mobile data was allowed for backups: changes waiting for Wi-Fi go now. */
    fun mobileDataAllowed() {
        if (status.current.autoWaiting) scope.launch { saveOrWait(store.current) }
    }

    /** The Wi-Fi job's work; this process may not have read the contacts yet. */
    suspend fun saveWaiting() {
        if (!status.current.autoOn) return
        if (!store.current.loaded) store.load()
        save(store.current)
    }

    private suspend fun saveOrWait(state: ContactsState) {
        val uri = status.current.autoUri
        if (uri.isEmpty() || !state.loaded) return
        if (settings.current.backupOverMobileData || uri.toUri().authority in ON_THE_PHONE || onWifi()) {
            jobs()?.cancel(JOB_ID)
            save(state)
        } else {
            waitForWifi()
        }
    }

    /** Writes the file if the contacts changed since it was last written; false if it couldn't be written. */
    internal suspend fun save(state: ContactsState): Boolean = saving.withLock {
        val uri = status.current.autoUri.ifEmpty { return@withLock true }.toUri()
        val hash = fingerprint(state)
        if (hash == status.current.autoHash) {
            status.recordAutoUnchanged()
            return@withLock true
        }
        try {
            val bytes = JsonBackup.write(state.contacts, state.labels, { store.photos.read(it.uid) }).toByteArray()
            overwrite(uri).use { it.write(bytes) }
            status.recordAutoSave(clock(), state.contacts.size, hash)
            true
        } catch (e: IOException) {
            failed()
        } catch (e: SecurityException) {
            // The file's permission is gone: revoked, or restored from another phone.
            failed()
        } catch (e: IllegalArgumentException) {
            failed()
        }
    }

    private fun failed(): Boolean {
        status.recordAutoFailed(clock())
        return false
    }

    /** The same contacts, labels and photos give the same fingerprint (the export time is left out). */
    private fun fingerprint(state: ContactsState): String {
        val digest = MessageDigest.getInstance("SHA-256")
        digest.update(JsonBackup.write(state.contacts, state.labels, { null }, exported = Instant.EPOCH).toByteArray())
        for (c in state.contacts) store.photos.read(c.uid)?.let(digest::update)
        return digest.digest().joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }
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
        val job = JobInfo.Builder(JOB_ID, ComponentName(context, AutoBackupJob::class.java))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
            // Unlike Android's own backup: no waiting for the charger.
            .setRequiresCharging(false)
            .build()
        jobs()?.schedule(job)
        status.recordAutoWaiting()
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

        private const val JOB_ID = 4201
        private const val READ_WRITE = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

        /** Places on the phone itself: there's no upload to wait for. */
        private val ON_THE_PHONE = setOf("com.android.externalstorage.documents", "com.android.providers.downloads.documents")

        fun onUnmeteredNetwork(context: Context): Boolean {
            val connectivity = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val network = connectivity.activeNetwork ?: return false
            return connectivity.getNetworkCapabilities(network)?.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) == true
        }
    }
}
