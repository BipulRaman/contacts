package `in`.bipul.contacts.backup

import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Drive calls backups make, against [FakeDrive]. */
@RunWith(RobolectricTestRunner::class)
class DriveFilesTest {

    private val drive = FakeDrive()
    private val refused = mutableListOf<String>()

    /** Hands out a stale token first, as Google's token cache can. */
    private val auth = object : DriveAuth {
        private var next = "stale"
        override suspend fun token() = next
        override suspend fun refused(token: String) {
            refused += token
            next = "good"
        }
    }
    private val files = DriveFiles(auth, drive.url)

    @After
    fun stop() = drive.close()

    @Test
    fun `a backup goes to the app's hidden folder, and is found, read, replaced and deleted there`() = runBlocking {
        assertEquals("rahul@gmail.com", files.email())
        assertEquals("a refused token is dropped once for a fresh one", listOf("stale"), refused)

        assertTrue(files.find("backup.json").isEmpty())
        files.upload(null, "backup.json", "first".toByteArray())
        val id = files.find("backup.json").single().id
        assertEquals("appDataFolder", drive.files.getValue(id).parent)
        assertEquals("first", String(files.download(id)!!))

        files.upload(id, "backup.json", "second".toByteArray())
        assertEquals(listOf(id), files.find("backup.json").map { it.id })
        assertEquals("second", String(files.download(id)!!))

        files.delete(id)
        assertNull(files.download(id))
    }

    @Test
    fun `a full Drive and lost access are told apart from other failures`() = runBlocking {
        suspend fun failure(code: Int, reason: String): DriveException {
            drive.failNext = code to reason
            try {
                files.upload(null, "backup.json", "x".toByteArray())
            } catch (e: DriveException) {
                return e
            }
            throw AssertionError("No failure for $reason")
        }
        assertTrue(failure(403, "storageQuotaExceeded").full)
        assertTrue(failure(403, "insufficientPermissions").needsRelink)
        val busy = failure(503, "backendError")
        assertTrue(!busy.full && !busy.needsRelink)
    }
}
