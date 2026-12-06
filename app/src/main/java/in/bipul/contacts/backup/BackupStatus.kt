package `in`.bipul.contacts.backup

import android.app.backup.BackupAgent
import androidx.annotation.RequiresApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

/** Why Android's latest backup run left the contacts out. */
enum class BackupProblem {
    /** The phone's backup isn't end-to-end encrypted (no screen lock), and the rules allow only an encrypted one. */
    NOT_ENCRYPTED,

    /** Over Android's 25 MB for each app. */
    TOO_BIG,
}

data class BackupState(
    /** When Android last backed up the contacts (0: not on this phone yet), and whether end-to-end encrypted. */
    val backedUpAt: Long = 0,
    val encrypted: Boolean = false,
    /** When Android last left them out because its backup isn't end-to-end encrypted. */
    val notEncryptedAt: Long = 0,
    /** When they last didn't fit Android's quota. */
    val tooBigAt: Long = 0,
    /** When a backup file of every contact was last saved here (by hand or automatically), and how many contacts it held. */
    val fileAt: Long = 0,
    val fileContacts: Int = 0,
    /** Automatic backup's file (empty: off), its name, and a fingerprint of what it last saved. */
    val autoUri: String = "",
    val autoName: String = "",
    val autoHash: String = "",
    /** When automatic backup last failed to write its file (0: the last save worked). */
    val autoFailedAt: Long = 0,
    /** Changes are waiting for Wi-Fi (mobile data is off for backups). */
    val autoWaiting: Boolean = false,
) {
    val autoOn: Boolean get() = autoUri.isNotEmpty()
    val autoFailed: Boolean get() = autoOn && autoFailedAt != 0L

    /** What went wrong in Android's latest backup run, unless a backup has worked since. */
    val problem: BackupProblem?
        get() = when {
            // Android measures the backup first (noted as a backup), then reports it over quota.
            tooBigAt != 0L && tooBigAt >= backedUpAt && tooBigAt >= notEncryptedAt -> BackupProblem.TOO_BIG
            notEncryptedAt != 0L && notEncryptedAt >= backedUpAt -> BackupProblem.NOT_ENCRYPTED
            else -> null
        }
}

/**
 * What the app knows about its backups. Android never tells an app when, or whether, it backed it
 * up, so [ContactsBackupAgent] notes each run here. The note lives in no_backup/: it describes this
 * phone and never travels in a backup itself.
 */
class BackupStatus(dir: File) {

    private val file = File(dir, "backup-status.properties")
    private val state = MutableStateFlow(read())
    val values: StateFlow<BackupState> = state.asStateFlow()
    val current: BackupState get() = state.value

    /** Picks up what the backup agent wrote: Android runs it in a process of its own. */
    fun refresh() {
        state.value = read()
    }

    /** A backup run on Android 9+, whose transport flags say whether it's end-to-end encrypted, or a move to another phone. */
    @RequiresApi(28)
    fun recordPhoneBackup(transportFlags: Int, now: Long) {
        when {
            transportFlags and (BackupAgent.FLAG_DEVICE_TO_DEVICE_TRANSFER or TRANSFER_TO_IOS) != 0 -> Unit
            transportFlags and BackupAgent.FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED != 0 -> update { it.copy(backedUpAt = now, encrypted = true) }
            else -> update { it.copy(notEncryptedAt = now) }
        }
    }

    /** A backup run on Android 8, which has no end-to-end encryption to check. */
    fun recordUnencryptedBackup(now: Long) = update { it.copy(backedUpAt = now, encrypted = false) }

    fun recordTooBig(now: Long) = update { it.copy(tooBigAt = now) }

    fun recordFile(now: Long, contacts: Int) = update { it.copy(fileAt = now, fileContacts = contacts) }

    /** Automatic backup now saves to [uri]: the next save writes it whatever it last saved elsewhere. */
    fun startAuto(uri: String, name: String) =
        update { it.copy(autoUri = uri, autoName = name, autoHash = "", autoFailedAt = 0, autoWaiting = false) }

    fun stopAuto() = update { it.copy(autoUri = "", autoName = "", autoHash = "", autoFailedAt = 0, autoWaiting = false) }

    fun recordAutoSave(now: Long, contacts: Int, hash: String) =
        update { it.copy(fileAt = now, fileContacts = contacts, autoHash = hash, autoFailedAt = 0, autoWaiting = false) }

    /** Nothing new to save: whatever was waiting for Wi-Fi is already in the file. */
    fun recordAutoUnchanged() = update { it.copy(autoWaiting = false) }

    fun recordAutoFailed(now: Long) = update { it.copy(autoFailedAt = now, autoWaiting = false) }

    fun recordAutoWaiting() = update { it.copy(autoWaiting = true) }

    private fun update(change: (BackupState) -> BackupState) = synchronized(this) {
        // Read afresh: the backup agent may have written since this instance last looked.
        val before = read()
        val next = change(before)
        if (next != before) {
            try {
                write(next)
            } catch (e: IOException) {
                // Only a status note: the screen still shows it until the app restarts.
            }
        }
        state.value = next
    }

    private fun read(): BackupState {
        val p = Properties()
        try {
            file.inputStream().use(p::load)
        } catch (e: IOException) {
            return BackupState()
        } catch (e: IllegalArgumentException) {
            return BackupState()
        }
        fun long(key: String) = p.getProperty(key)?.toLongOrNull() ?: 0L
        return BackupState(
            backedUpAt = long(BACKED_UP),
            encrypted = p.getProperty(ENCRYPTED) == "true",
            notEncryptedAt = long(NOT_ENCRYPTED),
            tooBigAt = long(TOO_BIG),
            fileAt = long(FILE),
            fileContacts = long(FILE_CONTACTS).toInt(),
            autoUri = p.getProperty(AUTO_URI).orEmpty(),
            autoName = p.getProperty(AUTO_NAME).orEmpty(),
            autoHash = p.getProperty(AUTO_HASH).orEmpty(),
            autoFailedAt = long(AUTO_FAILED),
            autoWaiting = p.getProperty(AUTO_WAITING) == "true",
        )
    }

    private fun write(s: BackupState) {
        val p = Properties()
        p.setProperty(BACKED_UP, s.backedUpAt.toString())
        p.setProperty(ENCRYPTED, s.encrypted.toString())
        p.setProperty(NOT_ENCRYPTED, s.notEncryptedAt.toString())
        p.setProperty(TOO_BIG, s.tooBigAt.toString())
        p.setProperty(FILE, s.fileAt.toString())
        p.setProperty(FILE_CONTACTS, s.fileContacts.toString())
        p.setProperty(AUTO_URI, s.autoUri)
        p.setProperty(AUTO_NAME, s.autoName)
        p.setProperty(AUTO_HASH, s.autoHash)
        p.setProperty(AUTO_FAILED, s.autoFailedAt.toString())
        p.setProperty(AUTO_WAITING, s.autoWaiting.toString())
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        temp.outputStream().use { p.store(it, null) }
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }

    private companion object {
        /** BackupAgent.FLAG_CROSS_PLATFORM_DATA_TRANSFER_IOS (API 36.1): moving to an iPhone isn't a backup either. */
        const val TRANSFER_TO_IOS = 8

        const val BACKED_UP = "phone.backedUp"
        const val ENCRYPTED = "phone.encrypted"
        const val NOT_ENCRYPTED = "phone.notEncrypted"
        const val TOO_BIG = "phone.tooBig"
        const val FILE = "file.saved"
        const val FILE_CONTACTS = "file.contacts"
        const val AUTO_URI = "auto.uri"
        const val AUTO_NAME = "auto.name"
        const val AUTO_HASH = "auto.hash"
        const val AUTO_FAILED = "auto.failed"
        const val AUTO_WAITING = "auto.waiting"
    }
}
