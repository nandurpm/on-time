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
import android.media.AudioAttributes
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import dev.ontime.data.Store
import dev.ontime.domain.holidaySwaps
import dev.ontime.domain.withDatedSchedule
import java.time.LocalDate
import android.content.SharedPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime


object Reminders {
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    fun schedule(context: Context) {
        val app = context.applicationContext
        scope.launch { register(app) }
    }
    internal fun backupPreferences(context: Context): Map<String, String> {
        val values = DevicePrefs(context).prefs.all
        return buildMap {
            for (kind in Reminder.entries) {
                (values["enabled_$kind"] as? Boolean)?.let { put("enabled_$kind", it.toString()) }
                (values["time_$kind"] as? String)?.let { put("time_$kind", it) }
            }
        }
    }

    internal fun restorePreferences(context: Context, values: Map<String, String>?) {
        if (values == null) return // Older backups have no device preferences.
        val editor = DevicePrefs(context).prefs.edit()
        for (kind in Reminder.entries) {
            val toggle = "enabled_$kind"
            editor.remove(toggle)
            values[toggle]?.toBooleanStrictOrNull()?.let { editor.putBoolean(toggle, it) }
            val time = "time_$kind"
            editor.remove(time)
            values[time]?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
                ?.let { editor.putString(time, it.toString()) }
        }
        editor.apply()
    }

    private fun reminderTimeOn(kind: Reminder, date: LocalDate, settings: Map<String, String>,
                               prefs: SharedPreferences): java.time.LocalTime? {
        val usePlanEnd = kind in setOf(Reminder.OUT, Reminder.SAT) &&
            settings.holidaySwaps().any { it.isWorkingOverride(date) }
        val custom = if (usePlanEnd) null else prefs.getString("time_$kind", null)
        return effectiveReminderTime(kind, settings.withDatedSchedule(date), custom)
    }

    internal suspend fun register(context: Context, only: String? = null) = lock.withLock {
        val store = Store.get(context)
        val settings = store.settings.first()
        val zone = ZoneId.of(settings["timezone"] ?: "Asia/Kolkata")
        val now = ZonedDateTime.now(zone)
        val date = now.toLocalDate()
        val prefs = DevicePrefs(context).prefs
        val todayKey = date.toString()
        val todayRecord = store.day(date)
        val openDay = todayRecord?.takeIf { it.inAt != null && it.outAt == null }
            ?: store.recentOpenDay(now.toInstant())
        val canCatchUpToday = only == null && date.dayOfWeek.value in workingDays(settings.withDatedSchedule(date)) &&
            todayRecord?.inAt == null && todayRecord?.outAt == null &&
            store.holidays.first().none { it.date == todayKey && it.enabled }
        val alarm = context.getSystemService(AlarmManager::class.java) ?: return@withLock
        for (kind in Reminder.values()) {
            if (only != null && kind.name != only) continue
            val time = reminderTimeOn(kind, date, settings, prefs)
            val enabled = prefs.getBoolean("enabled_$kind", kind.defaultEnabled)
            val intent = Intent(context, ReminderReceiver::class.java)
                .putExtra("kind", kind.name)
            val departureTarget = savedDepartureTarget(kind, openDay, settings, prefs.getString("time_$kind", null))
            val workDate = openDay?.date?.takeIf { departureTarget != null } ?: todayKey
            val alreadyDelivered = prefs.getString("delivered_$kind", null) == workDate
            val lunchTarget = if (kind == Reminder.LUNCH && !alreadyDelivered)
                lunchReminderInstant(date, zone, todayRecord?.inAt, now.toInstant()) else null
            val elapsedOneOff = only != null &&
                (lunchTarget ?: departureTarget.takeIf { kind == Reminder.SECOND })?.let { it <= now.toInstant() } == true
            if (!enabled || elapsedOneOff || (kind == Reminder.LUNCH && lunchTarget == null) || (time == null && departureTarget == null) ||
                (kind == Reminder.SECOND && (alreadyDelivered ||
                    departureTarget?.isBefore(now.toInstant().minusSeconds(3600)) == true))) {
                PendingIntent.getBroadcast(context, 500 + kind.ordinal, intent,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)?.let(alarm::cancel)
                continue
            }
            val today = (departureTarget ?: lunchTarget)?.atZone(zone) ?: date.atTime(requireNotNull(time)).atZone(zone)
            val start = shiftStart(settings.withDatedSchedule(date), date.dayOfWeek)
            val handled = alreadyDelivered
            val canCatchUp = canCatchUpToday && kind.isMorning && !handled &&
                (now.toLocalTime() < start || lateMorningReminder(now.toLocalTime(), start))
            val next = if (kind == Reminder.SECOND || kind == Reminder.LUNCH ||
                !handled && (today.isAfter(now) || canCatchUp)) today else {
                val tomorrow = date.plusDays(1)
                tomorrow.atTime(reminderTimeOn(kind, tomorrow, settings, prefs) ?: requireNotNull(time)).atZone(zone)
            }
            val nominal = next.toInstant().toEpochMilli()
            val savedWorkDate = workDate.takeIf { departureTarget != null && next == today }
            intent.putExtra("date", savedWorkDate ?: next.toLocalDate().toString()).putExtra("at", nominal)
            val pending = PendingIntent.getBroadcast(context, 500 + kind.ordinal, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val at = maxOf(nominal, now.toInstant().toEpochMilli() + 1_000L)
            val exact = Build.VERSION.SDK_INT < 31 || alarm.canScheduleExactAlarms()
            val scheduled = exact && runCatching {
                alarm.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }.isSuccess
            if (!scheduled) alarm.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
        }
    }

    internal suspend fun deliver(
        context: Context,
        intent: Intent,
        store: Store? = null,
        clock: Clock = Clock.systemUTC(),
    ) = lock.withLock {
        val records = store ?: Store.get(context)
        val kind = Reminder.values().find { it.name == intent.getStringExtra("kind") } ?: return@withLock
        val prefs = DevicePrefs(context).prefs
        if (!prefs.getBoolean("enabled_$kind", kind.defaultEnabled)) return@withLock
        val settings = records.settings.first()
        val requestedDate = intent.getStringExtra("date")?.let(LocalDate::parse) ?: return@withLock
        val day = records.day(requestedDate)
        val savedTarget = savedDepartureTarget(kind, day, settings, prefs.getString("time_$kind", null))
        val zone = ZoneId.of(day?.zone?.takeIf { savedTarget != null } ?: settings["timezone"] ?: "Asia/Kolkata")
        val now = clock.instant().atZone(zone)
        val date = now.toLocalDate()
        val today = requestedDate.toString()
        if ((savedTarget == null && date != requestedDate) ||
            prefs.getString("delivered_$kind", null) == today) return@withLock
        val nominal = intent.getLongExtra("at", Long.MIN_VALUE)
        if (nominal == Long.MIN_VALUE || nominal > now.toInstant().toEpochMilli()) return@withLock
        val target = savedTarget ?: when (kind) {
            Reminder.SECOND -> null
            Reminder.LUNCH -> lunchReminderInstant(date, zone, day?.inAt, now.toInstant())
            else -> reminderTimeOn(kind, date, settings, prefs)
                ?.let { date.atTime(it).atZone(zone).toInstant() }
        }
        if (target == null || target.toEpochMilli() != nominal) return@withLock
        if (savedTarget != null && now.toInstant().isAfter(target.plusSeconds(3600))) return@withLock
        val scheduled = target.atZone(zone).toLocalTime()
        val holiday = records.holidays.first().find { it.enabled && it.date == today }
        val starts = shiftStart(settings.withDatedSchedule(date), date.dayOfWeek)
        val time = now.toLocalTime()
        if (savedTarget == null && !shouldNotify(kind, date.dayOfWeek, date.dayOfWeek.value in workingDays(settings.withDatedSchedule(date)), holiday != null,
                time, starts, day?.inAt != null, day?.outAt != null, day?.secondShift == true,
                scheduled)) return@withLock
        val late = kind.isMorning && lateMorningReminder(time, starts)
        if (late && prefs.getString("delivered_late_morning", null) == today) return@withLock
        val lunch = if (kind == Reminder.LUNCH) lunchCopy(date) else null
        val text = lunch?.body ?: when {
            kind == Reminder.HOLIDAY -> holiday?.let { it.greeting.ifBlank { "${it.name} நல்வாழ்த்துகள்!" } } ?: return@withLock
            late -> "Your shift has already started. Punch in if you haven’t yet."
            kind == Reminder.URGENT -> "Your shift starts soon. Remember to punch in."
            kind == Reminder.FIRST -> "Remember to punch in for today's shift."
            kind == Reminder.SECOND -> "Your second shift is complete. Remember to punch out."
            else -> "Your shift has ended. Remember to punch out."
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return@withLock
        ensureChannels(manager)
        val channel = channelFor(kind)
        if (!appNotificationsAllowed(context) || channelBlocked(manager, channel)) return@withLock
        val open = Intent(context, dev.ontime.ui.MainActivity::class.java)
            .setAction(PunchTile.OPEN_PUNCH)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 10, open, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val sent = runCatching {
            manager.notify(if (late) 199 else 100 + kind.ordinal, NotificationCompat.Builder(context, channel)
                .setSmallIcon(android.R.drawable.ic_lock_idle_alarm).setContentTitle(lunch?.title ?: "ON TIME")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setAutoCancel(true).setContentIntent(pending).build())
        }.isSuccess
        if (sent) {
            val edited = prefs.edit().putString("delivered_$kind", today)
            if (late) edited.putString("delivered_late_morning", today)
            edited.commit()
        }
    }

    internal fun appNotificationsAllowed(context: Context): Boolean =
        (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) &&
            NotificationManagerCompat.from(context).areNotificationsEnabled()

    internal fun channelFor(kind: Reminder): String = when (kind) {
        Reminder.URGENT -> "urgent"
        Reminder.LUNCH -> "lunch"
        else -> "reminders"
    }

    internal fun channelBlocked(manager: NotificationManager, channel: String): Boolean =
        manager.getNotificationChannel(channel)?.importance == NotificationManager.IMPORTANCE_NONE

    private fun ensureChannels(manager: NotificationManager) {
        for ((id, title, importance) in listOf(
            Triple("urgent", "Urgent reminders", NotificationManager.IMPORTANCE_HIGH),
            Triple("reminders", "Attendance reminders", NotificationManager.IMPORTANCE_DEFAULT),
            Triple("lunch", "Lunch reminder", NotificationManager.IMPORTANCE_DEFAULT),
        )) {
            val channel = NotificationChannel(id, title, importance)
            channel.setSound(
                Settings.System.DEFAULT_NOTIFICATION_URI,
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build(),
            )
            manager.createNotificationChannel(channel)
        }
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
