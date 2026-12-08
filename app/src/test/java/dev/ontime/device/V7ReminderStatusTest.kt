package dev.ontime.device

import org.junit.Assert.assertEquals
import org.junit.Test

class V7ReminderStatusTest {
    @Test
    fun disabledLocalRemindersRemainOffEvenWhenAndroidAllowsChannel() {
        assertEquals(V7ReminderDelivery.OFF, v7ReminderDelivery(false, true, V7ChannelState.ALLOWED))
    }

    @Test
    fun disabledLocalRemindersStayOffWhenAndroidBlocksEverything() {
        assertEquals(V7ReminderDelivery.OFF, v7ReminderDelivery(false, false, V7ChannelState.BLOCKED))
    }

    @Test
    fun appBlockTakesPriorityOverIndividualChannelState() {
        V7ChannelState.values().forEach { channel ->
            assertEquals(V7ReminderDelivery.APP_BLOCKED, v7ReminderDelivery(true, false, channel))
        }
    }

    @Test
    fun channelThatHasNotBeenCreatedIsNeverReportedAsAllowed() {
        assertEquals(V7ReminderDelivery.PENDING, v7ReminderDelivery(true, true, V7ChannelState.NOT_CREATED))
        assertEquals(V7ReminderDelivery.UNKNOWN, v7ReminderDelivery(true, true, V7ChannelState.UNAVAILABLE))
    }

    @Test
    fun blockedQuietAndAvailableChannelsStayDistinct() {
        assertEquals(V7ReminderDelivery.CHANNEL_BLOCKED, v7ReminderDelivery(true, true, V7ChannelState.BLOCKED))
        assertEquals(V7ReminderDelivery.QUIET, v7ReminderDelivery(true, true, V7ChannelState.QUIET))
        assertEquals(V7ReminderDelivery.AVAILABLE, v7ReminderDelivery(true, true, V7ChannelState.ALLOWED))
    }
}
