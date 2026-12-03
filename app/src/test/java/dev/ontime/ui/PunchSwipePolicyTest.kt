package dev.ontime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PunchSwipePolicyTest {
    @Test fun partialAndReversedGesturesDoNotPunch() {
        val partial = advancePunchSwipe(0f, 45f, 200, rtl = false)
        assertFalse(punchSwipeComplete(partial))
        val ahead = advancePunchSwipe(0f, 125f, 200, rtl = false)
        assertTrue(punchSwipeComplete(ahead))
        assertFalse(punchSwipeComplete(advancePunchSwipe(ahead, -25f, 200, rtl = false)))
    }

    @Test fun directionAndInvalidLayoutAreHandled() {
        assertTrue(punchSwipeComplete(advancePunchSwipe(0f, -125f, 200, rtl = true)))
        assertEquals(0f, advancePunchSwipe(0f, 125f, 200, rtl = true), .001f)
        assertEquals(0f, advancePunchSwipe(0f, 125f, 0, rtl = false), .001f)
    }
}
