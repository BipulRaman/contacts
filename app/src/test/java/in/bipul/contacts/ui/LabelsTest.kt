package `in`.bipul.contacts.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Phone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Organise's labels: a label's page, and Untagged. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class LabelsTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun labelsOf(name: String) = app.store.current.contacts.single { it.givenName == name }.labels

    @Before
    fun setUp() {
        app.settings.update { it.copy(country = "IN") }
        runBlocking {
            app.store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("98765 43210")), labels = listOf("Family")))
            app.store.save(Contact(givenName = "Neha", familyName = "Kapoor", phones = listOf(Phone("91234 56789")), labels = listOf("Work")))
            app.store.save(Contact(givenName = "Asha", familyName = "Verma", phones = listOf(Phone("99887 76655"))))
        }
        compose.waitUntil(5_000) { shown("Asha Verma") }
        compose.onNode(hasText("Organise") and isSelectable()).performClick()
        compose.waitUntil(5_000) { shown("Untagged") }
    }

    @Test
    fun `on a label's page a long-press only opens the contact, and a swipe offers Remove from label with Undo`() {
        compose.onNodeWithText("Family").performClick()
        compose.waitUntil(5_000) { shown("Rahul Sharma") }

        // Pressed a little long, a tap is still a tap: no longer taking the contact out of the label.
        compose.onNodeWithText("Rahul Sharma").performTouchInput { longClick() }
        compose.waitUntil(5_000) { shown("Contact info") }
        assertEquals(listOf("Family"), labelsOf("Rahul"))
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitUntil(5_000) { !shown("Contact info") }

        compose.onNodeWithText("Rahul Sharma").performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("Remove Rahul Sharma from Family")).fetchSemanticsNodes().isNotEmpty() }
        // The buttons picked in Settings come along: Call and WhatsApp to start with.
        compose.onNodeWithContentDescription("Call Rahul Sharma").assertExists()
        compose.onNodeWithContentDescription("Remove Rahul Sharma from Family").performClick()
        compose.waitUntil(5_000) { labelsOf("Rahul").isEmpty() }

        compose.onNodeWithText("Undo").performClick()
        compose.waitUntil(5_000) { labelsOf("Rahul") == listOf("Family") }
    }

    @Test
    fun `Untagged lists the contacts in no label`() {
        compose.onNodeWithText("Untagged").performClick()
        compose.waitUntil(5_000) { shown("Asha Verma") }
        assertFalse(shown("Rahul Sharma") || shown("Neha Kapoor"))

        compose.onNodeWithText("Asha Verma").performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { compose.onAllNodes(hasContentDescription("WhatsApp Asha Verma")).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodes(hasContentDescription("Remove Asha Verma from Untagged")).fetchSemanticsNodes().isEmpty())
    }
}
