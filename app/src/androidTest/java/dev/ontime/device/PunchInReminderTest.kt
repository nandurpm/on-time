package dev.ontime.device

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.Build
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.ontime.data.LocalDb
import dev.ontime.data.Store
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import java.time.Clock
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

@RunWith(AndroidJUnit4::class)
class PunchInReminderTest {
    @Test fun morningAndUrgentNotificationsPostUntilPunchInIsSaved() = runBlocking {
        val base = ApplicationProvider.getApplicationContext<Context>()
        if (Build.VERSION.SDK_INT >= 33 &&
            base.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            InstrumentationRegistry.getInstrumentation().uiAutomation
                .grantRuntimePermission(base.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val context = object : ContextWrapper(base) {
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences =
                super.getSharedPreferences("reminder_test_$name", mode)
        }
        val prefs = DevicePrefs(context).prefs
        prefs.edit().clear().commit()
        val manager = requireNotNull(base.getSystemService(NotificationManager::class.java))
        val morning = Reminder.FIRST
        val urgent = Reminder.URGENT
        val zone = ZoneId.of("Asia/Kolkata")
        val date = LocalDate.parse("2026-12-07")
        fun clockAt(kind: Reminder): Clock =
            Clock.fixed(date.atTime(LocalTime.parse(kind.defaultTime)).atZone(zone).toInstant(), zone)
        fun intent(kind: Reminder) = Intent()
            .putExtra("kind", kind.name)
            .putExtra("date", date.toString())
            .putExtra("at", clockAt(kind).millis())

        val db = Room.inMemoryDatabaseBuilder(base, LocalDb::class.java).build()
        try {
            val store = Store(db, clockAt(morning))
            val ids = listOf(morning, urgent).map { 100 + it.ordinal }.toSet()
            try {
                for (kind in listOf(morning, urgent)) {
                    Reminders.deliver(context, intent(kind), store, clockAt(kind))
                }
                var posted = manager.activeNotifications.filter { it.id in ids }
                repeat(20) {
                    if (posted.size < ids.size) {
                        delay(50)
                        posted = manager.activeNotifications.filter { it.id in ids }
                    }
                }
                val byChannel = posted.associateBy { it.notification.channelId }
                assertEquals(setOf("reminders", "urgent"), byChannel.keys)
                assertEquals(NotificationManager.IMPORTANCE_HIGH, requireNotNull(manager.getNotificationChannel("urgent")).importance)
                assertNotNull(manager.getNotificationChannel("urgent")?.sound)
                assertNotNull(manager.getNotificationChannel("reminders")?.sound)
                assertEquals("Your shift starts soon. Remember to punch in.",
                    byChannel.getValue("urgent").notification.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString())

                store.punchIn()
                ids.forEach(manager::cancel)
                prefs.edit().remove("delivered_$morning").remove("delivered_$urgent").commit()
                for (kind in listOf(morning, urgent)) {
                    Reminders.deliver(context, intent(kind), store, clockAt(kind))
                }
                assertTrue(prefs.all.keys.none { it.startsWith("delivered_") })
            } finally {
                ids.forEach(manager::cancel)
                prefs.edit().clear().commit()
            }
        } finally {
            db.close()
        }
    }
}
