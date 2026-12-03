package dev.ontime.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test fun primaryAndSecondaryCopyMeetAAContrast() {
        for (palette in listOf(LightPalette, DarkPalette)) {
            for (background in listOf(palette.paper, palette.surface, palette.skyline, palette.blueWash)) {
                assertContrast(palette.ink, background)
                assertContrast(palette.muted, background)
            }
        }
    }

    @Test fun attendanceBadgeTextMeetsAAContrastOnTintedBackgrounds() {
        for (palette in listOf(LightPalette, DarkPalette)) {
            for (base in listOf(palette.paper, palette.surface)) {
                for (accent in listOf(palette.blue, palette.green, palette.orange, palette.purple, palette.rose)) {
                    assertContrast(accent, accent.copy(alpha = .11f).compositeOver(base))
                }
            }
        }
    }

    private fun assertContrast(foreground: Color, background: Color) {
        val a = foreground.luminance()
        val b = background.luminance()
        val contrast = (maxOf(a, b) + .05f) / (minOf(a, b) + .05f)
        assertTrue("Expected 4.5:1; $foreground on $background was $contrast:1", contrast >= 4.5f)
    }
}
