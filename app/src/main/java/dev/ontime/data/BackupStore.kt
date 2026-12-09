package dev.ontime.data

import androidx.room.withTransaction
import com.google.gson.Gson
import java.time.LocalDate
import kotlinx.coroutines.flow.first

internal class BackupStore(
    private val db: LocalDb,
    private val json: Gson,
    private val validateSettings: (Map<String, String>) -> Unit,
    private val recalculate: suspend (LocalDate) -> Unit,
) {
    private val dao = db.records()

    suspend fun backup(reminderPreferences: Map<String, String>? = null): String = db.withTransaction {
        json.toJson(Snapshot(1,dao.allDays(),dao.profile().first(),dao.settingsNow(),dao.holidays().first(),
            dao.allLeaves(),dao.corrections().first(),dao.allEvents(),dao.revisions(),dao.metadata(),
            dao.conflicts().first(),dao.archive().first(),dao.punchEvents(),reminderPreferences))
    }

    suspend fun restore(backup:String): Map<String, String>? = db.withTransaction {
        require(backup.length <= MAX_BACKUP_CHARS) { "Backup exceeds the restore size limit." }
        val snapshot=requireNotNull(json.fromJson(backup,Snapshot::class.java))
        require(snapshot.version==1) { "Unsupported backup format." }
        val owner = dao.meta("owner")
        val backupOwner = snapshot.meta.singleOrNull()?.takeIf { it.name == "owner" }?.value
        require(snapshot.meta.isEmpty() || backupOwner != null) { "Invalid backup owner." }
        require(backupOwner == owner) {
            if (backupOwner == null) "Restore this local backup from the signed-out profile."
            else "Sign in to the account that created this backup before restoring it."
        }
        require(dao.allDays().isEmpty() && dao.profile().first()==null && dao.allLeaves().isEmpty() &&
            dao.settingsNow().isEmpty() && dao.allEvents().isEmpty() && dao.revisions().isEmpty() &&
            dao.corrections().first().isEmpty() ) { "Restore requires a fresh local database." }
        val settings = snapshot.settings.associate { it.name to it.value }
        require(settings.size == snapshot.settings.size) { "Backup contains duplicate settings." }
        validateSettings(settings)
        require(snapshot.days.distinctBy { it.date }.size == snapshot.days.size) { "Backup contains duplicate attendance dates." }
        require(snapshot.holidays.distinctBy { it.date }.size == snapshot.holidays.size) { "Backup contains duplicate holidays." }
        require(snapshot.leave.distinctBy { it.date }.size == snapshot.leave.size) { "Backup contains duplicate leave dates." }
        validateEvents(snapshot)
        snapshot.punchEvents.orEmpty().forEach { dao.insertEvent(it) }
        snapshot.days.forEach { require(it.inAt!=null); LocalDate.parse(it.date); dao.put(it) }
        snapshot.profile?.let { require(it.key=="profile"); dao.put(it) }
        snapshot.settings.forEach { dao.put(it) }
        snapshot.holidays.forEach { LocalDate.parse(it.date);dao.put(it) }
        snapshot.leave.forEach { require(it.halfDays in 1..2);dao.put(it) }
        snapshot.corrections.forEach { dao.put(it) }
        snapshot.events.forEach { require(it.sequence>0);dao.enqueue(it) }
        snapshot.revisions.forEach { dao.put(it) }
        snapshot.meta.forEach { require(it.name=="owner");dao.put(it) }
        snapshot.conflicts.forEach { dao.put(it) }
        snapshot.archive.forEach { dao.put(it) }
        snapshot.days.map { LocalDate.parse(it.date).withDayOfMonth(1) }.distinct().forEach { recalculate(it) }
        snapshot.reminderPreferences
    }

    private fun validateEvents(snapshot: Snapshot) {
        require(snapshot.events.distinctBy { it.id }.size == snapshot.events.size) {
            "Backup contains duplicate pending edit IDs."
        }
        require(snapshot.events.distinctBy { it.sequence }.size == snapshot.events.size) {
            "Backup contains duplicate pending edit sequences."
        }
        require(snapshot.events.all { event ->
            event.sequence > 0 && event.key.isNotBlank() &&
                if (event.kind == "correction") event.stream.startsWith("day/")
                else event.stream == "${event.kind}/${event.key}"
        }) { "Backup contains an invalid pending edit stream." }
        val events = snapshot.punchEvents.orEmpty()
        require(events.distinctBy { it.id }.size == events.size) {
            "Backup contains duplicate punch event IDs."
        }
        val days = snapshot.days.associateBy { it.date }
        require(events.all { event ->
            event.kind in setOf("IN", "OUT") && event.date in days &&
                ((event.kind == "IN" && event.at == days.getValue(event.date).inAt) ||
                    (event.kind == "OUT" && event.at == days.getValue(event.date).outAt))
        }) { "Backup contains a punch event that does not match its attendance day." }
    }

}

internal const val MAX_BACKUP_CHARS = 40_000_000

private data class Snapshot(val version:Int,val days:List<Day>,val profile:Profile?,val settings:List<Setting>,
    val holidays:List<Holiday>,val leave:List<Leave>,val corrections:List<Correction>,val events:List<Mutation>,
    val revisions:List<Revision>,val meta:List<Meta>,val conflicts:List<Conflict>,val archive:List<ArchivedEdit>,val punchEvents:List<PunchEvent>?,val reminderPreferences:Map<String,String>?)
