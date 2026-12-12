package `in`.bipul.contacts

import android.Manifest
import android.content.pm.PackageManager
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class PermissionsTest {

    @Test
    fun `the app has no internet access, and the phone's contacts and calls only if the user allows`() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        // androidx.core adds a signature permission of the app's own for its non-exported receivers.
        val requested = info.requestedPermissions.orEmpty().filterNot { it.startsWith(context.packageName) }
        assertEquals(
            listOf(
                Manifest.permission.CALL_PHONE,
                Manifest.permission.POST_NOTIFICATIONS,
                Manifest.permission.READ_CONTACTS,
                Manifest.permission.WRITE_CONTACTS,
                Manifest.permission.READ_CALL_LOG,
            ),
            requested,
        )
    }
}
