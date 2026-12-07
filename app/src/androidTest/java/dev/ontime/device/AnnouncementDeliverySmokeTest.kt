package dev.ontime.device

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import dev.ontime.BuildConfig
import dev.ontime.R
import dev.ontime.ui.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/** Opt-in only. Use a disposable Google APIs emulator, not an employee device. */
@RunWith(AndroidJUnit4::class)
class AnnouncementDeliverySmokeTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    private val tokenFile = "fcm-smoke-token"

    private fun context(): Context {
        assumeTrue(InstrumentationRegistry.getArguments().getString("fcmSmoke") == "true")
        assertTrue("Test requires a debug app", BuildConfig.DEBUG)
        assertFalse("Test must not enroll in broadcasts", BuildConfig.FIREBASE_BROADCAST_ENABLED)
        assertTrue("Test needs a disposable Google emulator", Build.PRODUCT.contains("sdk_gphone"))
        assertTrue("Test needs Android 13+", Build.VERSION.SDK_INT >= 33)
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("Expected ON TIME Android", "dev.ontime", context.packageName)
        assertEquals("Expected the designated Firebase project", "on-time-bf87a",
            FirebaseApp.getInstance().options.projectId)
        return context
    }

    @Test fun prepareSingleDevice() {
        val ctx = context()
        val permission = Manifest.permission.POST_NOTIFICATIONS
        instrumentation.uiAutomation.grantRuntimePermission(ctx.packageName, permission)
        assertEquals(PackageManager.PERMISSION_GRANTED, ctx.checkSelfPermission(permission))
        ActivityScenario.launch(MainActivity::class.java).use {
            val mgr = ctx.getSystemService(NotificationManager::class.java)
            val channel = ctx.getString(R.string.announcements_channel_id)
            val stop = SystemClock.elapsedRealtime() + 10_000
            while (mgr.getNotificationChannel(channel) == null && SystemClock.elapsedRealtime() < stop)
                SystemClock.sleep(100)
            assertTrue("The app must register its announcement channel", mgr.getNotificationChannel(channel) != null)
            val token = Tasks.await(FirebaseMessaging.getInstance().token, 60, TimeUnit.SECONDS)
            assertTrue("Firebase must return a registration token", token.isNotBlank())
            // This file is never emitted as a test result, console log, or build artifact.
            ctx.openFileOutput(tokenFile, Context.MODE_PRIVATE).bufferedWriter().use { file -> file.write(token) }
        }
    }

    @Test fun verifyDeliveredNotification() {
        val ctx = context()
        val expected = requireNotNull(InstrumentationRegistry.getArguments().getString("fcmSmokeTitle"))
        require(expected.matches(Regex("ON TIME test [A-Za-z0-9-]{6,40}")))
        try {
            val mgr = ctx.getSystemService(NotificationManager::class.java)
            val stop = SystemClock.elapsedRealtime() + 300_000
            while (SystemClock.elapsedRealtime() < stop) {
                val entry = mgr.activeNotifications.firstOrNull {
                    it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == expected
                }
                if (entry != null) {
                    assertEquals(ctx.getString(R.string.announcements_channel_id), entry.notification.channelId)
                    return
                }
                SystemClock.sleep(200)
            }
            error("The unique title was not observed in ON TIME's Android notifications")
        } finally {
            ctx.deleteFile(tokenFile)
        }
    }
}
