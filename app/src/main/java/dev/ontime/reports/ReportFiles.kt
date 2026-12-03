package dev.ontime.reports

import android.content.*
import android.util.AtomicFile
import androidx.core.content.FileProvider
import androidx.work.*
import dev.ontime.data.Store
import java.io.*
import java.time.*
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

internal enum class Format(val ext: String,val mime: String) {
    PDF("pdf","application/pdf"),
    EXCEL("xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    fun write(report: PeriodReport, stream: OutputStream) = when(this) {
        PDF -> writePdf(report, stream)
        EXCEL -> Workbook.write(report.sheets(),stream)
    }
    fun name(report: PeriodReport) = "ON-TIME-${report.start}-${report.end}.$ext"
}

internal suspend fun share(context: Context, report: PeriodReport, format: Format) {
    val file = withContext(Dispatchers.IO) {
        val root = File(context.cacheDir,"shared-reports").apply { mkdirs() }
        root.listFiles()?.filter { it.lastModified()<System.currentTimeMillis()-86_400_000L }?.forEach { it.deleteRecursively() }
        val folder = File(root, UUID.randomUUID().toString()).apply { mkdirs() }
        File(folder,format.name(report)).also { f -> f.outputStream().use { format.write(report,it) } }
    }
    val uri = FileProvider.getUriForFile(context,"${context.packageName}.reports",file)
    val intent = Intent(Intent.ACTION_SEND).setType(format.mime)
        .putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    intent.clipData=ClipData.newRawUri(file.name,uri)
    context.startActivity(Intent.createChooser(intent,"Share attendance report"))
}

/** Materializes both exports for the previous month after rollover. No network constraint. */
class MonthlyReportWorker(context: Context, params: WorkerParameters): CoroutineWorker(context,params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val data = ledger(Store.get(applicationContext)).first()
            val today = LocalDate.now(data.zone)
            val month = YearMonth.from(today).minusMonths(1)
            val report = PeriodReport(data, month.atDay(1),month.atEndOfMonth(),today)
            val dir = File(applicationContext.cacheDir,"monthly-reports").apply { mkdirs() }
            for (format in Format.values()) {
                val target = AtomicFile(File(dir,format.name(report)))
                val stream = target.startWrite()
                try {
                    // The ZIP writer closes its output. Keep the AtomicFile stream open through finishWrite.
                    val wrapper = object: FilterOutputStream(stream) { override fun close() = flush() }
                    format.write(report,wrapper)
                    target.finishWrite(stream)
                } catch(e: Exception) { target.failWrite(stream); throw e }
            }
            Result.success()
        } catch(e: CancellationException) { throw e }
        catch(e: IOException) { Result.retry() }
    }
    companion object {
        fun schedule(context: Context) {
            val work = PeriodicWorkRequestBuilder<MonthlyReportWorker>(1,TimeUnit.DAYS).build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork("on-time-monthly-report", ExistingPeriodicWorkPolicy.KEEP,work)
        }
    }
}
