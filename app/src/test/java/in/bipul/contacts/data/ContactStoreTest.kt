package `in`.bipul.contacts.data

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
    fun `contacts can be deleted for good, photo and all`() = runBlocking {
        val s = store()
        val a = s.save(rahul, PhotoChange.Set(byteArrayOf(5)))
        s.moveToTrash(listOf(a.id))
        assertEquals(1, s.emptyTrash())
        assertTrue(s.current.all.isEmpty())
        assertNull(s.photos.read(a.uid))
    }
}
