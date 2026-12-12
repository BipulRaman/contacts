package `in`.bipul.contacts.ui

import android.provider.CallLog
import android.provider.CallLog.Calls
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.calls.CallHistory
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.phone.FakeCallLogProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** The Calls tab: the phone's calls with names, hidden contacts' too, and searching them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class CallsTabTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication
    private val stranger = "+917012345678"

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    @Before
    fun setUp() {
        app.settings.update { it.copy(country = "IN") }
        runBlocking {
            app.store.save(Contact(givenName = "Asha", familyName = "Verma", phones = listOf(Phone("+91 99887 76655")), hidden = true))
            app.store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("98765 43210"))))
        }
        val now = System.currentTimeMillis()
        val hour = TimeUnit.HOURS.toMillis(1)
        Robolectric.setupContentProvider(FakeCallLogProvider::class.java, CallLog.AUTHORITY).apply {
            // The phone's own app knows only Asha's number: she's hidden.
            add("+919988776655", Calls.INCOMING_TYPE, now - hour, duration = 65)
            add("9876543210", Calls.MISSED_TYPE, now - 2 * hour)
            add(stranger, Calls.OUTGOING_TYPE, now - 3 * hour, duration = 30)
            add("", Calls.INCOMING_TYPE, now - 4 * hour, duration = 12, presentation = Calls.PRESENTATION_RESTRICTED)
        }
        shadowOf(app).grantPermissions(CallHistory.PERMISSION)
        app.calls.checkAccess()
        compose.onNodeWithText("Calls").performClick()
        compose.waitUntil(5_000) { shown("Asha Verma") && shown("Rahul Sharma") }
    }

    @Test
    fun `calls show who called, hidden contacts too, and the Hidden filter keeps only theirs`() {
        assertTrue(shown(PhoneNumbers.format(stranger, "IN")))
        assertTrue(shown("Private number"))

        compose.onNodeWithText("Hidden").performClick()
        compose.waitUntil(5_000) { !shown("Rahul Sharma") }
        assertTrue(shown("Asha Verma"))

        compose.onNodeWithText("Missed").performClick()
        compose.waitUntil(5_000) { !shown("Asha Verma") }
        assertTrue(shown("Rahul Sharma"))
    }

    @Test
    fun `calls are searched by name or number, and the search stays on other tabs`() {
        val search = compose.onNode(hasSetTextAction())
        search.performTextInput("asha")
        compose.waitUntil(5_000) { !shown("Rahul Sharma") }
        assertTrue(shown("Asha Verma"))

        search.performTextReplacement("98765")
        compose.waitUntil(5_000) { !shown("Asha Verma") }
        assertTrue(shown("Rahul Sharma"))

        compose.onNode(hasText("Contacts") and isSelectable()).performClick()
        compose.onNode(hasText("Calls") and isSelectable()).performClick()
        compose.waitUntil(5_000) { shown("Rahul Sharma") }
        search.assert(hasText("98765"))
        assertFalse(shown("Asha Verma"))

        search.performTextReplacement("Priya")
        compose.waitUntil(5_000) { shown("No calls match “Priya”") }
    }

    @Test
    fun `a call's details say where the caller is kept, and the contact's page lists the recent calls`() {
        compose.onNodeWithText("Asha Verma").performClick()
        compose.waitUntil(5_000) { shown("Hidden · only in this app") }
        assertTrue(shown("Incoming call"))

        compose.onNodeWithText("View contact").performClick()
        compose.waitUntil(5_000) { shown("Recent calls") }
        assertTrue(shown("Contact info"))
    }

    @Test
    fun `a number nobody has can be saved as a hidden contact`() {
        compose.onNodeWithText(PhoneNumbers.format(stranger, "IN")).performClick()
        compose.waitUntil(5_000) { shown("Not in your contacts") }
        compose.onNodeWithText("Save as hidden contact").performClick()
        compose.waitUntil(5_000) { shown("First name") }
        compose.onNodeWithText("First name").performTextInput("Courier")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) {
            app.store.current.contacts.any { c -> c.givenName == "Courier" && c.hidden && c.phones.any { PhoneNumbers.same(it.number, stranger, "IN") } }
        }
    }
}
