package `in`.bipul.contacts.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/** The list's one-tap Call and WhatsApp buttons. */
@RunWith(RobolectricTestRunner::class)
class QuickActionsTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    @Before
    fun addContact() {
        app.settings.update { it.copy(country = "IN") }
        runBlocking {
            app.store.save(
                Contact(
                    givenName = "Rahul", familyName = "Sharma",
                    phones = listOf(Phone("080 4000 1234", Labels.WORK), Phone("98765 43210", Labels.MOBILE)),
                ),
            )
        }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Rahul Sharma")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun nextStarted(): Intent = shadowOf(compose.activity).nextStartedActivity

    @Test
    fun `WhatsApp opens the chat of the mobile number with its country code`() {
        compose.onNodeWithContentDescription("WhatsApp Rahul Sharma").performClick()
        val intent = nextStarted()
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://wa.me/919876543210", intent.dataString)
    }

    @Test
    fun `WhatsApp goes straight to the WhatsApp app when it's installed`() {
        val launcher = ComponentName("com.whatsapp", "com.whatsapp.Main")
        val packages = shadowOf(compose.activity.packageManager)
        packages.addActivityIfNotPresent(launcher)
        packages.addIntentFilterForActivity(launcher, IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_LAUNCHER) })
        compose.onNodeWithContentDescription("WhatsApp Rahul Sharma").performClick()
        val intent = nextStarted()
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals("https://wa.me/919876543210", intent.dataString)
    }

    @Test
    fun `Call places the call straight away once calling is allowed`() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.CALL_PHONE)
        compose.onNodeWithContentDescription("Call Rahul Sharma").performClick()
        val intent = nextStarted()
        assertEquals(Intent.ACTION_CALL, intent.action)
        assertEquals("080 4000 1234", intent.data?.schemeSpecificPart)
    }

    @Test
    fun `Call opens the dialer when one-tap calling is off`() {
        app.settings.update { it.copy(directCall = false) }
        compose.onNodeWithContentDescription("Call Rahul Sharma").performClick()
        assertEquals(Intent.ACTION_DIAL, nextStarted().action)
    }

    @Test
    fun `tapping the contact opens its page with the round actions`() {
        compose.onNodeWithText("Rahul Sharma").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Contact info")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Message").performClick()
        val intent = nextStarted()
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("smsto:080%204000%201234", intent.dataString)
    }
}
