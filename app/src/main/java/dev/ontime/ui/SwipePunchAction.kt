package dev.ontime.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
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

internal enum class PunchSwipeKind { IN, OUT }

internal data class PunchSwipeColors(
    val track: Color,
    val handle: Color,
    val readyHandle: Color,
    val onHandle: Color,
)

internal fun punchSwipeColors(kind: PunchSwipeKind, dark: Boolean): PunchSwipeColors = when (kind) {
    PunchSwipeKind.IN -> if (dark) {
        PunchSwipeColors(Color(0xFF193D2C), Color(0xFF7DDEA9), Color(0xFFA8F2C4), Color(0xFF0B2C1B))
    } else {
        PunchSwipeColors(Color(0xFFE2F5E9), Color(0xFF176539), Color(0xFF104D2A), Color.White)
    }
    PunchSwipeKind.OUT -> if (dark) {
        PunchSwipeColors(Color(0xFF492327), Color(0xFFFF9B9F), Color(0xFFFFB8BA), Color(0xFF470D13))
    } else {
        PunchSwipeColors(Color(0xFFFFE8E8), Color(0xFFA7252E), Color(0xFF811C25), Color.White)
    }
}

/** The visible action needs a drag; a screen-reader action opens a separate confirmation. */
@Composable
internal fun SwipePunchAction(
    label: String,
    kind: PunchSwipeKind,
    enabled: Boolean,
    saving: Boolean = false,
    onAccessiblePunch: () -> Unit,
    onPunch: () -> Unit,
) {
    val callback by rememberUpdatedState(onPunch)
    val haptic by rememberUpdatedState(LocalHapticFeedback.current)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    var progress by remember(label, enabled) { mutableFloatStateOf(0f) }
    val handle = 48.dp
    val inset = 6.dp
    val shape = RoundedCornerShape(24.dp)
    val colors = MaterialTheme.colorScheme
    val punchColors = punchSwipeColors(kind, dark = colors.surface.luminance() < .5f)
    val settled by animateFloatAsState(
        targetValue = progress,
        animationSpec = if (progress > 0f || !enabled) snap() else tween(durationMillis = 180),
        label = "Punch handle",
    )
    val dragOffset = if (progress > 0f) progress else settled
    val ready = punchSwipeComplete(progress)
    val action = label.lowercase(Locale.ENGLISH)
    val hint = when {
        saving -> if (kind == PunchSwipeKind.IN) "Punching in…" else "Punching out…"
        !enabled -> "Swipe unavailable"
        ready -> "Release to $action"
        progress > 0f -> "${(progress * 100).roundToInt()}% · Keep swiping"
        rtl -> "Swipe left to $action"
        else -> "Swipe to $action"
    }

    Column(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
        contentDescription = label
        if (saving) stateDescription = hint
        if (enabled) customActions = listOf(CustomAccessibilityAction("Confirm $label") {
            onAccessiblePunch()
            true
        }) else disabled()
    }, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth().testTag("punch-swipe-track")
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
            color = if (enabled || saving) punchColors.track else colors.surfaceVariant,
            contentColor = colors.onSurfaceVariant,
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(inset)) {
                val width = (maxWidth - handle).coerceAtLeast(0.dp)
                if (saving) {
                    Row(Modifier.align(Alignment.Center).padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(20.dp).clearAndSetSemantics {},
                            color = punchColors.handle, strokeWidth = 2.dp)
                        Text(hint, color = punchColors.handle, fontWeight = FontWeight.Bold,
                            modifier = Modifier.clearAndSetSemantics {})
                    }
                } else {
                    if (dragOffset > 0f) {
                        Box(Modifier.align(Alignment.CenterStart)
                            .width(handle + width * dragOffset).height(handle)
                            .background(punchColors.handle.copy(alpha = .16f), shape))
                    }
                    SwipeArrow(
                        tint = if (enabled) punchColors.handle else colors.onSurfaceVariant,
                        rtl = rtl,
                        modifier = Modifier.align(Alignment.CenterEnd).padding(horizontal = 14.dp).size(20.dp),
                    )
                    if (progress == 0f) Text(
                        hint, Modifier.align(Alignment.Center).padding(horizontal = 54.dp, vertical = 8.dp)
                            .clearAndSetSemantics {},
                        color = if (enabled) punchColors.handle else colors.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center,
                    )

                    Surface(
                        modifier = Modifier.align(Alignment.CenterStart).offset(x = width * dragOffset)
                            .size(handle).testTag("punch-swipe-handle"),
                        shape = RoundedCornerShape(19.dp),
                        color = when {
                            !enabled -> colors.surface
                            ready -> punchColors.readyHandle
                            else -> punchColors.handle
                        },
                        contentColor = when {
                            !enabled -> colors.onSurfaceVariant
                            else -> punchColors.onHandle
                        },
                    ) {
                        val tint = LocalContentColor.current
                        Box(contentAlignment = Alignment.Center) {
                            PunchDirectionIcon(tint, rtl, kind, Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
        if (progress > 0f) {
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).clearAndSetSemantics {},
                contentAlignment = Alignment.Center) {
                Text(hint, style = MaterialTheme.typography.labelMedium, color = punchColors.handle,
                    fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            }
        } else if (enabled) TextButton(onClick = onAccessiblePunch, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text("$label with confirmation")
        }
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

@Composable
private fun PunchDirectionIcon(tint: Color, rtl: Boolean, kind: PunchSwipeKind, modifier: Modifier) {
    Canvas(modifier) {
        val entranceOnLeft = (kind == PunchSwipeKind.IN) != rtl
        val leftEdge = if (entranceOnLeft) .43f else .57f
        val backEdge = if (entranceOnLeft) .83f else .17f
        val stroke = 2.dp.toPx()
        val top = size.height * .18f
        val bottom = size.height * .82f
        drawLine(tint, Offset(size.width * leftEdge, top), Offset(size.width * backEdge, top), stroke)
        drawLine(tint, Offset(size.width * backEdge, top), Offset(size.width * backEdge, bottom), stroke)
        drawLine(tint, Offset(size.width * backEdge, bottom), Offset(size.width * leftEdge, bottom), stroke)
        val from = size.width * if (rtl) .89f else .11f
        val to = size.width * if (rtl) .33f else .67f
        val shoulder = size.width * .50f
        drawLine(tint, Offset(from, center.y), Offset(to, center.y), stroke)
        drawLine(tint, Offset(shoulder, size.height * .34f), Offset(to, center.y), stroke)
        drawLine(tint, Offset(shoulder, size.height * .66f), Offset(to, center.y), stroke)
    }
}
