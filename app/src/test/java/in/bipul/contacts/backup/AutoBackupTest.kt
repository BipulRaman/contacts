package `in`.bipul.contacts.backup

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.Context
import android.net.Uri
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Settings
import `in`.bipul.contacts.formats.JsonBackup
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {

    private val context = RuntimeEnvironment.getApplication()
    private val settings = Settings(context.getSharedPreferences("auto-backup-test", Context.MODE_PRIVATE))
    private var wifi = true
    private var writes = 0
    private var clock = 1_700_000_000_000L

    /** A file in Drive: every phone reads and writes the same one. */
    private fun cloudFile(name: String): Uri {
        val uri = Uri.parse("content://backup.test/$name")
        val file = File(context.cacheDir, name)
        shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) {
            writes++
            FileOutputStream(file)
        }
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            if (file.exists()) FileInputStream(file) else ByteArrayInputStream(ByteArray(0))
        }
        return uri
    }

    private fun cloudText(name: String) = File(context.cacheDir, name).readText()

    /** The user's Google Drive, the same for every phone linked to their account. */
    private val drive = FakeDrive()
    private var driveAuth: DriveAuth = object : DriveAuth {
        override suspend fun token() = "good"
    }

    @After
    fun stopDrive() = drive.close()

    /** One of the user's phones: its own contacts and backup status, everything run on the test's clock. */
    private inner class Device(name: String, test: TestScope) {
        val store = ContactStore(context, "$name.db", StandardTestDispatcher(test.testScheduler)) { clock }
        val status = BackupStatus(File(context.filesDir, "$name-status"))
        val auto = AutoBackup(
            context, store, settings, status, test.backgroundScope, onWifi = { wifi }, clock = { clock },
            drive = { DriveFiles(driveAuth, drive.url) },
        )
        fun names() = store.current.contacts.map { it.givenName }.sorted()
    }

    @Test
    fun `the first sync writes every contact, then each change a few seconds later, and only when something changed`() = runTest {
        val uri = cloudFile("backup.json")
        val phone = Device("phone", this)
        phone.store.save(Contact(givenName = "Rahul", phones = listOf(Phone("+91 98765 43210"))))
        phone.auto.start()
        assertTrue(phone.auto.turnOn(uri, existing = false))
        runCurrent()
        assertEquals(1, writes)
        assertTrue(cloudText("backup.json").contains("Rahul"))

        advanceTimeBy(AutoBackup.DELAY + 1)
        assertEquals("the same contacts aren't written again", 1, writes)

        phone.store.save(Contact(givenName = "Priya"))
        advanceTimeBy(AutoBackup.DELAY - 100)
        assertEquals("still waiting for more changes", 1, writes)
        advanceTimeBy(200)
        assertEquals(2, writes)
        assertTrue(cloudText("backup.json").contains("Priya"))
        assertEquals(2, phone.status.current.fileContacts)
    }

    @Test
    fun `two phones syncing through one file end up with the same contacts, edits and deletions`() = runTest {
        val uri = cloudFile("shared.json")
        val a = Device("a", this)
        val b = Device("b", this)
        a.store.save(Contact(givenName = "Rahul"))
        a.auto.turnOn(uri, existing = false)
        runCurrent()
        b.store.save(Contact(givenName = "Priya"))
        b.auto.turnOn(uri, existing = true)
        runCurrent()
        assertEquals(listOf("Priya", "Rahul"), b.names())
        assertTrue(a.auto.sync())
        assertEquals(listOf("Priya", "Rahul"), a.names())

        clock += 1_000
        a.store.save(a.store.current.contacts.single { it.givenName == "Rahul" }.copy(notes = "Cousin"))
        assertTrue(a.auto.sync())
        assertTrue(b.auto.sync())
        assertEquals("Cousin", b.store.current.contacts.single { it.givenName == "Rahul" }.notes)

        clock += 1_000
        b.store.moveToTrash(b.store.current.contacts.filter { it.givenName == "Priya" }.map { it.id })
        b.store.emptyTrash()
        assertTrue(b.auto.sync())
        assertTrue(a.auto.sync())
        assertTrue(b.auto.sync())
        assertEquals(listOf("Rahul"), a.names())
        assertEquals(listOf("Rahul"), b.names())
    }

    @Test
    fun `with mobile data off, a sync waits for Wi-Fi but never for the charger`() = runTest {
        settings.update { it.copy(backupOverMobileData = false) }
        wifi = false
        val uri = cloudFile("wifi.json")
        val phone = Device("phone", this)
        phone.store.save(Contact(givenName = "Rahul"))
        phone.auto.turnOn(uri, existing = false)
        runCurrent()
        assertEquals(0, writes)
        assertTrue(phone.status.current.autoWaiting)
        val jobs = context.getSystemService(JobScheduler::class.java).allPendingJobs
        for (job in jobs) {
            @Suppress("DEPRECATION")
            assertEquals(JobInfo.NETWORK_TYPE_UNMETERED, job.networkType)
            assertFalse(job.isRequireCharging)
        }
        assertEquals("one job for Wi-Fi, one hourly", listOf(false, true), jobs.map { it.isPeriodic }.sorted())

        phone.auto.syncFromJob()
        assertEquals(1, writes)
        assertFalse(phone.status.current.autoWaiting)
    }

    @Test
    fun `a file that isn't a backup is left as it is`() = runTest {
        val uri = Uri.parse("content://backup.test/shopping.json")
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream("""{"shopping": ["milk"]}""".toByteArray()) }
        shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) {
            writes++
            ByteArrayOutputStream()
        }
        val phone = Device("phone", this)
        phone.store.save(Contact(givenName = "Rahul"))
        phone.auto.turnOn(uri, existing = true)
        runCurrent()
        assertEquals(0, writes)
        assertTrue(phone.status.current.autoFailed)
        assertTrue(phone.status.current.autoNotBackup)
    }

    @Test
    fun `a synced file that reads empty isn't overwritten with this phone's contacts alone`() = runTest {
        val uri = cloudFile("offline.json")
        val phone = Device("phone", this)
        phone.store.save(Contact(givenName = "Rahul"))
        phone.auto.turnOn(uri, existing = false)
        runCurrent()
        assertEquals(1, writes)

        File(context.cacheDir, "offline.json").writeText("")
        assertFalse(phone.auto.sync())
        assertEquals(1, writes)
        assertTrue(phone.status.current.autoFailed)
    }

    @Test
    fun `phones linked to one Google account back up to its Drive and get each other's contacts`() = runTest {
        val a = Device("a", this)
        val b = Device("b", this)
        a.store.save(Contact(givenName = "Rahul"))
        a.auto.linkDrive("rahul@gmail.com")
        assertTrue(a.auto.sync())
        assertEquals(1, a.status.current.driveContacts)

        // A new phone (or a reinstall): linking the same account brings the backup back.
        b.store.save(Contact(givenName = "Priya"))
        b.auto.linkDrive("rahul@gmail.com")
        assertTrue(b.auto.sync())
        assertEquals(listOf("Priya", "Rahul"), b.names())
        assertTrue(a.auto.sync())
        assertEquals(listOf("Priya", "Rahul"), a.names())
        assertEquals("one backup in the account's Drive", 1, drive.files.size)
        assertEquals(2, a.status.current.driveContacts)

        // Nothing changed on either side: the backup isn't downloaded again, nor written.
        val downloads = drive.downloads
        val backup = drive.files.values.single().content
        assertTrue(a.auto.sync())
        assertEquals(downloads, drive.downloads)
        assertTrue(backup === drive.files.values.single().content)

        // Only this phone changed: its change goes up without downloading what Drive already had.
        clock += 1_000
        a.store.save(Contact(givenName = "Asha"))
        assertTrue(a.auto.sync())
        assertEquals(downloads, drive.downloads)
        assertTrue(b.auto.sync())
        assertEquals(listOf("Asha", "Priya", "Rahul"), b.names())
    }

    @Test
    fun `backups two phones made at the same moment are merged into one`() = runTest {
        drive.put(AutoBackup.FILE_NAME, JsonBackup.write(listOf(Contact(uid = "1", givenName = "Asha", updated = clock)), emptyList(), { null }))
        drive.put(AutoBackup.FILE_NAME, JsonBackup.write(listOf(Contact(uid = "2", givenName = "Vikram", updated = clock)), emptyList(), { null }))
        val phone = Device("phone", this)
        phone.store.save(Contact(givenName = "Rahul"))
        phone.auto.linkDrive("rahul@gmail.com")
        assertTrue(phone.auto.sync())
        assertEquals(listOf("Asha", "Rahul", "Vikram"), phone.names())
        val kept = drive.files.values.single()
        assertTrue(listOf("Asha", "Rahul", "Vikram").all { it in String(kept.content) })
    }

    @Test
    fun `when Google takes back the app's access, backups stop until the account is linked again`() = runTest {
        driveAuth = object : DriveAuth {
            override suspend fun token(): String = throw RelinkException()
        }
        val phone = Device("phone", this)
        phone.store.save(Contact(givenName = "Rahul"))
        phone.auto.linkDrive("rahul@gmail.com")
        assertFalse(phone.auto.sync())
        assertTrue(phone.status.current.driveRelink)

        phone.auto.unlinkDrive()
        assertFalse(phone.status.current.autoOn)
    }

    @Test
    fun `a sync that ends after backups moved elsewhere doesn't touch the new place's status`() = runTest {
        val phone = Device("phone", this)
        phone.status.startDrive("rahul@gmail.com")
        val drive = phone.status.current.autoTarget
        phone.status.stopAuto()
        phone.status.startAuto("content://backup.test/new.json", "new.json", "", existing = false)
        phone.status.recordAutoSave(clock, 3, drive, "md5", "print")
        phone.status.recordAutoFailed(clock, drive)
        val now = phone.status.current
        assertFalse(now.autoSynced)
        assertFalse(now.autoFailed)
        assertEquals(0L, now.fileAt)
    }
}
