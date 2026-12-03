package dev.ontime.reports

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ontime.data.Store
import java.io.IOException
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.*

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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("Reports",style=MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(!yearView,{yearView=false},{Text("Monthly")})
            FilterChip(yearView,{yearView=true},{Text("Yearly")})
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
            TextButton({monthKey=(if(yearView)month.minusYears(1) else month.minusMonths(1)).toString()}) { Text("Previous") }
            Text(report.label, style=MaterialTheme.typography.titleMedium)
            TextButton({monthKey=(if(yearView)month.plusYears(1) else month.plusMonths(1)).toString()},enabled=if(yearView) month.year<today.year else month<YearMonth.from(today)) { Text("Next") }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text("Attendance",style=MaterialTheme.typography.titleMedium)
                Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(20.dp)) {
                    val pct=report.percentage
                    Canvas(Modifier.size(74.dp)) {
                        val inset=6.dp.toPx()
                        val ring=Size(size.width-2*inset,size.height-2*inset)
                        drawArc(Color(0xffdde7f1),-90f,360f,false,Offset(inset,inset),ring,style=Stroke(inset))
                        drawArc(Color(0xff1b61ae),-90f,(pct ?: 0.0).toFloat()*3.6f,false,Offset(inset,inset),ring,style=Stroke(inset))
                    }
                    Column {
                        Text(pct?.let { String.format(Locale.getDefault(),"%.1f%%",it) } ?: "—",style=MaterialTheme.typography.headlineMedium)
                        Text("${report.scheduled.size} scheduled days to date")
                    }
                }
                Text(report.formula,style=MaterialTheme.typography.bodySmall)
            }
        }
        ChartCard("Days present",listOf("Full days" to report.full.toDouble(),"Half days" to report.half.toDouble()))
        ChartCard("Leave usage",listOf("CL" to report.leaveDays("CL"),"C-OFF" to report.leaveDays("C-OFF"),"LOP" to report.leaveDays("LOP")))
        val trends=remember(source,month,yearView,today) {
            val last=if(yearView) YearMonth.of(month.year,12) else month
            (if(yearView) 11 downTo 0 else 5 downTo 0).map { offset ->
                val m=last.minusMonths(offset.toLong())
                m.format(DateTimeFormatter.ofPattern("MMM yy",Locale.ENGLISH)) to PeriodReport(source,m.atDay(1),m.atEndOfMonth(),today)
            }.filter { it.second.start<=today }
        }
        ChartCard("Attendance trend (%)",trends.mapNotNull { (name,r)->r.percentage?.let { name to it } },100.0)
        ChartCard("Monthly late arrivals",trends.map { it.first to it.second.late.toDouble() })
        ChartCard("Monthly overtime (hours)",trends.map { it.first to it.second.overtime/60.0 })
        Text("Period totals",style=MaterialTheme.typography.titleLarge)
        report.metrics().forEach { row ->
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                Text(row[0].toString(),Modifier.weight(1f));Text(row[1].toString())
            }
        }
        Text("Export report",style=MaterialTheme.typography.titleLarge)
        for(format in Format.values()) {
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                OutlinedButton({
                    if(format==Format.PDF) pdf.launch(format.name(report)) else excel.launch(format.name(report))
                },enabled=!busy) { Text("Save ${format.ext.uppercase()}") }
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
        if(message.isNotEmpty()) Text(message)
    }
}

@Composable
private fun ChartCard(title:String,bars:List<Pair<String,Double>>,limit:Double?=null) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp),verticalArrangement=Arrangement.spacedBy(5.dp)) {
            Text(title,style=MaterialTheme.typography.titleMedium)
            val maximum=(limit ?: bars.maxOfOrNull { it.second } ?: 0.0).coerceAtLeast(1.0)
            if (bars.isEmpty()) Text("No scheduled days in this period.")
            bars.forEach { (name,value) ->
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
