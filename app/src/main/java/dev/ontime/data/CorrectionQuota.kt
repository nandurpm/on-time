package dev.ontime.data

import dev.ontime.domain.CorrectionPolicy
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

/** Same accounting window as Supabase ontime_write, regardless of the work or device timezone. */
internal object CorrectionQuota {
    const val limit = CorrectionPolicy.MONTHLY_LIMIT
    val zone: ZoneId = ZoneId.of("Asia/Kolkata")

    fun monthAt(epochMs: Long): YearMonth =
        YearMonth.from(Instant.ofEpochMilli(epochMs).atZone(zone))

    fun startOf(month: YearMonth): Long =
        month.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()

    fun remaining(used: Int): Int = (limit - used).coerceAtLeast(0)
}
