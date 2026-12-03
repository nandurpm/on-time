package dev.ontime.reports

import dev.ontime.data.*
import java.time.LocalDate
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test

class ReportTest {
    private val start = LocalDate.parse("2026-11-02")
    private fun report(includePaid:Boolean):PeriodReport {
        val data=Ledger(
            listOf(Day("2026-11-02",status="FULL_DAY"),Day("2026-11-03",status="HALF_DAY")),
            Profile(name="Test & Example"),
            listOf(Holiday("2026-11-05","Holiday")),listOf(Leave("2026-11-03","CL",1)),
            emptyList(),mapOf("includePaidLeave" to includePaid.toString())
        )
        return PeriodReport(data,start,start.plusDays(6),start.plusDays(3))
    }
    @Test fun elapsedScheduledDaysExcludeHolidayAndFutureDates() {
        val r=report(false)
        assertEquals(3,r.scheduled.size)
        assertEquals(50.0,r.percentage!!,0.001)
        assertEquals(14.5,r.clRemaining,0.001)
        assertEquals(2.0/3*100,report(true).percentage!!,0.001)
    }
    @Test fun workbookContainsFiveValidWorksheetsAndEscapesUserText() {
        val stream=ByteArrayOutputStream()
        Workbook.write(report(false).sheets(),stream)
        val files=mutableMapOf<String,ByteArray>()
        ZipInputStream(stream.toByteArray().inputStream()).use { zip ->
            while(true) {
                val entry=zip.nextEntry ?: break
                files[entry.name]=zip.readBytes()
            }
        }
        assertEquals(5,files.keys.count { it.startsWith("xl/worksheets/") })
        val parser=DocumentBuilderFactory.newInstance().newDocumentBuilder()
        files.values.forEach { parser.parse(it.inputStream()) }
        assertTrue(String(files.getValue("xl/worksheets/sheet1.xml")).contains("Test &amp; Example"))
    }
}
