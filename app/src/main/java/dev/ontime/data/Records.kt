package dev.ontime.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.util.UUID

internal fun uid() = UUID.randomUUID().toString()

@Entity(tableName="days")
data class Day(@PrimaryKey val date:String, val id:String=uid(), val inAt:Long?=null,
    val outAt:Long?=null, val status:String="OPEN", val late:Boolean=false,
    val allowance:Int=0, val otMinutes:Int=0, val permissionMinutes:Int=0,
    val workedMinutes:Int=0, val extraWork:String="", val coffHalfDays:Int=0,
    val zone:String="Asia/Kolkata", val inLocation:String?=null,val outLocation:String?=null,
    val secondShift:Boolean=false,val coffValidThrough:String?=null, val rules:String="{}",val isHoliday:Boolean=false)

internal fun Day.hasLeaveConflict(leave: Leave): Boolean =
    outAt != null && (status != "HALF_DAY" || leave.halfDays != 1)

data class Fix(val latitude:Double,val longitude:Double,val accuracy:Float,val capturedAt:Long,
    val provider:String?=null)

@Entity(tableName="profiles")
data class Profile(val name:String="", val phone:String="", val company:String="", val employeeId:String="",
    val designation:String="",val photo:String="",@PrimaryKey val key:String="profile")

@Entity(tableName="holidays")
data class Holiday(@PrimaryKey val date:String,val name:String,val greeting:String="",val enabled:Boolean=true)

@Entity(tableName="leaves")
data class Leave(@PrimaryKey val date:String,val type:String,val halfDays:Int,val id:String=uid())

@Entity(tableName="corrections")
data class Correction(@PrimaryKey val id:String,val date:String,val at:Long,val originalIn:Long?,val originalOut:Long?,
    val correctedIn:Long,val correctedOut:Long?,val reason:String,val actionMonth:String)

@Entity(tableName="settings") data class Setting(@PrimaryKey val name:String,val value:String)
@Entity(tableName="meta") data class Meta(@PrimaryKey val name:String,val value:String)
@Entity(tableName="revisions") data class Revision(@PrimaryKey val stream:String,val version:Long)
@Entity(tableName="outbox", indices=[Index("stream"), Index(value=["id"],unique=true)])
data class Mutation(@PrimaryKey(autoGenerate=true) val sequence:Long=0,val id:String=uid(),val kind:String,
    val key:String,val stream:String,val payload:String,val baseRevision:Long,val error:String?=null)

@Entity(tableName="punch_events",indices=[Index("date")])
data class PunchEvent(@PrimaryKey val id:String,val date:String,val kind:String,val at:Long,val location:String?)

@Entity(tableName="conflicts")
data class Conflict(@PrimaryKey val stream:String,val kind:String,val key:String,val payload:String,val revision:Long)
@Entity(tableName="archived_edits")
data class ArchivedEdit(@PrimaryKey val id:String,val stream:String,val kind:String,val key:String,val payload:String,val archivedAt:Long,val issue:String?)

@Dao
interface RecordsDao {
    @Query("DELETE FROM revisions") suspend fun clearRevisions()
    @Query("DELETE FROM conflicts") suspend fun clearConflicts()
    @Query("SELECT * FROM outbox WHERE error IS NOT NULL ORDER BY sequence") fun blocked():Flow<List<Mutation>>
    @Query("SELECT * FROM punch_events ORDER BY at") suspend fun punchEvents():List<PunchEvent>
    @Insert(onConflict=OnConflictStrategy.IGNORE) suspend fun insertEvent(value:PunchEvent)
    @Query("SELECT * FROM conflicts ORDER BY stream") fun conflicts():Flow<List<Conflict>>
    @Query("SELECT * FROM conflicts WHERE stream=:stream") suspend fun conflict(stream:String):Conflict?
    @Query("SELECT * FROM archived_edits ORDER BY archivedAt DESC") fun archive():Flow<List<ArchivedEdit>>
    @Query("SELECT * FROM outbox WHERE stream=:stream ORDER BY sequence") suspend fun events(stream:String):List<Mutation>
    @Query("SELECT * FROM outbox ORDER BY sequence") suspend fun allEvents():List<Mutation>
    @Query("SELECT * FROM revisions") suspend fun revisions():List<Revision>
    @Query("SELECT * FROM meta") suspend fun metadata():List<Meta>
    @Query("DELETE FROM conflicts WHERE stream=:stream") suspend fun clearConflict(stream:String)
    @Query("DELETE FROM days WHERE date=:key") suspend fun deleteDay(key:String)
    @Query("DELETE FROM leaves WHERE date=:key") suspend fun deleteLeave(key:String)
    @Query("DELETE FROM profiles WHERE `key`=:key") suspend fun deleteProfile(key:String)
    @Query("DELETE FROM holidays WHERE date=:key") suspend fun deleteHoliday(key:String)
    @Query("DELETE FROM settings WHERE name=:key") suspend fun deleteSetting(key:String)
    @Query("DELETE FROM corrections WHERE id=:key") suspend fun deleteCorrection(key:String)
    @Upsert suspend fun put(value:Conflict)
    @Upsert suspend fun put(value:ArchivedEdit)
    @Query("SELECT * FROM days ORDER BY date DESC") fun days():Flow<List<Day>>
    @Query("SELECT * FROM days ORDER BY date") suspend fun allDays():List<Day>
    @Query("SELECT * FROM days WHERE date LIKE :prefix || '%' ORDER BY date") suspend fun month(prefix:String):List<Day>
    @Query("SELECT * FROM days WHERE outAt IS NULL AND inAt BETWEEN :since AND :now ORDER BY inAt DESC LIMIT 1")
    suspend fun recentOpenDay(since: Long, now: Long): Day?
    @Query("SELECT * FROM days WHERE date=:date") suspend fun day(date:String):Day?
    @Query("SELECT * FROM profiles WHERE key='profile'") fun profile():Flow<Profile?>
    @Query("SELECT * FROM settings") fun settings():Flow<List<Setting>>
    @Query("SELECT * FROM settings") suspend fun settingsNow():List<Setting>
    @Query("SELECT * FROM holidays ORDER BY date") fun holidays():Flow<List<Holiday>>
    @Query("SELECT * FROM holidays WHERE date=:date") suspend fun holiday(date:String):Holiday?
    @Query("SELECT * FROM leaves ORDER BY date") fun leaves():Flow<List<Leave>>
    @Query("SELECT * FROM leaves ORDER BY date") suspend fun allLeaves():List<Leave>
    @Query("SELECT * FROM corrections ORDER BY at DESC") fun corrections():Flow<List<Correction>>
    @Query("SELECT COUNT(*) FROM corrections WHERE at >= :start AND at < :end") suspend fun correctionCount(start:Long,end:Long):Int
    @Query("SELECT value FROM meta WHERE name=:name") suspend fun meta(name:String):String?
    @Query("SELECT version FROM revisions WHERE stream=:stream") suspend fun revision(stream:String):Long?
    @Query("SELECT * FROM outbox WHERE id=:id") suspend fun event(id:String):Mutation?
    @Query("SELECT * FROM outbox WHERE stream=:stream ORDER BY sequence LIMIT 1") suspend fun head(stream:String):Mutation?
    @Query("SELECT * FROM outbox o WHERE error IS NULL AND NOT EXISTS (SELECT 1 FROM outbox p WHERE p.stream=o.stream AND p.sequence<o.sequence) ORDER BY sequence LIMIT 100") suspend fun pending():List<Mutation>
    @Query("SELECT COUNT(*) FROM outbox") fun count():Flow<Int>
    @Query("SELECT COUNT(*) FROM outbox WHERE error IS NOT NULL") fun blockedCount():Flow<Int>
    @Query("DELETE FROM outbox WHERE id=:id") suspend fun remove(id:String)
    @Upsert suspend fun put(value:Day)
    @Upsert suspend fun put(value:Profile)
    @Upsert suspend fun put(value:Holiday)
    @Upsert suspend fun put(value:Leave)
    @Upsert suspend fun put(value:Setting)
    @Upsert suspend fun put(value:Correction)
    @Upsert suspend fun put(value:Meta)
    @Upsert suspend fun put(value:Revision)
    @Insert suspend fun enqueue(value:Mutation)
    @Update suspend fun update(value:Mutation)
}

@Database(entities=[Day::class,Profile::class,Holiday::class,Leave::class,Correction::class,Setting::class,Meta::class,Revision::class,Mutation::class,PunchEvent::class,Conflict::class,ArchivedEdit::class],version=1,exportSchema=true)
abstract class LocalDb:RoomDatabase() { abstract fun records():RecordsDao }
