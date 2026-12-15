package `in`.bipul.contacts.ui

import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.StructuredName
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.phone.FakeContactsProvider
import `in`.bipul.contacts.phone.PhoneAccount
import `in`.bipul.contacts.phone.PhoneBook
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Hidden and open contacts: the All, Open and Hidden lists, the Hidden switch, publishing, and moving contacts in. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HiddenContactsTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication
    private lateinit var phone: FakeContactsProvider

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    /** The first names of the contacts published to the phone's address book, which other apps see. */
    private fun published() = phone.published.values.flatMap { phone.values(it, StructuredName.CONTENT_ITEM_TYPE, StructuredName.GIVEN_NAME) }.toSet()

    private fun contact(name: String) = app.store.current.contacts.single { it.givenName == name }

    @Before
    fun setUp() {
        app.settings.update { it.copy(country = "IN") }
        phone = Robolectric.setupContentProvider(FakeContactsProvider::class.java, ContactsContract.AUTHORITY)
        runBlocking {
            app.store.save(Contact(givenName = "Asha", familyName = "Verma", phones = listOf(Phone("+91 99887 76655")), hidden = true))
            app.store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("+91 98765 43210"))))
            app.store.save(Contact(givenName = "Neha", familyName = "Kapoor", phones = listOf(Phone("+91 91234 56789"))))
        }
        shadowOf(app).grantPermissions(*PhoneBook.PERMISSIONS)
        app.phone.checkAccess()
        compose.waitUntil(5_000) { shown("Rahul Sharma") && shown("Asha Verma") }
    }

    @Test
    fun `open contacts are published for other apps to see, hidden ones never`() {
        compose.waitUntil(10_000) { published() == setOf("Rahul", "Neha") }
    }

    @Test
    fun `All lists everyone, Open and Hidden each their own, and a search points to the other list`() {
        compose.onNodeWithText("Open").performClick()
        compose.waitUntil(5_000) { !shown("Asha Verma") }
        assertTrue(shown("Rahul Sharma") && shown("Neha Kapoor"))

        compose.onNodeWithText("Hidden").performClick()
        compose.waitUntil(5_000) { !shown("Rahul Sharma") }
        assertTrue(shown("Asha Verma"))

        compose.onNode(hasSetTextAction()).performTextInput("Rahul")
        compose.waitUntil(5_000) { shown("1 more in Open · Show all") }
        compose.onNodeWithText("1 more in Open · Show all").performClick()
        compose.waitUntil(5_000) { shown("Rahul Sharma") }
    }

    @Test
    fun `hiding selected contacts takes them off the phone, and Undo puts them back`() {
        compose.waitUntil(10_000) { published() == setOf("Rahul", "Neha") }
        compose.onNodeWithText("Rahul Sharma").performTouchInput { longClick() }
        compose.onNodeWithContentDescription("Hide").performClick()
        compose.waitUntil(10_000) { published() == setOf("Neha") }
        assertTrue(contact("Rahul").hidden)

        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(10_000) { published() == setOf("Rahul", "Neha") }
    }

    @Test
    fun `the switch on a contact's page hides it from other apps`() {
        compose.onNodeWithText("Neha Kapoor").performClick()
        compose.waitUntil(10_000) { shown("WhatsApp and other apps can see it.") }
        compose.onNodeWithText("Hidden from other apps").performClick()
        compose.waitUntil(10_000) { contact("Neha").hidden && "Neha" !in published() }
        assertTrue(shown("Only in this app. WhatsApp and other apps can't see it."))
    }

    @Test
    fun `a contact made on the Hidden list starts hidden`() {
        compose.onNodeWithText("Hidden").performClick()
        compose.onNodeWithContentDescription("Create contact").performClick()
        compose.waitUntil(5_000) { shown("First name") }
        assertTrue(shown("Only in this app. WhatsApp and other apps can't see it."))
        compose.onNodeWithText("First name").performTextInput("Kavita")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { app.store.current.contacts.any { it.givenName == "Kavita" } }
        assertTrue(contact("Kavita").hidden)
    }

    @Test
    fun `contacts still in the phone's contact list are moved in from the banner`() {
        phone.add("Vikram", "Rao", phones = listOf("98888 99001"), account = PhoneAccount(PhoneAccount.GOOGLE, "me@gmail.com"))
        runBlocking { app.phone.sync() }
        compose.waitUntil(10_000) { shown("1 contact is still in your phone's contact list") }
        compose.onNodeWithText("Move here").performClick()
        compose.waitUntil(5_000) { shown("Move 1 contact here?") }
        // Where they are, and the accounts they're removed from too.
        assertTrue(shown("From Google · me@gmail.com (1)"))
        assertTrue(
            shown(
                "They're removed from Google · me@gmail.com too, on all your devices. " +
                    "Google keeps them in its Trash for 30 days. Keep Backup on here: Google won't back them up any more.",
            ),
        )
        inDialog("Move here").performClick()

        compose.waitUntil(10_000) { app.store.current.contacts.any { it.givenName == "Vikram" } && "Vikram" in published() }
        assertTrue(!contact("Vikram").hidden)
        assertTrue(phone.raws.filter { it.accountType == PhoneAccount.GOOGLE }.all { it.deleted })
    }
}
