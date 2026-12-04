package dev.ontime.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.graphics.Path
import java.io.IOException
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
    if(source==null) { LinearProgressIndicator(Modifier.fillMaxWidth()); return }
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
    val pdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.PDF.mime)) { uri ->
        if(uri!=null) scope.launch { busy=true; message=saveReport(ctx,uri,report,Format.PDF); busy=false }
    }
    val excel = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(Format.EXCEL.mime)) { uri ->
        if(uri!=null) scope.launch { busy=true; message=saveReport(ctx,uri,report,Format.EXCEL); busy=false }
    }
    val chartBlue = Blue
    val chartGreen = Green
    val chartLine = Line
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        BrandHeader()
        ScreenHeading("Analytics", "Your attendance performance")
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
                Triple("Half days", report.half.toString(), Purple),
                Triple("Working hours", duration(report.worked), Blue),
                Triple("Overtime", duration(report.overtime), Blue),
                Triple("CL remaining", report.clRemaining.toString().removeSuffix(".0"), Green),
                Triple("C-OFF remaining", report.coffRemaining?.toString()?.removeSuffix(".0") ?: "Review", Purple),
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
        var balances by rememberSaveable { mutableStateOf(false) }
        SettingsSection("Leave balances", "Casual leave, compensatory off and loss of pay", "card", Green,
            expanded = balances, onToggle = { balances = !balances }) {
            Detail("CL remaining", "${report.clRemaining} days")
            Detail("C-OFF remaining", report.coffRemaining?.let { "$it days" } ?: "Review leave records")
            Detail("Loss of pay", "${report.leaveDays("LOP")} days")
        }
        Text("Export report",style=MaterialTheme.typography.titleLarge)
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
        if (message.isNotEmpty()) Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val trends=remember(source,month,yearView,today) {
            val last=if(yearView) YearMonth.of(month.year,12) else month
            (if(yearView) 11 downTo 0 else 5 downTo 0).map { offset ->
                val m=last.minusMonths(offset.toLong())
                m.format(DateTimeFormatter.ofPattern("MMM yy",Locale.ENGLISH)) to PeriodReport(source,m.atDay(1),m.atEndOfMonth(),today)
            }.filter { it.second.start<=today }
        }
        var trendsExpanded by rememberSaveable { mutableStateOf(false) }
        SettingsSection("Attendance trend", "Period-by-period percentages, late days and overtime", "card", Blue,
            expanded = trendsExpanded, onToggle = { trendsExpanded = !trendsExpanded }) {
            val points = trends.mapNotNull { (label, value) -> value.percentage?.let { label to it } }
            if (points.isEmpty()) Text("Attendance will appear after the first scheduled day.", color = Muted)
            else {
                val trendDescription = points.joinToString("; ") { (label, value) ->
                    "$label: ${String.format(Locale.getDefault(), "%.0f%%", value)}"
                }
                Canvas(Modifier.fillMaxWidth().height(110.dp).semantics {
                    contentDescription = "Attendance trend: $trendDescription"
                }) {
                    val inset = 7.dp.toPx()
                    val step = (size.width - 2 * inset) / (points.size - 1).coerceAtLeast(1)
                    fun point(i: Int) = Offset(inset + i * step,
                        inset + (size.height - 2 * inset) * (1f - (points[i].second / 100.0).toFloat().coerceIn(0f, 1f)))
                    repeat(5) {
                        val y = inset + (size.height - 2 * inset) * it / 4f
                        drawLine(chartLine, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                    }
                    val path = Path().apply {
                        moveTo(point(0).x, point(0).y)
                        for (i in 1 until points.size) lineTo(point(i).x, point(i).y)
                    }
                    drawPath(path, chartBlue, style = Stroke(2.dp.toPx()))
                    points.indices.forEach { drawCircle(chartBlue, 3.dp.toPx(), point(it)) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(points.first().first, color = Muted)
                    Text(points.last().first, color = Muted)
                }
            }
            ChartCard("Monthly late arrivals", trends.map { it.first to it.second.late.toDouble() })
            ChartCard("Monthly overtime (hours)", trends.map { it.first to it.second.overtime / 60.0 })
        }
        var details by rememberSaveable { mutableStateOf(false) }
        SettingsSection("Detailed calculations", "Attendance formula, allowances and totals", "card", Blue,
            expanded = details, onToggle = { details = !details }) {
            Text(report.formula, style = MaterialTheme.typography.bodySmall, color = Muted)
            report.metrics().forEach { row -> Detail(row[0].toString(), row[1].toString()) }
        }
    }
}

@Composable
private fun ChartCard(title:String,bars:List<Pair<String,Double>>,limit:Double?=null) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            val maximum=(limit ?: bars.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)
            if (bars.none { it.second > 0 }) Text("No activity in this period.")
            else bars.forEach { (name,value) ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(name,style=MaterialTheme.typography.bodySmall)
                    Text(if(value%1.0==0.0) value.toInt().toString() else String.format(Locale.getDefault(),"%.1f",value),style=MaterialTheme.typography.bodySmall)
                }
                LinearProgressIndicator(progress={ (value/maximum).toFloat().coerceIn(0f,1f) },modifier=Modifier.fillMaxWidth())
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
