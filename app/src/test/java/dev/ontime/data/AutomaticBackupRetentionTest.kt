package dev.ontime.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AutomaticBackupRetentionTest {
    @Test fun keepsNewestFiveBackupFilesAndIgnoresUnrelatedDocuments() {
        val files = listOf(
            "notes.txt" to 900L,
            "ON-TIME-backup-2026-12-01T10-00-00Z.ontime" to 1L,
            "ON-TIME-backup-2026-12-02T10-00-00Z.ontime" to 2L,
            "ON-TIME-backup-2026-12-03T10-00-00Z.ontime" to 3L,
            "ON-TIME-backup-2026-12-04T10-00-00Z.ontime" to 4L,
            "ON-TIME-backup-2026-12-05T10-00-00Z.ontime" to 5L,
            "ON-TIME-backup-2026-12-06T10-00-00Z.ontime" to 6L,
            "ON-TIME-backup-broken.tmp" to 1000L,
        )

        assertEquals(
            setOf(
                "ON-TIME-backup-2026-12-02T10-00-00Z.ontime",
                "ON-TIME-backup-2026-12-03T10-00-00Z.ontime",
                "ON-TIME-backup-2026-12-04T10-00-00Z.ontime",
                "ON-TIME-backup-2026-12-05T10-00-00Z.ontime",
                "ON-TIME-backup-2026-12-06T10-00-00Z.ontime",
            ),
            retainedBackupNames(files),
        )
    }

    @Test fun zeroRetentionSelectsNoBackupFiles() {
        assertEquals(emptySet<String>(), retainedBackupNames(listOf("ON-TIME-backup-now.ontime" to 1L), 0))
    }
}
