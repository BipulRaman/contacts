package `in`.bipul.contacts.data

import `in`.bipul.contacts.data.ContactSync.ChangeType
import `in`.bipul.contacts.data.ContactSync.Field
import `in`.bipul.contacts.data.ContactSync.Side
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ContactSyncTest {

    private fun c(uid: String, name: String = uid, notes: String = "", phone: String? = null, updated: Long = 1, deleted: Long = 0, photo: ByteArray? = null) =
        SyncedContact(Contact(uid = uid, givenName = name, notes = notes, phones = listOfNotNull(phone?.let { Phone(it) }), updated = updated, deleted = deleted), photo)

    private fun snapshot(contacts: List<SyncedContact>, labels: List<String> = emptyList(), generation: Long = 0) =
        SyncSnapshot(contacts, emptyMap(), SyncSnapshot.labelMap().apply { labels.forEach { put(it, 1L) } }, SyncSnapshot.labelMap(), generation)

    @Test
    fun `three-way sync tells the other phone's changes from this phone's and from conflicts`() {
        val base = snapshot(listOf(c("a"), c("b"), c("c"), c("d")), generation = 5)
        val local = snapshot(listOf(c("a", notes = "new here", updated = 10), c("b"), c("c", deleted = 9, updated = 9), c("d"), c("e")))
        val remote = snapshot(
            listOf(c("a", name = "A renamed", updated = 20), c("b", notes = "from there", updated = 7, photo = byteArrayOf(1)), c("c"), c("f")),
            generation = 7,
        )
        val analysis = ContactSync.analyze(base, local, remote)
        assertEquals(
            listOf("b" to ChangeType.EDITED, "d" to ChangeType.DELETED, "f" to ChangeType.ADDED),
            analysis.incoming.map { it.uid to it.type },
        )
        assertEquals(setOf(Field.NOTES, Field.PHOTO), analysis.incoming.first().fields)
        assertEquals(listOf("c" to ChangeType.TRASHED, "e" to ChangeType.ADDED), analysis.outgoing.map { it.uid to it.type })
        assertEquals(listOf("a"), analysis.conflicts.map { it.uid })
        assertEquals(Side.OTHER, analysis.conflicts.single().suggested)
        assertTrue(analysis.needsReview)
        assertFalse(analysis.rollback)

        val keptMine = ContactSync.merge(base, local, remote, mapOf("a" to Side.THIS_PHONE)).contacts.associateBy { it.contact.uid }
        assertEquals(setOf("a", "b", "c", "e", "f"), keptMine.keys)
        assertEquals("new here", keptMine.getValue("a").contact.notes)
        assertEquals("from there", keptMine.getValue("b").contact.notes)
        assertArrayEquals(byteArrayOf(1), keptMine.getValue("b").photo)
        assertTrue(keptMine.getValue("c").contact.inTrash)
        assertEquals("A renamed", ContactSync.merge(base, local, remote).contacts.first { it.contact.uid == "a" }.contact.givenName)
    }

    @Test
    fun `without a base nothing is deleted, and the same new contact on both phones isn't doubled`() {
        val local = snapshot(listOf(c("x"), c("y", notes = "old", updated = 1), c("mine", name = "Rahul", phone = "+91 98765 43210")))
        val remote = snapshot(listOf(c("y", notes = "newer", updated = 5), c("z"), c("theirs", name = "Rahul", phone = "+91 98765 43210")))
        val analysis = ContactSync.analyze(null, local, remote)
        assertEquals(listOf("z"), analysis.incoming.map { it.uid })
        assertEquals(listOf("x"), analysis.outgoing.map { it.uid })
        assertEquals(listOf("y"), analysis.conflicts.map { it.uid })
        assertEquals(mapOf("theirs" to "mine"), analysis.twins)
        assertFalse(analysis.hasBase)
        val merged = ContactSync.merge(null, local, remote)
        // The contact on both phones takes the file's uid, so the other phone sees nothing change.
        assertEquals(setOf("x", "y", "z", "theirs"), merged.contacts.map { it.contact.uid }.toSet())
        assertEquals(4, merged.contacts.size)
        assertEquals("newer", merged.contacts.first { it.contact.uid == "y" }.contact.notes)
    }

    @Test
    fun `mass removals and label changes are flagged, and an older copy never undoes this phone's changes`() {
        val people = (1..10).map { c("p$it") }
        val base = snapshot(people, labels = listOf("Family", "Gym"), generation = 10)
        val local = snapshot(people, labels = listOf("Family", "Gym", "Work"))
        val remote = snapshot(people.drop(5), labels = listOf("Family"), generation = 12)
        val analysis = ContactSync.analyze(base, local, remote)
        assertEquals(5, analysis.removals)
        assertTrue(analysis.massRemoval)
        assertTrue(analysis.labelsChanged)
        assertEquals(setOf("Family", "Work"), ContactSync.merge(base, local, remote).labels.keys)

        // The file put back to an older copy (or saved by both phones at once): this phone's newer edit, its
        // new contact and one it deleted for good are conflicts that keep this phone's version, not changes to take.
        val synced = snapshot(listOf(c("p1", notes = "edited here", updated = 5), c("new", updated = 5)) + people.drop(1).dropLast(1), generation = 11)
        val here = SyncSnapshot(synced.contacts, mapOf("p10" to 6L), synced.labels, synced.goneLabels)
        val older = snapshot(people, generation = 10)
        val stale = ContactSync.analyze(synced, here, older)
        assertTrue(stale.rollback)
        assertTrue(stale.incoming.isEmpty())
        assertEquals(setOf("p1", "new", "p10"), stale.conflicts.map { it.uid }.toSet())
        assertTrue(stale.conflicts.all { it.suggested == Side.THIS_PHONE })
        val kept = ContactSync.merge(synced, here, older).contacts.associateBy { it.contact.uid }
        assertEquals("edited here", kept.getValue("p1").contact.notes)
        assertTrue("new" in kept)
        assertFalse("deleted for good here, it stays deleted", "p10" in kept)

        assertFalse("a file from an older app version has no save count", ContactSync.analyze(base, local, local).rollback)
        assertFalse(ContactSync.analyze(base, base, snapshot(people, labels = listOf("gym", "Family"), generation = 11)).needsReview)
    }
}
