package dev.ontime.device

/** Android channel readiness, not a prediction that an alarm will be delivered. */
internal enum class V7ChannelState {
    NOT_CREATED,
    UNAVAILABLE,
    BLOCKED,
    QUIET,
    ALLOWED,
}

internal enum class V7ReminderDelivery(val label: String, val detail: String) {
    OFF("Off in ON TIME", "Turn on at least one reminder that uses this channel."),
    APP_BLOCKED("Notifications blocked", "Allow ON TIME notifications in Android first."),
    CHANNEL_BLOCKED("Blocked in Android", "Open this channel in Android and allow notifications."),
    QUIET("Silent in Android", "Notifications are allowed, but this channel may not play a sound."),
    PENDING("Not created yet", "The channel appears when ON TIME first needs to send a reminder."),
    UNKNOWN("Status unavailable", "Open Android notification settings to check this channel."),
    AVAILABLE("Allowed in Android", "Delivery still depends on the reminder conditions and Android settings."),
}

internal fun v7ReminderDelivery(
    enabled: Boolean,
    appNotificationsAllowed: Boolean,
    channel: V7ChannelState,
): V7ReminderDelivery = when {
    !enabled -> V7ReminderDelivery.OFF
    !appNotificationsAllowed -> V7ReminderDelivery.APP_BLOCKED
    else -> when (channel) {
        V7ChannelState.NOT_CREATED -> V7ReminderDelivery.PENDING
        V7ChannelState.UNAVAILABLE -> V7ReminderDelivery.UNKNOWN
        V7ChannelState.BLOCKED -> V7ReminderDelivery.CHANNEL_BLOCKED
        V7ChannelState.QUIET -> V7ReminderDelivery.QUIET
        V7ChannelState.ALLOWED -> V7ReminderDelivery.AVAILABLE
    }
}
