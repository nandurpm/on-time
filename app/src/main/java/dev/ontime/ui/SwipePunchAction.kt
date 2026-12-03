package dev.ontime.ui

import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/** Optional gesture path. The adjacent real Button remains available to TalkBack and switch access. */
@Composable
internal fun SwipePunchAction(label: String, enabled: Boolean, onPunch: () -> Unit) {
    val callback by rememberUpdatedState(onPunch)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var progress by remember(label, enabled) { mutableFloatStateOf(0f) }
    Surface(
        modifier = Modifier.fillMaxWidth()
            .clearAndSetSemantics {}
            .pointerInput(enabled, rtl, label) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { progress = 0f },
                    onDragCancel = { progress = 0f },
                    onDragEnd = {
                        val reachedEnd = punchSwipeComplete(progress)
                        progress = 0f
                        if (reachedEnd) callback()
                    },
                    onHorizontalDrag = { change, distance ->
                        change.consume()
                        progress = advancePunchSwipe(progress, distance, size.width, rtl)
                    },
                )
            },
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(if (rtl) "‹‹" else "››", style = MaterialTheme.typography.titleLarge)
                Text("Swipe to ${label.lowercase(java.util.Locale.ENGLISH)}", fontWeight = FontWeight.Bold)
            }
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
        }
    }
}
