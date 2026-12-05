package dev.ontime.ui

import android.Manifest
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ontime.device.Reminders
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationPermissionGateTest {
    @Test fun appWideBlockHidesOnboardingAndReturningFromSettingsUnlocksIt() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val automation = instrumentation.uiAutomation
        val permission = Manifest.permission.POST_NOTIFICATIONS
        val packageName = context.packageName
        val welcome = context.getSharedPreferences("welcome", 0)
        val hadDone = welcome.contains("done")
        val wasDone = welcome.getBoolean("done", false)
        val hadIntro = welcome.contains("intro_acknowledged")
        val wasIntro = welcome.getBoolean("intro_acknowledged", false)
        fun setAppOp(mode: String) {
            automation.executeShellCommand("appops set $packageName POST_NOTIFICATION $mode").use { fd ->
                android.os.ParcelFileDescriptor.AutoCloseInputStream(fd).use { it.readBytes() }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) automation.grantRuntimePermission(packageName, permission)
            assertTrue(welcome.edit().putBoolean("done", false).putBoolean("intro_acknowledged", true).commit())
            setAppOp("ignore")
            assertFalse(Reminders.appNotificationsAllowed(context))
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                assertVisible("Notifications required")
                assertFalse(hasText(automation.rootInActiveWindow, "Use on this device"))
                scenario.moveToState(Lifecycle.State.CREATED)
                setAppOp("allow")
                scenario.moveToState(Lifecycle.State.RESUMED)
                assertVisible("Use on this device")
                assertFalse(hasText(automation.rootInActiveWindow, "Notifications required"))
            }
        } finally {
            setAppOp("default")
            welcome.edit().apply {
                if (hadDone) putBoolean("done", wasDone) else remove("done")
                if (hadIntro) putBoolean("intro_acknowledged", wasIntro) else remove("intro_acknowledged")
            }.commit()
        }
    }

    private fun assertVisible(label: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val deadline = SystemClock.elapsedRealtime() + 5_000
        do {
            instrumentation.waitForIdleSync()
            if (hasText(instrumentation.uiAutomation.rootInActiveWindow, label)) return
            SystemClock.sleep(50)
        } while (SystemClock.elapsedRealtime() < deadline)
        throw AssertionError("Did not see '$label' in ON TIME")
    }

    private fun hasText(node: AccessibilityNodeInfo?, label: String): Boolean =
        node != null && (node.text?.toString() == label ||
            (0 until node.childCount).any { hasText(node.getChild(it), label) })
}
