package `in`.bipul.contacts.backup

import android.app.backup.BackupAgent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BackupStatusTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val encrypted = BackupAgent.FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED

    @Test
    fun `an encrypted backup and a backup file are remembered across restarts`() {
        BackupStatus(folder.root).apply {
            recordPhoneBackup(encrypted, 1_000)
            recordFile(2_000, 12)
        }
        val state = BackupStatus(folder.root).current
        assertEquals(BackupState(backedUpAt = 1_000, encrypted = true, fileAt = 2_000, fileContacts = 12), state)
        assertNull(state.problem)
    }

    @Test
    fun `a backup that isn't end-to-end encrypted leaves the contacts out until an encrypted one`() {
        val status = BackupStatus(folder.root)
        status.recordPhoneBackup(0, 1_000)
        assertEquals(BackupProblem.NOT_ENCRYPTED, status.current.problem)
        assertEquals(0L, status.current.backedUpAt)
        status.recordPhoneBackup(encrypted, 2_000)
        assertNull(status.current.problem)
    }

    @Test
    fun `moving to a new phone or an iPhone isn't a backup`() {
        val status = BackupStatus(folder.root)
        status.recordPhoneBackup(BackupAgent.FLAG_DEVICE_TO_DEVICE_TRANSFER or encrypted, 1_000)
        status.recordPhoneBackup(8, 2_000) // FLAG_CROSS_PLATFORM_DATA_TRANSFER_IOS
        assertEquals(BackupState(), status.current)
    }

    @Test
    fun `over the quota right after Android measured the backup means it wasn't sent`() {
        val status = BackupStatus(folder.root)
        status.recordPhoneBackup(encrypted, 1_000) // Android's measuring pass runs the backup too
        status.recordTooBig(1_000)
        assertEquals(BackupProblem.TOO_BIG, status.current.problem)
        status.recordPhoneBackup(encrypted, 90_000)
        assertNull(status.current.problem)
    }
}
