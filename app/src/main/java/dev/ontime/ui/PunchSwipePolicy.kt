package dev.ontime.ui

internal fun advancePunchSwipe(progress: Float, distance: Float, width: Int, rtl: Boolean): Float {
    if (width <= 0 || !distance.isFinite()) return progress
    val forward = if (rtl) -distance else distance
    return (progress + forward / (width * .72f).coerceAtLeast(1f)).coerceIn(0f, 1f)
}

internal fun punchSwipeComplete(progress: Float): Boolean = progress >= .78f
