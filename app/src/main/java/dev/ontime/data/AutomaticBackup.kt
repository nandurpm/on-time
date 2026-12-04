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
import dev.ontime.cloud.Vault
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

    fun destination(context: Context): Uri? = prefs(context).let { storage ->
        if (!storage.contains("passphrase")) null else storage.getString("folder", null)?.let(Uri::parse)
    }

    fun passphrase(context: Context): String? = Vault.get(context, "passphrase", prefs(context))

    fun select(context: Context, folder: Uri, passphrase: String) {
        context.contentResolver.takePersistableUriPermission(folder, write)
        // Keep the previous folder grant: the user may have chosen that folder for another app action.
        Vault.put(context, "passphrase", passphrase, prefs(context))
        prefs(context).edit().putString("folder", folder.toString()).apply()
        val request = PeriodicWorkRequestBuilder<AutomaticBackupWorker>(1, TimeUnit.DAYS).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(workName, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun stop(context: Context) {
        prefs(context).edit().remove("folder").remove("passphrase").apply()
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
            val password = AutomaticBackup.passphrase(context) ?: return@withContext Result.success()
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
            Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            Result.retry()
        } catch (e: IllegalArgumentException) {
            Result.failure()
        } catch (e: java.security.GeneralSecurityException) {
            Result.failure()
        } catch (e: SecurityException) {
            Result.failure()
        } finally {
            created?.let { runCatching { DocumentsContract.deleteDocument(resolver, it) } }
        }
    }
}
