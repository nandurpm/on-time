package dev.ontime.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SwipePunchHandleTest {
    @Test fun translationUsesTheActualTrackTravelAndClamps() {
        val partial = advanceSwipeHandle(0f, 50f, 200f, rtl = false)
        assertEquals(.25f, partial, .0001f)
        assertFalse(punchSwipeComplete(partial))
        assertEquals(1f, advanceSwipeHandle(partial, 200f, 200f, rtl = false), 0f)
    }

    @Test fun reverseMovementBeforeReleaseCancelsActivation() {
        val crossed = advanceSwipeHandle(0f, 160f, 200f, rtl = false)
        assertTrue(punchSwipeComplete(crossed))
        val reversed = advanceSwipeHandle(crossed, -20f, 200f, rtl = false)
        assertFalse(punchSwipeComplete(reversed))
    }

    @Test fun mirroredTrackAndInvalidMotionAreSafe() {
        assertEquals(.5f, advanceSwipeHandle(0f, -100f, 200f, rtl = true), 0f)
        assertEquals(0f, advanceSwipeHandle(0f, 100f, 200f, rtl = true), 0f)
        assertEquals(.2f, advanceSwipeHandle(.2f, Float.NaN, 200f, rtl = false), 0f)
        assertEquals(.2f, advanceSwipeHandle(.2f, 100f, 0f, rtl = false), 0f)
    }
}
