package dev.ontime.device

import android.content.Context
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ontime.ui.MainActivity
import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RequiredUpdateScreenTest {
    @Test fun verifiedGateSurvivesBackAndRelaunchAndClearsForInstalledVersion() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val preferences = Updater.preferences(context)
        val saved = preferences.getString(Updater.REQUIRED, null)
        fun cache(tag: String, code: Long) {
            val asset = "https://github.com/nandurpm/on-time/releases/download/$tag/ON-TIME.apk"
            val release = JSONObject().put("tag", tag).put("code", code).put("apk", asset)
                .put("name", "ON-TIME.apk").put("checksum", "$asset.sha256").put("bytes", 100)
                .put("notes", "Test fixture").put("sha256", "0".repeat(64))
            assertTrue(preferences.edit().putString(Updater.REQUIRED, release.toString()).commit())
        }
        try {
            cache("v1.0.0", 1)
            assertNull(Updater.required(context))
            // Reflect a policy already verified by the updater, without querying a production feed.
            // v5.0.0 is the installed build in the v5 release workflow; verify
            // that the persistent gate remains enforced for the next major.
            cache("v6.0.0", 6100000)
            ActivityScenario.launch(MainActivity::class.java).use { activity ->
                assertGate()
                activity.onActivity { it.onBackPressedDispatcher.onBackPressed() }
                assertGate()
            }
            ActivityScenario.launch(MainActivity::class.java).use { assertGate() }
        } finally {
            preferences.edit().putString(Updater.REQUIRED, saved).commit()
        }
    }

    private fun assertGate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        val automation = instrumentation.uiAutomation
        assertTrue(automation.waitForIdle(300, 3000).let {
            containsText(automation.rootInActiveWindow, "Update required")
        })
        assertFalse(containsText(automation.rootInActiveWindow, "Later"))
        assertFalse(containsText(automation.rootInActiveWindow, "Home"))
    }

    private fun containsText(node: AccessibilityNodeInfo?, expected: String): Boolean {
        if (node == null) return false
        if (node.text?.toString() == expected) return true
        return (0 until node.childCount).any { containsText(node.getChild(it), expected) }
    }
}
