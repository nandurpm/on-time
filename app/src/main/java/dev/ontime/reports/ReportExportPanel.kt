package dev.ontime.reports

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ontime.ui.Blue
import dev.ontime.ui.Green
import dev.ontime.ui.Muted
import dev.ontime.ui.Section
import dev.ontime.ui.StatusPill
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReportExportPanel(report: PeriodReport) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val period = report.exportPeriod
    var progress by remember { mutableStateOf<String?>(null) }
    var pendingReport by remember { mutableStateOf<PeriodReport?>(null) }
    var message by rememberSaveable(period) { mutableStateOf("") }
    var problem by rememberSaveable(period) { mutableStateOf(false) }
    var savedPdf by rememberSaveable(period) { mutableStateOf<Uri?>(null) }
    var savedExcel by rememberSaveable(period) { mutableStateOf<Uri?>(null) }

    fun save(uri: Uri?, format: Format) {
        val selected = pendingReport
        pendingReport = null
        if (uri == null) return
        if (selected == null) {
            problem = true
            message = "The original report is no longer open. Choose the period again before saving."
            return
        }
        progress = "Saving ${format.displayName}…"
        scope.launch {
            try {
                writeReport(context, uri, selected, format)
                if (selected.exportPeriod == period) {
                    if (format == Format.PDF) savedPdf = uri else savedExcel = uri
                    problem = false
                    message = "${format.displayName} saved."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (selected.exportPeriod == period) {
                    problem = true
                    message = "Couldn’t save the ${format.displayName}. Try a different folder."
                }
            } finally {
                progress = null
            }
        }
    }

    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.PDF.mime)) {
        save(it, Format.PDF)
    }
    val excel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.EXCEL.mime)) {
        save(it, Format.EXCEL)
    }
    val enabled = progress == null && pendingReport == null

    Section("Export attendance") {
        Text(period, style = MaterialTheme.typography.titleSmall)
        Text(
            "Save a copy to your phone or share the report directly. These files can contain personal details.",
            style = MaterialTheme.typography.bodySmall,
            color = Muted,
        )
        if (report.asOf < report.end) {
            Text("Attendance calculated through ${report.exportAsOf}.", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
        Format.entries.forEach { format ->
            val file = if (format == Format.PDF) savedPdf else savedExcel
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill(if (format == Format.PDF) "PDF document" else "Excel workbook (.xlsx)",
                        if (format == Format.PDF) Blue else Green)
                    Text(format.detail, style = MaterialTheme.typography.bodySmall, color = Muted)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Button(onClick = {
                            pendingReport = report
                            message = ""
                            problem = false
                            try {
                                if (format == Format.PDF) pdf.launch(format.name(report)) else excel.launch(format.name(report))
                            } catch (_: ActivityNotFoundException) {
                                pendingReport = null
                                problem = true
                                message = "No file picker is available. Try sharing the report."
                            }
                        }, enabled = enabled) { Text("Save ${format.displayName}") }
                        OutlinedButton(onClick = {
                            progress = "Preparing ${format.displayName}…"
                            message = ""
                            problem = false
                            scope.launch {
                                try {
                                    share(context, report, format)
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    problem = true
                                    message = "Couldn’t share the ${format.displayName}. Try saving it instead."
                                } finally {
                                    progress = null
                                }
                            }
                        }, enabled = enabled) { Text("Share ${format.displayName}") }
                        if (file != null) {
                            TextButton(onClick = {
                                try {
                                    context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(file, format.mime)
                                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                                    message = ""
                                    problem = false
                                } catch (_: ActivityNotFoundException) {
                                    problem = false
                                    message = "${format.displayName} saved. Open it from Files with a compatible app."
                                } catch (_: SecurityException) {
                                    problem = false
                                    message = "${format.displayName} saved. Open it directly from the folder you selected."
                                }
                            }, enabled = enabled) { Text("Open saved ${format.displayName}") }
                        }
                    }
                }
            }
        }
        progress?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(it, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall)
        }
        if (message.isNotEmpty()) {
            Text(message, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = if (problem) MaterialTheme.colorScheme.error else Muted,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

private suspend fun writeReport(context: Context, uri: Uri, report: PeriodReport, format: Format) =
    withContext(Dispatchers.IO) {
        // Render before opening the selected document so rendering errors cannot corrupt existing contents.
        val rendered = java.io.File.createTempFile("attendance-", ".${format.ext}", context.cacheDir)
        try {
            rendered.outputStream().use { format.write(report, it) }
            val output = context.contentResolver.openOutputStream(uri, "wt")
                ?: throw IOException("No writable file selected")
            output.use { destination -> rendered.inputStream().use { it.copyTo(destination) } }
        } finally {
            rendered.delete()
        }
    }
