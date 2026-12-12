package `in`.bipul.contacts.ui

import android.view.ViewGroup
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The Contacts list's search and label filter (where Settings used to be), and Settings as the last tab. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class HomeFilterTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    private fun shown(text: String) = compose.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()

    private fun tick(label: String) = compose.onNode(hasText(label) and hasAnyAncestor(isDialog())).performClick()

    /** The keyboard shown or put away, as Android tells the app through the window's insets. */
    private fun keyboard(up: Boolean) {
        compose.runOnUiThread {
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, if (up) 900 else 0))
                .setVisible(WindowInsetsCompat.Type.ime(), up)
                .build()
            ViewCompat.dispatchApplyWindowInsets(compose.activity.findViewById<ViewGroup>(android.R.id.content), insets)
        }
        compose.waitForIdle()
    }

    /** Back, reaching the app (as it does when the app set up its handling after the keyboard did). */
    private fun back() {
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    @Test
    fun `Back with the keyboard up only puts it away, and the search stays as typed, on other tabs too, until cleared`() {
        runBlocking {
            app.store.save(Contact(givenName = "Rahul"))
            app.store.save(Contact(givenName = "Neha"))
        }
        compose.waitUntil(5_000) { shown("Neha") }
        val search = compose.onNode(hasSetTextAction())
        search.performTextInput("Rah")
        compose.waitUntil(5_000) { !shown("Neha") }

        keyboard(up = true)
        back()
        search.assert(hasText("Rah"))
        assertFalse(shown("Neha"))

        keyboard(up = false)
        compose.onNode(hasText("Calls") and isSelectable()).performClick()
        compose.onNode(hasText("Contacts") and isSelectable()).performClick()
        compose.waitUntil(5_000) { shown("Rahul") }
        search.assert(hasText("Rah"))
        assertFalse(shown("Neha"))

        // With the keyboard away, Back clears the search, as the ✕ does.
        back()
        compose.waitUntil(5_000) { shown("Neha") }
        assertTrue(shown("Rahul"))
    }

    @Test
    fun `the list shows contacts in any of the labels picked, and a new contact joins a lone one`() {
        runBlocking {
            app.store.save(Contact(givenName = "Rahul", labels = listOf("Family")))
            app.store.save(Contact(givenName = "Asha", labels = listOf("Friends")))
            app.store.save(Contact(givenName = "Vikram", labels = listOf("Work")))
            app.store.save(Contact(givenName = "Neha"))
        }
        compose.waitUntil(5_000) { shown("Neha") }

        compose.onNodeWithContentDescription("Filter by label").performClick()
        tick("Family")
        tick("Friends")
        compose.onNodeWithText("Done").performClick()
        compose.waitUntil(5_000) { !shown("Neha") }
        assertTrue(shown("Rahul") && shown("Asha"))
        assertFalse(shown("Vikram"))

        compose.onNodeWithContentDescription("Stop filtering by Friends").performClick()
        compose.waitUntil(5_000) { !shown("Asha") }
        assertTrue(shown("Rahul"))

        compose.onNodeWithContentDescription("Create contact").performClick()
        compose.waitUntil(5_000) { shown("First name") }
        compose.onNodeWithText("First name").performTextInput("Priya")
        compose.onNodeWithText("Save").performClick()
        compose.waitUntil(5_000) { app.store.current.contacts.any { it.givenName == "Priya" } }
        assertEquals(listOf("Family"), app.store.current.contacts.single { it.givenName == "Priya" }.labels)
    }

    @Test
    fun `Settings is the last tab`() {
        compose.waitUntil(5_000) { shown("Settings") }
        compose.onNodeWithText("Settings").performClick()
        compose.waitUntil(5_000) { shown("Save full name as first name") }
    }
}
