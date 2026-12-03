package dev.ontime.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import dev.ontime.data.Holiday
import dev.ontime.data.Store
import dev.ontime.device.Reminders
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Parses a calendar CSV row including escaped quotes, commas and UTF-8 greetings. */
private fun fields(line: String): List<String> {
    val result = mutableListOf<String>()
    val current = StringBuilder()
    var quoted = false
    var i = 0
    while (i < line.length) {
        val c = line[i++]
        when {
            c == '"' && quoted && i < line.length && line[i] == '"' -> {
                current.append(c)
                i++
            }
            c == '"' -> quoted = !quoted
            c == ',' && !quoted -> {
                result += current.toString().trim()
                current.clear()
            }
            else -> current.append(c)
        }
    }
    require(!quoted) { "Unclosed quote in calendar CSV." }
    result += current.toString().trim()
    return result
}

@Composable
fun CalendarImport(store: Store, run: RunAction) {
    val context = LocalContext.current
    var preview by remember { mutableStateOf(emptyList<Holiday>()) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                run("") {
                    preview =
                        withContext(Dispatchers.IO) {
                            requireNotNull(context.contentResolver.openInputStream(uri))
                                .bufferedReader(Charsets.UTF_8)
                                .use { reader ->
                                    val header =
                                        reader.readLine()?.removePrefix("\uFEFF")
                                            ?: error("Empty calendar file.")
                                    val cols = fields(header).map { it.lowercase() }
                                    val date = cols.indexOf("date")
                                    val name = cols.indexOf("name")
                                    val greeting = cols.indexOf("greeting")
                                    val enabled = cols.indexOf("enabled")
                                    require(date >= 0 && name >= 0) {
                                        "Include date and name columns."
                                    }
                                    reader
                                        .lineSequence()
                                        .filter { it.isNotBlank() }
                                        .take(5001)
                                        .map { line ->
                                            val row = fields(line)
                                            val d = LocalDate.parse(row[date]).toString()
                                            val n =
                                                row[name].also {
                                                    require(it.isNotBlank()) {
                                                        "Missing holiday name on $d."
                                                    }
                                                }
                                            val on =
                                                row.getOrNull(enabled)
                                                    ?.takeIf { it.isNotBlank() }
                                                    ?.let {
                                                        requireNotNull(
                                                            it.lowercase().toBooleanStrictOrNull()
                                                        ) {
                                                            "Enabled must be true or false."
                                                        }
                                                    } ?: true
                                            Holiday(d, n, row.getOrNull(greeting).orEmpty(), on)
                                        }
                                        .toList()
                                        .also { list ->
                                            require(list.size in 1..5000) {
                                                "Select a calendar with 1–5,000 dates."
                                            }
                                            require(list.distinctBy { it.date }.size == list.size) {
                                                "The CSV contains duplicate dates."
                                            }
                                        }
                                }
                        }
                }
        }
    Text(
        "CSV columns: date, name, greeting, enabled. Use YYYY-MM-DD dates. The last two columns are optional.",
        style = MaterialTheme.typography.bodySmall,
    )
    OutlinedButton(
        onClick = {
            picker.launch(
                arrayOf(
                    "text/*",
                    "application/csv",
                    "application/vnd.ms-excel",
                    "application/octet-stream",
                )
            )
        }
    ) {
        Text("Import calendar CSV")
    }
    if (preview.isNotEmpty())
        AlertDialog(
            onDismissRequest = { preview = emptyList() },
            title = { Text("Import ${preview.size} holidays?") },
            text = {
                Text(
                    "Existing entries that share these dates will be replaced. Other dates are preserved."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        run("Holiday calendar imported") {
                            store.setHolidays(preview)
                            preview = emptyList()
                            Reminders.schedule(context)
                        }
                    }
                ) {
                    Text("Import")
                }
            },
            dismissButton = { TextButton(onClick = { preview = emptyList() }) { Text("Cancel") } },
        )
}
