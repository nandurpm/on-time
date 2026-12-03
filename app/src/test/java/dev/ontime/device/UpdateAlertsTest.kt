package dev.ontime.device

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
}
