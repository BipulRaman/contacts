package `in`.bipul.contacts.ui

import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Email
import `in`.bipul.contacts.data.Phone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Merging contacts whose names differ asks which name to keep. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class MergeTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun inDialog(text: String) = compose.onNode(hasText(text) and hasAnyAncestor(isDialog()))

    private fun names() = app.store.current.contacts.map { it.fullName }.sorted()

    @Before
    fun setUp() {
        app.settings.update { it.copy(country = "IN") }
        runBlocking {
            app.store.save(Contact(givenName = "Rahul", familyName = "Office", phones = listOf(Phone("+91 98765 43210")), emails = listOf(Email("rahul@acme.in"))))
            app.store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("98765 43210"))))
        }
        compose.waitUntil(5_000) { shown("Rahul Office") && shown("Rahul Sharma") }
    }

    @Test
    fun `merging selected contacts asks which name to keep`() {
        compose.onNodeWithText("Rahul Office").performTouchInput { longClick() }
        compose.onNodeWithText("Rahul Sharma").performClick()
        compose.onNodeWithContentDescription("More options").performClick()
        compose.onNodeWithText("Merge").performClick()
        compose.waitUntil(5_000) { shown("Keep which name?") }

        inDialog("Rahul Sharma").performClick()
        inDialog("Merge").performClick()

        compose.waitUntil(5_000) { names() == listOf("Rahul Sharma") }
        assertEquals(listOf("rahul@acme.in"), app.store.current.contacts.single().emails.map { it.address })
    }

    @Test
    fun `Merge all asks about each group whose names differ, one after another, and Skip leaves one as it is`() {
        runBlocking {
            // The same name twice: merged without asking.
            app.store.save(Contact(givenName = "Neha", familyName = "Kapoor", phones = listOf(Phone("+91 91234 56789"))))
            app.store.save(Contact(givenName = "Neha", familyName = "Kapoor", emails = listOf(Email("neha@example.com"))))
            app.store.save(Contact(givenName = "Vikram", phones = listOf(Phone("+91 90000 11111"))))
            app.store.save(Contact(givenName = "Vicky", phones = listOf(Phone("90000 11111"))))
        }
        compose.onNode(hasText("Organise") and isSelectable()).performClick()
        compose.onNodeWithText("Merge & fix").performClick()
        compose.waitUntil(5_000) { shown("Merge all") }
        compose.onNodeWithText("Merge all").performClick()

        compose.waitUntil(5_000) { shown("1 of 2") }
        inDialog("Rahul Sharma").performClick()
        inDialog("Merge").performClick()
        compose.waitUntil(5_000) { shown("2 of 2") }
        inDialog("Skip").performClick()

        compose.waitUntil(5_000) { names() == listOf("Neha Kapoor", "Rahul Sharma", "Vicky", "Vikram") }
    }
}
