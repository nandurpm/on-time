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

internal fun retainedBackupNames(files: Iterable<Pair<String, Long?>>, keep: Int = 5): Set<String> =
    files.filter { (name, _) -> name.startsWith("ON-TIME-backup-") && name.endsWith(".ontime") }
        .sortedWith(compareByDescending<Pair<String, Long?>> { it.second ?: Long.MIN_VALUE }.thenByDescending { it.first })
        .take(keep.coerceAtLeast(0)).map { it.first }.toSet()

internal object AutomaticBackup {
    private const val workName = "ontime-automatic-backup"
    internal const val backupsToKeep = 5
    private const val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun prefs(context: Context) =
        context.getSharedPreferences("automatic_backup", Context.MODE_PRIVATE)

    fun destination(context: Context): Uri? = prefs(context).let { storage ->
        if (!storage.contains("passphrase")) null else storage.getString("folder", null)?.let(Uri::parse)
    }

    fun passphrase(context: Context): String? = Vault.get(context, "passphrase", prefs(context))

    fun status(context: Context): AutomaticBackupStatus = prefs(context).let { storage ->
        AutomaticBackupStatus(
            lastAttempt = storage.getLong("last_attempt", 0L).takeIf { it > 0 },
            lastSuccess = storage.getLong("last_success", 0L).takeIf { it > 0 },
            error = storage.getString("last_error", null),
        )
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeStatus(context: Context): Flow<AutomaticBackupStatus> = callbackFlow {
        val storage = prefs(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(status(context)) }
        storage.registerOnSharedPreferenceChangeListener(listener)
        trySend(status(context))
        awaitClose { storage.unregisterOnSharedPreferenceChangeListener(listener) }
    }.distinctUntilChanged()

    fun runNow(context: Context) {
        val manager = WorkManager.getInstance(context)
        val periodic = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(1, TimeUnit.DAYS).build()
        manager.enqueueUniquePeriodicWork(workName, ExistingPeriodicWorkPolicy.REPLACE, periodic)
        val request = OneTimeWorkRequestBuilder<AutomaticBackupWorker>().build()
        manager.enqueueUniqueWork("$workName-once", ExistingWorkPolicy.KEEP, request)
    }

    fun select(context: Context, folder: Uri, passphrase: String) {
        val previous = destination(context)
        context.contentResolver.takePersistableUriPermission(folder, write)
        Vault.put(context, "passphrase", passphrase, prefs(context))
        prefs(context).edit().putString("folder", folder.toString())
            .remove("last_attempt").remove("last_success").remove("last_error").apply()
        if (previous != null && previous != folder) {
            runCatching { context.contentResolver.releasePersistableUriPermission(previous, write) }
        }
        runNow(context)
    }

    fun stop(context: Context) {
        val previous = destination(context)
        prefs(context).edit().remove("folder").remove("passphrase")
            .remove("last_attempt").remove("last_success").remove("last_error").apply()
        WorkManager.getInstance(context).cancelUniqueWork(workName)
        WorkManager.getInstance(context).cancelUniqueWork("$workName-once")
        previous?.let { uri ->
            runCatching { context.contentResolver.releasePersistableUriPermission(uri, write) }
        }
    }

    internal fun pruneBackups(context: Context, folder: Uri, keep: Int = backupsToKeep) {
        val resolver = context.contentResolver
        val documentId = DocumentsContract.getTreeDocumentId(folder)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(folder, documentId)
        val backups = mutableMapOf<String, Pair<Uri, Long?>>()
        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_LAST_MODIFIED), null, null, null)?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameColumn = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val modifiedColumn = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            while (cursor.moveToNext()) {
                val name = cursor.getString(nameColumn) ?: continue
                if (name.startsWith("ON-TIME-backup-") && name.endsWith(".ontime")) {
                    val id = cursor.getString(idColumn) ?: continue
                    val modified = if (modifiedColumn >= 0 && !cursor.isNull(modifiedColumn)) cursor.getLong(modifiedColumn) else null
                    backups[name] = DocumentsContract.buildDocumentUriUsingTree(folder, id) to modified
                }
            }
        }
        val retained = retainedBackupNames(backups.map { (name, value) -> name to value.second }, keep)
        backups.filterKeys { it !in retained }.values.forEach { (uri, _) -> DocumentsContract.deleteDocument(resolver, uri) }
    }
}

class AutomaticBackupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val folder = AutomaticBackup.destination(context) ?: return@withContext Result.success()
        val resolver = context.contentResolver
        var created: Uri? = null
        val storage = context.getSharedPreferences("automatic_backup", Context.MODE_PRIVATE)
        storage.edit().putLong("last_attempt", System.currentTimeMillis()).remove("last_error").apply()
        try {
            val password = AutomaticBackup.passphrase(context)
                ?: throw java.security.GeneralSecurityException("Backup passphrase unavailable")
            val data = BackupEncryption.seal(Store.get(context).backup(), password)
            if (AutomaticBackup.destination(context) != folder) return@withContext Result.success()
            val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val stamp = Instant.now().toString().replace(':', '-')
            val file = DocumentsContract.createDocument(resolver, root, "application/octet-stream", "ON-TIME-backup-$stamp.ontime")
                ?: throw IOException("Backup folder did not create a file.")
            created = file
            val output = resolver.openOutputStream(file, "wt") ?: throw IOException("Backup file is unavailable.")
            output.bufferedWriter().use { it.write(data) }
            created = null
            storage.edit().putLong("last_success", System.currentTimeMillis()).remove("last_error").apply()
            runCatching { AutomaticBackup.pruneBackups(context, folder) }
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
