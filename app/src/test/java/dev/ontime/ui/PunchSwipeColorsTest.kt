package dev.ontime.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class PunchSwipeColorsTest {
    @Test fun actionsKeepTheirMeaningAndContrastInBothThemes() {
        for (dark in listOf(false, true)) {
            val arrival = punchSwipeColors(PunchSwipeKind.IN, dark)
            val departure = punchSwipeColors(PunchSwipeKind.OUT, dark)
            for (handle in listOf(arrival.handle, arrival.readyHandle)) {
                assertTrue(handle.green > handle.red && handle.green > handle.blue)
            }
            for (handle in listOf(departure.handle, departure.readyHandle)) {
                assertTrue(handle.red > handle.green && handle.red > handle.blue)
            }
            for (palette in listOf(arrival, departure)) {
                assertTrue(contrast(palette.handle, palette.track) >= 3f)
                assertTrue(contrast(palette.onHandle, palette.handle) >= 4.5f)
                assertTrue(contrast(palette.onHandle, palette.readyHandle) >= 4.5f)
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val l1 = a.luminance()
        val l2 = b.luminance()
        return (maxOf(l1, l2) + .05f) / (minOf(l1, l2) + .05f)
    }
}
