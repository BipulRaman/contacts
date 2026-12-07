package `in`.bipul.contacts.formats

import `in`.bipul.contacts.data.Address
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Event
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.PartialDate
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.Relation
import `in`.bipul.contacts.data.Website
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** A contact using every field, custom labels and non-ASCII text: what a round trip must preserve. */
internal val RICH = Contact(
    uid = "6f1c1e0a-3f7e-4d0e-9d55-1d2b3c4d5e6f",
    prefix = "Dr", givenName = "राहुल", middleName = "Kumar", familyName = "Sharma", suffix = "PhD",
    phoneticGiven = "Rahul", phoneticFamily = "Sharma", nickname = "Rahu",
    company = "Acme; Labs", department = "R&D", jobTitle = "Engineer, Senior",
    phones = listOf(
        Phone("+91 98765 43210", Labels.MOBILE, primary = true),
        Phone("080 4000 1234", Labels.WORK),
        Phone("+91 80 2222 3333", Labels.MAIN),
        Phone("+91 80 2222 4444", Labels.HOME_FAX),
        Phone("+91 99999 00000", "Gym"),
    ),
    emails = listOf(
        Email("rahul@example.com", Labels.HOME, primary = true),
        Email("rahul@acme.example", Labels.WORK),
        Email("rk@school.example", "School"),
    ),
    addresses = listOf(
        Address(street = "12 MG Road\nFloor 3", city = "Bengaluru", region = "Karnataka", postcode = "560001", country = "India", label = Labels.HOME),
        Address(street = "Beach Road", city = "Goa", label = "Holiday home"),
    ),
    websites = listOf(Website("https://rahul.example", Labels.HOMEPAGE), Website("https://blog.rahul.example", Labels.BLOG)),
    events = listOf(
        Event(PartialDate(null, 5, 17), Labels.BIRTHDAY),
        Event(PartialDate(2015, 11, 20), Labels.ANNIVERSARY),
        Event(PartialDate(2010, 6, 1), "Graduation"),
    ),
    relations = listOf(Relation("Priya Sharma", Labels.SPOUSE), Relation("Mr Iyer", "Mentor")),
    notes = "Met at the conference; likes chess, tea.\nSecond line \\ with a backslash",
    labels = listOf("Family", "Close friends"),
    starred = true,
)

/** The fields a file keeps (local-only ones like id, timestamps and the photo stamp dropped). */
internal fun Contact.portable() = copy(id = 0, created = 0, updated = 0, deleted = 0, photo = 0).cleaned()

@RunWith(RobolectricTestRunner::class)
class VCardTest {

    @Test
    fun `reads Google Contacts' vCard 3_0 with Apple-style item labels`() {
        val text = """
            BEGIN:VCARD
            VERSION:3.0
            FN:Ada Lovelace
            N:Lovelace;Ada;King;Lady;
            NICKNAME:Countess
            EMAIL;TYPE=INTERNET;TYPE=HOME:ada@example.com
            EMAIL;TYPE=INTERNET;TYPE=WORK:ada@work.example
            TEL;TYPE=CELL:+44 20 7946 0958
            TEL;TYPE=WORK,VOICE:+44 20 7946 0000
            ADR;TYPE=HOME:;;12 St James's Square;London;;SW1Y 4JH;United Kingdom
            ORG:Analytical Engines Ltd;Research
            TITLE:Programmer
            BDAY:1815-12-10
            item1.URL:https\://ada.example
            item1.X-ABLabel:Blog
            item2.X-ABDATE:1835-07-08
            item2.X-ABLabel:_${'$'}!<Anniversary>!${'$'}_
            item3.X-ABRELATEDNAMES:William King
            item3.X-ABLabel:_${'$'}!<Spouse>!${'$'}_
            NOTE:First programmer\, poet's daughter.\nLoved maths.
            CATEGORIES:myContacts,starred,Friends
            END:VCARD
        """.trimIndent()
        val c = VCardReader.read(text).single().contact
        assertEquals(listOf("Lady", "Ada", "King", "Lovelace"), listOf(c.prefix, c.givenName, c.middleName, c.familyName))
        assertEquals("Countess", c.nickname)
        assertEquals(listOf(Email("ada@example.com", Labels.HOME), Email("ada@work.example", Labels.WORK)), c.emails)
        assertEquals(listOf(Phone("+44 20 7946 0958", Labels.MOBILE), Phone("+44 20 7946 0000", Labels.WORK)), c.phones)
        assertEquals(Address(street = "12 St James's Square", city = "London", postcode = "SW1Y 4JH", country = "United Kingdom"), c.addresses.single())
        assertEquals("Analytical Engines Ltd", c.company)
        assertEquals("Research", c.department)
        assertEquals("Programmer", c.jobTitle)
        assertEquals(Website("https://ada.example", Labels.BLOG), c.websites.single())
        assertEquals(listOf(Event(PartialDate(1815, 12, 10), Labels.BIRTHDAY), Event(PartialDate(1835, 7, 8), Labels.ANNIVERSARY)), c.events)
        assertEquals(Relation("William King", Labels.SPOUSE), c.relations.single())
        assertEquals("First programmer, poet's daughter.\nLoved maths.", c.notes)
        assertEquals(listOf("Friends"), c.labels)
        assertTrue(c.starred)
    }

    @Test
    fun `reads Android's vCard 2_1 with quoted-printable names, soft line breaks and custom fields`() {
        val text = listOf(
            "BEGIN:VCARD",
            "VERSION:2.1",
            "N;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=E0=A4=B6=E0=A4=B0=E0=A5=8D=E0=A4=AE=E0=A4=BE;=E0=A4=B0=E0=A4=BE=E0=A4=B9=E0=A5=81=E0=A4=B2;;;",
            "FN;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:=E0=A4=B0=E0=A4=BE=E0=A4=B9=E0=A5=81=E0=A4=B2 =E0=A4=B6=E0=A4=B0=E0=A5=8D=E0=A4=AE=E0=A4=BE",
            "TEL;CELL;PREF:+91 98765 43210",
            "TEL;HOME:080 2345 6789",
            "TEL;X-Gym:+91 99999 00000",
            "NOTE;CHARSET=UTF-8;ENCODING=QUOTED-PRINTABLE:Line one=0D=0ALine two is long enough to need a soft =",
            "break here",
            "X-ANDROID-CUSTOM:vnd.android.cursor.item/nickname;Rahu;1;;;;;;;;;;;;;",
            "X-ANDROID-CUSTOM:vnd.android.cursor.item/contact_event;2010-05-20;1;;;;;;;;;;;;;",
            "X-ANDROID-CUSTOM:vnd.android.cursor.item/relation;Priya;14;;;;;;;;;;;;;",
            "END:VCARD",
        ).joinToString("\r\n")
        val c = VCardReader.read(text).single().contact
        assertEquals("राहुल", c.givenName)
        assertEquals("शर्मा", c.familyName)
        assertEquals(
            listOf(Phone("+91 98765 43210", Labels.MOBILE, primary = true), Phone("080 2345 6789", Labels.HOME), Phone("+91 99999 00000", "Gym")),
            c.phones,
        )
        assertEquals("Line one\nLine two is long enough to need a soft break here", c.notes)
        assertEquals("Rahu", c.nickname)
        assertEquals(Event(PartialDate(2010, 5, 20), Labels.ANNIVERSARY), c.events.single())
        assertEquals(Relation("Priya", Labels.SPOUSE), c.relations.single())
    }

    @Test
    fun `reads vCard 4_0 tel URIs, year-less birthdays, relations and inline photos`() {
        val text = """
            BEGIN:VCARD
            VERSION:4.0
            FN:Grace Hopper
            N:Hopper;Grace;Brewster Murray;Rear Admiral;
            TEL;VALUE=uri;TYPE="cell,voice";PREF=1:tel:+1-202-555-0143
            EMAIL;TYPE=work:grace@navy.example
            BDAY:--1209
            ANNIVERSARY:19300615
            RELATED;TYPE=spouse;VALUE=text:Vincent Hopper
            RELATED;TYPE=friend:urn:uuid:03a0e51f-d1aa-4385-8a53-e29025acd8af
            PHOTO:data:image/jpeg;base64,/9j/4AAQSkZJRg==
            UID:urn:uuid:4fbe8971-0bc3-424c-9c26-36c3e1eff6b1
            END:VCARD
        """.trimIndent()
        val parsed = VCardReader.read(text).single()
        val c = parsed.contact
        assertEquals("Rear Admiral", c.prefix)
        assertEquals("Brewster Murray", c.middleName)
        assertEquals(Phone("+1-202-555-0143", Labels.MOBILE, primary = true), c.phones.single())
        assertEquals(Email("grace@navy.example", Labels.WORK), c.emails.single())
        assertEquals(listOf(Event(PartialDate(null, 12, 9), Labels.BIRTHDAY), Event(PartialDate(1930, 6, 15), Labels.ANNIVERSARY)), c.events)
        assertEquals(Relation("Vincent Hopper", Labels.SPOUSE), c.relations.single())
        assertEquals("4fbe8971-0bc3-424c-9c26-36c3e1eff6b1", c.uid)
        assertNotNull(parsed.photo)
    }

    @Test
    fun `folded lines are joined, groups are skipped and an FN-only card is split into names`() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Alan\r\n  Turing\r\nTEL:+44 1234\r\n 567890\r\nEND:VCARD\r\n" +
            "BEGIN:VCARD\r\nVERSION:3.0\r\nX-ADDRESSBOOKSERVER-KIND:group\r\nFN:Friends\r\nEND:VCARD\r\n"
        val c = VCardReader.read(text).single().contact
        assertEquals("Alan", c.givenName)
        assertEquals("Turing", c.familyName)
        assertEquals("+44 1234567890", c.phones.single().number)
    }

    @Test
    fun `with names kept whole, a card's own full name goes in First name, never split`() {
        val text = "BEGIN:VCARD\r\nVERSION:3.0\r\nN:Sharma;Rahul;Kumar;Dr.;Jr.\r\nFN:Dr. Rahul Kumar Sharma Jr.\r\n" +
            "X-PHONETIC-FIRST-NAME:Rahul\r\nX-PHONETIC-LAST-NAME:Sharma\r\nEND:VCARD\r\n" +
            "BEGIN:VCARD\r\nVERSION:3.0\r\nFN:Sharma, Rahul\r\nTEL:+91 98765 43210\r\nEND:VCARD\r\n"
        val (parts, fnOnly) = Formats.read(text.toByteArray()).withWholeNames().contacts.map { it.contact }
        assertEquals(Contact(givenName = "Dr. Rahul Kumar Sharma Jr.", phoneticGiven = "Rahul Sharma"), parts)
        assertEquals("Sharma, Rahul" to "", fnOnly.givenName to fnOnly.familyName)
    }

    @Test
    fun `apple's year-less birthday placeholder is dropped`() {
        val text = "BEGIN:VCARD\nVERSION:3.0\nN:Doe;Jane;;;\nBDAY;X-APPLE-OMIT-YEAR=1604:1604-03-21\nEND:VCARD\n"
        assertEquals(PartialDate(null, 3, 21), VCardReader.read(text).single().contact.birthday?.date)
    }

    @Test
    fun `every vCard version round-trips every field, custom labels and photos`() {
        val photo = byteArrayOf(-1, -40, -1, -32, 0, 16, 74, 70, 73, 70, 0, 1, 2, 3, 4, 5, 6, 7, 8, 9)
        for (version in VCardVersion.entries) {
            val text = VCardWriter.write(listOf(RICH), version) { photo }
            val parsed = VCardReader.read(text).single()
            assertEquals("vCard ${version.text}", RICH.portable(), parsed.contact.portable())
            assertArrayEquals("vCard ${version.text} photo", photo, parsed.photo)
        }
    }

    @Test
    fun `lines are folded at 75 bytes without splitting characters`() {
        val long = RICH.copy(notes = "नमस्ते ".repeat(40))
        val text = VCardWriter.write(listOf(long), VCardVersion.V30)
        for (line in text.split("\r\n")) assertTrue(line, line.toByteArray().size <= 75)
        assertEquals(long.notes.trim(), VCardReader.read(text).single().contact.notes)
    }

    @Test
    fun `a contact without a name still gets an FN and comes back the same`() {
        val c = Contact(phones = listOf(Phone("+91 98765 43210")))
        val text = VCardWriter.write(listOf(c), VCardVersion.V30)
        assertTrue(text.contains("FN:+91 98765 43210"))
        val back = VCardReader.read(text).single().contact
        assertEquals(c.phones, back.phones)
        assertNull(back.birthday)
    }
}
