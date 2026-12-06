package `in`.bipul.contacts.data

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class DirectoryTest {

    private val contacts = listOf(
        Contact(id = 1, givenName = "Émile", familyName = "Zola", emails = listOf(Email("emile@example.fr"))),
        Contact(id = 2, givenName = "Ada", familyName = "Lovelace", company = "Analytical Engines", phones = listOf(Phone("+44 20 7946 0958"))),
        Contact(id = 3, phones = listOf(Phone("+91 98765 43210"))),
        Contact(id = 4, givenName = "zara", familyName = "Ahmed", notes = "Met at the chess club", starred = true),
        Contact(id = 5, company = "Bharat Taxi", phones = listOf(Phone("080 1234 5678"))),
    )

    private fun names(entries: List<Entry>) = entries.map { it.name }

    @Test
    fun `sorted by first name with accents and case ignored, names without letters last`() {
        val entries = Directory.build(contacts, Preferences(), Locale.ENGLISH)
        assertEquals(listOf("Ada Lovelace", "Bharat Taxi", "Émile Zola", "zara Ahmed", "+91 98765 43210"), names(entries))
        assertEquals(listOf("A", "B", "E", "Z", "#"), entries.map { it.section })
    }

    @Test
    fun `sorted by last name, shown last name first`() {
        val entries = Directory.build(contacts, Preferences(sortByLastName = true, lastNameFirst = true), Locale.ENGLISH)
        assertEquals(listOf("Ahmed, zara", "Bharat Taxi", "Lovelace, Ada", "Zola, Émile", "+91 98765 43210"), names(entries))
    }

    @Test
    fun `search matches any field, ignoring accents, and parts of numbers however typed`() {
        val entries = Directory.build(contacts, Preferences(), Locale.ENGLISH)
        fun find(q: String) = entries.filter { it.matches(Query(q)) }.map { it.contact.id }
        assertEquals(listOf(1L), find("emile"))
        assertEquals(listOf(2L), find("analytical"))
        assertEquals(listOf(4L), find("chess za"))
        assertEquals(listOf(3L), find("98765"))
        assertEquals(listOf(3L), find("098765 43"))
        assertEquals(listOf(5L), find("1234-5678"))
        assertEquals(listOf(1L), find("example.fr"))
        assertEquals(contacts.size, find("").size)
    }

    @Test
    fun `duplicates are found by name, by number written differently, and by email`() {
        val list = listOf(
            Contact(id = 1, uid = "a", givenName = "Ravi", phones = listOf(Phone("+91 98765 43210"))),
            Contact(id = 2, uid = "b", givenName = "R.", familyName = "K", phones = listOf(Phone("098765 43210"))),
            Contact(id = 3, uid = "c", givenName = "Meera", emails = listOf(Email("meera@x.in"))),
            Contact(id = 4, uid = "d", givenName = "M", emails = listOf(Email("MEERA@x.in"))),
            Contact(id = 5, uid = "e", givenName = "Ravi"),
            Contact(id = 6, uid = "f", givenName = "Unrelated", phones = listOf(Phone("+91 90000 00000"))),
        )
        val groups = Duplicates.groups(list, "IN")
        assertEquals(setOf(setOf(1L, 2L, 5L), setOf(3L, 4L)), groups.map { g -> g.map { it.id }.toSet() }.toSet())
        assertEquals(1, Duplicates.groups(list, "IN", dismissed = setOf(Duplicates.key(groups.first { it.size == 3 }))).size)
    }
}
