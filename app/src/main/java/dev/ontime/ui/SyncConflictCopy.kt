package dev.ontime.ui

internal data class SyncConflictCopy(
    val heading: String,
    val summary: String,
    val reviewAction: String,
    val confirmation: String,
    val confirmAction: String,
    val success: String,
)

internal fun syncConflictCopy(kind: String): SyncConflictCopy = when (kind) {
    "day_void" -> SyncConflictCopy(
        heading = "Attendance removed in cloud",
        summary = "Review the removal before changing your local attendance.",
        reviewAction = "Review cloud removal",
        confirmation = "Applying the cloud removal removes this day's local attendance and archives pending edits. Cancel leaves the entry unchanged.",
        confirmAction = "Apply cloud removal",
        success = "Cloud removal applied",
    )
    "missing" -> SyncConflictCopy(
        heading = "No matching cloud record",
        summary = "There is no cloud copy to restore for this entry.",
        reviewAction = "Review missing record",
        confirmation = "Archiving moves pending local edits into the archive and removes the unresolved local record. Cancel leaves the entry unchanged.",
        confirmAction = "Archive local edit",
        success = "Local edit archived",
    )
    else -> SyncConflictCopy(
        heading = "Local and cloud changes differ",
        summary = "Review the cloud version before applying it.",
        reviewAction = "Review conflict",
        confirmation = "Applying the cloud copy replaces the local record and archives pending edits. Cancel leaves the entry unchanged.",
        confirmAction = "Apply cloud copy",
        success = "Cloud copy applied",
    )
}
