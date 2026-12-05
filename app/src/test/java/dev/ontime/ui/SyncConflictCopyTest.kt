package dev.ontime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncConflictCopyTest {
    @Test fun missingDoesNotOfferToRestoreAnAbsentCloudCopy() {
        val copy = syncConflictCopy("missing")
        assertEquals("Archive local edit", copy.confirmAction)
        assertTrue(copy.confirmation.contains("removes the unresolved local record"))
    }

    @Test fun cloudRemovalExplicitlyNamesTheLocalEffect() {
        val copy = syncConflictCopy("day_void")
        assertEquals("Apply cloud removal", copy.confirmAction)
        assertTrue(copy.confirmation.contains("removes this day's local attendance"))
    }

    @Test fun ordinaryConflictStillOffersCloudCopyWithoutDescribingARemoval() {
        val copy = syncConflictCopy("day")
        assertEquals("Apply cloud copy", copy.confirmAction)
        assertTrue(copy.confirmation.contains("replaces the local record"))
    }
}
