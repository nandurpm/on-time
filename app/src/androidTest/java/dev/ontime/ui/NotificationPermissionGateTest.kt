package dev.ontime.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationPermissionGateTest {
    // CI runs this class first on the fresh emulator, before any other test grants permission.
    @Test fun freshInstallRequiresNotificationGrantBeforeOnboarding() {
        assumeTrue(Build.VERSION.SDK_INT >= 33)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val welcome = context.getSharedPreferences("welcome", 0)
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        assertEquals("The test must start on a clean Android 13+ install",
            PackageManager.PERMISSION_DENIED, context.checkSelfPermission(permission))
        assertTrue(welcome.edit().putBoolean("done", false).putBoolean("intro_acknowledged", true).commit())
        try {
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                awaitText("Notifications required")
                awaitText("Allow notifications")
                // Apply the real OS runtime permission while the activity is stopped,
                // then exercise the same resume path used when returning from Settings.
                scenario.moveToState(Lifecycle.State.CREATED)
                automation.grantRuntimePermission(context.packageName, permission)
                scenario.moveToState(Lifecycle.State.RESUMED)
                awaitText("Use on this device")
                assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(permission))
                assertTrue("The gate must disappear after granting permission",
                    findText(automation.rootInActiveWindow, "Notifications required") == null)
            }
        } finally {
            welcome.edit().remove("done").remove("intro_acknowledged").commit()
        }
    }

    private fun awaitText(label: String): AccessibilityNodeInfo {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = SystemClock.elapsedRealtime() + 10_000
        do {
            instrumentation.waitForIdleSync()
            findText(instrumentation.uiAutomation.rootInActiveWindow, label)?.let { return it }
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Did not see '$label' in the active window")
    }

    private fun findText(node: AccessibilityNodeInfo?, label: String): AccessibilityNodeInfo? {
        if (node == null) return null
        if (node.text?.toString() == label) return node
        return (0 until node.childCount).firstNotNullOfOrNull { findText(node.getChild(it), label) }
    }
}
