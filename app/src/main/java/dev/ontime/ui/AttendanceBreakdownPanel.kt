package dev.ontime.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import dev.ontime.data.Day
import java.text.NumberFormat
import java.time.LocalDate

@Composable
internal fun AttendanceBreakdownPanel(monthRows: List<Day>, today: LocalDate, leaveDays: Int) {
    val breakdown = remember(monthRows, today) { attendanceBreakdown(monthRows, today) }
    var expanded by rememberSaveable { mutableStateOf(false) }
    val worked = NumberFormat.getNumberInstance().format(breakdown.workedHalfDays / 2.0)
    val overtimeHours = breakdown.recordedOvertimeMinutes / 60
    val overtimeMinutes = breakdown.recordedOvertimeMinutes % 60
    Section("Attendance breakdown") {
        Detail("Worked days (full + half)", worked)
        Detail("Late arrivals", breakdown.lateArrivals.toString())
        Detail("Leave dates this month", leaveDays.toString())
        TextButton(onClick = { expanded = !expanded }) {
            Text(if (expanded) "Hide breakdown" else "Show breakdown")
        }
        if (expanded) {
            Detail("Full days", breakdown.fullDays.toString())
            Detail("Half days", breakdown.halfDays.toString())
            Detail("Open today", breakdown.openToday.toString())
            Detail("Missing punch-out (past dates)", breakdown.missingPunchOut.toString())
            Detail("Completed extra-work dates", breakdown.completedExtraWorkDays.toString())
            Detail("Recorded overtime", "${overtimeHours}h ${overtimeMinutes}m")
            Text(
                "Completed punches count as worked days only when marked full or half. " +
                    "A late arrival or leave can overlap another count.",
                color = Muted,
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}
