package dev.ontime.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutomaticBackupSchedulingTest {
    private val shared = "content://documents/tree/shared"
    private val other = "content://documents/tree/other"
    private val legacy = "on-time.db"
    private val guest = "on-time-guest.db"
    private val account = "on-time-account-3cda3cd9-da8f-45be-9072-d8d903ad0a57.db"

    @Test fun keepsGrantWhenAnotherLedgerStillUsesFolder() {
        val ledgers = listOf(legacy, guest, account)
        val folders = mapOf(legacy to shared, guest to other, account to shared)
        assertFalse(canReleaseBackupFolder(shared, legacy, ledgers, folders::get))
        assertFalse(canReleaseBackupFolder(shared, account, ledgers, folders::get))
    }

    @Test fun releasesGrantOnlyAfterLastReferenceAndIgnoresOtherDatabaseFiles() {
        val unrelated = "workmanager.db"
        val ledgers = listOf(legacy, guest, account, "$account-wal", unrelated)
        val folders = mapOf(
            legacy to shared, guest to other, "$account-wal" to shared, unrelated to shared,
        )
        assertTrue(canReleaseBackupFolder(shared, legacy, ledgers, folders::get))
        assertTrue(canReleaseBackupFolder(shared, legacy, ledgers, mapOf(legacy to other)::get))
        assertFalse(canReleaseBackupFolder(shared, legacy, ledgers, mapOf(guest to shared)::get))
    }

    @Test fun periodicBackupSkipsOnlyAfterRecentSuccessfulBackup() {
        val now = 1_000_000L
        assertTrue(backupAlreadySatisfied(now - 300_000L, now, isPeriodic = true, requestedAt = 0L))
        assertFalse(backupAlreadySatisfied(now - 300_001L, now, isPeriodic = true, requestedAt = 0L))
        assertFalse(backupAlreadySatisfied(0L, now, isPeriodic = true, requestedAt = 0L))
        assertFalse(backupAlreadySatisfied(now + 1L, now, isPeriodic = true, requestedAt = 0L))
    }

    @Test fun unchangedLegacySelectionStillRunsBackupActions() {
        val legacySelection = BackupSelection(shared, null)
        assertEquals("saved", ifCurrentBackupSelection(BackupSelection(shared, null), legacySelection) { "saved" })
    }

    @Test fun sameFolderReselectionCannotCreateMarkOrPruneUsingOldPassphrase() {
        val old = BackupSelection(shared, "initial-generation")
        val reselected = BackupSelection(shared, "replacement-generation")
        val actions = mutableListOf<String>()
        for (step in listOf("create", "success", "prune", "error")) {
            assertNull(ifCurrentBackupSelection(reselected, old) { actions.add(step) })
        }
        assertTrue(actions.isEmpty())
        assertEquals("saved", ifCurrentBackupSelection(reselected, reselected) { "saved" })
    }

    @Test fun legacyWorkBecomesStaleAfterReselectionAndStoppedWorkStaysStale() {
        val old = BackupSelection(shared, null)
        val updated = BackupSelection(shared, "first-generation")
        assertNull(ifCurrentBackupSelection(updated, old) { "unexpected" })
        assertNull(ifCurrentBackupSelection(null, updated) { "unexpected" })
        assertNull(ifCurrentBackupSelection(BackupSelection(other, updated.generation), updated) { "unexpected" })
    }

    @Test fun manualBackupSkipsOnlyIfARequestIsAlreadySatisfied() {
        assertTrue(backupAlreadySatisfied(2_001L, 2_100L, isPeriodic = false, requestedAt = 2_000L))
        assertFalse(backupAlreadySatisfied(2_000L, 2_100L, isPeriodic = false, requestedAt = 2_000L))
        assertFalse(backupAlreadySatisfied(1_999L, 2_100L, isPeriodic = false, requestedAt = 2_000L))
        assertFalse(backupAlreadySatisfied(2_001L, 2_100L, isPeriodic = false, requestedAt = 0L))
    }
}
