package `in`.bipul.contacts.backup

import android.content.pm.ApplicationInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class BackupConfigTest {

    @Test
    fun `Android keeps doing its own Auto Backup, through the agent that notes each run`() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getApplicationInfo(context.packageName, 0)
        assertEquals(ContactsBackupAgent::class.java.name, info.backupAgentName)
        assertTrue(info.flags and ApplicationInfo.FLAG_ALLOW_BACKUP != 0)
        // Without fullBackupOnly, declaring an agent switches the app to key/value backup, which would save nothing.
        assertTrue(info.flags and ApplicationInfo.FLAG_FULL_BACKUP_ONLY != 0)
    }
}
