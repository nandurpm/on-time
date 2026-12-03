package dev.ontime.device

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.ontime.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime


object Reminders {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    fun schedule(context: Context) {
        val app = context.applicationContext
        scope.launch { register(app) }
    }
    internal suspend fun register(context: Context, only: String? = null) = lock.withLock {
        val settings = Store.get(context).settings.first()
        val zone = ZoneId.of(settings["timezone"] ?: "Asia/Kolkata")
        val now = ZonedDateTime.now(zone)
        val prefs = DevicePrefs(context).prefs
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return@withLock
        for (kind in Reminder.values()) {
            if (only != null && kind.name != only) continue
            val base = when (kind) {
                Reminder.OUT -> settings["weekdayEnd"]
                Reminder.SAT -> settings["saturdayEnd"]
                else -> null
            } ?: kind.defaultTime
            val time = runCatching { LocalTime.parse(prefs.getString("time_$kind", base)) }.getOrElse { LocalTime.parse(base) }
            var next = now.toLocalDate().atTime(time).atZone(zone)
            if (!next.isAfter(now)) next = next.plusDays(1)
            val intent = Intent(context, ReminderReceiver::class.java)
                .putExtra("kind", kind.name).putExtra("date", next.toLocalDate().toString())
                .putExtra("at", next.toInstant().toEpochMilli())
            val pending = PendingIntent.getBroadcast(context, 500 + kind.ordinal, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            if (!prefs.getBoolean("enabled_$kind", kind.defaultEnabled)) {
                alarm.cancel(pending)
            } else {
                val at = next.toInstant().toEpochMilli()
                val exact = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()
                val scheduled = exact && runCatching { alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }.isSuccess
                if (!scheduled) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }
    }

    internal suspend fun deliver(context: Context, intent: Intent) {
        val kind = Reminder.values().find { it.name == intent.getStringExtra("kind") } ?: return
        val prefs = DevicePrefs(context).prefs
        if (!prefs.getBoolean("enabled_$kind", kind.defaultEnabled)) return
        val store = Store.get(context)
        val settings = store.settings.first()
        val now = ZonedDateTime.now(ZoneId.of(settings["timezone"] ?: "Asia/Kolkata"))
        val date = now.toLocalDate()
        if (date.toString() != intent.getStringExtra("date")) return
        val holiday = store.holidays.first().find { it.enabled && it.date == date.toString() }
        val workDays = (settings["workingDays"] ?: "1,2,3,4,5,6").split(",").map { it.trim() }
        val day = store.days.first().find { it.date == date.toString() }
        val starts = settings[if (date.dayOfWeek.value == 6) "saturdayStart" else "weekdayStart"] ?: "08:15"
        if (!shouldNotify(kind, date.dayOfWeek, date.dayOfWeek.value.toString() in workDays, holiday != null,
                now.toLocalTime(), LocalTime.parse(starts), day?.inAt != null, day?.outAt != null, day?.secondShift == true)) return
        val text = when (kind) {
            Reminder.HOLIDAY -> holiday?.let { it.greeting.ifBlank { "${it.name} நல்வாழ்த்துகள்!" } } ?: return
            Reminder.URGENT -> "Your shift starts soon. Remember to punch in."
            Reminder.FIRST -> "Remember to punch in for today's shift."
            else -> "Your shift has ended. Remember to punch out."
        }
        if (Build.VERSION.SDK_INT >= 33 && ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = if (kind == Reminder.URGENT) "urgent" else "reminders"
        manager.createNotificationChannel(NotificationChannel(channel, if (kind == Reminder.URGENT) "Urgent reminders" else "Attendance reminders",
            if (kind == Reminder.URGENT) NotificationManager.IMPORTANCE_HIGH else NotificationManager.IMPORTANCE_DEFAULT))
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return
        val pending = PendingIntent.getActivity(context, 10, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        manager.notify(100 + kind.ordinal, NotificationCompat.Builder(context, channel)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle("ON TIME")
            .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true).setContentIntent(pending).build())
    }
}

class ClockReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = goAsync()
        Reminders.scope.launch { try { Reminders.register(context) } finally { token.finish() } }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = goAsync()
        Reminders.scope.launch {
            try { Reminders.deliver(context, intent) }
            finally { try { Reminders.register(context, intent.getStringExtra("kind")) } finally { token.finish() } }
        }
    }
}
