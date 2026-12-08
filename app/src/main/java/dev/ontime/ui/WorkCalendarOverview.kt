package dev.ontime.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import dev.ontime.data.Holiday
import dev.ontime.domain.PlannedWorkDay
import dev.ontime.domain.PlannedWorkDayKind
import dev.ontime.domain.previewWorkMonth
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Lists the actual configured schedule before any attendance is recorded. */
@Composable
internal fun WorkCalendarOverview(settings: Map<String, String>, holidays: List<Holiday>, today: LocalDate) {
    val context = LocalContext.current
    val clock = clockFormatFor(context)
    var dateText by rememberSaveable { mutableStateOf(today.toString()) }
    val chosen = LocalDate.parse(dateText)
    val month = YearMonth.from(chosen)
    val enabledHolidays = remember(holidays) { holidays.filter { it.enabled }.associate { it.date to it.name } }
    val days = remember(month, settings, enabledHolidays) { previewWorkMonth(month, settings, enabledHolidays) }
    val day = days[chosen.dayOfMonth - 1]
    val longDate = DateTimeFormatter.ofPattern("EEEE, d MMMM yyyy", Locale.ENGLISH)
    val shortDate = DateTimeFormatter.ofPattern("EEE, d MMM", Locale.ENGLISH)
    val monthName = month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH))

    fun moveMonth(delta: Long) {
        val next = month.plusMonths(delta)
        dateText = next.atDay(chosen.dayOfMonth.coerceAtMost(next.lengthOfMonth())).toString()
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Schedule preview", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
        Text("Planned shifts only. This does not change existing attendance.", style = MaterialTheme.typography.bodySmall)
        Text(monthName, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { moveMonth(-1) }) { Text("Previous month") }
            TextButton(onClick = { moveMonth(1) }) { Text("Next month") }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedButton(onClick = { dateText = today.toString() }) { Text("Today") }
            TextButton(onClick = {
                DatePickerDialog(context, { _, year, monthIndex, dayNumber ->
                    dateText = LocalDate.of(year, monthIndex + 1, dayNumber).toString()
                }, chosen.year, chosen.monthValue - 1, chosen.dayOfMonth).show()
            }) { Text("Choose date") }
        }
        Text(
            "${days.count { it.isScheduledShift }} shift days · ${days.count { it.isHoliday }} holidays · " +
                "${days.count { it.kind == PlannedWorkDayKind.WEEKLY_OFF }} weekly off",
            style = MaterialTheme.typography.bodySmall,
        )
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val gridWidth = maxOf(maxWidth, 336.dp)
            val needsScroll = maxWidth < gridWidth
            Column {
                if (needsScroll) Text("Swipe sideways to see all dates.", style = MaterialTheme.typography.bodySmall)
                Column(
                    if (needsScroll) Modifier.horizontalScroll(rememberScrollState()).width(gridWidth)
                    else Modifier.fillMaxWidth(),
                ) {
                    Row {
                        listOf("M", "T", "W", "T", "F", "S", "S").forEach { label ->
                            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.clearAndSetSemantics { })
                            }
                        }
                    }
                    val offset = month.atDay(1).dayOfWeek.value - 1
                    repeat((offset + days.size + 6) / 7) { week ->
                        Row {
                            repeat(7) { column ->
                                val cell = days.getOrNull(week * 7 + column - offset)
                                if (cell == null) {
                                    Box(Modifier.weight(1f).heightIn(min = 48.dp))
                                } else {
                                    val picked = cell.date == chosen
                                    val todayLabel = if (cell.date == today) ", today" else ""
                                    val badge = cell.kind.badge()
                                    val colors = MaterialTheme.colorScheme
                                    val background = when {
                                        picked -> colors.primaryContainer
                                        cell.isHoliday -> colors.tertiaryContainer
                                        cell.kind == PlannedWorkDayKind.WORKING_SUNDAY ||
                                            cell.kind == PlannedWorkDayKind.EXTENDED_SATURDAY -> colors.secondaryContainer
                                        else -> Color.Transparent
                                    }
                                    val foreground = when (background) {
                                        colors.primaryContainer -> colors.onPrimaryContainer
                                        colors.tertiaryContainer -> colors.onTertiaryContainer
                                        colors.secondaryContainer -> colors.onSecondaryContainer
                                        else -> colors.onSurface
                                    }
                                    Column(
                                        Modifier.weight(1f).heightIn(min = 48.dp)
                                            .padding(1.dp)
                                            .background(background, RoundedCornerShape(8.dp))
                                            .clickable(role = Role.Button) { dateText = cell.date.toString() }
                                            .semantics {
                                                contentDescription = "${cell.date.format(longDate)}, ${cell.kind.label()}$todayLabel"
                                                selected = picked
                                            }
                                            .padding(vertical = 4.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                    ) {
                                        Text(cell.date.dayOfMonth.toString(), color = foreground,
                                            modifier = Modifier.clearAndSetSemantics { },
                                            style = MaterialTheme.typography.bodySmall,
                                            textDecoration = if (cell.date == today) TextDecoration.Underline else null)
                                        if (badge.isNotEmpty()) Text(badge, color = foreground, style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.clearAndSetSemantics { })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Text("H = holiday, S = holiday swap, E = extended shift, O = weekly off",
            style = MaterialTheme.typography.bodySmall)
        Text(chosen.format(longDate), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        Text(day.kind.label(), style = MaterialTheme.typography.bodyMedium)
        if (day.isScheduledShift) {
            val start = day.start
            val end = day.end
            Text(if (start != null && end != null) "${start.format(clock)}–${end.format(clock)}"
                else "Check the start and end in Work schedule & rules.")
        }
        day.holidayName?.takeIf(String::isNotBlank)?.let { Text(it) }
        day.partnerDate?.let { linked ->
            val label = when (day.kind) {
                PlannedWorkDayKind.WORKING_SUNDAY -> "Replacement holiday"
                PlannedWorkDayKind.SWAPPED_HOLIDAY -> "Working Sunday"
                else -> "Linked working Sunday"
            }
            Text("$label: ${linked.format(shortDate)}", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun PlannedWorkDayKind.label(): String = when (this) {
    PlannedWorkDayKind.REGULAR_SHIFT -> "Regular shift"
    PlannedWorkDayKind.WEEKLY_OFF -> "Weekly off"
    PlannedWorkDayKind.COMPANY_HOLIDAY -> "Company holiday"
    PlannedWorkDayKind.SWAPPED_HOLIDAY -> "Replacement company holiday"
    PlannedWorkDayKind.WORKING_SUNDAY -> "Working Sunday (holiday swap)"
    PlannedWorkDayKind.EXTENDED_SATURDAY -> "Extended Saturday (holiday swap)"
}

private fun PlannedWorkDayKind.badge(): String = when (this) {
    PlannedWorkDayKind.REGULAR_SHIFT -> ""
    PlannedWorkDayKind.WEEKLY_OFF -> "O"
    PlannedWorkDayKind.COMPANY_HOLIDAY -> "H"
    PlannedWorkDayKind.SWAPPED_HOLIDAY, PlannedWorkDayKind.WORKING_SUNDAY -> "S"
    PlannedWorkDayKind.EXTENDED_SATURDAY -> "E"
}
