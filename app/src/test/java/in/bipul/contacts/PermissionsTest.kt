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
    fun `the app can't read the phone's contacts, and goes online only for Google Drive backups`() {
        val context = RuntimeEnvironment.getApplication()
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
        // androidx.core adds a signature permission of the app's own for its non-exported receivers.
        val requested = info.requestedPermissions.orEmpty().filterNot { it.startsWith(context.packageName) }
        assertEquals(
            listOf(
                Manifest.permission.CALL_PHONE, Manifest.permission.POST_NOTIFICATIONS, Manifest.permission.ACCESS_NETWORK_STATE,
                Manifest.permission.INTERNET,
            ),
            requested,
        )
    }
}
