package dev.ontime.device

import java.time.Instant
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class DailyNoticeTest {
    @Test fun dayResetsAtMidnightInIndia() {
        assertEquals(LocalDate.of(2026, 12, 4), noticeDate(Instant.parse("2026-12-04T18:29:59Z")))
        assertEquals(LocalDate.of(2026, 12, 5), noticeDate(Instant.parse("2026-12-04T18:30:00Z")))
    }

    @Test fun selectsOnlySupportedImagesStillPresentOnMain() {
        val current = setOf("notice/Welcome.JPG", "notice/another.webp", "notice/file.svg", "notice/nested/img.png")
        val changes = listOf(
            NoticeChange("notice/deleted.png", "added"),
            NoticeChange("notice/file.svg", "added"),
            NoticeChange("notice/nested/img.png", "added"),
            NoticeChange("notice/another.webp", "removed"),
            NoticeChange("notice/Welcome.JPG", "renamed")
        )
        assertEquals("notice/Welcome.JPG", pickNotice(current, changes))
        assertNull(pickNotice(emptySet(), changes))
        assertFalse(supportedNotice("notice/.hidden.png"))
        assertFalse(supportedNotice("notice/../secret.png"))
    }

    @Test fun simultaneousUploadsHaveStableOrdering() {
        val files = setOf("notice/b.png", "notice/a.png")
        assertEquals("notice/a.png", pickNotice(files, files.map { NoticeChange(it, "added") }))
    }
}
