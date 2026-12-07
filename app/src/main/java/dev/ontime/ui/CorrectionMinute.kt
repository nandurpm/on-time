package dev.ontime.ui

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** A minute picker must not discard a saved timestamp's seconds, milliseconds or offset. */
internal fun correctionMinute(original: Long?, selected: LocalDateTime, zone: ZoneId): Long? {
    if (original != null) {
        val saved = Instant.ofEpochMilli(original).atZone(zone).toLocalDateTime()
        if (saved.truncatedTo(ChronoUnit.MINUTES) == selected) return original
    }
    // Keep the existing choice of the first offset if a newly selected minute is ambiguous.
    return zone.rules.getValidOffsets(selected).firstOrNull()?.let { selected.toInstant(it).toEpochMilli() }
}
