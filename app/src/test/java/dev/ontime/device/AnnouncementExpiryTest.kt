package dev.ontime.device

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AnnouncementExpiryTest {
    @Test fun deadlineIsExclusive() {
        assertTrue(announcementIsCurrent("1796626800000", 1796626799999))
        assertFalse(announcementIsCurrent("1796626800000", 1796626800000))
        assertFalse(announcementIsCurrent("1796626800000", 1796626800001))
    }

    @Test fun malformedValuesDoNotDisplay() {
        for (value in listOf(null, "", "Now", "999999999999999999999")) {
            assertFalse(announcementIsCurrent(value, 1796626799999))
        }
    }
}
