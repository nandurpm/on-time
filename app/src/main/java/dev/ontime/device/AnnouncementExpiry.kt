package dev.ontime.device

/** Reject missing, malformed, or elapsed absolute cutoffs before displaying a timed message. */
internal fun announcementIsCurrent(expiry: String?, now: Long): Boolean =
    expiry?.toLongOrNull()?.let { it > now } ?: false
