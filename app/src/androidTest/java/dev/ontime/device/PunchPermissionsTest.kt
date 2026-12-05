package dev.ontime.device

import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PunchPermissionsTest {
    @Suppress("DEPRECATION")
    @Test fun installedAppDoesNotRequestDeviceAuthenticationPermissions() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val permissions = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            .requestedPermissions.orEmpty().toSet()

        assertFalse("android.permission.USE_BIOMETRIC" in permissions)
        assertFalse("android.permission.USE_FINGERPRINT" in permissions)
    }
}
