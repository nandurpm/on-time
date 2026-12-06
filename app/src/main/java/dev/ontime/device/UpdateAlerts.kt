package dev.ontime.device

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.ontime.ui.MainActivity
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException

internal fun shouldAlertForUpdate(tag: String, previous: String?): Boolean = tag != previous

// Keep a notification tap pending after an offline check with no known release.
internal fun handledUpdateRequest(
    handled: Int, requested: Int, checkSucceeded: Boolean, knownRelease: Boolean,
): Int = if (requested > handled && (checkSucceeded || knownRelease)) requested else handled

internal object UpdateAlerts {
    const val OPEN_UPDATE = "dev.ontime.action.OPEN_UPDATE"
    const val POPUP_DISMISSED_TAG = "popup_dismissed_tag"
    private const val NOTIFIED_TAG = "notified_tag"
    private const val CHANNEL = "app_updates"
    private const val NOTIFICATION = 601
    private const val WORK = "check_for_signed_app_update"

    fun preferences(context: Context) = context.getSharedPreferences("update_alerts", Context.MODE_PRIVATE)

    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<UpdateCheckWorker>(6, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.KEEP, request,
        )
    }

    @Synchronized
    fun publish(context: Context, tag: String) {
        val prefs = preferences(context)
        if (!shouldAlertForUpdate(tag, prefs.getString(NOTIFIED_TAG, null))) return
        if (!Reminders.appNotificationsAllowed(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "App updates", NotificationManager.IMPORTANCE_DEFAULT))
        if (manager.getNotificationChannel(CHANNEL)?.importance == NotificationManager.IMPORTANCE_NONE) return
        val open = PendingIntent.getActivity(
            context, NOTIFICATION,
            Intent(context, MainActivity::class.java).setAction(OPEN_UPDATE)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("ON TIME update available")
            .setContentText("Version ${tag.removePrefix("v")} is ready. Tap to open ON TIME.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            manager.notify(NOTIFICATION, notification)
            prefs.edit().putString(NOTIFIED_TAG, tag).apply()
        } catch (_: SecurityException) {
            // Permission can be revoked between checking and posting. Try on the next check.
        }
    }
}

class UpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        Updater.check(applicationContext)?.let { UpdateAlerts.publish(applicationContext, it.tag) }
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        if (runAttemptCount < 2) Result.retry() else Result.success()
    }
}
