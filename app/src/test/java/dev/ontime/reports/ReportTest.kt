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
    @Test fun summaryIncludesOnlyNonBlankDesignation() {
        val original = report(false)
        val designation = "Electrical and Electronics Engineering Trainee ".repeat(8).trim()
        fun rows(value: String) = PeriodReport(
            original.ledger.copy(profile = original.ledger.profile.copy(designation = value)),
            original.start, original.end, original.today,
        ).sheets().getValue(REPORT_SUMMARY)

        assertEquals(listOf("Designation", designation), rows(" $designation ").single { it.first() == "Designation" })
        assertFalse(rows("  ").any { it.first() == "Designation" })
    }

    @Test fun elapsedScheduledDaysExcludeHolidayAndFutureDates() {
        val r=report(false)
        assertEquals(3,r.scheduled.size)
        assertEquals(50.0,r.percentage!!,0.001)
        assertEquals(1.5, r.creditedDays, 0.001)
        assertEquals(2.0, report(true).creditedDays, 0.001)
        assertEquals(14.5,r.clRemaining,0.001)
        assertEquals(2.0/3*100,report(true).percentage!!,0.001)
    }
    @Test fun trendLeavesAGapWithoutAFinalizedScheduledRecord() {
        val monthStart = start.withDayOfMonth(1)
        fun trend(days: List<Day> = emptyList(), leave: List<Leave> = emptyList()): PeriodReport {
            val ledger = Ledger(days, Profile(), emptyList(), leave, emptyList(), emptyMap())
            return PeriodReport(ledger, monthStart, monthStart.plusMonths(1).minusDays(1), start.plusDays(3))
        }

        val missing = trend()
        assertNull(missing.trendPercentage)
        assertFalse(missing.hasRecords)

        val open = Day(start.toString(), inAt = 1L, status = "OPEN")
        val unfinished = trend(days = listOf(open))
        assertNull(unfinished.trendPercentage)
        assertTrue(unfinished.hasRecords)

        val absent = open.copy(outAt = 2L, status = "ABSENT")
        assertEquals(0.0, trend(days = listOf(absent)).trendPercentage!!, 0.001)
        assertEquals(0.0, trend(leave = listOf(Leave(start.toString(), "LOP", 2))).trendPercentage!!, 0.001)

        val present = open.copy(outAt = 2L, status = "FULL_DAY")
        val earned = trend(days = listOf(present))
        assertEquals(1.0, earned.creditedDays, 0.001)
        assertEquals(25.0, earned.trendPercentage!!, 0.001)
    }

    @Test fun correctedPunchesUseTheSavedWorkTimezone() {
        val row = Day(start.toString(),zone="Asia/Kolkata")
        val initial = java.time.Instant.parse("2026-11-02T02:45:00Z").toEpochMilli()
        val correction = Correction("correction",row.date,initial,initial,null,initial+60_000,null,"Adjusted","2026-11")
        val data = Ledger(listOf(row),Profile(),emptyList(),emptyList(),listOf(correction),mapOf("timezone" to "UTC"))
        val sheet = PeriodReport(data,start,start.plusDays(6),start).sheets().getValue("Corrections History")[1]
        assertEquals("08:15",sheet[2])
        assertEquals("08:16",sheet[4])
    }

    @Test fun overnightPunchOutIsLabelledWithItsCalendarDay() {
        val row = Day(start.toString(), zone = "Asia/Kolkata")
        val departure = java.time.Instant.parse("2026-11-02T18:40:00Z").toEpochMilli()
        assertEquals("00:10 (next day)", report(false).ledger.time(departure, row))
    }

    @Test fun yearlySummaryUsesExactPeriodAndSeparatesTheAttendanceCutoff() {
        val original = report(false)
        val year = PeriodReport(original.ledger, LocalDate.of(2026, 1, 1),
            LocalDate.of(2026, 12, 31), LocalDate.of(2026, 11, 5))
        assertEquals("2026", year.label)
        val summary = year.sheets().getValue(REPORT_SUMMARY).drop(1).associate { it[0] to it[1] }
        assertEquals("1 Jan 2026 to 31 Dec 2026", summary["Report period"])
        assertEquals("5 Nov 2026", summary["Attendance through"])
        assertEquals(year.creditedDays, summary["Credited attendance days"])
        assertEquals(year.scheduled.size, summary["Scheduled working days to date"])
        assertEquals(year.overtime, summary["Overtime (minutes)"])
        assertEquals("2 h 5 min", exportDuration(125))
    }

    @Test fun openAndMissingPunchOutsAreDistinguishedFromZeroWork() {
        val original = report(false)
        val open = listOf(
            Day(original.start.toString(), inAt = 1L, status = "OPEN"),
            Day(original.today.toString(), inAt = 2L, status = "OPEN", late = true, allowance = 2),
        )
        val report = original.copy(ledger = original.ledger.copy(days = open, holidays = emptyList()))
        val daily = report.sheets().getValue(REPORT_DAILY)
        val prior = daily.single { it.first() == original.start.toString() }
        val today = daily.single { it.first() == original.today.toString() }
        assertEquals(1, report.missingPunchOuts)
        assertEquals("", prior[4])
        assertEquals("Missing punch out", prior[5])
        assertEquals("In progress", today[5])
        assertEquals("Second band", today[7])
        assertTrue(report.includesUnfinishedToday)
    }

    @Test fun workbookContainsFiveValidWorksheetsAndEscapesUserText() {
        val stream=ByteArrayOutputStream()
        val sample = report(false)
        Workbook.write(sample.copy(
            ledger = sample.ledger.copy(
                profile = sample.ledger.profile.copy(employeeId = "=2+2"),
                days = sample.ledger.days.map { it.copy(outAt = 10L, workedMinutes = 125) },
            ),
        ).sheets(), stream)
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
        val sheet1 = String(files.getValue("xl/worksheets/sheet1.xml"))
        val sheet2 = String(files.getValue("xl/worksheets/sheet2.xml"))
        assertTrue(sheet1.contains("Test &amp; Example"))
        assertTrue(sheet1.contains("=2+2"))
        assertFalse(sheet1.contains("<f>"))
        assertTrue(sheet1.contains("state=\"frozen\""))
        assertTrue(sheet2.contains("<autoFilter ref=\"A1:H8\"/>"))
        assertTrue(Regex("""<c r="E2" s="[45]"><v>125</v></c>""").containsMatchIn(sheet2))
        assertTrue(String(files.getValue("xl/styles.xml")).contains("wrapText=\"1\""))
        assertTrue(String(files.getValue("xl/_rels/workbook.xml.rels")).contains("relationships/styles"))
    }
    @Test fun independentlySavedCompOffUsesOneCreditAndFlagsTheUnfundedDate() {
        val earned = LocalDate.parse("2026-11-01")
        val earlier = earned.plusDays(1)
        val later = earned.plusDays(2)
        val profile = Ledger(listOf(Day(earned.toString(), coffHalfDays = 1)), Profile(), emptyList(),
            listOf(Leave(later.toString(), "C-OFF", 1), Leave(earlier.toString(), "C-OFF", 1)),
            emptyList(), mapOf("includePaidLeave" to "true"))
        val report = PeriodReport(profile, earlier, later, later)
        assertEquals(0.5, report.leaveDays("C-OFF"), 0.0)
        assertTrue(report.rows.last().unfundedCompOff)
        assertEquals(0.5, report.creditedDays, 0.0)
        assertEquals(0.0, report.coffRemaining!!, 0.0)
    }

    @Test fun denominatorStartsWhenAttendanceTrackingStarts() {
        val start = LocalDate.parse("2026-11-02")
        val install = start.plusDays(2)
        val ledger = Ledger(emptyList(), Profile(), emptyList(), emptyList(), emptyList(), emptyMap(), install)
        val report = PeriodReport(ledger, start, install, install)
        assertEquals(listOf(install), report.scheduled.map { it.date })
    }
}
