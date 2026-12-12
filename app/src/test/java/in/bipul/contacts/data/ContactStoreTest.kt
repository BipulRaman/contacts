package `in`.bipul.contacts.data

import android.database.sqlite.SQLiteDatabase
import `in`.bipul.contacts.formats.ParsedContact
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
class ContactStoreTest {

    private val context = RuntimeEnvironment.getApplication()
    private var clock = 1_700_000_000_000L
    private fun store() = ContactStore(context, "test.db") { clock }

    private val rahul = Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("+91 98765 43210")), labels = listOf("Family"))

    @Test
    fun `contacts are saved to the database and read back by a new store`() = runBlocking {
        val saved = store().save(rahul, PhotoChange.Set(byteArrayOf(9, 8, 7)))
        assertTrue(saved.id > 0)
        assertTrue(saved.uid.isNotEmpty())
        assertEquals(clock, saved.created)
        val again = store().apply { load() }
        val back = again.current.find(saved.id)!!
        assertEquals(saved, back)
        assertArrayEquals(byteArrayOf(9, 8, 7), again.photos.read(back.uid))
        assertEquals(listOf("Family"), again.current.labels)
    }

    @Test
    fun `Trash keeps contacts 30 days, can restore them and empties itself`() = runBlocking {
        val s = store()
        val a = s.save(rahul)
        val b = s.save(Contact(givenName = "Neha", phones = listOf(Phone("+91 99887 76655"))))
        s.moveToTrash(listOf(a.id, b.id))
        assertTrue(s.current.contacts.isEmpty())
        assertEquals(2, s.current.trash.size)
        assertEquals(30, s.trashDaysLeft(s.current.trash.first()))
        s.restore(listOf(a.id))
        assertEquals(listOf(a.id), s.current.contacts.map { it.id })

        clock += TimeUnit.DAYS.toMillis(31)
        val later = store().apply { load() }
        assertEquals(listOf(a.id), later.current.all.map { it.id })
    }

    @Test
    fun `labels can be created, renamed (merging into an existing one) and deleted`() = runBlocking {
        val s = store()
        val a = s.save(rahul)
        assertTrue(s.createLabel("Work"))
        assertFalse(s.createLabel("work"))
        s.setLabel(listOf(a.id), "Work", member = true)
        assertEquals(listOf("Family", "Work"), s.current.find(a.id)!!.labels)

        s.renameLabel("Family", "Work")
        assertEquals(listOf("Work"), s.current.labels)
        assertEquals(listOf("Work"), s.current.find(a.id)!!.labels)

        s.deleteLabel("Work")
        assertTrue(s.current.labels.isEmpty())
        assertTrue(s.current.find(a.id)!!.labels.isEmpty())
        assertTrue(store().apply { load() }.current.labels.isEmpty())
    }

    @Test
    fun `import skips contacts already saved, and duplicates within the file`() = runBlocking {
        val s = store()
        val saved = s.save(rahul)
        val items = listOf(
            ParsedContact(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("098765 43210")))),
            ParsedContact(Contact(uid = saved.uid, givenName = "Renamed")),
            ParsedContact(Contact(givenName = "Priya", emails = listOf(Email("priya@example.com")), starred = true, labels = listOf("Work"))),
            ParsedContact(Contact(givenName = "Priya", emails = listOf(Email("PRIYA@example.com")))),
            ParsedContact(Contact()),
        )
        assertEquals(3, s.countKnown(items.take(4), "IN"))
        val result = s.import(items, labels = listOf("Imported"), skipDuplicates = true, country = "IN")
        assertEquals(ImportSummary(added = 1, skipped = 4), result)
        val priya = s.current.contacts.single { it.givenName == "Priya" }
        assertTrue(priya.starred)
        assertEquals(listOf("Family", "Imported", "Work"), s.current.labels)

        val all = s.import(items.take(2), emptyList(), skipDuplicates = false, country = "IN")
        assertEquals(2, all.added)
        assertEquals(1, s.current.contacts.count { it.uid == saved.uid })
    }

    @Test
    fun `merging keeps everything in the richest contact and sends the rest to Trash`() = runBlocking {
        val s = store()
        val a = s.save(rahul.copy(emails = listOf(Email("rahul@example.com")), photo = 0), PhotoChange.Set(byteArrayOf(1)))
        val b = s.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("098765 43210"), Phone("080 4000 1234", Labels.WORK)), notes = "Cousin", starred = true))
        val groups = Duplicates.groups(s.current.contacts, "IN")
        assertEquals(1, groups.size)
        // The same name on both: nothing to ask.
        assertEquals(1, Duplicates.names(groups.single()).size)
        val merged = s.merge(groups.single().map { it.id }, "IN")!!
        assertEquals(listOf("+91 98765 43210", "080 4000 1234"), merged.phones.map { it.number }.sortedByDescending { it.startsWith("+") })
        assertEquals(1, merged.emails.size)
        assertEquals("Cousin", merged.notes)
        assertTrue(merged.starred)
        assertTrue(merged.photo != 0L)
        assertEquals(listOf(merged.id), s.current.contacts.map { it.id })
        assertEquals(1, s.current.trash.size)
        assertTrue(merged.id == a.id || merged.id == b.id)
    }

    @Test
    fun `merging keeps the name picked, with everything else combined`() = runBlocking {
        val s = store()
        val office = s.save(Contact(givenName = "Rahul", familyName = "Office", phones = listOf(Phone("+91 98765 43210")), emails = listOf(Email("rahul@acme.in"))))
        val home = s.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("98765 43210"))))
        s.save(Contact(phones = listOf(Phone("098765 43210")), notes = "No name"))
        val group = Duplicates.groups(s.current.contacts, "IN").single()

        // A name for each one that has one, the most complete contact's first (kept unless another is picked).
        assertEquals(listOf(office.id, home.id), Duplicates.names(group).map { it.id })
        val merged = s.merge(group.map { it.id }, "IN", nameFrom = home.id)!!

        assertEquals("Rahul Sharma", merged.fullName)
        assertEquals(listOf("rahul@acme.in"), merged.emails.map { it.address })
        assertEquals("No name", merged.notes)
        assertEquals(listOf(merged.id), s.current.contacts.map { it.id })
    }

    @Test
    fun `contacts can be deleted for good, photo and all`() = runBlocking {
        val s = store()
        val a = s.save(rahul, PhotoChange.Set(byteArrayOf(5)))
        s.moveToTrash(listOf(a.id))
        assertEquals(1, s.emptyTrash())
        assertTrue(s.current.all.isEmpty())
        assertNull(s.photos.read(a.uid))
    }

    @Test
    fun `a reviewed sync makes the contacts exactly what it says, photos and labels included, in one go`() = runBlocking {
        val here = store()
        val a = here.save(rahul, PhotoChange.Set(byteArrayOf(1, 2)))
        val b = here.save(Contact(givenName = "Neha"))
        here.createLabel("Gym")
        val target = SyncSnapshot(
            contacts = listOf(
                SyncedContact(a.copy(id = 0, photo = 0, notes = "Edited there", updated = clock + 10), byteArrayOf(7)),
                SyncedContact(Contact(uid = "new", givenName = "Priya", labels = listOf("Work"), created = clock + 5, updated = clock + 5), null),
            ),
            gone = emptyMap(),
            labels = SyncSnapshot.labelMap().apply {
                put("Family", 1L)
                put("Work", 2L)
            },
            goneLabels = SyncSnapshot.labelMap(),
        )
        val (before, after) = here.applySync { target }!!
        assertEquals(setOf("Rahul", "Neha"), before.contacts.map { it.contact.givenName }.toSet())
        assertEquals(listOf("Priya", "Rahul"), here.current.all.map { it.givenName }.sorted())
        assertEquals("Edited there", here.current.find(a.id)!!.notes)
        assertArrayEquals(byteArrayOf(7), here.photos.read(a.uid))
        assertEquals(listOf("Family", "Work"), here.current.labels)
        assertTrue("Neha is deleted for good", b.uid in after.gone)
        assertTrue("Gym" in after.goneLabels)

        assertNull("nothing changes when the sync is called off", here.applySync { null })
        assertEquals(listOf("Priya", "Rahul"), store().apply { load() }.current.all.map { it.givenName }.sorted())
    }

    @Test
    fun `a database from the first version of the app is upgraded, contacts and labels kept`() = runBlocking {
        val file = context.getDatabasePath("v1.db").apply { parentFile?.mkdirs() }
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE contacts (_id INTEGER PRIMARY KEY AUTOINCREMENT, data TEXT NOT NULL)")
            db.execSQL("CREATE TABLE labels (name TEXT PRIMARY KEY COLLATE NOCASE)")
            db.execSQL("INSERT INTO contacts (data) VALUES (?)", arrayOf(ContactJson.toJson(rahul.copy(uid = "u1")).toString()))
            db.execSQL("INSERT INTO labels (name) VALUES ('Family')")
            db.version = 1
        }
        val s = ContactStore(context, "v1.db") { clock }
        s.load()
        assertEquals(listOf("Rahul"), s.current.contacts.map { it.givenName })
        assertEquals(listOf("Family"), s.current.labels)

        s.deleteLabel("Family")
        s.deleteForever(s.current.contacts.map { it.id })
        val snapshot = s.syncSnapshot()
        assertEquals(setOf("u1"), snapshot.gone.keys)
        assertEquals(setOf("Family"), snapshot.goneLabels.keys)
    }
}
