package dev.ontime.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ontime.data.Store
import dev.ontime.device.Reminders
import dev.ontime.domain.HolidaySwap
import dev.ontime.domain.holidaySwaps
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

@Composable
internal fun HolidaySwapControls(
    store: Store, settings: Map<String, String>, today: LocalDate, run: RunAction,
) {
    val context = LocalContext.current
    val swaps = remember(settings) { settings.holidaySwaps() }
    var editing by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<HolidaySwap?>(null) }
    var sunday by remember { mutableStateOf<LocalDate?>(null) }
    var holiday by remember { mutableStateOf<LocalDate?>(null) }
    var extend by remember { mutableStateOf(false) }
    var original by remember { mutableStateOf<HolidaySwap?>(null) }

    fun pick(initial: LocalDate, selected: (LocalDate) -> Unit) {
        DatePickerDialog(context, { _, year, month, day -> selected(LocalDate.of(year, month + 1, day)) },
            initial.year, initial.monthValue - 1, initial.dayOfMonth).show()
    }

    Text("Holiday Swap", style = MaterialTheme.typography.titleSmall)
    Text("Make one Sunday a regular shift and move the company holiday to another date. Your weekly schedule stays the same.",
        style = MaterialTheme.typography.bodySmall)
    OutlinedButton(onClick = {
        original = null
        sunday = null
        holiday = null
        extend = false
        editing = true
    }) { Text("Add holiday swap") }

    swaps.forEach { swap ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("${swap.sunday} · Sunday 8:15 AM–3:30 PM", style = MaterialTheme.typography.bodyMedium)
                Text("${swap.holiday} · Company holiday", style = MaterialTheme.typography.bodySmall)
                if (swap.extendSaturday) Text("${swap.saturday} · Saturday ends at 5:00 PM",
                    style = MaterialTheme.typography.bodySmall)
            }
            if (swap.affected.any { it >= today }) {
                TextButton(onClick = {
                    original = swap
                    sunday = swap.sunday
                    holiday = swap.holiday
                    extend = swap.extendSaturday
                    editing = true
                }) { Text("Edit") }
            }
            if (swap.affected.all { it >= today }) {
                TextButton(onClick = { removing = swap }) { Text("Remove") }
            }
        }
    }

    if (editing) {
        val working = sunday
        val replacement = holiday
        val plan = if (working != null && replacement != null)
            runCatching { HolidaySwap(working, replacement, extend) }.getOrNull() else null
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(if (original == null) "New holiday swap" else "Edit holiday swap") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = {
                        pick(working ?: today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))) { sunday = it }
                    }) { Text("Working Sunday: ${working ?: "Choose date"}") }
                    if (working != null && working.dayOfWeek != DayOfWeek.SUNDAY) {
                        Text("Choose a Sunday.", color = MaterialTheme.colorScheme.error)
                    }
                    Text("Regular shift: 8:15 AM–3:30 PM")
                    TextButton(onClick = { pick(replacement ?: today) { holiday = it } }) {
                        Text("Replacement holiday: ${replacement ?: "Choose date"}")
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = extend, onCheckedChange = { extend = it })
                        Text("Extend the preceding Saturday to 5:00 PM")
                    }
                    if (working != null && replacement != null && plan == null && working.dayOfWeek == DayOfWeek.SUNDAY) {
                        Text("Choose a different date for the replacement holiday.", color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = plan != null, onClick = {
                    val saved = requireNotNull(plan)
                    run("Holiday swap saved") {
                        store.saveHolidaySwap(saved, original)
                        Reminders.schedule(context)
                        editing = false
                    }
                }) { Text("Save swap") }
            },
            dismissButton = { TextButton(onClick = { editing = false }) { Text("Cancel") } },
        )
    }

    removing?.let { swap ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove holiday swap?") },
            text = { Text("These dates return to their existing calendar and weekly rules. Recorded attendance is not changed.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    run("Holiday swap removed") {
                        store.removeHolidaySwap(swap.sunday)
                        Reminders.schedule(context)
                    }
                }) { Text("Remove swap") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Keep swap") } },
        )
    }
}
