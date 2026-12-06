package `in`.bipul.contacts.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The editor's phone numbers: a country code for every number, picked or typed. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class EditPhoneTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    @Before
    fun openEditor() {
        app.settings.update { it.copy(country = "IN") }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Create contact")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasText("Create contact")).onFirst().performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("First name")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun save() {
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { app.store.current.contacts.isNotEmpty() }
    }

    @Test
    fun `a number typed without a code gets India's`() {
        compose.onNodeWithText("First name").performTextInput("Rahul")
        compose.onNodeWithContentDescription("Country code: India +91").assertExists()
        compose.onNodeWithText("Phone").performTextInput("98765 43210")
        save()
        assertEquals("+91 98765 43210", app.store.current.contacts.single().phones.single().number)
    }

    @Test
    fun `typing a number with its own code switches the country`() {
        compose.onNodeWithText("First name").performTextInput("Asha")
        compose.onNodeWithText("Phone").performTextInput("+447700900123")
        compose.waitUntil(5_000) {
            compose.onAllNodes(hasContentDescription("Country code: United Kingdom +44")).fetchSemanticsNodes().isNotEmpty()
        }
        save()
        assertEquals("+44 7700 900123", app.store.current.contacts.single().phones.single().number)
    }
}
