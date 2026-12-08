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
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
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

internal object AutomaticBackup {
    private const val workName = "ontime-automatic-backup"
    internal const val backupsToKeep = 5
    private val readWrite = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun ledgerKey(store: Store) = requireNotNull(store.databaseName)

    internal fun prefs(context: Context, store: Store) = context.getSharedPreferences(
        if (ledgerKey(store) == "on-time.db") "automatic_backup" else "automatic_backup_${ledgerKey(store)}",
        Context.MODE_PRIVATE,
    )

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

    fun passphrase(context: Context, store: Store): String? = Vault.get(context, "passphrase", prefs(context, store))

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

    fun runNow(context: Context, store: Store) {
        val manager = WorkManager.getInstance(context)
        val data = workDataOf("ledger" to ledgerKey(store))
        val name = workName(store)
        val periodic = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(1, TimeUnit.DAYS).setInputData(data).build()
        manager.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.REPLACE, periodic)
        val request = OneTimeWorkRequestBuilder<AutomaticBackupWorker>().setInputData(data).build()
        manager.enqueueUniqueWork("$name-once", ExistingWorkPolicy.KEEP, request)
    }

    fun select(context: Context, store: Store, folder: Uri, passphrase: String) {
        val previous = destination(context, store)
        context.contentResolver.takePersistableUriPermission(folder, readWrite)
        Vault.put(context, "passphrase", passphrase, prefs(context, store))
        prefs(context, store).edit().putString("folder", folder.toString())
            .remove("last_attempt").remove("last_success").remove("last_error").apply()
        if (previous != null && previous != folder) {
            runCatching { context.contentResolver.releasePersistableUriPermission(previous, readWrite) }
        }
        runNow(context, store)
    }

    fun stop(context: Context, store: Store) {
        val previous = destination(context, store)
        prefs(context, store).edit().remove("folder").remove("passphrase")
            .remove("last_attempt").remove("last_success").remove("last_error").apply()
        WorkManager.getInstance(context).cancelUniqueWork(workName(store))
        WorkManager.getInstance(context).cancelUniqueWork("${workName(store)}-once")
        previous?.let { uri ->
            runCatching { context.contentResolver.releasePersistableUriPermission(uri, readWrite) }
        }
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
        val context = applicationContext
        val store = Store.get(context)
        val expected = inputData.getString("ledger") ?: "on-time.db"
        if (expected != store.databaseName) return@withContext Result.success()
        val folder = AutomaticBackup.destination(context, store) ?: return@withContext Result.success()
        val prefix = AutomaticBackup.filenamePrefix(store)
        val resolver = context.contentResolver
        var created: Uri? = null
        val storage = AutomaticBackup.prefs(context, store)
        storage.edit().putLong("last_attempt", System.currentTimeMillis()).remove("last_error").apply()
        try {
            val password = AutomaticBackup.passphrase(context, store)
                ?: throw java.security.GeneralSecurityException("Backup passphrase unavailable")
            val data = BackupEncryption.seal(store.backup(dev.ontime.device.Reminders.backupPreferences(context)), password)
            if (AutomaticBackup.destination(context, store) != folder) return@withContext Result.success()
            val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val stamp = Instant.now().toString().replace(':', '-')
            val file = DocumentsContract.createDocument(resolver, root, "application/octet-stream", "$prefix$stamp.ontime")
                ?: throw IOException("Backup folder did not create a file.")
            created = file
            val output = resolver.openOutputStream(file, "wt") ?: throw IOException("Backup file is unavailable.")
            output.bufferedWriter().use { it.write(data) }
            created = null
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
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            storage.edit().putString("last_error", "Backup storage failed. A retry is scheduled.").apply()
            Result.retry()
        } catch (e: IllegalArgumentException) {
            storage.edit().putString("last_error", "Backup folder is unavailable. Re-select it and retry.").apply()
            Result.failure()
        } catch (e: java.security.GeneralSecurityException) {
            storage.edit().putString("last_error", "Backup encryption failed. Re-enter the passphrase and retry.").apply()
            Result.failure()
        } catch (e: SecurityException) {
            storage.edit().putString("last_error", "Backup permission was revoked. Re-select the folder and retry.").apply()
            Result.failure()
        } finally {
            created?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
    }
}
