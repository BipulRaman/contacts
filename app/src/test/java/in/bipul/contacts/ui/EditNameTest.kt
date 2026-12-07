package `in`.bipul.contacts.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.ui.edit.blankContact
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Settings → "Save full name as first name": one name field, the whole name saved as the first name. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class EditNameTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    private fun waitFor(text: String) =
        compose.waitUntil(5_000) { compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty() }

    private fun nameParts(c: Contact) = listOf(c.prefix, c.givenName, c.middleName, c.familyName, c.suffix)

    @Test
    fun `a new contact's whole name is saved as its first name`() {
        app.settings.update { it.copy(wholeNames = true) }
        waitFor("Create contact")
        compose.onAllNodes(hasText("Create contact")).onFirst().performClick()
        waitFor("Full name")
        compose.onNodeWithText("Last name").assertDoesNotExist()
        compose.onNodeWithText("Full name").performTextInput("Dr Rahul Kumar Sharma Jr")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { app.store.current.contacts.isNotEmpty() }
        assertEquals(listOf("", "Dr Rahul Kumar Sharma Jr", "", "", ""), nameParts(app.store.current.contacts.single()))
    }

    @Test
    fun `a name saved in parts opens as one full name and is saved whole`() {
        runBlocking { app.store.save(Contact(prefix = "Dr", givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("+91 98765 43210")))) }
        app.settings.update { it.copy(wholeNames = true) }
        waitFor("Dr Rahul Sharma")
        compose.onAllNodes(hasText("Dr Rahul Sharma")).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Edit")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasContentDescription("Edit")).onFirst().performClick()
        waitFor("Full name")
        compose.onNode(hasText("Dr Rahul Sharma") and hasSetTextAction()).assertExists()
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { app.store.current.contacts.single().givenName == "Dr Rahul Sharma" }
        assertEquals(listOf("", "Dr Rahul Sharma", "", "", ""), nameParts(app.store.current.contacts.single()))
    }

    @Test
    fun `a name searched for is kept whole too`() {
        val screen = Screen.Edit(0, prefill = "Rahul Kumar Sharma")
        assertEquals("Rahul Kumar Sharma" to "", blankContact(screen, wholeName = true).let { it.givenName to it.familyName })
        assertEquals("Rahul Kumar" to "Sharma", blankContact(screen, wholeName = false).let { it.givenName to it.familyName })
    }
}
