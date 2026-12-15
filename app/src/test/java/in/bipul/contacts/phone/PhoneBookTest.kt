package `in`.bipul.contacts.phone

import android.accounts.AccountManager
import android.graphics.Bitmap
import android.graphics.Color
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Im
import android.provider.ContactsContract.CommonDataKinds.Note
import android.provider.ContactsContract.CommonDataKinds.Organization
import android.provider.ContactsContract.CommonDataKinds.Phone as PhoneKind
import android.provider.ContactsContract.CommonDataKinds.Photo
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import androidx.core.graphics.createBitmap
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.ContactStore
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Phone
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.IOException

/** Publishing the open contacts to the phone's address book, and moving in the contacts kept there before. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PhoneBookTest {

    private val context = RuntimeEnvironment.getApplication()
    private val google = PhoneAccount(PhoneAccount.GOOGLE, "me@gmail.com")
    private val whatsApp = PhoneAccount("com.whatsapp", "WhatsApp")
    private val scope = CoroutineScope(SupervisorJob())
    private lateinit var phone: FakeContactsProvider
    private lateinit var book: PhoneBook

    @Before
    fun setUp() {
        phone = Robolectric.setupContentProvider(FakeContactsProvider::class.java, ContactsContract.AUTHORITY)
        shadowOf(context).grantPermissions(*PhoneBook.PERMISSIONS)
        // WhatsApp syncs read-only copies; every other account here is the user's own.
        book = PhoneBook(context) { it != whatsApp.type }
    }

    @After
    fun tearDown() = scope.cancel()

    private fun mirror(store: ContactStore) = PhoneMirror(context, book, store, scope, { "IN" }, wholeNames = { false })

    private fun given(raw: FakeContactsProvider.Raw) = phone.values(raw, StructuredName.CONTENT_ITEM_TYPE, StructuredName.GIVEN_NAME)

    private fun numbers(raw: FakeContactsProvider.Raw) = phone.values(raw, PhoneKind.CONTENT_ITEM_TYPE, PhoneKind.NUMBER)

    @Test
    fun `open contacts are published under the app's account, changed ones rewritten, hidden and deleted ones removed`() {
        val asha = Contact(uid = "asha", givenName = "Asha", phones = listOf(Phone("+91 98765 00000"), Phone("+91 99887 76655", primary = true)), photo = 1, starred = true)
        val ravi = Contact(uid = "ravi", givenName = "Ravi", phones = listOf(Phone("+91 91234 56789")), hidden = true)
        val neha = Contact(uid = "neha", givenName = "Neha", emails = listOf(Email("neha@example.com")))
        assertTrue(book.ensureAccount())

        assertEquals(2, book.publish(listOf(asha, ravi, neha)) { if (it.photo != 0L) byteArrayOf(7, 7, 7) else null })
        assertEquals(setOf("asha", "neha"), phone.published.keys)
        // What the phone app and WhatsApp show: name, numbers (the default one marked), photo, favourite.
        val raw = phone.published.getValue("asha")
        assertEquals(listOf("Asha"), given(raw))
        assertEquals(listOf("+91 98765 00000", "+91 99887 76655"), numbers(raw))
        assertEquals(listOf("+91 99887 76655"), phone.rows.filter { it.rawId == raw.id && it.values[ContactsContract.Data.IS_SUPER_PRIMARY] == 1 }.map { it.values[PhoneKind.NUMBER] })
        assertTrue(phone.rows.any { it.rawId == raw.id && (it.values[Photo.PHOTO] as? ByteArray)?.contentEquals(byteArrayOf(7, 7, 7)) == true })
        assertTrue(raw.starred)

        // Unchanged: left as it is. Changed: rewritten in place.
        val nehaRows = phone.rows.filter { it.rawId == phone.published.getValue("neha").id }.map { it.id }
        book.publish(listOf(asha.copy(phones = listOf(Phone("+91 90000 11111")), photo = 0), ravi, neha)) { null }
        assertEquals(raw.id, phone.published.getValue("asha").id)
        assertEquals(listOf("+91 90000 11111"), numbers(phone.published.getValue("asha")))
        assertEquals(nehaRows, phone.rows.filter { it.rawId == phone.published.getValue("neha").id }.map { it.id })

        // Hidden since, or gone: taken out of the address book.
        book.publish(listOf(asha.copy(hidden = true))) { null }
        assertTrue(phone.published.isEmpty())
    }

    @Test
    fun `hundreds of contacts publish in several batches, each one's details on its own entry`() {
        val many = (1..300).map { i -> Contact(uid = "c$i", givenName = "Person $i", phones = (1..3).map { Phone("+91 98${"%03d".format(i)}0 000$it") }) }
        assertEquals(300, book.publish(many) { null })
        assertEquals(300, phone.published.size)
        for (c in many) {
            val raw = phone.published.getValue(c.uid)
            assertEquals(listOf(c.givenName), given(raw))
            assertEquals(c.phones.map { it.number }, numbers(raw))
        }
    }

    @Test
    fun `a contact the address book refuses doesn't hold up the others, and hidden ones leave first`() {
        book.publish(listOf(Contact(uid = "old", givenName = "Old"))) { null }
        phone.refuse += "Broken"
        val contacts = listOf(
            Contact(uid = "asha", givenName = "Asha"), Contact(uid = "broken", givenName = "Broken"),
            Contact(uid = "neha", givenName = "Neha"), Contact(uid = "old", givenName = "Old", hidden = true),
        )

        assertThrows(IOException::class.java) { book.publish(contacts) { null } }

        assertEquals(setOf("asha", "neha"), phone.published.keys)
    }

    @Test
    fun `contacts with photos are published in batches small enough for one transaction`() {
        phone.maxBatchBytes = 500_000
        val photo = ByteArray(120_000) { 1 }
        val many = (1..8).map { Contact(uid = "p$it", givenName = "Person $it", photo = 1) }

        assertEquals(8, book.publish(many) { photo })

        assertEquals(8, phone.published.size)
        assertEquals(0, phone.refusedBatches)
    }

    @Suppress("DEPRECATION")
    @Test
    fun `contacts saved before are read whole from every account they're in, numbers with extensions apart`() {
        phone.add(
            "Rahul", "Sharma", phones = listOf("+91 98765 43210", "+91 98765 43210 ext 23"), emails = listOf("rahul@example.com"),
            account = google, labels = listOf("Family"), starred = true, linkedApp = whatsApp.type,
            other = listOf(
                Im.CONTENT_ITEM_TYPE to mapOf(Im.DATA to "rahul.s", Im.PROTOCOL to Im.PROTOCOL_CUSTOM, Im.CUSTOM_PROTOCOL to "Signal"),
                Organization.CONTENT_ITEM_TYPE to mapOf(Organization.COMPANY to "Acme", Organization.TITLE to "Engineer"),
                Organization.CONTENT_ITEM_TYPE to mapOf(Organization.COMPANY to "Globex", Organization.TITLE to "Advisor"),
                "vnd.com.google.cursor.item/contact_user_defined_field" to mapOf(ContactsContract.Data.DATA1 to "Locker", ContactsContract.Data.DATA2 to "42"),
                "vnd.com.google.cursor.item/contact_hobby" to mapOf(ContactsContract.Data.DATA1 to "Chess"),
            ),
        ).let { rahul ->
            // WhatsApp's own details on its copy: not the user's to keep.
            val copy = phone.raws.single { it.contactId == rahul.id && it.accountType == whatsApp.type }
            phone.rows += FakeContactsProvider.Row(9_999, copy.id, "vnd.android.cursor.item/vnd.com.whatsapp.profile", mapOf(ContactsContract.Data.DATA3 to "Message +91 98765 43210"))
        }
        // Only a photo: nothing the app keeps, so not one to move in.
        phone.add("", photo = png(), account = google)
        // Only WhatsApp's copy of someone (moved in before): nothing of the user's.
        phone.add("Ghost", phones = listOf("+91 90000 00000"), account = whatsApp)
        // The app's own, published.
        book.publish(listOf(Contact(uid = "mine", givenName = "Mine"))) { null }

        assertEquals(1, book.countOthers("IN"))
        val rahul = book.readOthers("IN").single()
        val c = rahul.contact
        assertEquals("Rahul Sharma", c.displayName())
        assertEquals(listOf("+91 98765 43210", "+91 98765 43210 ext 23"), c.phones.map { it.number })
        assertEquals(listOf("rahul@example.com"), c.emails.map { it.address })
        assertEquals(listOf("Family"), c.labels)
        assertTrue(c.starred)
        assertEquals("Acme" to "Engineer", c.company to c.jobTitle)
        // What the app has no field for, and a second job, are kept in the notes.
        assertTrue(c.notes, "Signal: rahul.s" in c.notes && "Work: Advisor, Globex" in c.notes)
        // Google's fields Android has none for too.
        assertTrue(c.notes, "Locker: 42" in c.notes && "Hobby: Chess" in c.notes && "Message" !in c.notes)
        assertEquals(listOf(google), rahul.accounts)
        assertEquals(2, rahul.entries.size)
    }

    @Test
    fun `a contact with nothing the app keeps isn't counted, so it can't keep asking to be moved in`() {
        phone.add("", account = google, other = listOf(Note.CONTENT_ITEM_TYPE to mapOf(Note.NOTE to "  ")))
        phone.add("Neha", phones = listOf("99887 76655"), account = google)

        assertEquals(1, book.countOthers("IN"))
        assertEquals(listOf("Neha"), book.readOthers("IN").map { it.contact.givenName })
    }

    @Test
    fun `details an earlier version put in notes from another app's copy of a contact are taken back out`() = runBlocking {
        val store = ContactStore(context, "repair-test.db").apply { load() }
        val rahul = store.save(Contact(givenName = "Rahul", phones = listOf(Phone("+91 98765 43210")), notes = "Met at work\n\n4815162342"))
        book.publish(store.current.contacts) { null }
        // That app's copy of Rahul, joined to him, with its own kind of detail (its id for him).
        phone.copyOf(
            phone.published.getValue(rahul.uid).contactId, whatsApp,
            listOf("vnd.android.cursor.item/vnd.com.whatsapp.profile" to mapOf(ContactsContract.Data.DATA1 to "4815162342", ContactsContract.Data.DATA3 to "Message +91 98765 43210")),
        )

        mirror(store).sync()

        assertEquals("Met at work", store.current.contacts.single().notes)
    }

    @Test
    fun `an entry the phone has joined to someone here is that person, what it adds going to them`() = runBlocking {
        val store = ContactStore(context, "joined-test.db").apply { load() }
        val john = store.save(Contact(givenName = "John", familyName = "Smith", phones = listOf(Phone("+91 90000 22222"))))
        book.publish(store.current.contacts) { null }
        // Another contacts app saved an email for him in the Google account, linked to him: no number or email in common.
        phone.copyOf(
            phone.published.getValue(john.uid).contactId, google,
            listOf(
                StructuredName.CONTENT_ITEM_TYPE to mapOf(StructuredName.DISPLAY_NAME to "John Smith", StructuredName.GIVEN_NAME to "John", StructuredName.FAMILY_NAME to "Smith"),
                ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE to mapOf(ContactsContract.CommonDataKinds.Email.ADDRESS to "john@example.com"),
            ),
        )

        mirror(store).moveIn()

        val after = store.current.contacts.single()
        assertEquals(john.id to john.uid, after.id to after.uid)
        assertEquals(listOf("john@example.com"), after.emails.map { it.address })
    }

    @Test
    fun `an entry changed since it was read isn't removed when moving in`() {
        phone.add("Rahul", phones = listOf("98765 43210"), account = google)
        phone.add("Neha", phones = listOf("99887 76655"), account = google)
        val others = book.readOthers("IN").associateBy { it.contact.givenName }
        // A sync brings an edit to Rahul meanwhile.
        phone.raws.single { it.id == others.getValue("Rahul").entries.single().id }.version++

        assertEquals(1, book.deleteRaws(others.values.flatMap { it.entries }))

        assertEquals(listOf("Rahul"), book.readOthers("IN").map { it.contact.givenName })
    }

    @Test
    fun `moving in brings contacts in with photo and labels, combined with one here already, publishes them, then removes the old copies`() = runBlocking {
        val store = ContactStore(context, "move-in-test.db").apply { load() }
        val before = store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("+91 98765 43210")), notes = "Hidden already", hidden = true))
        phone.add("Rahul", "Sharma", phones = listOf("98765 43210"), emails = listOf("rahul@example.com"), labels = listOf("Family"), account = google)
        phone.add("Neha", phones = listOf("99887 76655"), photo = png(), linkedApp = whatsApp.type)
        phone.add("Vikram", phones = listOf("91234 56789"), account = google)

        val result = mirror(store).moveIn()

        assertEquals(3, result.moved)
        assertTrue(result.published)
        assertEquals(0, result.stillThere)
        assertEquals(listOf("Neha", "Rahul", "Vikram"), store.current.contacts.map { it.givenName }.sorted())
        val rahul = store.current.contacts.single { it.givenName == "Rahul" }
        // Here already: the same contact, with what the phone had added (nothing replaced, nothing in Trash), and still hidden.
        assertEquals(before.id to before.uid, rahul.id to rahul.uid)
        assertTrue(store.current.trash.isEmpty())
        assertTrue(rahul.hidden)
        assertEquals(listOf("rahul@example.com"), rahul.emails.map { it.address })
        assertEquals(listOf("Family"), rahul.labels)
        assertEquals("Hidden already", rahul.notes)
        val neha = store.current.contacts.single { it.givenName == "Neha" }
        assertFalse(neha.hidden)
        assertNotNull(store.photos.read(neha.uid))
        // The phone now has only the app's own copies of the open ones.
        assertEquals(setOf(neha.uid, store.current.contacts.single { it.givenName == "Vikram" }.uid), phone.published.keys)
        assertEquals(0, book.countOthers("IN"))
        assertTrue(phone.raws.filter { it.accountType != PhoneBook.ACCOUNT_TYPE }.all { it.deleted })
    }

    @Test
    fun `with contacts access taken back, the app's account leaves the address book, and its contacts with it`() = runBlocking {
        val store = ContactStore(context, "revoked-test.db").apply { load() }
        val accounts = AccountManager.get(context)
        assertTrue(book.ensureAccount())
        shadowOf(context).denyPermissions(*PhoneBook.PERMISSIONS)
        val mirror = mirror(store)

        // No contacts of its own yet (its storage cleared, which takes access too): what's published stays, to read back.
        mirror.sync()
        assertEquals(1, accounts.getAccountsByType(PhoneBook.ACCOUNT_TYPE).size)
        assertFalse(mirror.current.access)

        store.save(Contact(givenName = "Asha", phones = listOf(Phone("+91 98765 00000"))))
        mirror.sync()
        assertEquals(0, accounts.getAccountsByType(PhoneBook.ACCOUNT_TYPE).size)
    }

    @Test
    fun `an app whose own contacts were lost reads back what it published, rather than take it off the phone`() = runBlocking {
        val asha = Contact(
            uid = "asha", givenName = "Asha", familyName = "Rao", phones = listOf(Phone("+91 98765 00000", primary = true)),
            emails = listOf(Email("asha@example.com")), notes = "Met in Pune", photo = 1, starred = true,
        )
        book.publish(listOf(asha, Contact(uid = "neha", givenName = "Neha", phones = listOf(Phone("+91 99887 76655"))))) { if (it.photo != 0L) png() else null }
        val cleared = ContactStore(context, "cleared-test.db").apply { load() }

        mirror(cleared).sync()

        val back = cleared.current.contacts.associateBy { it.uid }
        assertEquals(setOf("asha", "neha"), back.keys)
        val a = back.getValue("asha")
        assertEquals("Asha" to "Rao", a.givenName to a.familyName)
        assertEquals(listOf("+91 98765 00000"), a.phones.map { it.number })
        assertTrue(a.phones.single().primary)
        assertEquals(listOf("asha@example.com"), a.emails.map { it.address })
        assertEquals("Met in Pune", a.notes)
        assertTrue(a.starred)
        assertFalse(a.hidden)
        assertNotNull(cleared.photos.read("asha"))
        assertEquals(setOf("asha", "neha"), phone.published.keys)
    }

    @Test
    fun `contacts deleted for good here leave the phone too, even the last one`() = runBlocking {
        val store = ContactStore(context, "emptied-test.db").apply { load() }
        val asha = store.save(Contact(givenName = "Asha", phones = listOf(Phone("+91 98765 00000"))))
        val mirror = mirror(store)
        mirror.sync()
        assertEquals(setOf(asha.uid), phone.published.keys)

        store.deleteForever(listOf(asha.id))
        mirror.sync()

        assertTrue(phone.published.isEmpty())
        assertTrue(store.current.all.isEmpty())
    }

    @Test
    fun `nothing is published, or taken off the phone, before the contacts are read`() = runBlocking {
        book.publish(listOf(Contact(uid = "asha", givenName = "Asha"))) { null }
        val notYetRead = ContactStore(context, "unread-test.db")

        mirror(notYetRead).sync()

        assertEquals(setOf("asha"), phone.published.keys)
    }

    private fun png(): ByteArray {
        val bitmap = createBitmap(64, 64).apply { eraseColor(Color.rgb(30, 136, 229)) }
        return ByteArrayOutputStream().use {
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
            it.toByteArray()
        }
    }
}
