package dev.ontime.reports

import android.content.*
import androidx.core.content.FileProvider
import java.io.*
import java.util.UUID
import kotlinx.coroutines.*

internal enum class Format(val ext: String,val mime: String) {
    PDF("pdf","application/pdf"),
    EXCEL("xlsx","application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    val displayName get() = if (this == PDF) "PDF" else "Excel"
    val detail get() = if (this == PDF) "Print-ready summary and daily record"
        else "Filterable worksheets with numeric totals"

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
