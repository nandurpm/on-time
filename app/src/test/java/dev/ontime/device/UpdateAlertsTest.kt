package dev.ontime.device

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateAlertsTest {
    @Test fun firstReleaseOrNewTagCanAlert() {
        assertTrue(shouldAlertForUpdate("v0.1.6", null))
        assertTrue(shouldAlertForUpdate("v0.1.6", "v0.1.5"))
    }

    @Test fun sameTagDoesNotAlertAgain() {
        assertFalse(shouldAlertForUpdate("v0.1.6", "v0.1.6"))
    }

    @Test fun notificationTapSurvivesAnOfflineCheckWithoutAKnownRelease() {
        val pending = handledUpdateRequest(1, 2, checkSucceeded = false, knownRelease = false)
        assertEquals(1, pending)
        assertEquals(2, handledUpdateRequest(pending, 2, checkSucceeded = true, knownRelease = true))
    }

    @Test fun tapIsHandledWhenCheckFindsNoUpdateOrCanOpenAKnownRelease() {
        assertEquals(2, handledUpdateRequest(1, 2, checkSucceeded = true, knownRelease = false))
        assertEquals(2, handledUpdateRequest(1, 2, checkSucceeded = false, knownRelease = true))
        assertEquals(2, handledUpdateRequest(2, 1, checkSucceeded = true, knownRelease = true))
    }
}
