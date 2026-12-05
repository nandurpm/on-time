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
import dev.ontime.device.noticeDate
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun DailyNotice(context: Context, foreground: Boolean, open: Int, enabled: Boolean) {
    val day by produceState(noticeDate(Instant.now()), foreground) {
        while (foreground) {
            value = noticeDate(Instant.now())
            delay(1_000)
        }
    }
    DailyNoticeDialog(context, foreground, open, enabled, day, { noticeDate(Instant.now()) }, DailyNoticeSource::load)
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
) {
    val preferences = remember(context) { context.getSharedPreferences("daily_notice", Context.MODE_PRIVATE) }
    var image by remember(day) { mutableStateOf<Bitmap?>(null) }
    var displayed by remember(day) { mutableStateOf(false) }
    LaunchedEffect(foreground, open, enabled, day) {
        if (!foreground || !enabled) {
            displayed = false
            return@LaunchedEffect
        }
        val today = day.toString()
        if (preferences.getString("shown_on", null) == today) return@LaunchedEffect
        val bitmap = withTimeoutOrNull(5_000) { loadImage() }
        if (currentDay() != day) return@LaunchedEffect
        image = bitmap
        preferences.edit().putString("shown_on", today).apply()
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
                    Text("ON TIME daily notice", style = MaterialTheme.typography.titleMedium)
                    Text("Review today’s shift and remember to record your punches.")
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
