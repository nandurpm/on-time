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
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun DailyNotice(context: Context, foreground: Boolean, open: Int, enabled: Boolean) {
    val preferences = remember(context) { context.getSharedPreferences("daily_notice", Context.MODE_PRIVATE) }
    var displayed by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(foreground, open, enabled) {
        if (!foreground || !enabled) {
            displayed = null
            return@LaunchedEffect
        }
        val today = noticeDate(Instant.now()).toString()
        if (preferences.getString("shown_on", null) == today) return@LaunchedEffect
        val bitmap = withTimeoutOrNull(5_000) { DailyNoticeSource.load() } ?: return@LaunchedEffect
        if (noticeDate(Instant.now()).toString() != today) return@LaunchedEffect
        preferences.edit().putString("shown_on", today).apply()
        displayed = bitmap
    }
    val bitmap = displayed ?: return
    val close = { displayed = null }
    Dialog(onDismissRequest = close) {
        Surface(shape = MaterialTheme.shapes.large) {
            Column(
                Modifier.fillMaxWidth().padding(12.dp).verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val height = (LocalConfiguration.current.screenHeightDp * 0.65f).dp
                Image(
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
