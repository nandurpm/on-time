package dev.ontime.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import dev.ontime.device.DailyNoticeSource
import dev.ontime.device.christmasNoticeActive
import dev.ontime.device.noticeDate
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun DailyNotice(context: Context, foreground: Boolean, open: Int, enabled: Boolean) {
    val slot by produceState(Instant.now().let { noticeDate(it) to christmasNoticeActive(it) }, foreground) {
        while (foreground) {
            val now = Instant.now()
            value = noticeDate(now) to christmasNoticeActive(now)
            delay(1_000)
        }
    }
    DailyNoticeDialog(
        context, foreground, open, enabled, slot.first, { noticeDate(Instant.now()) },
        loadImage = { if (slot.second) DailyNoticeSource.loadChristmas(context) else DailyNoticeSource.load() },
        christmas = slot.second,
        currentChristmas = { christmasNoticeActive(Instant.now()) },
    )
}

@Composable
internal fun DailyNoticeDialog(
    context: Context,
    foreground: Boolean,
    open: Int,
    enabled: Boolean,
    day: LocalDate,
    currentDay: () -> LocalDate,
    loadImage: suspend () -> Bitmap?,
    christmas: Boolean = false,
    currentChristmas: () -> Boolean = { false },
) {
    val preferences = remember(context) { context.getSharedPreferences("daily_notice", Context.MODE_PRIVATE) }
    var image by remember(day, christmas) { mutableStateOf<Bitmap?>(null) }
    var displayed by remember(day, christmas) { mutableStateOf(false) }
    LaunchedEffect(foreground, open, enabled, day, christmas) {
        if (!foreground || !enabled) {
            displayed = false
            return@LaunchedEffect
        }
        val today = day.toString()
        val seenKey = if (christmas) "christmas_2026_shown_on" else "shown_on"
        if (preferences.getString(seenKey, null) == today) return@LaunchedEffect
        val bitmap = withTimeoutOrNull(5_000) { loadImage() }
        if (currentDay() != day || currentChristmas() != christmas) return@LaunchedEffect
        image = bitmap
        preferences.edit().putString(seenKey, today).apply()
        displayed = true
    }
    if (!displayed) return
    val close = { displayed = false }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val height = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
                val bitmap = image
                if (bitmap == null) {
                    Text(if (christmas) "Merry Christmas" else "ON TIME daily notice", style = MaterialTheme.typography.titleMedium)
                    Text(if (christmas) "Wishing you a joyful Christmas from ON TIME." else "Review today’s shift and remember to record your punches.")
                } else Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = "ON TIME daily notice",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().heightIn(max = height),
                )
                TextButton(onClick = close, modifier = Modifier.align(Alignment.End)) { Text("Close") }
            }
        }
    }
}
