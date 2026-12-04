package dev.ontime.data

import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AutomaticBackupRetentionTest {
    private fun file(id: String, name: String, modified: Long? = null) =
        BackupDocument(documentId = id, name = name, lastModified = modified)

    @Test fun keepsNewestFiveBackupDocumentsAndIgnoresUnrelatedDocuments() {
        val files = listOf(
            file("notes", "notes.txt", 900L),
            file("doc-1", "ON-TIME-backup-2026-12-01T10-00-00Z.ontime", 1L),
            file("doc-2", "ON-TIME-backup-2026-12-02T10-00-00Z.ontime", 2L),
            file("doc-3", "ON-TIME-backup-2026-12-03T10-00-00Z.ontime", 3L),
            file("doc-4", "ON-TIME-backup-2026-12-04T10-00-00Z.ontime", 4L),
            file("doc-5", "ON-TIME-backup-2026-12-05T10-00-00Z.ontime", 5L),
            file("doc-6", "ON-TIME-backup-2026-12-06T10-00-00Z.ontime", 6L),
            file("broken", "ON-TIME-backup-broken.tmp", 1000L),
        )

        assertEquals(setOf("doc-2", "doc-3", "doc-4", "doc-5", "doc-6"),
            retainedBackupDocumentIds(files))
    }

    @Test fun duplicateDisplayNamesRemainDistinctByDocumentId() {
        val name = "ON-TIME-backup-2026-12-05T10-00-00Z.ontime"
        val files = listOf(file("provider-id-old", name, 10L), file("provider-id-new", name, 20L))

        assertEquals(setOf("provider-id-new"), retainedBackupDocumentIds(files, keep = 1))
        val deleted = mutableListOf<String>()
        assertEquals(1, deleteOldBackupDocuments(files, keep = 1) { id -> deleted.add(id); true })
        assertEquals(listOf("provider-id-old"), deleted)
    }

    @Test fun missingModificationTimesFallBackToGeneratedTimestamp() {
        val files = listOf(
            file("old", "ON-TIME-backup-2026-12-04T10-00-00Z.ontime"),
            file("new", "ON-TIME-backup-2026-12-05T10-00-00Z.ontime"),
        )

        assertEquals(setOf("new"), retainedBackupDocumentIds(files, keep = 1))
    }

    @Test fun cleanupRejectsFalseOrThrowingDeletesAfterTryingEveryExpiredDocument() {
        val files = listOf(
            file("keep", "ON-TIME-backup-2026-12-06T10-00-00Z.ontime", 6L),
            file("false-delete", "ON-TIME-backup-2026-12-05T10-00-00Z.ontime", 5L),
            file("throw-delete", "ON-TIME-backup-2026-12-04T10-00-00Z.ontime", 4L),
        )
        val attempted = mutableListOf<String>()

        assertThrows(IOException::class.java) {
            deleteOldBackupDocuments(files, keep = 1) { id ->
                attempted.add(id)
                if (id == "false-delete") false else throw SecurityException("Provider denied deletion")
            }
        }
        assertEquals(setOf("false-delete", "throw-delete"), attempted.toSet())
    }

    @Test fun zeroRetentionSelectsNoBackupDocuments() {
        assertEquals(emptySet<String>(), retainedBackupDocumentIds(
            listOf(file("one", "ON-TIME-backup-2026-12-05T10-00-00Z.ontime", 1L)), keep = 0))
    }
}
