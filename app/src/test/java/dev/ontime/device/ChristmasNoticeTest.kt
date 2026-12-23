package dev.ontime.device

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class ChristmasNoticeTest {
    @Test fun usesIndiaTimeAndOnlyChristmasDay() {
        assertFalse(christmasNoticeActive(Instant.parse("2026-12-25T02:29:59.999Z")))
        assertTrue(christmasNoticeActive(Instant.parse("2026-12-25T02:30:00Z")))
        assertTrue(christmasNoticeActive(Instant.parse("2026-12-25T18:29:59.999Z")))
        assertFalse(christmasNoticeActive(Instant.parse("2026-12-25T18:30:00Z")))
        assertFalse(christmasNoticeActive(Instant.parse("2027-12-25T02:30:00Z")))
    }

    @Test fun imageOnlyResolvesAFlatSafePublicRepoFilename() {
        assertEquals("https://raw.githubusercontent.com/nandurpm/on-time/main/announcements/christmas-2026.webp",
            announcementImageAddress("christmas-2026.webp"))
        assertEquals("christmas-2026.webp", announcementImageNameFromUrl(announcementImageAddress("christmas-2026.webp")))
        assertEquals("christmas-2026.webp", announcementImageNameFromUrl(
            "https://raw.githubusercontent.com/nandurpm/on-time/4386bd2e839bd6c15fb80a513aead526d3d0e9e724c0c40ce375f3e11cae38da/announcements/christmas-2026.webp"))
        assertNull(announcementImageNameFromUrl("https://raw.githubusercontent.com/nandurpm/on-time/main/notice/christmas-2026.webp"))
        assertNull(announcementImageNameFromUrl("https://raw.githubusercontent.com.evil.invalid/nandurpm/on-time/main/announcements/christmas-2026.webp"))
        assertNull(announcementImageNameFromUrl("https://raw.githubusercontent.com/nandurpm/on-time/main/announcements/christmas-2026.webp?x=1"))
        listOf(null, "", "https://example.org/a.webp", "../a.webp", "folder/a.png", "a%2F.png", "a.png?x=1",
            "a.png#x", "a.svg", "a.gif", ".a.png", "a\\b.webp", "a\nb.webp").forEach {
            assertNull(announcementImageAddress(it))
        }
    }
}
