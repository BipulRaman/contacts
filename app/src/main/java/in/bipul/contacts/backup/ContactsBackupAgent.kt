package `in`.bipul.contacts.backup

import android.app.backup.BackupAgent
import android.app.backup.BackupDataInput
import android.app.backup.BackupDataOutput
import android.app.backup.FullBackupDataOutput
import android.os.Build
import android.os.ParcelFileDescriptor

/**
 * Android's own Auto Backup, unchanged (the rule files still decide what goes where and when), plus a
 * note of each run for the Backup screen. Android runs it in a restricted mode, without
 * ContactsApplication, so it only touches files.
 */
class ContactsBackupAgent : BackupAgent() {

    // Never called: android:fullBackupOnly keeps the app on Auto Backup, not key/value backup.
    override fun onBackup(oldState: ParcelFileDescriptor?, data: BackupDataOutput?, newState: ParcelFileDescriptor?) = Unit

    override fun onRestore(data: BackupDataInput?, appVersionCode: Int, newState: ParcelFileDescriptor?) = Unit

    override fun onFullBackup(data: FullBackupDataOutput) {
        super.onFullBackup(data)
        val status = BackupStatus(noBackupFilesDir)
        val now = System.currentTimeMillis()
        if (Build.VERSION.SDK_INT >= 28) status.recordPhoneBackup(data.transportFlags, now) else status.recordUnencryptedBackup(now)
    }

    override fun onQuotaExceeded(backupDataBytes: Long, quotaBytes: Long) {
        BackupStatus(noBackupFilesDir).recordTooBig(System.currentTimeMillis())
    }
}
