package dev.ontime.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.io.IOException
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal object AutomaticBackup {
    private const val workName = "ontime-automatic-backup"
    private const val write = Intent.FLAG_GRANT_WRITE_URI_PERMISSION

    private fun prefs(context: Context) =
        context.getSharedPreferences("automatic_backup", Context.MODE_PRIVATE)

    fun destination(context: Context): Uri? = prefs(context).getString("folder", null)?.let(Uri::parse)

    fun select(context: Context, folder: Uri) {
        context.contentResolver.takePersistableUriPermission(folder, write)
        // Keep the previous folder grant: the user may have chosen that folder for another app action.
        prefs(context).edit().putString("folder", folder.toString()).apply()
        val request = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(workName, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun stop(context: Context) {
        prefs(context).edit().remove("folder").apply()
        WorkManager.getInstance(context).cancelUniqueWork(workName)
    }
}

class AutomaticBackupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val context = applicationContext
        val folder = AutomaticBackup.destination(context) ?: return@withContext Result.success()
        val resolver = context.contentResolver
        var created: Uri? = null
        try {
            val data = Store.get(context).backup()
            if (AutomaticBackup.destination(context) != folder) return@withContext Result.success()
            val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val stamp = Instant.now().toString().replace(':', '-')
            val file = DocumentsContract.createDocument(resolver, root, "application/json", "ON-TIME-backup-$stamp.json")
                ?: throw IOException("Backup folder did not create a file.")
            created = file
            val output = resolver.openOutputStream(file, "wt") ?: throw IOException("Backup file is unavailable.")
            output.bufferedWriter().use { it.write(data) }
            created = null
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Result.retry()
        } catch (e: SecurityException) {
            Result.failure()
        } finally {
            created?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
    }
}
