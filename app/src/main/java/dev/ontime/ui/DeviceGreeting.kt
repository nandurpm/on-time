package dev.ontime.ui

import java.time.Instant
import java.time.ZoneId

/** Display only: the attendance ledger continues to use the configured work timezone. */
internal fun deviceGreeting(at: Instant, deviceZone: ZoneId = ZoneId.systemDefault()): String =
    when (at.atZone(deviceZone).hour) {
        in 5..11 -> "Good morning"
        in 12..16 -> "Good afternoon"
        in 17..20 -> "Good evening"
        else -> "Good night"
    }
