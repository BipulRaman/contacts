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
    /** When a backup file of every contact was last saved here (by hand, or synced automatically), and how many contacts it held. */
    val fileAt: Long = 0,
    val fileContacts: Int = 0,
    /** Automatic backup and sync's file (empty: off), its name, and the app it's in ("Drive"; empty if unknown). */
    val autoUri: String = "",
    val autoName: String = "",
    val autoWhere: String = "",
    /** The file was picked as the one another phone already syncs with, rather than created here. */
    val autoExisting: Boolean = false,
    /** The file has been read or written at least once: from then on it's never empty. */
    val autoSynced: Boolean = false,
    /** When syncing with the file last failed (0: the last sync worked), and whether because it isn't a backup at all. */
    val autoFailedAt: Long = 0,
    val autoNotBackup: Boolean = false,
    /** Changes are waiting for Wi-Fi (mobile data is off for backups). */
    val autoWaiting: Boolean = false,
    /** The Google account whose Drive automatic backups and sync go to instead of a file (empty: not linked). */
    val driveAccount: String = "",
    /** When the contacts were last backed up to that Drive, and how many there were. */
    val driveAt: Long = 0,
    val driveContacts: Int = 0,
    /** Google needs the user to link the account again (they took the app's access back, say). */
    val driveRelink: Boolean = false,
    /** The account's Drive is full. */
    val driveFull: Boolean = false,
    /** What the Drive backup held after this phone's last sync: its MD5 (as Drive reports it), and its contacts' fingerprint. */
    val driveChecksum: String = "",
    val driveFingerprint: String = "",
) {
    val onDrive: Boolean get() = driveAccount.isNotEmpty()
    val autoOn: Boolean get() = autoUri.isNotEmpty() || onDrive
    val autoFailed: Boolean get() = autoOn && autoFailedAt != 0L

    /** Where automatic backups go now: a sync's result only counts if this hasn't changed since it began. */
    val autoTarget: String get() = if (onDrive) "drive:$driveAccount" else if (autoUri.isNotEmpty()) "file:$autoUri" else ""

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

    /** Automatic backup and sync now use [uri]: a new file, or ([existing]) the one another phone syncs with. */
    fun startAuto(uri: String, name: String, where: String, existing: Boolean) = update {
        it.stopped().copy(autoUri = uri, autoName = name, autoWhere = where, autoExisting = existing)
    }

    /** Automatic backup and sync now go to [email]'s Google Drive, instead of a file. */
    fun startDrive(email: String) = update { it.stopped().copy(driveAccount = email) }

    fun stopAuto() = update { it.stopped() }

    private fun BackupState.stopped() = copy(
        autoUri = "", autoName = "", autoWhere = "", autoExisting = false, autoSynced = false, autoFailedAt = 0, autoNotBackup = false,
        autoWaiting = false, driveAccount = "", driveAt = 0, driveContacts = 0, driveRelink = false, driveFull = false,
        driveChecksum = "", driveFingerprint = "",
    )

    /**
     * A sync of [target] worked: the file, or the Drive, holds every contact here as of [now] (for the
     * Drive, with that [checksum] and [fingerprint]). Ignored if backups have gone elsewhere meanwhile.
     */
    fun recordAutoSave(now: Long, contacts: Int, target: String, checksum: String = "", fingerprint: String = "") = update {
        if (it.autoTarget != target) return@update it
        val done = it.copy(autoSynced = true, autoFailedAt = 0, autoNotBackup = false, autoWaiting = false, driveRelink = false, driveFull = false)
        if (it.onDrive) {
            done.copy(driveAt = now, driveContacts = contacts, driveChecksum = checksum, driveFingerprint = fingerprint)
        } else {
            done.copy(fileAt = now, fileContacts = contacts)
        }
    }

    fun recordAutoFailed(now: Long, target: String, notBackup: Boolean = false, relink: Boolean = false, full: Boolean = false) = update {
        if (it.autoTarget != target) it else it.copy(autoFailedAt = now, autoNotBackup = notBackup, autoWaiting = false, driveRelink = relink, driveFull = full)
    }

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
            autoWhere = p.getProperty(AUTO_WHERE).orEmpty(),
            autoExisting = p.getProperty(AUTO_EXISTING) == "true",
            autoSynced = p.getProperty(AUTO_SYNCED) == "true",
            autoFailedAt = long(AUTO_FAILED),
            autoNotBackup = p.getProperty(AUTO_NOT_BACKUP) == "true",
            autoWaiting = p.getProperty(AUTO_WAITING) == "true",
            driveAccount = p.getProperty(DRIVE_ACCOUNT).orEmpty(),
            driveAt = long(DRIVE_SAVED),
            driveContacts = long(DRIVE_CONTACTS).toInt(),
            driveRelink = p.getProperty(DRIVE_RELINK) == "true",
            driveFull = p.getProperty(DRIVE_FULL) == "true",
            driveChecksum = p.getProperty(DRIVE_CHECKSUM).orEmpty(),
            driveFingerprint = p.getProperty(DRIVE_FINGERPRINT).orEmpty(),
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
        p.setProperty(AUTO_WHERE, s.autoWhere)
        p.setProperty(AUTO_EXISTING, s.autoExisting.toString())
        p.setProperty(AUTO_SYNCED, s.autoSynced.toString())
        p.setProperty(AUTO_FAILED, s.autoFailedAt.toString())
        p.setProperty(AUTO_NOT_BACKUP, s.autoNotBackup.toString())
        p.setProperty(AUTO_WAITING, s.autoWaiting.toString())
        p.setProperty(DRIVE_ACCOUNT, s.driveAccount)
        p.setProperty(DRIVE_SAVED, s.driveAt.toString())
        p.setProperty(DRIVE_CONTACTS, s.driveContacts.toString())
        p.setProperty(DRIVE_RELINK, s.driveRelink.toString())
        p.setProperty(DRIVE_FULL, s.driveFull.toString())
        p.setProperty(DRIVE_CHECKSUM, s.driveChecksum)
        p.setProperty(DRIVE_FINGERPRINT, s.driveFingerprint)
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
        const val AUTO_WHERE = "auto.where"
        const val AUTO_EXISTING = "auto.existing"
        const val AUTO_SYNCED = "auto.synced"
        const val AUTO_FAILED = "auto.failed"
        const val AUTO_NOT_BACKUP = "auto.notBackup"
        const val AUTO_WAITING = "auto.waiting"
        const val DRIVE_ACCOUNT = "drive.account"
        const val DRIVE_SAVED = "drive.saved"
        const val DRIVE_CONTACTS = "drive.contacts"
        const val DRIVE_RELINK = "drive.relink"
        const val DRIVE_FULL = "drive.full"
        const val DRIVE_CHECKSUM = "drive.md5"
        const val DRIVE_FINGERPRINT = "drive.fingerprint"
    }
}
