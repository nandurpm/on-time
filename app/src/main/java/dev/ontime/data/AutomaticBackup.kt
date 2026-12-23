package dev.ontime.data

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dev.ontime.cloud.Vault
import java.io.IOException
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class AutomaticBackupStatus(
    val lastAttempt: Long? = null,
    val lastSuccess: Long? = null,
    val error: String? = null,
)

internal data class BackupDocument(val documentId: String, val name: String, val lastModified: Long?)

private val automaticBackupName = Regex(
    "^ON-TIME-backup-\\d{4}-\\d{2}-\\d{2}T\\d{2}-\\d{2}-\\d{2}(?:\\.\\d{1,9})?Z\\.ontime$",
)

private fun backupTimestamp(name: String): Long? {
    if (!automaticBackupName.matches(name)) return null
    val timestamp = name.removePrefix("ON-TIME-backup-").removeSuffix(".ontime")
    val timeStart = timestamp.indexOf('T')
    if (timeStart < 0) return null
    val isoTimestamp = timestamp.substring(0, timeStart + 1) +
        timestamp.substring(timeStart + 1).replace('-', ':')
    return runCatching { Instant.parse(isoTimestamp).toEpochMilli() }.getOrNull()
}

private fun BackupDocument.sortTimestamp(): Long =
    lastModified?.takeIf { it > 0 } ?: backupTimestamp(name) ?: Long.MIN_VALUE

internal fun retainedBackupDocumentIds(files: Iterable<BackupDocument>, keep: Int = 5): Set<String> =
    files.filter { automaticBackupName.matches(it.name) }
        .sortedWith(compareByDescending<BackupDocument> { it.sortTimestamp() }
            .thenByDescending { it.name }.thenByDescending { it.documentId })
        .take(keep.coerceAtLeast(0)).map { it.documentId }.toSet()

/** Attempts every stale-file deletion and reports a cleanup failure instead of silently losing it. */
internal fun deleteOldBackupDocuments(
    files: Iterable<BackupDocument>,
    keep: Int = 5,
    deleteDocument: (String) -> Boolean,
): Int {
    val documents = files.filter { automaticBackupName.matches(it.name) }.toList()
    val retained = retainedBackupDocumentIds(documents, keep)
    val expired = documents.filter { it.documentId !in retained }
    var failures = 0
    for (document in expired) {
        try {
            if (!deleteDocument(document.documentId)) failures++
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failures++
        }
    }
    if (failures > 0) throw IOException("Could not remove $failures older backup file(s).")
    return expired.size
}

private val accountBackupLedgerName = Regex("^on-time-account-[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.db$")

internal fun canReleaseBackupFolder(
    folder: String,
    currentLedger: String,
    databaseNames: Iterable<String>,
    configuredFolder: (String) -> String?,
): Boolean = databaseNames.none { name ->
    name != currentLedger &&
        (name == "on-time.db" || name == "on-time-guest.db" || accountBackupLedgerName.matches(name)) &&
        configuredFolder(name) == folder
}

internal fun backupAlreadySatisfied(
    lastSuccess: Long,
    now: Long,
    isPeriodic: Boolean,
    requestedAt: Long,
): Boolean {
    if (lastSuccess <= 0L || lastSuccess > now) return false
    // A recent successful manual run can satisfy the periodic run; a later manual
    // request is only satisfied by a successful backup that completed after it was requested.
    if (isPeriodic) return now - lastSuccess <= TimeUnit.MINUTES.toMillis(5)
    return requestedAt > 0L && lastSuccess > requestedAt
}

// Old installations don't have a generation until their first configuration change.
internal data class BackupSelection(val folder: String, val generation: String?)

internal fun <T> ifCurrentBackupSelection(
    current: BackupSelection?,
    expected: BackupSelection,
    action: () -> T,
): T? = if (current == expected) action() else null

internal object AutomaticBackup {
    private const val workName = "ontime-automatic-backup"
    private const val selectionGeneration = "selection_generation"
    internal const val backupsToKeep = 5
    private val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun ledgerKey(store: Store) = requireNotNull(store.databaseName)
    private val backupLocks = ConcurrentHashMap<String, Mutex>()
    internal fun backupLock(ledger: String): Mutex = backupLocks.computeIfAbsent(ledger) { Mutex() }

    private fun prefs(context: Context, ledger: String) = context.getSharedPreferences(
        if (ledger == "on-time.db") "automatic_backup" else "automatic_backup_$ledger",
        Context.MODE_PRIVATE,
    )

    internal fun prefs(context: Context, store: Store) = prefs(context, ledgerKey(store))

    private fun releaseUnusedFolder(context: Context, store: Store, folder: Uri) {
        // Configuring a backup always comes after opening its ledger. Discover inactive
        // ledgers too, including those configured by older versions of the app.
        runCatching {
            val ledgers = context.databaseList().toSet() + setOf("on-time.db", "on-time-guest.db")
            val unused = canReleaseBackupFolder(folder.toString(), ledgerKey(store), ledgers) { ledger ->
                prefs(context, ledger).let { if (it.contains("passphrase")) it.getString("folder", null) else null }
            }
            if (unused) context.contentResolver.releasePersistableUriPermission(folder, readWrite)
        }
    }

    internal fun filenamePrefix(store: Store): String {
        val name = ledgerKey(store)
        if (name == "on-time.db") return "ON-TIME-backup-"
        val fingerprint = java.security.MessageDigest.getInstance("SHA-256")
            .digest(name.toByteArray()).take(8).joinToString("") { "%02x".format(it) }
        return "ON-TIME-backup-$fingerprint-"
    }

    private fun workName(store: Store) =
        if (ledgerKey(store) == "on-time.db") workName else "$workName-${ledgerKey(store)}"

    fun destination(context: Context, store: Store): Uri? = prefs(context, store).let { storage ->
        if (!storage.contains("passphrase")) null else storage.getString("folder", null)?.let(Uri::parse)
    }

    private fun selection(storage: SharedPreferences): BackupSelection? {
        if (!storage.contains("passphrase")) return null
        return storage.getString("folder", null)?.let { folder ->
            BackupSelection(folder, storage.getString(selectionGeneration, null))
        }
    }

    @Synchronized
    fun selection(context: Context, store: Store): BackupSelection? = selection(prefs(context, store))

    // The same monitor protects select/stop and must only hold provider operations on IO.
    @Synchronized
    fun <T> withCurrentSelection(
        context: Context,
        store: Store,
        expected: BackupSelection,
        action: (SharedPreferences) -> T,
    ): T? {
        val storage = prefs(context, store)
        return ifCurrentBackupSelection(selection(storage), expected) { action(storage) }
    }

    fun status(context: Context, store: Store): AutomaticBackupStatus = prefs(context, store).let { storage ->
        AutomaticBackupStatus(
            lastAttempt = storage.getLong("last_attempt", 0L).takeIf { it > 0 },
            lastSuccess = storage.getLong("last_success", 0L).takeIf { it > 0 },
            error = storage.getString("last_error", null),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeStatus(context: Context, store: Store): Flow<AutomaticBackupStatus> = callbackFlow {
        val storage = prefs(context, store)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(status(context, store)) }
        storage.registerOnSharedPreferenceChangeListener(listener)
        trySend(status(context, store))
        awaitClose { storage.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun runNow(context: Context, store: Store) = schedule(context, store, ExistingWorkPolicy.KEEP)

    private fun schedule(context: Context, store: Store, immediatePolicy: ExistingWorkPolicy) {
        val manager = WorkManager.getInstance(context)
        val ledger = ledgerKey(store)
        val name = workName(store)
        val periodic = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(1, TimeUnit.DAYS)
            .setInitialDelay(1, TimeUnit.DAYS)
            .setInputData(workDataOf("ledger" to ledger, "periodic" to true))
            .build()
        // UPDATE preserves existing enqueue time and does not interrupt a running period.
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, periodic)
        // Reselecting a folder/passphrase must save that configuration even if an older
        // attempt just finished. Ordinary manual requests can be coalesced.
        val requestedAt = if (immediatePolicy == ExistingWorkPolicy.KEEP) System.currentTimeMillis() else 0L
        val request = OneTimeWorkRequestBuilder<AutomaticBackupWorker>()
            .setInputData(workDataOf("ledger" to ledger, "requested_at" to requestedAt))
            .build()
        manager.enqueueUniqueWork("$name-once", immediatePolicy, request)
    }

    @Synchronized
    fun select(context: Context, store: Store, folder: Uri, passphrase: String) {
        val previous = destination(context, store)
        context.contentResolver.takePersistableUriPermission(folder, readWrite)
        Vault.put(context, "passphrase", passphrase, prefs(context, store))
        prefs(context, store).edit().putString("folder", folder.toString())
            .putString(selectionGeneration, UUID.randomUUID().toString())
            .remove("last_attempt").remove("last_success").remove("last_error").apply()
        if (previous != null && previous != folder) releaseUnusedFolder(context, store, previous)
        // An outstanding manual backup may still belong to the previous selection.
        schedule(context, store, ExistingWorkPolicy.REPLACE)
    }

    @Synchronized
    fun stop(context: Context, store: Store) {
        val previous = destination(context, store)
        prefs(context, store).edit().remove("folder").remove("passphrase").remove(selectionGeneration)
            .remove("last_attempt").remove("last_success").remove("last_error").apply()
        WorkManager.getInstance(context).cancelUniqueWork(workName(store))
        WorkManager.getInstance(context).cancelUniqueWork("${workName(store)}-once")
        previous?.let { releaseUnusedFolder(context, store, it) }
    }

    internal fun pruneBackups(context: Context, folder: Uri, prefix: String, keep: Int = backupsToKeep) {
        val resolver = context.contentResolver
        val documentId = DocumentsContract.getTreeDocumentId(folder)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, documentId)
        val cursor = resolver.query(children, arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        ), null, null, null) ?: throw IOException("Backup folder could not be listed for retention.")
        val backups = cursor.use { rows ->
            val idColumn = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = rows.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            if (idColumn < 0 || nameColumn < 0) {
                throw IOException("Backup folder returned incomplete document information.")
            }
            val modifiedColumn = rows.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            buildList {
                while (rows.moveToNext()) {
                    val name = rows.getString(nameColumn) ?: continue
                    if (!name.startsWith(prefix)) continue
                    val normalizedName = "ON-TIME-backup-" + name.removePrefix(prefix)
                    if (!automaticBackupName.matches(normalizedName)) continue
                    val id = rows.getString(idColumn)?.takeIf { it.isNotBlank() } ?: continue
                    val modified = if (modifiedColumn >= 0 && !rows.isNull(modifiedColumn)) {
                        rows.getLong(modifiedColumn).takeIf { it > 0 }
                    } else null
                    add(BackupDocument(id, normalizedName, modified))
                }
            }
        }
        deleteOldBackupDocuments(backups, keep) { id ->
            val document = DocumentsContract.buildDocumentUriUsingTree(folder, id)
            DocumentsContract.deleteDocument(resolver, document)
        }
    }
}

class AutomaticBackupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val expected = inputData.getString("ledger") ?: "on-time.db"
        AutomaticBackup.backupLock(expected).withLock {
            val store = Store.get(applicationContext)
            if (expected != store.databaseName) return@withLock Result.success()
            saveBackup(applicationContext, store)
        }
    }

    private suspend fun saveBackup(context: Context, store: Store): Result {
        val selection = AutomaticBackup.selection(context, store) ?: return Result.success()
        val folder = Uri.parse(selection.folder)
        val prefix = AutomaticBackup.filenamePrefix(store)
        val resolver = context.contentResolver
        var created: Uri? = null

        fun reportError(message: String, result: Result): Result =
            AutomaticBackup.withCurrentSelection(context, store, selection) { storage ->
                storage.edit().putString("last_error", message).apply()
                result
            } ?: Result.success()

        return try {
            val password = AutomaticBackup.withCurrentSelection(context, store, selection) { storage ->
                val now = System.currentTimeMillis()
                if (backupAlreadySatisfied(
                        storage.getLong("last_success", 0L), now,
                        inputData.getBoolean("periodic", false), inputData.getLong("requested_at", 0L),
                    )
                ) return@withCurrentSelection null
                storage.edit().putLong("last_attempt", now).remove("last_error").apply()
                Vault.get(context, "passphrase", storage)
                    ?: throw java.security.GeneralSecurityException("Backup passphrase unavailable")
            } ?: return Result.success()
            val data = BackupEncryption.seal(store.backup(dev.ontime.device.Reminders.backupPreferences(context)), password)
            currentCoroutineContext().ensureActive()
            val output = AutomaticBackup.withCurrentSelection(context, store, selection) {
                val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
                val stamp = Instant.now().toString().replace(':', '-')
                val file = DocumentsContract.createDocument(resolver, root, "application/octet-stream", "$prefix$stamp.ontime")
                    ?: throw IOException("Backup folder did not create a file.")
                created = file
                resolver.openOutputStream(file, "wt") ?: throw IOException("Backup file is unavailable.")
            } ?: return Result.success()
            output.bufferedWriter().use { it.write(data) }
            // Preserve a complete file even if its configuration changed during the write.
            created = null
            currentCoroutineContext().ensureActive()
            AutomaticBackup.withCurrentSelection(context, store, selection) { storage ->
                storage.edit().putLong("last_success", System.currentTimeMillis()).remove("last_error").apply()
                val cleanupWarning = try {
                    AutomaticBackup.pruneBackups(context, folder, prefix)
                    null
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    "Backup saved, but older backups could not be removed. Check folder access and remove old backups if needed."
                }
                storage.edit().apply {
                    if (cleanupWarning == null) remove("last_error") else putString("last_error", cleanupWarning)
                }.apply()
            }
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            reportError("Backup storage failed. A retry is scheduled.", Result.retry())
        } catch (e: IllegalArgumentException) {
            reportError("Backup folder is unavailable. Re-select it and retry.", Result.failure())
        } catch (e: java.security.GeneralSecurityException) {
            reportError("Backup encryption failed. Re-enter the passphrase and retry.", Result.failure())
        } catch (e: SecurityException) {
            reportError("Backup permission was revoked. Re-select the folder and retry.", Result.failure())
        } finally {
            created?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
    }
}
