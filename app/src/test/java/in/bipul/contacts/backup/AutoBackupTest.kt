package `in`.bipul.contacts.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.net.Uri
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Settings
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {

    private val context = RuntimeEnvironment.getApplication()
    private val store = ContactStore(context, "auto-backup-test.db")
    private val settings = Settings(context.getSharedPreferences("auto-backup-test", Context.MODE_PRIVATE))
    private val status = BackupStatus(File(context.filesDir, "status"))
    private val target = Uri.parse("content://backup.test/private-contacts-backup.json")
    private val saved = mutableListOf<ByteArrayOutputStream>()
    private var wifi = true

    @Before
    fun files() {
        shadowOf(context.contentResolver).registerOutputStreamSupplier(target) { ByteArrayOutputStream().also(saved::add) }
    }

    private fun TestScope.autoBackup() = AutoBackup(context, store, settings, status, backgroundScope, onWifi = { wifi })

    private fun lastFile() = saved.last().toString(Charsets.UTF_8.name())

    @Test
    fun `it saves right away, then a few seconds after each change, and only when something changed`() = runTest {
        store.save(Contact(givenName = "Rahul", phones = listOf(Phone("98765 43210"))))
        val auto = autoBackup()
        auto.start()
        assertTrue(auto.turnOn(target))
        runCurrent()
        assertEquals(1, saved.size)
        assertTrue(lastFile().contains("Rahul"))

        advanceTimeBy(AutoBackup.DELAY + 1)
        assertEquals("the same contacts aren't written again", 1, saved.size)

        store.save(Contact(givenName = "Priya"))
        advanceTimeBy(AutoBackup.DELAY - 100)
        assertEquals("still waiting for more changes", 1, saved.size)
        advanceTimeBy(200)
        assertEquals(2, saved.size)
        assertTrue(lastFile().contains("Priya"))
        assertEquals(2, status.current.fileContacts)
    }

    @Test
    fun `with mobile data off, a save waits for Wi-Fi but never for the charger`() = runTest {
        settings.update { it.copy(backupOverMobileData = false) }
        wifi = false
        store.save(Contact(givenName = "Rahul"))
        val auto = autoBackup()
        auto.turnOn(target)
        runCurrent()
        assertTrue(saved.isEmpty())
        assertTrue(status.current.autoWaiting)
        val job = context.getSystemService(JobScheduler::class.java).allPendingJobs.single()
        @Suppress("DEPRECATION")
        assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
        assertFalse(job.isRequireCharging)

        auto.saveWaiting() // the job's work, once Wi-Fi is there
        assertEquals(1, saved.size)
        assertFalse(status.current.autoWaiting)
    }

    @Test
    fun `a file that can't be written any more shows as failed until another is chosen`() = runTest {
        val gone = Uri.parse("content://backup.test/deleted.json")
        shadowOf(context.contentResolver).registerOutputStreamSupplier(gone) {
            object : OutputStream() {
                override fun write(b: Int) = throw IOException("deleted")
            }
        }
        store.save(Contact(givenName = "Rahul"))
        val auto = autoBackup()
        auto.turnOn(gone)
        runCurrent()
        assertTrue(status.current.autoFailed)

        auto.turnOn(target)
        runCurrent()
        assertFalse(status.current.autoFailed)
        assertEquals(1, saved.size)
    }
}
