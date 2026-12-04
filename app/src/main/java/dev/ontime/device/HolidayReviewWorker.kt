package dev.ontime.device

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.ontime.R
import dev.ontime.data.Store
import dev.ontime.data.needsHolidayReview
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

class HolidayReviewWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    @android.annotation.SuppressLint("MissingPermission")
    override suspend fun doWork(): Result {
        val context = applicationContext
        if (!Reminders.appNotificationsAllowed(context)) return Result.success()
        val store = Store.get(context)
        val settings = store.settings.first()
        val today = LocalDate.now(ZoneId.of(settings["timezone"] ?: "Asia/Kolkata"))
        if (today.monthValue < 10) return Result.success()
        val year = today.year + 1
        val prefs = DevicePrefs(context).prefs
        if (prefs.getInt("holiday_review_year", 0) == year || !needsHolidayReview(year, store.holidays.first())) {
            return Result.success()
        }
        val manager = context.getSystemService(NotificationManager::class.java) ?: return Result.success()
        manager.createNotificationChannel(NotificationChannel(channel, "Holiday calendar review", NotificationManager.IMPORTANCE_DEFAULT))
        if (Reminders.channelBlocked(manager, channel)) return Result.success()
        val open = context.packageManager.getLaunchIntentForPackage(context.packageName) ?: return Result.success()
        val pending = PendingIntent.getActivity(context, 31, open, PendingIntent.FLAG_IMMUTABLE)
        manager.notify(301, NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_ontime)
            .setContentTitle("Review your $year holiday calendar")
            .setContentText("Open Profile → Work calendar to import holidays or add company dates.")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build())
        prefs.edit().putInt("holiday_review_year", year).apply()
        return Result.success()
    }

    internal companion object {
        private const val channel = "holiday-calendar-review"

        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<HolidayReviewWorker>(7, TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("ontime-holiday-calendar-review",
                ExistingPeriodicWorkPolicy.KEEP, work)
        }
    }
}
