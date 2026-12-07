package `in`.bipul.contacts.ui

import android.app.Activity
import android.app.KeyguardManager
import android.app.backup.BackupAgent
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.printToString
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

/** The Backup screen: Android's last backup, and "Back up now" saving a full backup file. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp") // a phone's screen: Robolectric's default 320x470 hides the rows under the tab bar
class BackupScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    @Before
    fun setUp() {
        shadowOf(app.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        runBlocking { app.store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("98765 43210", Labels.MOBILE)))) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Rahul Sharma")).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun `Organise shows Android's last backup, and Back up now saves every contact to a file`() {
        app.backup.recordPhoneBackup(BackupAgent.FLAG_CLIENT_SIDE_ENCRYPTION_ENABLED, System.currentTimeMillis())
        compose.onNodeWithText("Organise").performClick()
        compose.onNodeWithText("Last backup: Today", substring = true).assertExists()
        compose.onNodeWithText("Backup").performClick()
        waitForText("Backed up")
        compose.onAllNodes(hasText("· end-to-end encrypted", substring = true)).onFirst().assertExists()

        val target = Uri.parse("content://backup.test/contacts-backup.json")
        val file = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(target, file)
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Back up now"))
        compose.onNodeWithText("Back up now").performClick()
        val request = shadowOf(compose.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.action)
        assertEquals("application/json", request.intent.type)
        shadowOf(compose.activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(target))

        compose.waitUntil(5_000) { app.backup.current.fileAt > 0 }
        assertEquals(1, app.backup.current.fileContacts)
        assertTrue(file.toString(Charsets.UTF_8.name()).contains("Rahul"))
        waitForText("Last saved: Today", substring = true)
    }

    @Test
    fun `Automatic backup saves every contact to the file chosen once`() {
        val target = Uri.parse("content://backup.test/private-contacts-backup.json")
        val file = ByteArrayOutputStream()
        shadowOf(app.contentResolver).registerOutputStream(target, file)
        shadowOf(app.contentResolver).registerInputStreamSupplier(target) { ByteArrayInputStream(file.toByteArray()) }
        compose.onNodeWithText("Organise").performClick()
        compose.onNodeWithText("Backup").performClick()
        waitForText("Automatic backup")
        compose.onNodeWithText("Automatic backup").performClick()
        waitForText("New backup file")
        compose.onNodeWithText("New backup file").performClick()
        val request = shadowOf(compose.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.action)
        assertEquals("private-contacts-backup.json", request.intent.getStringExtra(Intent.EXTRA_TITLE))
        shadowOf(compose.activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(target))

        compose.waitUntil(5_000) { app.backup.current.fileAt > 0 }
        assertTrue(file.toString(Charsets.UTF_8.name()).contains("Rahul"))
        waitForText("Syncing with private-contacts-backup.json", substring = true)
        compose.onNodeWithText("Back up over mobile data").assertExists()
    }

    @Test
    fun `a linked Google account shows on the Backup screen, and automatic backup to a file steps aside`() {
        app.backup.startDrive("rahul@gmail.com")
        app.backup.recordAutoSave(System.currentTimeMillis(), 1, app.backup.current.autoTarget)
        compose.onNodeWithText("Organise").performClick()
        compose.onNodeWithText("Backup").performClick()
        waitForText("rahul@gmail.com")
        compose.onNodeWithText("Unlink").assertExists()
        compose.onAllNodes(hasText("Last backup: Today", substring = true)).onFirst().assertExists()
        compose.onNode(hasScrollAction()).performScrollToNode(hasText("Off while backing up to Google Drive"))
    }

    /** Screens change through an animation: wait for the new one (and show what's there if it never comes). */
    private fun waitForText(text: String, substring: Boolean = false) {
        try {
            compose.waitUntil(5_000) { compose.onAllNodes(hasText(text, substring = substring)).fetchSemanticsNodes().isNotEmpty() }
        } catch (e: Throwable) {
            throw AssertionError("No \"$text\" in:\n" + compose.onRoot().printToString(), e)
        }
    }
}
