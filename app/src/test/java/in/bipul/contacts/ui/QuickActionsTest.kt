package `in`.bipul.contacts.ui

import android.Manifest
import android.content.ComponentName
import android.content.Intent
import android.content.ClipboardManager
import android.content.IntentFilter
import android.telecom.TelecomManager
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.actions.PhoneNumbers
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.SwipeAction
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The list's one-tap Call, Message and WhatsApp buttons, shown by swiping a contact. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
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

    private fun shown(description: String) = compose.onAllNodes(hasContentDescription(description)).fetchSemanticsNodes().isNotEmpty()

    /** Swipes the contact's row aside, to show its buttons. */
    private fun swipe(name: String = "Rahul Sharma") {
        compose.onNodeWithText(name).performTouchInput { swipeLeft() }
        compose.waitUntil(5_000) { shown("Call $name") || shown("Message $name") || shown("WhatsApp $name") }
    }

    /** The phone app's Blocked numbers screen (TelecomManager's action, not public API). */
    private val MANAGE_BLOCKED = "android.telecom.action.MANAGE_BLOCKED_NUMBERS"

    @Test
    fun `WhatsApp opens the chat of the mobile number with its country code`() {
        swipe()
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
        swipe()
        compose.onNodeWithContentDescription("WhatsApp Rahul Sharma").performClick()
        val intent = nextStarted()
        assertEquals("com.whatsapp", intent.`package`)
        assertEquals("https://wa.me/919876543210", intent.dataString)
    }

    @Test
    fun `Call places the call straight away once calling is allowed`() {
        shadowOf(compose.activity.application).grantPermissions(Manifest.permission.CALL_PHONE)
        swipe()
        compose.onNodeWithContentDescription("Call Rahul Sharma").performClick()
        val intent = nextStarted()
        assertEquals(Intent.ACTION_CALL, intent.action)
        assertEquals("080 4000 1234", intent.data?.schemeSpecificPart)
    }

    @Test
    fun `Call opens the dialer when one-tap calling is off`() {
        app.settings.update { it.copy(directCall = false) }
        swipe()
        compose.onNodeWithContentDescription("Call Rahul Sharma").performClick()
        assertEquals(Intent.ACTION_DIAL, nextStarted().action)
    }

    @Test
    fun `a row keeps the whole name, its buttons showing only when it's swiped, and a tap closes it again`() {
        assertTrue(!shown("Call Rahul Sharma") && !shown("WhatsApp Rahul Sharma"))
        swipe()
        assertTrue(shown("Call Rahul Sharma") && shown("WhatsApp Rahul Sharma"))

        compose.onNodeWithText("Rahul Sharma").performClick()
        compose.waitUntil(5_000) { !shown("Call Rahul Sharma") }
        assertTrue(compose.onAllNodes(hasText("Contact info")).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun `a swipe shows the buttons picked in Settings, and Message texts the mobile number`() {
        app.settings.update { it.copy(swipeActions = setOf(SwipeAction.MESSAGE)) }
        swipe()
        assertTrue(!shown("Call Rahul Sharma") && !shown("WhatsApp Rahul Sharma"))
        compose.onNodeWithContentDescription("Message Rahul Sharma").performClick()
        val intent = nextStarted()
        assertEquals(Intent.ACTION_SENDTO, intent.action)
        assertEquals("smsto:98765%2043210", intent.dataString)
    }

    @Test
    fun `Block number opens the phone's blocked numbers, with the number copied to paste`() {
        val telecom = compose.activity.getSystemService(TelecomManager::class.java)
        shadowOf(telecom).setManageBlockNumbersIntent(Intent(MANAGE_BLOCKED))
        compose.onNodeWithText("Rahul Sharma").performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Contact info")).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Mobile").performTouchInput { longClick() }
        compose.onNodeWithText("Block number").performClick()
        compose.onNodeWithText("Open blocked numbers").performClick()
        assertEquals(MANAGE_BLOCKED, nextStarted().action)
        val clip = compose.activity.getSystemService(ClipboardManager::class.java).primaryClip
        assertEquals("98765 43210", clip?.getItemAt(0)?.text?.toString()?.let { PhoneNumbers.parts(it, "IN").second.trim() })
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
