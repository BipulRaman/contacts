package `in`.bipul.contacts.ui

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.printToString
import `in`.bipul.contacts.ContactsApplication
import `in`.bipul.contacts.MainActivity
import `in`.bipul.contacts.backup.BackupProblem
import `in`.bipul.contacts.data.Contact
import `in`.bipul.contacts.data.Labels
import `in`.bipul.contacts.data.Phone
import `in`.bipul.contacts.data.SyncSnapshot
import `in`.bipul.contacts.data.SyncedContact
import `in`.bipul.contacts.formats.JsonBackup
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/** Automatic backup to a file the user picks, and changes from their other phone reviewed before they come in. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp") // a phone's screen: Robolectric's default 320x470 hides the rows under the tab bar
class BackupScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val app get() = compose.activity.application as ContactsApplication

    @Before
    fun setUp() {
        runBlocking { app.store.save(Contact(givenName = "Rahul", familyName = "Sharma", phones = listOf(Phone("98765 43210", Labels.MOBILE)))) }
        compose.waitUntil(5_000) { compose.onAllNodes(hasText("Rahul Sharma")).fetchSemanticsNodes().isNotEmpty() }
    }

    /** A backup due a few seconds after the last change mustn't run into the next test, whose files aren't these. */
    @After
    fun stopBackups() = app.scope.cancel()

    /** The backup file, in Drive say. */
    private fun backupFile(): Pair<Uri, File> {
        val uri = Uri.parse("content://backup.test/private-contacts-backup.json")
        val file = File(app.cacheDir, "private-contacts-backup.json")
        shadowOf(app.contentResolver).registerOutputStreamSupplier(uri) { FileOutputStream(file) }
        shadowOf(app.contentResolver).registerInputStreamSupplier(uri) { if (file.exists()) FileInputStream(file) else ByteArrayInputStream(ByteArray(0)) }
        return uri to file
    }

    @Test
    fun `Automatic backup saves every contact to the file chosen once`() {
        val (target, file) = backupFile()
        compose.onNodeWithText("Organise").performClick()
        waitForText("Automatic backup is off")
        compose.onNodeWithText("Backup").performClick()
        waitForText("Choose where to back up")
        compose.onNodeWithText("Choose where to back up").performClick()
        val request = shadowOf(compose.activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.action)
        assertEquals("private-contacts-backup.json", request.intent.getStringExtra(Intent.EXTRA_TITLE))
        shadowOf(compose.activity).receiveResult(request.intent, Activity.RESULT_OK, Intent().setData(target))

        compose.waitUntil(5_000) { app.backup.current.lastSaved > 0 }
        assertTrue(file.readText().contains("Rahul"))
        waitForText("Last backup: Today", substring = true)
        compose.onNodeWithText("Back up now").assertExists()
    }

    @Test
    fun `changes from another phone show as a banner, and come in only once reviewed`() {
        val (target, file) = backupFile()
        assertTrue(app.backup.turnOn(target))
        compose.waitUntil(5_000) { app.backup.current.lastSaved > 0 }

        // The user's other phone adds a contact to the same file.
        val now = System.currentTimeMillis()
        val theirs = JsonBackup.readSync(file.readText())
        val priya = SyncedContact(Contact(uid = "priya", givenName = "Priya", created = now, updated = now), null)
        val changed = SyncSnapshot(theirs.contacts + priya, theirs.gone, theirs.labels, theirs.goneLabels).saved(theirs.generation + 1, "Pixel 8", now)
        file.writeText(JsonBackup.writeSync(changed))
        runBlocking { assertFalse(app.backup.backUp()) }
        assertEquals(BackupProblem.CHANGED, app.backup.current.problem)
        assertTrue("nothing comes in before the review", app.store.current.contacts.none { it.givenName == "Priya" })

        waitForText("Changes from Pixel 8")
        compose.onNodeWithText("Changes from Pixel 8").performClick()
        waitForText("From Pixel 8")
        compose.onNodeWithText("Priya").assertExists()
        compose.onNodeWithText("Sync").performClick()
        compose.waitUntil(5_000) { app.store.current.contacts.any { it.givenName == "Priya" } }
        // Undo is offered once the sync has kept its copy, a moment after the contacts change.
        compose.waitUntil(5_000) { app.backup.current.undoAt > 0 }
        waitForText("Priya")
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
