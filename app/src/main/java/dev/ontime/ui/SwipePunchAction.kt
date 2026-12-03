package dev.ontime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlin.math.roundToInt

internal fun advanceSwipeHandle(progress: Float, delta: Float, travelPx: Float, rtl: Boolean): Float {
    if (!delta.isFinite() || !travelPx.isFinite() || travelPx <= 0f) return progress
    val signedDistance = if (rtl) -delta else delta
    return (progress + signedDistance / travelPx).coerceIn(0f, 1f)
}

/** The visible action needs a drag; a screen-reader action opens a separate confirmation. */
@Composable
internal fun SwipePunchAction(label: String, enabled: Boolean, onAccessiblePunch: () -> Unit, onPunch: () -> Unit) {
    val callback by rememberUpdatedState(onPunch)
    val haptic by rememberUpdatedState(LocalHapticFeedback.current)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var progress by remember(label, enabled) { mutableFloatStateOf(0f) }
    val handle = 48.dp
    val inset = 6.dp
    val shape = RoundedCornerShape(24.dp)
    val colors = MaterialTheme.colorScheme
    val ready = punchSwipeComplete(progress)
    val action = label.lowercase(Locale.ENGLISH)
    val hint = when {
        !enabled -> "Swipe unavailable"
        ready -> "Release to $action"
        progress > 0f -> "${(progress * 100).roundToInt()}% · Keep swiping"
        rtl -> "Swipe left to $action"
        else -> "Swipe right to $action"
    }

    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
        contentDescription = label
        if (enabled) customActions = listOf(CustomAccessibilityAction("Confirm $label") {
            onAccessiblePunch()
            true
        }) else disabled()
    }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth()
                .pointerInput(enabled, rtl, label) {
                    if (!enabled) return@pointerInput
                    var signaled = false
                    detectHorizontalDragGestures(
                        onDragStart = { progress = 0f; signaled = false },
                        onDragCancel = { progress = 0f },
                        onDragEnd = {
                            val reachedThreshold = punchSwipeComplete(progress)
                            progress = 0f
                            if (reachedThreshold) callback()
                        },
                        onHorizontalDrag = { change, distance ->
                            change.consume()
                            val width = size.width - handle.toPx() - 2 * inset.toPx()
                            progress = advanceSwipeHandle(progress, distance, width, rtl)
                            if (!signaled && punchSwipeComplete(progress)) {
                                signaled = true
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            }
                        },
                    )
                },
            shape = shape,
            color = if (enabled) colors.primaryContainer else colors.surfaceVariant,
            contentColor = colors.onPrimaryContainer,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(inset)) {
                val width = (maxWidth - handle).coerceAtLeast(0.dp)
                if (progress > 0f) {
                    Box(Modifier.align(Alignment.CenterStart)
                        .width(handle + width * progress).height(handle)
                        .background(colors.primary.copy(alpha = .16f), shape))
                }
                SwipeArrow(
                    tint = colors.onSurfaceVariant,
                    rtl = rtl,
                    modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = 14.dp).size(20.dp),
                )
                // Direct drag offset; no interpolation or repeating animation.
                Surface(
                    modifier = Modifier.align(Alignment.CenterStart).offset(x = width * progress).size(handle),
                    shape = RoundedCornerShape(19.dp),
                    color = when {
                        !enabled -> colors.surface
                        ready -> colors.tertiary
                        else -> colors.primary
                    },
                    contentColor = when {
                        !enabled -> colors.onSurfaceVariant
                        ready -> colors.onTertiary
                        else -> colors.onPrimary
                    },
                ) {
                    val tint = LocalContentColor.current
                    Box(contentAlignment = Alignment.Center) {
                        SwipeArrow(tint, rtl, Modifier.size(23.dp))
                    }
                }
            }
        }
        Text(
            hint,
            modifier = Modifier.padding(horizontal = 4.dp).clearAndSetSemantics {},
            style = MaterialTheme.typography.bodySmall,
            fontWeight = if (ready) FontWeight.Bold else FontWeight.Normal,
            color = if (ready) colors.primary else colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun SwipeArrow(tint: Color, rtl: Boolean, modifier: Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        val tip = if (rtl) .22f else .78f
        val tail = if (rtl) .79f else .21f
        val elbow = if (rtl) .44f else .56f
        drawLine(tint, Offset(w * tail, h * .5f), Offset(w * tip, h * .5f), stroke)
        drawLine(tint, Offset(w * elbow, h * .28f), Offset(w * tip, h * .5f), stroke)
        drawLine(tint, Offset(w * tip, h * .5f), Offset(w * elbow, h * .72f), stroke)
    }
}
