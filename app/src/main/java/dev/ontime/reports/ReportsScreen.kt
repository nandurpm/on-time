package dev.ontime.reports

import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.unit.dp
import dev.ontime.data.Store
import dev.ontime.ui.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import java.io.IOException
import java.text.NumberFormat
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReportsScreen(store: Store) {
    val data by remember(store) { ledger(store) }.collectAsState(initial=null)
    val source=data
    if(source==null) {
        Column(Modifier.fillMaxSize().padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            BrandHeader()
            ScreenHeading("Reports", "Loading your attendance…")
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val today=LocalDate.now(source.zone)
    var monthKey by rememberSaveable { mutableStateOf(YearMonth.from(today).toString()) }
    val month=YearMonth.parse(monthKey)
    var yearView by rememberSaveable { mutableStateOf(false) }
    val start=if(yearView) month.atDay(1).withDayOfYear(1) else month.atDay(1)
    val end=if(yearView) LocalDate.of(month.year,12,31) else month.atEndOfMonth()
    val report=remember(source,start,end,today) { PeriodReport(source,start,end,today) }
    val ctx=LocalContext.current
    val scope=rememberCoroutineScope()
    var message by rememberSaveable { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var savedPdf by rememberSaveable { mutableStateOf<android.net.Uri?>(null) }
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.PDF.mime)) { uri ->
        if (uri != null) scope.launch {
            busy = true
            savedPdf = null
            try {
                message = saveReport(ctx, uri, report, Format.PDF)
                if (!message.startsWith("Export failed")) savedPdf = uri
            } finally {
                busy = false
            }
        }
    }
    val excel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.EXCEL.mime)) { uri ->
        if(uri!=null) scope.launch { busy=true; message=saveReport(ctx,uri,report,Format.EXCEL); busy=false }
    }
    val chartBlue = Blue
    val chartGreen = Green
    val chartLine = Line
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        BrandHeader()
        ScreenHeading("Reports", "Your attendance performance")
        TwoChoices("Monthly", "Yearly", !yearView) { yearView = !it }
        PeriodControl(report.label,
            previous = { monthKey = (if (yearView) month.minusYears(1) else month.minusMonths(1)).toString() },
            next = { monthKey = (if (yearView) month.plusYears(1) else month.plusMonths(1)).toString() },
            nextEnabled = if (yearView) month.year < today.year else month < YearMonth.from(today),
        )
        Section("Attendance overview") {
            val ring: @Composable () -> Unit = {
                val pct = report.percentage
                Box(Modifier.size(104.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.fillMaxSize()) {
                        val inset = 7.dp.toPx()
                        val ring = Size(size.width - 2 * inset, size.height - 2 * inset)
                        drawArc(chartLine, -90f, 360f, false, Offset(inset,inset), ring, style=Stroke(inset))
                        val sweep = ((pct ?: 0.0) * 3.6).toFloat().coerceIn(0f, 360f)
                        drawArc(chartGreen, -90f, sweep, false, Offset(inset,inset), ring, style=Stroke(inset))
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(pct?.let { String.format(Locale.getDefault(), "%.0f%%", it) } ?: "—",
                            style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.ExtraBold)
                        if (LocalDensity.current.fontScale < 1.35f) Text("Attendance",
                            color = Muted, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            val totals: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    StatusPill("${report.full} full days", Green)
                    StatusPill("${report.half} half days", Orange)
                    Text("${report.scheduled.size} scheduled days to date", color = Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                if (maxWidth < 265.dp || LocalDensity.current.fontScale >= 1.4f) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        ring()
                        totals(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ring()
                        totals(Modifier.weight(1f))
                    }
                }
            }
            if (report.includesUnfinishedToday) StatusPill("Provisional · Today is unfinished", Orange)
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val metrics = listOf(
                Triple("Late days", report.late.toString(), Orange),
                Triple("Working hours", duration(report.worked), Blue),
                Triple("Overtime", duration(report.overtime), Blue),
                Triple("CL remaining", report.clRemaining.toString().removeSuffix(".0") + " days", Green),
                Triple("C-OFF remaining", report.coffRemaining?.toString()?.removeSuffix(".0")?.plus(" days") ?: "Review", Purple),
                Triple("Loss of pay", report.leaveDays("LOP").toString().removeSuffix(".0") + " days", Rose),
            )
            metrics.forEach { (label, value, tint) ->
                MetricTile(label, value, tint, Modifier.fillMaxWidth(0.48f))
            }
        }
        val worked = remember(report) { report.elapsed.filter { it.day?.inAt != null } }
        if (yearView) {
            val grouped = remember(worked) { worked.groupBy { YearMonth.from(it.date) } }
            Section("Working hours by month") {
                if (grouped.isEmpty()) Text("No punches in this period.", color = Muted)
                grouped.forEach { (period, dates) ->
                    val completed = dates.filter { it.day?.outAt != null }
                    val open = dates.size - completed.size
                    Detail(period.format(DateTimeFormatter.ofPattern("MMM yyyy")),
                        duration(completed.sumOf { it.day?.workedMinutes ?: 0 }) +
                            if (open > 0) " · $open incomplete" else "")
                }
            }
        } else Section("Daily working hours") {
            if (worked.isEmpty()) Text("No punches in this period.", color = Muted)
            val peak = worked.maxOfOrNull {
                it.day?.takeIf { day -> day.outAt != null }?.workedMinutes ?: 0
            }?.coerceAtLeast(1) ?: 1
            if (LocalDensity.current.fontScale >= 1.4f) {
                worked.forEach { line ->
                    val day = requireNotNull(line.day)
                    Detail(line.date.format(DateTimeFormatter.ofPattern("d MMM")),
                        if (day.outAt != null) duration(day.workedMinutes)
                        else if (line.date == today) "In progress" else "Missing punch out")
                }
            } else {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    worked.forEach { line ->
                        val day = requireNotNull(line.day)
                        val complete = day.outAt != null
                        val label = line.date.format(DateTimeFormatter.ofPattern("d MMM"))
                        val value = if (complete) duration(day.workedMinutes)
                            else if (line.date == today) "Open" else "Missing out"
                        Column(Modifier.width(70.dp).semantics(mergeDescendants = true) {},
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(value, color = if (complete) Ink else Muted, style = MaterialTheme.typography.labelMedium,
                                textAlign = TextAlign.Center)
                            Box(Modifier.height(84.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                                val height = if (complete) (80 * day.workedMinutes.toFloat() / peak).coerceAtLeast(2f) else 18f
                                Box(Modifier.width(34.dp).height(height.dp)
                                    .background(if (complete) chartBlue else chartLine, RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp)))
                            }
                            Text(label, color = Muted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (worked.any { it.day?.outAt == null }) {
                    Text("Open or missing punches are not counted as completed hours.", color = Muted,
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        Section("Export report") {
            for(format in Format.values()) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({
                        if(format==Format.PDF) pdf.launch(format.name(report)) else excel.launch(format.name(report))
                    },enabled=!busy) { Text(if (format == Format.PDF) "Export PDF" else "Export Excel") }
                    TextButton({
                        scope.launch {
                            busy=true
                            try { share(ctx,report,format); message="" }
                            catch(e: CancellationException) { throw e }
                            catch(e: Exception) { message="Sharing failed. ${e.localizedMessage.orEmpty()}" }
                            finally { busy=false }
                        }
                    },enabled=!busy) { Text("Share ${format.ext.uppercase()}") }
                }
            }
            savedPdf?.let { uri ->
                OutlinedButton(onClick = {
                    try {
                        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, Format.PDF.mime)
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                    } catch (_: ActivityNotFoundException) {
                        message = "PDF saved. Open it from Files or install a PDF viewer."
                    } catch (_: SecurityException) {
                        message = "PDF saved. Open it from the folder you selected."
                    }
                }, enabled = !busy) { Text("View PDF") }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotEmpty()) {
                val failed = message.startsWith("Export failed") || message.startsWith("Sharing failed")
                Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    color = if (failed) MaterialTheme.colorScheme.error else Muted)
            }
        }
        val trends=remember(source,month,yearView,today) {
            val last=if(yearView) YearMonth.of(month.year,12) else month
            (if(yearView) 11 downTo 0 else 5 downTo 0).map { offset ->
                val m=last.minusMonths(offset.toLong())
                m to PeriodReport(source, m.atDay(1), m.atEndOfMonth(), today)
            }.filter { it.second.start<=today }
        }
        val firstYear = trends.firstOrNull()?.first?.year ?: month.year
        val years = if (firstYear == month.year) month.year.toString() else "$firstYear–${month.year}"
        Section("Attendance trend") {
            Text("$years · Monthly attendance", color = Muted, style = MaterialTheme.typography.bodySmall)
            key(month, yearView) { AttendanceTrend(trends, YearMonth.from(today)) }
        }
        var details by rememberSaveable { mutableStateOf(false) }
        SettingsSection("Detailed calculations", "Attendance formula, allowances and totals", "card", Blue,
            expanded = details, onToggle = { details = !details }) {
            Text(report.formula, style = MaterialTheme.typography.bodySmall, color = Muted)
            report.metrics().forEach { row -> Detail(row[0].toString(), row[1].toString()) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AttendanceTrend(trends: List<Pair<YearMonth, PeriodReport>>, currentMonth: YearMonth) {
    val recorded = trends.filter { (_, report) -> report.hasRecords }
    if (recorded.isEmpty()) {
        Text("No attendance records in this period.", color = Muted)
        return
    }

    val values = trends.map { (_, report) -> report.trendPercentage }
    var selectedMonth by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedIndex = trends.indexOfFirst { (month, _) -> month.toString() == selectedMonth }
        .takeIf { it >= 0 }
        ?: values.indexOfLast { it != null }.takeIf { it >= 0 }
        ?: trends.indexOf(recorded.last())
    val (month, selectedReport) = trends[selectedIndex]
    val format = NumberFormat.getPercentInstance().apply { maximumFractionDigits = 1 }
    val daysFormat = NumberFormat.getNumberInstance().apply { maximumFractionDigits = 1 }
    val monthFormat = DateTimeFormatter.ofPattern("MMM")
    val fullMonthFormat = DateTimeFormatter.ofPattern("MMMM yyyy")
    val chartBlue = Blue
    val chartLine = Line
    val chartHeight = 120.dp

    Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
        val value = values[selectedIndex]
        val period = month.format(fullMonthFormat) + if (month == currentMonth) " · Month to date" else ""
        Text(period, style = MaterialTheme.typography.labelLarge, color = Muted)
        Text(value?.let { format.format(it / 100) } ?: "No attendance result",
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (value != null) {
            Text("${daysFormat.format(selectedReport.creditedDays)} of ${selectedReport.scheduled.size} scheduled days credited",
                color = Muted, style = MaterialTheme.typography.bodySmall)
            if (selectedReport.includesUnfinishedToday) {
                Text("Provisional · Today is unfinished", color = Orange, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    if (values.any { it != null }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Box(Modifier.height(chartHeight)) {
                Text("100%", Modifier.align(Alignment.TopEnd), color = Muted, style = MaterialTheme.typography.labelSmall)
                Text("50%", Modifier.align(Alignment.CenterEnd), color = Muted, style = MaterialTheme.typography.labelSmall)
                Text("0%", Modifier.align(Alignment.BottomEnd), color = Muted, style = MaterialTheme.typography.labelSmall)
            }
            BoxWithConstraints(Modifier.weight(1f)) {
                val compactMonthWidth = if (trends.size <= 6) 40.dp else 48.dp
                val monthWidth = compactMonthWidth * LocalDensity.current.fontScale.coerceAtLeast(1f)
                val plotWidth = maxOf(maxWidth, monthWidth * trends.size)
                Box(Modifier.horizontalScroll(rememberScrollState(initial = Int.MAX_VALUE))) {
                    Box(Modifier.width(plotWidth)) {
                        Canvas(Modifier.fillMaxWidth().height(chartHeight)) {
                            val inset = 8.dp.toPx()
                            val step = size.width / trends.size
                            fun point(index: Int, value: Double) = Offset(
                                (index + 0.5f) * step,
                                inset + (size.height - 2 * inset) * (1f - (value / 100).toFloat().coerceIn(0f, 1f)),
                            )
                            repeat(3) { index ->
                                val y = inset + (size.height - 2 * inset) * index / 2
                                drawLine(chartLine, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                            }
                            values.forEachIndexed { index, value ->
                                if (value != null) {
                                    val position = point(index, value)
                                    values.getOrNull(index - 1)?.let { previous ->
                                        drawLine(chartBlue, point(index - 1, previous), position, 2.dp.toPx())
                                    }
                                    drawCircle(chartBlue, if (index == selectedIndex) 5.dp.toPx() else 3.dp.toPx(), position)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth()) {
                            trends.forEachIndexed { index, (period, _) ->
                                val selected = index == selectedIndex
                                val pointLabel = values[index]?.let { format.format(it / 100) } ?: "No attendance result"
                                Column(
                                    Modifier.weight(1f)
                                        .selectable(selected, role = Role.Button) { selectedMonth = period.toString() }
                                        .semantics { contentDescription = "${period.format(fullMonthFormat)}, $pointLabel" },
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Spacer(Modifier.height(chartHeight))
                                    Text(period.format(monthFormat), color = if (selected) chartBlue else Muted,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val late = recorded.sumOf { it.second.late }
    val overtime = recorded.sumOf { it.second.overtime }
    if (late == 0 || overtime == 0) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (late == 0) Text("Late arrivals · 0", style = MaterialTheme.typography.bodySmall, color = Muted)
            if (overtime == 0) Text("Overtime · 0h", style = MaterialTheme.typography.bodySmall, color = Muted)
        }
    }
    val activityMonthFormat = DateTimeFormatter.ofPattern("MMM yyyy")
    if (late > 0) ChartCard("Monthly late arrivals", recorded.map {
        it.first.format(activityMonthFormat) to it.second.late.toDouble()
    })
    if (overtime > 0) ChartCard("Monthly overtime (hours)", recorded.map {
        it.first.format(activityMonthFormat) to it.second.overtime / 60.0
    })
}

@Composable
private fun ChartCard(title: String, bars: List<Pair<String, Double>>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            val maximum = bars.maxOf { it.second }.coerceAtLeast(1.0)
            bars.forEach { (name, value) ->
                Detail(name, if (value % 1.0 == 0.0) value.toInt().toString()
                    else String.format(Locale.getDefault(), "%.1f", value))
                LinearProgressIndicator(progress = { (value / maximum).toFloat() }, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

private suspend fun saveReport(context:android.content.Context,uri:android.net.Uri,report:PeriodReport,format:Format):String =
    withContext(Dispatchers.IO) {
        try {
            (context.contentResolver.openOutputStream(uri,"wt") ?: throw IOException("No writable file selected")).use { format.write(report,it) }
            "Saved ${format.ext.uppercase()} report."
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { "Export failed. ${e.localizedMessage.orEmpty()}" }
    }
