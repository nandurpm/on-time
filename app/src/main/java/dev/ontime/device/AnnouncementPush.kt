package dev.ontime.device

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import com.google.firebase.FirebaseApp
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import dev.ontime.BuildConfig
import dev.ontime.R
import java.util.concurrent.atomic.AtomicBoolean

internal const val ANNOUNCEMENT_TOPIC = "ontime_announcements_v1"

internal object AnnouncementPush {
    private val subscribing = AtomicBoolean(false)

    fun register(context: Context) {
        val app = context.applicationContext
        if (!Reminders.appNotificationsAllowed(app) || FirebaseApp.getApps(app).isEmpty()) return
        ensureChannel(app)
        if (!subscribing.compareAndSet(false, true)) return
        runCatching {
            val messaging = FirebaseMessaging.getInstance()
            messaging.isAutoInitEnabled = true
            if (!BuildConfig.FIREBASE_BROADCAST_ENABLED) {
                // Keep a test device out of the live audience even after an upgrade.
                messaging.unsubscribeFromTopic(ANNOUNCEMENT_TOPIC).addOnCompleteListener {
                    if (!it.isSuccessful) subscribing.set(false)
                }
                return
            }
            messaging.subscribeToTopic(ANNOUNCEMENT_TOPIC).addOnCompleteListener {
                if (!it.isSuccessful) subscribing.set(false)
            }
        }.onFailure { subscribing.set(false) }
    }

    fun ensureChannel(context: Context) {
        val channel = NotificationChannel(
            context.getString(R.string.announcements_channel_id),
            context.getString(R.string.announcements_channel_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        )
        // Not the punch-warning channel. Never put personal attendance on the lock screen.
        channel.lockscreenVisibility = NotificationCompat.VISIBILITY_PRIVATE
        context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }
}

class AnnouncementPushService : FirebaseMessagingService() {
    override fun onMessageReceived(message: RemoteMessage) {
        if (!Reminders.appNotificationsAllowed(this)) return
        // Use data-only messages from the announcement topic for deadline-bound alerts.
        // Notification payloads are for a one-device console smoke test or untimed news.
        // Never execute commands, open external URLs, or accept mixed timed payloads.
        val notification = message.notification
        val body: String
        val title: String
        if (message.data.isNotEmpty()) {
            if (!BuildConfig.FIREBASE_BROADCAST_ENABLED || notification != null || message.from != "/topics/$ANNOUNCEMENT_TOPIC" ||
                !announcementIsCurrent(message.data["expires_at_epoch_ms"], System.currentTimeMillis())
            ) return
            body = message.data["body"]?.trim()?.takeIf(String::isNotEmpty)?.take(700) ?: return
            title = message.data["title"]?.trim()?.takeIf(String::isNotEmpty)?.take(100)
                ?: getString(R.string.announcements_channel_name)
        } else {
            body = notification?.body?.trim()?.takeIf(String::isNotEmpty)?.take(700) ?: return
            title = notification?.title?.trim()?.takeIf(String::isNotEmpty)?.take(100)
                ?: getString(R.string.announcements_channel_name)
        }
        val imageName = if (message.data.isNotEmpty()) message.data["image_name"]
            else announcementImageNameFromUrl(notification?.imageUrl?.toString())
        val picture = DailyNoticeSource.loadAnnouncementImage(imageName)
        if (message.data.isNotEmpty() &&
            !announcementIsCurrent(message.data["expires_at_epoch_ms"], System.currentTimeMillis())
        ) return
        if (!Reminders.appNotificationsAllowed(this)) return
        AnnouncementPush.ensureChannel(this)
        val launch = packageManager.getLaunchIntentForPackage(packageName)
        val pending = launch?.let {
            PendingIntent.getActivity(this, 420, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }
        val built = NotificationCompat.Builder(this, getString(R.string.announcements_channel_id))
            .setSmallIcon(R.drawable.ic_announcement)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(if (picture != null) NotificationCompat.BigPictureStyle().bigPicture(picture).setSummaryText(body)
                else NotificationCompat.BigTextStyle().bigText(body))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setAutoCancel(true)
            .apply { if (pending != null) setContentIntent(pending) }
            .build()
        getSystemService(NotificationManager::class.java)?.notify(message.messageId?.hashCode() ?: body.hashCode(), built)
    }
}
