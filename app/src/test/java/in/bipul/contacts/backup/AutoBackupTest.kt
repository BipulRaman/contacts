package `in`.bipul.contacts.backup

import android.content.Context
import android.net.Uri
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.formats.JsonBackup
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.ContactSync.ChangeType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
class AutoBackupTest {

    @get:Rule
    val temp = TemporaryFolder()

    private val context = RuntimeEnvironment.getApplication()
    private var clock = 1_700_000_000_000L
    private var writes = 0

    /** A file in Drive: every phone reads and writes the same one. */
    private fun cloudFile(name: String, initial: String? = null): Pair<Uri, File> {
        val uri = Uri.parse("content://backup.test/$name")
        val file = File(temp.root, name)
        if (initial != null) file.writeText(initial)
        shadowOf(context.contentResolver).registerOutputStreamSupplier(uri) {
            writes++
            FileOutputStream(file)
        }
        shadowOf(context.contentResolver).registerInputStreamSupplier(uri) {
            if (file.exists()) FileInputStream(file) else ByteArrayInputStream(ByteArray(0))
        }
        return uri to file
    }

    private fun prefs(name: String) = context.getSharedPreferences("backup-$name", Context.MODE_PRIVATE).also { it.edit().clear().commit() }

    /** One of the user's phones: its own contacts, backup settings and sync files. */
    private inner class Device(name: String, scope: CoroutineScope) {
        val store = ContactStore(context, "$name.db") { clock }
        val backup = AutoBackup(context, store, prefs(name), scope, clock = { clock }, device = name, syncDir = temp.newFolder("sync-$name"))

        fun names() = store.current.contacts.map { it.givenName }.sorted()

        suspend fun add(name: String) = store.save(Contact(givenName = name))
    }

    private fun phones(test: suspend (CoroutineScope) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            test(scope)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `backs up every contact, writes only when something changed, and never overwrites another file`() = phones { scope ->
        val phone = Device("phone", scope)
        phone.add("Rahul")
        val (uri, file) = cloudFile("private-contacts-backup.json")
        assertTrue(phone.backup.turnOn(uri))
        assertTrue(phone.backup.backUp())
        assertNull(phone.backup.current.problem)
        assertEquals(1, phone.backup.current.contacts)
        assertTrue(file.readText().contains("Rahul"))
        assertEquals(1, writes)
        assertTrue(phone.backup.backUp())
        assertEquals("the same contacts aren't written again", 1, writes)

        phone.add("Priya")
        assertTrue(phone.backup.backUp())
        assertEquals(2, writes)
        assertTrue(file.readText().contains("Priya"))

        val shopping = """{"shopping": ["milk"]}"""
        val (other, otherFile) = cloudFile("shopping.json", shopping)
        assertTrue(phone.backup.turnOn(other))
        assertFalse(phone.backup.backUp())
        assertEquals(BackupProblem.NOT_A_BACKUP, phone.backup.current.problem)
        assertEquals(shopping, otherFile.readText())

        val future = """{"format": "in.bipul.contacts.backup", "version": ${JsonBackup.VERSION + 1}, "contacts": []}"""
        val (newer, newerFile) = cloudFile("newer.json", future)
        assertTrue(phone.backup.turnOn(newer))
        assertFalse(phone.backup.backUp())
        assertEquals(BackupProblem.NEWER_APP, phone.backup.current.problem)
        assertEquals(future, newerFile.readText())

        // A file this phone synced with that now reads empty isn't filled with this phone's contacts alone.
        assertTrue(phone.backup.turnOn(uri))
        assertTrue(phone.backup.backUp())
        file.writeText("")
        assertFalse(phone.backup.backUp())
        assertEquals(BackupProblem.DAMAGED, phone.backup.current.problem)
        assertEquals("", file.readText())

        phone.backup.turnOff()
        assertFalse(phone.backup.current.on)
        assertFalse(phone.backup.backUp())
    }

    @Test
    fun `two phones sync through one file, only after review, with every guardrail`() = phones { scope ->
        val (uri, shared) = cloudFile("shared.json")
        val a = Device("a", scope)
        a.add("Rahul")
        assertTrue(a.backup.turnOn(uri))
        assertTrue(a.backup.backUp())

        // A new phone with no contacts yet: the same file brings them back as they are.
        val b = Device("b", scope)
        assertTrue(b.backup.turnOn(uri))
        assertTrue(b.backup.backUp())
        assertEquals(listOf("Rahul"), b.names())

        // B adds a contact: the file is still the one B last synced, so B writes it.
        clock += 1_000
        b.add("Priya")
        assertTrue(b.backup.backUp())

        // A changed something too: A finds B's change, and writes nothing until it's reviewed.
        clock += 1_000
        a.store.save(a.store.current.contacts.single().copy(notes = "Cousin"))
        val beforeReview = shared.readBytes()
        assertFalse(a.backup.backUp())
        assertEquals(BackupProblem.CHANGED, a.backup.current.problem)
        assertArrayEquals(beforeReview, shared.readBytes())
        val review = a.backup.reviews.value!!
        assertEquals("b", review.writer)
        assertEquals(listOf("Priya" to ChangeType.ADDED), review.analysis.incoming.map { it.contact.givenName to it.type })
        assertEquals(listOf("Rahul" to ChangeType.EDITED), review.analysis.outgoing.map { it.contact.givenName to it.type })
        assertFalse(a.backup.backUp())
        assertSame("looked at again, unchanged: the same review, and the choices made in it", review, a.backup.reviews.value)

        // B changes the file again before A syncs: what A reviewed isn't applied, only what A then reviews.
        clock += 1_000
        b.add("Asha")
        assertTrue(b.backup.backUp())
        assertFalse(a.backup.backUp())
        assertEquals(SyncResult.FILE_CHANGED, a.backup.applySync(review, emptyMap()))
        val again = a.backup.reviews.value!!
        assertEquals(listOf("Asha", "Priya"), again.analysis.incoming.map { it.contact.givenName })
        assertEquals(SyncResult.DONE, a.backup.applySync(again, emptyMap()))
        assertNull(a.backup.current.problem)
        assertTrue(a.backup.current.undoAt > 0)
        assertEquals(listOf("Asha", "Priya", "Rahul"), a.names())

        // B gets A's change the same way; then both agree, and neither rewrites the file any more.
        assertFalse(b.backup.backUp())
        val fromA = b.backup.reviews.value!!
        assertEquals(listOf("Rahul"), fromA.analysis.incoming.map { it.contact.givenName })
        assertEquals(SyncResult.DONE, b.backup.applySync(fromA, emptyMap()))
        assertEquals("Cousin", b.store.current.contacts.single { it.givenName == "Rahul" }.notes)
        assertTrue(a.backup.backUp())
        val settled = writes
        assertTrue(b.backup.backUp())
        assertTrue(a.backup.backUp())
        assertEquals(settled, writes)

        // A damaged file is reported, never merged; replacing it keeps a copy.
        shared.writeText("{ not json")
        assertFalse(a.backup.backUp())
        assertEquals(BackupProblem.DAMAGED, a.backup.current.problem)
        assertEquals(SyncResult.DONE, a.backup.keepThisPhone(null))
        assertTrue(shared.readText().contains("Priya"))
        assertTrue(a.backup.current.replacedAt > 0)
        assertEquals("{ not json", String(a.backup.replacedCopy()!!))

        // Undo puts A back as it was before its last sync (A's own edit kept), and backs that up.
        assertTrue(a.backup.undoLastSync())
        assertEquals(listOf("Rahul"), a.names())
        assertEquals("Cousin", a.store.current.contacts.single().notes)
        assertFalse(shared.readText().contains("Priya"))
        assertEquals(0L, a.backup.current.undoAt)
    }

    @Test
    fun `undo lasts only until the contacts change, and a file the other phone repaired isn't replaced as damaged`() = phones { scope ->
        val (uri, shared) = cloudFile("repaired.json")
        val a = Device("a", scope)
        a.add("Rahul")
        assertTrue(a.backup.turnOn(uri))
        assertTrue(a.backup.backUp())
        val b = Device("b", scope)
        assertTrue(b.backup.turnOn(uri))
        assertTrue(b.backup.backUp())
        clock += 1_000
        b.add("Priya")
        assertTrue(b.backup.backUp())
        assertFalse(a.backup.backUp())
        assertEquals(SyncResult.DONE, a.backup.applySync(a.backup.reviews.value!!, emptyMap()))
        assertTrue(a.backup.current.undoAt > 0)

        // A adds a contact after the sync: undoing would lose it, so it's no longer offered.
        clock += 1_000
        a.add("Asha")
        assertTrue(a.backup.backUp())
        assertEquals(0L, a.backup.current.undoAt)
        assertFalse(a.backup.undoLastSync())
        assertEquals(listOf("Asha", "Priya", "Rahul"), a.names())

        // The file gets damaged, and B replaces it first: A's late "replace" mustn't overwrite B's good file,
        // and since B's copy lacks A's newest contact, A keeps it unless the user chooses otherwise.
        shared.writeText("junk")
        assertFalse(a.backup.backUp())
        assertEquals(BackupProblem.DAMAGED, a.backup.current.problem)
        assertFalse(b.backup.backUp())
        assertEquals(SyncResult.DONE, b.backup.keepThisPhone(null))
        val repaired = shared.readBytes()
        assertEquals(SyncResult.FILE_CHANGED, a.backup.keepThisPhone(null))
        assertArrayEquals(repaired, shared.readBytes())
        assertEquals(BackupProblem.CHANGED, a.backup.current.problem)
        val review = a.backup.reviews.value!!
        assertTrue(review.analysis.rollback)
        assertEquals(listOf("Asha"), review.analysis.conflicts.map { it.contact.givenName })
        assertEquals(SyncResult.DONE, a.backup.applySync(review, emptyMap()))
        assertTrue(shared.readText().contains("Asha"))
    }

    @Test
    fun `a phone holding the same contacts as the file takes the file's ids, so the other phone sees no change`() = phones { scope ->
        val (uri, _) = cloudFile("twins.json")
        val a = Device("a", scope)
        a.add("Rahul")
        assertTrue(a.backup.turnOn(uri))
        assertTrue(a.backup.backUp())

        // The same contact, imported on B separately (another uid), then B picks A's file.
        val b = Device("b", scope)
        b.add("Rahul")
        val written = writes
        assertTrue(b.backup.turnOn(uri))
        assertTrue(b.backup.backUp())
        assertNull(b.backup.current.problem)
        assertEquals(a.store.current.contacts.single().uid, b.store.current.contacts.single().uid)
        assertEquals("nothing to write: both phones hold the same", written, writes)
        assertTrue(a.backup.backUp())
        assertNull(a.backup.current.problem)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `backs up by itself a few seconds after each change`() = runTest {
        val io = StandardTestDispatcher(testScheduler)
        val (uri, file) = cloudFile("auto.json")
        val store = ContactStore(context, "auto.db", io) { clock }
        val backup = AutoBackup(context, store, prefs("auto"), backgroundScope, clock = { clock }, syncDir = temp.newFolder("sync-auto"), io = io)
        store.save(Contact(givenName = "Rahul"))
        backup.start()
        runCurrent()
        assertTrue(backup.turnOn(uri))
        runCurrent()
        assertEquals(1, writes)

        store.save(Contact(givenName = "Priya"))
        advanceTimeBy(AutoBackup.DELAY - 100)
        assertEquals("still waiting for more changes", 1, writes)
        advanceTimeBy(200)
        assertEquals(2, writes)
        assertTrue(file.readText().contains("Priya"))
    }

    @Test
    fun `the backup file chosen in an older version is kept`() {
        val old = File(context.noBackupFilesDir, "backup-status.properties")
        old.writeText("auto.uri=content://backup.test/old.json\nauto.name=old.json\ndrive.account=rahul@gmail.com\n")
        val backup = AutoBackup(context, ContactStore(context, "old.db"), prefs("old"), CoroutineScope(Dispatchers.Unconfined), syncDir = temp.newFolder("sync-old"))
        assertEquals("content://backup.test/old.json", backup.current.uri)
        assertEquals("old.json", backup.current.name)
        assertFalse(old.exists())
    }
}
