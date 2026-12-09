package dev.ontime.data

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import dev.ontime.domain.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import java.time.*

/** A database transaction covers every record edit and its durable outbox entry. */
class Store internal constructor(private val db:LocalDb, private val clock:Clock = Clock.systemUTC(),
    internal val databaseName: String? = null) {
    private val dao = db.records()
    private val json:Gson = GsonBuilder().serializeNulls().create()
    private val backupStore = BackupStore(db, json, ::validateSettings) { recalculate(it) }
    val days = dao.days()
    internal suspend fun day(date: LocalDate): Day? = dao.day(date.toString())
    internal suspend fun recentOpenDay(at: Instant): Day? =
        dao.recentOpenDay(at.minus(Duration.ofHours(24)).toEpochMilli(), at.toEpochMilli())
    val profile = dao.profile().map { it ?: Profile() }
    val settings = dao.settings().map { rows -> rows.associate { it.name to it.value } }
    val calendarHolidays = dao.holidays()
    val holidays = calendarHolidays.combine(settings) { rows, values ->
        val swaps = values.holidaySwaps()
        if (swaps.isEmpty()) rows else {
            val working = swaps.flatMap { swap -> swap.affected.filter(swap::isWorkingOverride) }
                .map(LocalDate::toString).toSet()
            val holidays = rows.filterNot { it.date in working }.associateBy { it.date }.toMutableMap()
            swaps.forEach { swap ->
                val date = swap.holiday.toString()
                if (holidays[date]?.enabled != true) holidays[date] = Holiday(date, "Company holiday (swap)")
            }
            holidays.values.sortedBy { it.date }
        }
    }
    val leave = dao.leaves().combine(settings) { rows, values -> rows.filterNot { it.isCancelled(values) } }
    val corrections = dao.corrections()
    val pendingCount = dao.count()
    val blockedCount = dao.blockedCount()
    val blockedEdits = dao.blocked()
    val conflicts=dao.conflicts()
    val archived=dao.archive()

    private fun Leave.isCancelled(values: Map<String, String>) = values["cancelledLeave/$id"] == date

    private suspend fun activeLeaves() = config().let { values -> dao.allLeaves().filterNot { it.isCancelled(values) } }

    suspend fun cancelLeave(date: String) = db.withTransaction {
        val entry = requireNotNull(activeLeaves().firstOrNull { it.date == date }) { "Leave is already removed." }
        setting("cancelledLeave/${entry.id}", entry.date)
    }

    private suspend fun config() = dao.settingsNow().associate { it.name to it.value }
    private fun zone(values:Map<String,String>) = ZoneId.of(values["timezone"] ?: "Asia/Kolkata")
    private fun at(stamp:Long,zone:ZoneId) = Instant.ofEpochMilli(stamp).atZone(zone)
    private val settingsType = object:TypeToken<Map<String,String>>() {}.type

    private fun currentDeparturePolicy(v:Map<String,String>):Boolean =
        (v[departurePolicyKey]?.toIntOrNull() ?: 1) >= currentDepartureVersion

    private fun withCurrentDeparturePolicy(v:Map<String,String>):Map<String,String> =
        if(currentDeparturePolicy(v)) v else v + (departurePolicyKey to currentDepartureVersion.toString())

    private fun policy(v:Map<String,String>, date:LocalDate):AttendancePolicy {
        fun time(key:String,default:String) = LocalTime.parse(v[key] ?: default)
        fun number(key:String,default:Int) = v[key]?.toInt() ?: default
        val saturday = date.dayOfWeek == DayOfWeek.SATURDAY
        return AttendancePolicy(
            start=time(if(saturday) "saturdayStart" else "weekdayStart","08:15"),
            weekdayEnd=time("weekdayEnd","17:00"),saturdayEnd=time("saturdayEnd","15:30"),
            weekdayEarly=time("weekdayEarly","14:00"),saturdayEarly=time("saturdayEarly","12:45"),
            firstGraceMinutes=number("firstGraceMinutes",5),secondGraceMinutes=number("secondGraceMinutes",15),
            firstLimit=number("firstLimit",3),secondLimit=number("secondLimit",3),
            latestStart=time("latestStart","12:30"),secondShiftStart=time("secondShiftStart","11:30"),
            secondShiftEnd=time("secondShiftEnd","16:00"),secondShiftEnabled=v["secondShiftEnabled"] != "false",
            saturdayOtStart=time("saturdayOtStart","15:30"),saturdayOtMinimum=number("saturdayOtMinimum",60),
            weekdayOtMinimum=number("weekdayOtMinimum",60),breakMinutes=number("breakMinutes",0),
            workingDays=(v["workingDays"] ?: "1,2,3,4,5,6").split(",").filter { it.isNotBlank() }.map { DayOfWeek.of(it.trim().toInt()) }.toSet(),
            requireShiftEnd=currentDeparturePolicy(v)
        )
    }

    private suspend fun enqueue(kind:String,key:String,record:Any,stream:String="$kind/$key") {
        val payload = if(record is JsonObject) record.toString() else json.toJson(record)
        dao.enqueue(Mutation(kind=kind,key=key,stream=stream,payload=payload,baseRevision=dao.revision(stream) ?: 0L))
    }
    suspend fun saveProfile(value:Profile) = db.withTransaction {
        require(value.key=="profile")
        dao.put(value)
        enqueue("profile","profile",value.copy(photo=""))
    }
    private suspend fun validateSetting(key: String, value: String) {
        require(key.isNotBlank() && key.length <= 100 && value.length <= 2048)
        validateSettings(config() + (key to value))
    }

    private fun validateSettings(next: Map<String, String>) {
        require(next.all { (key, value) -> key.isNotBlank() && key.length <= 100 && value.length <= 2048 })
        zone(next)
        for (date in listOf(LocalDate.of(2026, 1, 2), LocalDate.of(2026, 1, 3))) {
            val schedule = policy(next, date)
            require(schedule.start < schedule.end(date)) { "Shift end must be after shift start." }
            require(schedule.latestStart >= schedule.start) { "Last Punch In must be at or after shift start." }
        }
        next[HOLIDAY_SWAPS_KEY]?.let { require(encodeHolidaySwaps(decodeHolidaySwaps(it)) == it) }
        next["annualCL"]?.let { require(it.toDouble().let { days -> days.isFinite() && days >= 0 }) }
        next["coffExpiryDays"]?.let { require(it.isEmpty() || it.toLong() in 1..36500) }
        next["coffMinutesPerDay"]?.let { require(it.isEmpty() || it.toInt() > 0) }
    }

    suspend fun setting(key: String, value: String) = db.withTransaction {
        validateSetting(key, value)
        val row = Setting(key, value)
        val previous = if (key == HOLIDAY_SWAPS_KEY) config()[key].orEmpty() else null
        dao.put(row)
        if (previous == null) enqueue("setting", key, row)
        else enqueue("setting", key, json.toJsonTree(row).asJsonObject.apply {
            addProperty("calendarBase", previous)
        })
    }

    /** Rebase independent changes onto the latest cloud value while retaining the audit trail. */
    internal suspend fun mergeHolidaySwapConflict(payload: String, revision: Long): Boolean = db.withTransaction {
        val key = HOLIDAY_SWAPS_KEY
        val stream = "setting/$key"
        val edits = dao.events(stream)
        if (edits.isEmpty() || revision <= (dao.revision(stream) ?: 0)) return@withTransaction false
        val merge = runCatching {
            val original = JsonParser.parseString(edits.first().payload).asJsonObject.get("calendarBase")?.asString
                ?: return@withTransaction false
            val remote = json.fromJson(payload, Setting::class.java)
            require(remote.name == key)
            val merged = mergeHolidaySwaps(original, config()[key].orEmpty(), remote.value)
            validateSetting(key, merged)
            merged to remote.value
        }.getOrElse {
            if (it is kotlinx.coroutines.CancellationException) throw it
            return@withTransaction false
        }
        val (merged, remote) = merge
        for (edit in edits) {
            dao.put(ArchivedEdit(edit.id, stream, edit.kind, edit.key, edit.payload, clock.millis(), "Merged calendar edit"))
            dao.remove(edit.id)
        }
        dao.put(Setting(key, merged))
        dao.put(Revision(stream, revision))
        dao.clearConflict(stream)
        if (merged != remote) enqueue("setting", key, json.toJsonTree(Setting(key, merged)).asJsonObject.apply {
            addProperty("calendarBase", remote)
        })
        true
    }

    private suspend fun checkUnrecordedSwapDates(dates: Set<LocalDate>, values: Map<String, String>) {
        val today = at(clock.millis(), zone(values)).toLocalDate()
        require(dates.all { it >= today }) { "A holiday swap cannot change past dates." }
        val leaves = activeLeaves().map { it.date }.toSet()
        for (date in dates) {
            require(dao.day(date.toString()) == null && date.toString() !in leaves) {
                "A holiday swap cannot change a date with recorded punches or leave."
            }
        }
    }

    internal suspend fun saveHolidaySwap(swap: HolidaySwap, original: HolidaySwap? = null) = db.withTransaction {
        val values = config()
        val swaps = values.holidaySwaps()
        if (original != null) require(original in swaps) { "This swap changed. Reopen it before editing." }
        val updated = swaps.filterNot { it == original } + swap
        val encoded = encodeHolidaySwaps(updated)
        val changed = (original?.affected.orEmpty() + swap.affected).filter { date ->
            (original?.isWorkingOverride(date) == true) != swap.isWorkingOverride(date) ||
                (original?.holiday == date) != (swap.holiday == date)
        }.toSet()
        if (changed.isEmpty()) return@withTransaction
        checkUnrecordedSwapDates(changed, values)
        if (original?.holiday != swap.holiday) {
            require(swap.holiday.dayOfWeek.value in values.scheduledWorkdays()) {
                "Choose a normally scheduled workday as the replacement holiday."
            }
            require(dao.holiday(swap.holiday.toString())?.enabled != true) {
                "Choose a replacement date that is not already a holiday."
            }
        }
        setting(HOLIDAY_SWAPS_KEY, encoded)
    }

    internal suspend fun removeHolidaySwap(sunday: LocalDate) = db.withTransaction {
        val values = config()
        val swaps = values.holidaySwaps()
        val swap = requireNotNull(swaps.firstOrNull { it.sunday == sunday }) { "Holiday swap no longer exists." }
        checkUnrecordedSwapDates(swap.affected, values)
        setting(HOLIDAY_SWAPS_KEY, encodeHolidaySwaps(swaps - swap))
    }

    private suspend fun isHoliday(date: LocalDate, values: Map<String, String>): Boolean {
        val swaps = values.holidaySwaps()
        if (swaps.any { it.isWorkingOverride(date) }) return false
        return swaps.any { it.holiday == date } || dao.holiday(date.toString())?.enabled == true
    }

    suspend fun setHoliday(date:String,name:String,greeting:String="",enabled:Boolean=true) = db.withTransaction {
        LocalDate.parse(date)
        require(name.isNotBlank())
        val row = Holiday(date,name,greeting,enabled)
        dao.put(row)
        enqueue("holiday",date,row)
    }

    suspend fun setHolidays(rows:List<Holiday>) = db.withTransaction {
        require(rows.map { it.date }.distinct().size==rows.size) { "Duplicate dates in holiday import." }
        rows.forEach { setHoliday(it.date,it.name,it.greeting,it.enabled) }
    }

    suspend fun importHolidayPack(year: Int) = db.withTransaction {
        val holidays = requireNotNull(bundledHolidayPacks[year]) { "No bundled holiday pack for this year." }
        for (holiday in holidays) {
            if (dao.holiday(holiday.date) == null) {
                setHoliday(holiday.date, holiday.name, holiday.greeting, holiday.enabled)
            }
        }
    }

    private suspend fun newDay(date:LocalDate,stamp:Long,v:Map<String,String>):Day {
        // Snapshot the policy that applies to this work date, including the timezone.
        val rules = withCurrentDeparturePolicy(v.withDatedSchedule(date).filterKeys { it in policyKeys }) +
            mapOf(wholeHourOvertimeKey to "true", elapsedOvertimeKey to "true",
                "datedSchedule" to v.holidaySwaps().any { it.isWorkingOverride(date) }.toString())
        return Day(date=date.toString(),inAt=stamp,zone=zone(v).id,rules=json.toJson(rules),isHoliday=isHoliday(date,v))
    }
    private fun encode(fix:Fix?):String? = fix?.let {
        require(it.latitude in -90.0..90.0 && it.longitude in -180.0..180.0 && it.accuracy.isFinite() && it.accuracy>=0)
        json.toJson(it)
    }
    private fun eventTime(eventAt:Long?):Long {
        val now=clock.millis()
        return eventAt?.also { require(it in (now-60_000L)..now) { "This punch attempt expired. Please try again." } } ?: now
    }
    suspend fun punchIn(location:Fix?=null,eventAt:Long?=null,extraWork:String="",shift:PunchShift=PunchShift.REGULAR) = db.withTransaction {
        val v=config()
        val now=eventTime(eventAt)
        val date=at(now,zone(v)).toLocalDate()
        require(dao.day(date.toString())==null) { "Punch In already recorded." }
        require(activeLeaves().none { it.date==date.toString() && it.halfDays==2 }) { "A full-day leave is recorded for today." }
        val day = newDay(date, now, v)
        val policy = policy(v.withDatedSchedule(date), date)
        val special = day.isHoliday || date.dayOfWeek !in policy.workingDays
        val arrival = at(now, zone(v)).toLocalTime()
        val cutoff = punchInCutoff(policy.latestStart)
        require(special || !isAfterPunchInCutoff(arrival, cutoff)) {
            "Normal Punch In closes at $cutoff."
        }
        require(if (special) extraWork in setOf("OT", "C-OFF") else extraWork.isEmpty()) {
            "Choose OT or C-OFF for this extra workday."
        }
        val needsChoice = !special && requiresShiftChoice(arrival, cutoff)
        require(if (needsChoice) shift != PunchShift.REGULAR else shift == PunchShift.REGULAR) {
            "Punch In crossed a shift cutoff. Swipe Punch In again to choose the correct shift."
        }
        val snap:Map<String,String> = json.fromJson(day.rules,settingsType)
        val shiftRules = snap + ("punchShift" to shift.name)
        val row = day.copy(inLocation = encode(location), extraWork = extraWork,
            rules = json.toJson(if (shift == PunchShift.SECOND_SHIFT) shiftRules + (SCHEDULED_SECOND_SHIFT to "true") else shiftRules))
        dao.put(row)
        recalculate(date)
        enqueuePunch(requireNotNull(dao.day(row.date)))
    }
    suspend fun punchOut(permissionMinutes:Int=0,extraWork:String="",location:Fix?=null,eventAt:Long?=null, workDate:String?=null) = db.withTransaction {
        val now=eventTime(eventAt)
        val date=workDate?.let(LocalDate::parse) ?: at(now,zone(config())).toLocalDate()
        val row=requireNotNull(dao.day(date.toString())) { "Record Punch In first." }
        require(row.outAt==null) { "Punch Out already recorded." }
        require(now > requireNotNull(row.inAt)) { "Punch Out must follow Punch In." }
        require(permissionMinutes in setOf(0,60,120))
        // Upgrade an existing open record when recording its first departure, keeping its saved shift.
        val previousRules:Map<String,String> = json.fromJson(row.rules,settingsType)
        val rules=withCurrentDeparturePolicy(previousRules)
        val p=policy(rules,date)
        val special=row.isHoliday || date.dayOfWeek !in p.workingDays
        val classification = extraWork.ifEmpty { row.extraWork }
        require(!special || classification in setOf("OT","C-OFF")) { "Choose OT or C-OFF for this extra workday." }
        require(special || classification.isEmpty())
        require(!special || permissionMinutes==0)
        // No early-departure permission is needed if the punch is at or after the shift end.
        val shift = rules["punchShift"]?.let { PunchShift.valueOf(it) }
        val zone = ZoneId.of(row.zone)
        val departure = at(now, zone)
        val arrival = at(requireNotNull(row.inAt), zone).toLocalTime()
        val target = permissionTarget(rules, shift, arrival, p.end(date))
        val appliedMinutes = if (target == null || departure.toLocalDate() != date ||
            departure.toLocalTime() >= target) 0 else permissionMinutes
        dao.put(row.copy(outAt=now,outLocation=encode(location),permissionMinutes=appliedMinutes,
            extraWork=classification,rules=if(rules===previousRules) row.rules else json.toJson(rules)))
        recalculate(date)
        enqueuePunch(requireNotNull(dao.day(row.date)))
    }

    private suspend fun enqueuePunch(row:Day) {
        val isOut = row.outAt!=null
        val event=PunchEvent(uid(),row.date,if(isOut) "OUT" else "IN",row.outAt ?: requireNotNull(row.inAt),
            if(isOut) row.outLocation else row.inLocation)
        dao.insertEvent(event)
        val payload=json.toJsonTree(row).asJsonObject.apply { add("punchEvent",json.toJsonTree(event)) }
        val stream="day/${row.date}"
        dao.enqueue(Mutation(id=event.id,kind="day",key=row.date,stream=stream,payload=payload.toString(),baseRevision=dao.revision(stream) ?: 0))
    }

    private fun permissionTarget(rules: Map<String, String>, shift: PunchShift?, arrival: LocalTime, regularEnd: LocalTime): LocalTime? =
        when (shift) {
            PunchShift.SECOND_SHIFT -> if (rules[SCHEDULED_SECOND_SHIFT] == "true") secondShiftFullDayTarget(arrival) else null
            PunchShift.HALF_DAY -> null
            else -> regularEnd
        }

    /** Rebuild a calendar month in date order so backdated corrections allocate grace fairly. */
    private suspend fun recalculate(date:LocalDate, reassessPermissionFor:String?=null) {
        var used=MonthlyUsage()
        for(row in dao.month(YearMonth.from(date).toString())) {
            val day=LocalDate.parse(row.date)
            val v:Map<String,String> = json.fromJson(row.rules,settingsType)
            val zone=ZoneId.of(row.zone)
            val start=at(requireNotNull(row.inAt),zone)
            val end=row.outAt?.let { at(it,zone) }
            val overnight = end?.toLocalDate() == day.plusDays(1)
            val elapsed = end?.let { Duration.between(start.toInstant(), it.toInstant()) }
            require(start.toLocalDate() == day && (end == null ||
                (end.toLocalDate() == day || overnight) && elapsed != null &&
                !elapsed.isNegative && elapsed <= Duration.ofHours(24))) {
                "Punch Out must be within 24 hours of Punch In."
            }
            val p=policy(v,day)
            // Replay requests by work date so independent offline claims converge.
            val requestedMinutes = v["unappliedPermissionMinutes"]?.toIntOrNull() ?: row.permissionMinutes
            val requested = Permission.values().firstOrNull { it.minutes == requestedMinutes }
            val shift = v["punchShift"]?.let { PunchShift.valueOf(it) }
            val target = permissionTarget(v, shift, start.toLocalTime(), p.end(day))
            val permission = requested?.takeIf {
                end != null && !overnight && target != null &&
                    it in AttendanceEngine.eligiblePermissions(end.toLocalTime(), target, used)
            }
            val extra=when(row.extraWork) { "OT" -> ExtraWork.OT; "C-OFF" -> ExtraWork.C_OFF; else -> null }
            val result = AttendanceEngine.evaluate(day, start.toLocalTime(), end?.toLocalTime(), used, p,
                row.isHoliday, permission, extra, shift, elapsed.takeIf { shift != null || overnight }, overnight,
                scheduledSecondShift = v[SCHEDULED_SECOND_SHIFT] == "true",
                wholeHourOvertime = v[wholeHourOvertimeKey] == "true",
                regularOvertimeMinutes = end?.takeIf { v[elapsedOvertimeKey] == "true" }?.let {
                    val threshold = if (day.dayOfWeek == DayOfWeek.SATURDAY) p.saturdayOtStart else p.weekdayEnd
                    AttendanceEngine.elapsedRegularOvertime(start, it, threshold)
                })
            require(result.status!=DayStatus.BLOCKED) { "Normal Punch In closes at ${p.latestStart}." }
            val conversion=v["coffMinutesPerDay"]?.toIntOrNull()
            val credits=if(extra==ExtraWork.C_OFF && conversion!=null && conversion>0)
                (result.workedMinutes*2/conversion).toInt() else 0
            val unapplied = requested != null && result.permission == null && row.date != reassessPermissionFor
            val updatedRules = if (unapplied) v + ("unappliedPermissionMinutes" to requestedMinutes.toString())
                else v - "unappliedPermissionMinutes"
            val updated=row.copy(status=result.status.name,late=result.late,workedMinutes=result.workedMinutes.toInt(),
                otMinutes=result.overtimeMinutes.toInt(),allowance=when(result.allowance) { Allowance.FIRST->1; Allowance.SECOND->2;null->0 },
                secondShift=result.secondShift,coffHalfDays=credits,
                permissionMinutes=result.permission?.minutes ?: 0,
                rules=if (updatedRules == v) row.rules else json.toJson(updatedRules),
                coffValidThrough=if(credits>0) v["coffExpiryDays"]?.toLongOrNull()?.let { day.plusDays(it).toString() } else null)
            if(updated!=row) dao.put(updated)
            used=used.withDay(result)
        }
    }

    suspend fun correct(
        date: String, inAt: Long, outAt: Long?, reason: String, extraWork: String? = null,
        shift: PunchShift? = null,
    ) = db.withTransaction {
        val v=config()
        val now=clock.millis()
        val today=at(now,zone(v)).toLocalDate()
        val day=LocalDate.parse(date)
        require(day<=today && inAt<=now && (outAt==null || outAt<=now)) { "Future punches cannot be recorded." }
        require(reason.isNotBlank() && reason.length<=2000) { "Enter a correction reason (up to 2000 characters)." }
        val month = CorrectionQuota.monthAt(now)
        require(dao.correctionCount(CorrectionQuota.startOf(month), CorrectionQuota.startOf(month.plusMonths(1))) <
            CorrectionQuota.limit) { "Monthly correction limit reached." }
        val old=dao.day(date)
        val punchZone = old?.let { ZoneId.of(it.zone) } ?: zone(v)
        require(at(inAt, punchZone).toLocalDate() == day &&
            (outAt == null || (outAt > inAt && at(outAt, punchZone).toLocalDate() in day..day.plusDays(1) &&
                outAt - inAt <= Duration.ofHours(24).toMillis()))) {
            "Punch In must be on the selected day and Punch Out must follow within 24 hours."
        }
        val base=old ?: newDay(day,inAt,v)
        val baseRules: Map<String, String> = json.fromJson(base.rules, settingsType)
        val offDay = base.isHoliday || day.dayOfWeek !in policy(baseRules, day).workingDays
        val classification = extraWork ?: base.extraWork
        require(if (offDay) classification in setOf("OT", "C-OFF") else classification.isEmpty()) {
            "Choose OT or C-OFF for this extra workday."
        }
        val cutoff = punchInCutoff(policy(baseRules, day).latestStart)
        val arrival = at(inAt, punchZone).toLocalTime()
        val choiceRequired = !offDay && requiresShiftChoice(arrival, cutoff)
        val updatedShift = when {
            offDay -> {
                require(shift == null) { "Choose OT or C-OFF for this extra workday." }
                null
            }
            old?.inAt == inAt && shift == null -> null
            else -> {
                require(!isAfterPunchInCutoff(arrival, cutoff)) { "Normal Punch In closes at $cutoff." }
                val saved = baseRules["punchShift"]?.let(PunchShift::valueOf)
                if (choiceRequired) {
                    requireNotNull((shift ?: saved)?.takeUnless { it == PunchShift.REGULAR }) {
                        "Choose Half Day or Second Shift for this correction."
                    }
                } else {
                    require(shift == null || shift == PunchShift.REGULAR) { "This arrival uses the regular shift." }
                    PunchShift.REGULAR
                }
            }
        }
        val priorRules = baseRules
        var rules = if (old != null && old.outAt == null && outAt != null) withCurrentDeparturePolicy(priorRules) else priorRules
        if (updatedShift != null) {
            rules = rules + ("punchShift" to updatedShift.name)
            rules = if (updatedShift == PunchShift.SECOND_SHIFT &&
                (shift != null && baseRules["punchShift"] != updatedShift.name || baseRules[SCHEDULED_SECOND_SHIFT] == "true")
            ) rules + (SCHEDULED_SECOND_SHIFT to "true") else rules - SCHEDULED_SECOND_SHIFT
        }
        require(old == null || old.inAt != inAt || old.outAt != outAt ||
            old.extraWork != classification || rules != priorRules) {
            "Punch times and classification are unchanged."
        }
        val row=base.copy(inAt=inAt,outAt=outAt,extraWork=classification,rules=if(rules==priorRules) base.rules else json.toJson(rules),
            inLocation=if(old?.inAt==inAt) old.inLocation else null,
            outLocation=if(old?.outAt==outAt) old?.outLocation else null)
        dao.put(row)
        recalculate(day,reassessPermissionFor=date)
        activeLeaves().firstOrNull { it.date==date }?.let { existing ->
            require(existing.halfDays==1 && dao.day(date)?.status=="HALF_DAY") {
                "The corrected punches overlap recorded leave."
            }
        }
        val audit=Correction(uid(),date,now,old?.inAt,old?.outAt,inAt,outAt,reason.trim(),month.toString())
        dao.put(audit)
        val stream="day/$date"
        val body=json.toJsonTree(audit).asJsonObject.apply {
            add("day",json.toJsonTree(requireNotNull(dao.day(date))))
            addProperty("dayBaseRevision",dao.revision(stream) ?: 0L)
        }
        enqueue("correction",audit.id,body,stream)
    }

    suspend fun recordLeave(date:String,type:String,halfDays:Int) = db.withTransaction {
        val target=LocalDate.parse(date)
        require(type in setOf("CL","C-OFF","LOP") && halfDays in 1..2)
        val day=dao.day(date)
        val values = config()
        val rules = day?.let { json.fromJson<Map<String, String>>(it.rules, settingsType) } ?: values.withDatedSchedule(target)
        val workPolicy = policy(rules, target)
        val holiday = day?.isHoliday ?: isHoliday(target, values)
        require(!holiday && target.dayOfWeek in workPolicy.workingDays) {
            "Leave can only be recorded on a scheduled workday."
        }
        require(day==null || (day.status=="HALF_DAY" && halfDays==1)) { "Leave overlaps recorded attendance." }
        val existing=activeLeaves()
        require(existing.none { it.date==date }) { "Leave already exists for this date." }
        val row=Leave(date,type,halfDays)
        val entries=(existing+row).map { LeaveEntry(LocalDate.parse(it.date),
            when(it.type) { "CL"->LeaveKind.CL;"C-OFF"->LeaveKind.C_OFF;else->LeaveKind.LOP },it.halfDays/2.0) }
        val v=config()
        require(LeaveLedger.casualRemaining(target.withMonth(12).withDayOfMonth(31),entries,v["annualCL"]?.toDouble() ?: 15.0)>=0) { "Insufficient casual leave." }
        if(type=="C-OFF") {
            val balance = compOffBalance(entries.maxOf { it.date }, dao.allDays(), existing + row)
            require(balance.unfundedDates.isEmpty()) {
                "C-OFF balance insufficient on ${balance.unfundedDates.first()}. Review the leave in History."
            }
        }
        dao.put(row)
        enqueue("leave",date,row)
    }

    suspend fun boundAccount():String? = dao.meta("owner")
    suspend fun bindAccount(userId:String) = db.withTransaction {
        require(userId.isNotBlank())
        val owner=boundAccount()
        require(owner==null || owner==userId) { "This device retains attendance for a different account. Sign in with the original account." }
        dao.put(Meta("owner",userId))
    }
    suspend fun detachDeletedAccount() = db.withTransaction {
        for (event in dao.allEvents()) {
            dao.put(ArchivedEdit(event.id, event.stream, event.kind, event.key, event.payload,
                clock.millis(), event.error ?: "Cloud account deleted"))
            dao.remove(event.id)
        }
        dao.clearConflicts()
        dao.clearRevisions()
    }

    suspend fun quarantineRemote(kind: String, key: String, payload: String, revision: Long) {
        dao.put(ArchivedEdit("remote-$revision", "$kind/$key", kind, key, payload, clock.millis(),
            "Invalid cloud record skipped"))
    }

    suspend fun keepLocal(stream: String) = db.withTransaction {
        val conflict = requireNotNull(dao.conflict(stream)) { "Conflict is unavailable." }
        require(stream.substringBefore('/') in setOf("profile", "setting", "holiday", "leave")) {
            "Apply the cloud punch first, then correct it in History."
        }
        val events = dao.events(stream)
        val latest = requireNotNull(events.lastOrNull())
        for (event in events) {
            dao.put(ArchivedEdit(event.id, stream, event.kind, event.key, event.payload, clock.millis(), event.error))
            dao.remove(event.id)
        }
        dao.put(Revision(stream, conflict.revision))
        dao.enqueue(latest.copy(sequence = 0, id = uid(), baseRevision = conflict.revision, error = null))
        dao.clearConflict(stream)
    }

    suspend fun retryRejected(id: String) = db.withTransaction {
        val event = requireNotNull(dao.event(id)) { "Edit is unavailable." }
        require(dao.conflict(event.stream) == null) { "Resolve the cloud conflict first." }
        dao.update(event.copy(error = null))
    }

    suspend fun pending():List<Mutation> = dao.pending().map { proposal ->
        // Older clients used the work timezone for unsent edits. Preserve the action instant
        // and mutation identity, but send the month the server derives from that same instant.
        if (proposal.kind != "correction") proposal else runCatching {
            val body = JsonParser.parseString(proposal.payload).asJsonObject
            val month = CorrectionQuota.monthAt(body.get("at").asLong).toString()
            if (body.get("actionMonth")?.takeIf { it.isJsonPrimitive }?.asString == month) proposal else {
                body.addProperty("actionMonth", month)
                proposal.copy(payload = body.toString())
            }
        }.getOrDefault(proposal)
    }
    suspend fun quarantineOutgoing(id: String, reason: String) = db.withTransaction {
        val edit = dao.event(id) ?: return@withTransaction
        dao.put(ArchivedEdit(id, edit.stream, edit.kind, edit.key, edit.payload, clock.millis(), reason))
        dao.update(edit.copy(error = reason))
    }

    suspend fun block(id:String,reason:String) = db.withTransaction {
        dao.event(id)?.let { dao.update(it.copy(error=reason.take(1000))) }
    }
    suspend fun ack(id:String,revision:Long) = db.withTransaction {
        val current=dao.event(id) ?: return@withTransaction
        require(dao.head(current.stream)?.id==id && revision>current.baseRevision)
        dao.remove(id)
        dao.put(Revision(current.stream,revision))
        dao.head(current.stream)?.let { next ->
            val payload=if(next.kind=="correction") JsonParser.parseString(next.payload).asJsonObject.apply {
                addProperty("dayBaseRevision",revision)
            }.toString() else next.payload
            dao.update(next.copy(baseRevision=revision,payload=payload))
        }
    }
    // The server keeps the old event for audit but removes its canonical day. Keep a local
    // replay floor separate from the write base, which must return to zero for a replacement punch.
    private suspend fun applyRemoteDayVoid(date: String, body: JsonObject, revision: Long): Boolean {
        val key = LocalDate.parse(date)
        require(body.get("date").asString == date)
        val voidedRevision = body.get("voidedRevision").asLong
        val voidedInAt = body.get("inAt").asLong
        require(voidedRevision in 1L until revision && voidedInAt > 0)
        val stream = "day/$date"
        val voidStream = "day_void/$date"
        if ((dao.revision(voidStream) ?: 0L) >= revision) return true
        val known = dao.revision(stream) ?: 0L
        if (known > voidedRevision) return true // A later replacement or correction already won.
        if (dao.head(stream) != null) {
            stageConflict("day_void", date, body.toString(), revision)
            return false
        }
        val row = dao.day(date)
        if (row != null && (known != voidedRevision || row.inAt != voidedInAt || row.outAt != null)) return true
        if (row != null) {
            dao.deleteDay(date)
            recalculate(key)
        }
        dao.put(Revision(stream, 0))
        dao.put(Revision(voidStream, revision))
        return true
    }

    suspend fun applyRemote(kind:String,key:String,payload:String,revision:Long):Boolean = db.withTransaction {
        val body=JsonParser.parseString(payload).asJsonObject
        if (kind == "day_void") return@withTransaction applyRemoteDayVoid(key, body, revision)
        val dateKey = if (kind == "correction") body.get("date").asString else key
        val stream=if(kind=="correction") "day/$dateKey" else "$kind/$key"
        if ((kind == "day" || kind == "correction") &&
            revision <= (dao.revision("day_void/$dateKey") ?: 0L)) {
            if (kind == "correction") {
                val audit = json.fromJson(body, Correction::class.java)
                require(audit.id == key)
                dao.put(audit)
            }
            return@withTransaction true
        }
        if(kind=="day" && body.has("punchEvent")) dao.insertEvent(json.fromJson(body.get("punchEvent"),PunchEvent::class.java))
        val known=dao.revision(stream) ?: 0L
        // Correction audits are immutable and may arrive after a more recent day snapshot.
        if(kind=="correction" && revision<=known) dao.put(json.fromJson(body,Correction::class.java))
        if(revision<=known) return@withTransaction true
        if(dao.head(stream)!=null) {
            if (kind == "correction") {
                val audit = json.fromJson(body, Correction::class.java)
                require(audit.id == key)
                dao.put(audit)
            }
            stageConflict(kind,key,payload,revision)
            return@withTransaction false
        }
        when(kind) {
            "day" -> { val row=json.fromJson(body,Day::class.java); require(row.date==key);dao.put(row);recalculate(LocalDate.parse(key)) }
            "correction" -> {
                val row=json.fromJson(body,Correction::class.java)
                require(row.id==key)
                val day=json.fromJson(body.get("day"),Day::class.java)
                require(day.date==row.date)
                dao.put(row);dao.put(day);recalculate(LocalDate.parse(day.date))
            }
            "profile" -> {
                val row = json.fromJson(body, Profile::class.java)
                require(key == "profile" && row.key == key)
                // Cloud profile details never replace the device's selected image URI.
                dao.put(row.copy(photo = dao.profile().first()?.photo.orEmpty()))
            }
            "holiday" -> {
                val row = json.fromJson(body, Holiday::class.java)
                require(row.date == key && row.name.isNotBlank())
                LocalDate.parse(key)
                dao.put(row)
            }
            "leave" -> {
                val row = json.fromJson(body, Leave::class.java)
                require(row.date == key && row.type in setOf("CL", "C-OFF", "LOP") && row.halfDays in 1..2)
                LocalDate.parse(key)
                dao.put(row)
            }
            "setting" -> {
                val row = json.fromJson(body, Setting::class.java)
                require(row.name == key)
                validateSetting(row.name, row.value)
                dao.put(row)
            }
            else -> error("Unknown record type: $kind")
        }
        dao.put(Revision(stream,revision))
        true
    }

    suspend fun stageConflict(kind:String,key:String,payload:String,revision:Long) = db.withTransaction {
        val stream=when(kind) {
            "correction" -> "day/${JsonParser.parseString(payload).asJsonObject.get("date").asString}"
            "missing" -> key
            "day_void" -> "day/$key"
            else -> "$kind/$key"
        }
        val previous=dao.conflict(stream)
        if(dao.head(stream)!=null && (previous==null || revision>=previous.revision)) {
            dao.put(Conflict(stream,kind,key,payload,revision))
        }
    }

    /** Accepting a canonical row is explicit. Preserve every displaced local mutation in the archive. */
    suspend fun acceptRemote(stream:String) = db.withTransaction {
        val conflict=requireNotNull(dao.conflict(stream)) { "Conflict has already been resolved." }
        for(event in dao.events(stream)) {
            dao.put(ArchivedEdit(event.id,stream,event.kind,event.key,event.payload,clock.millis(),event.error))
            if(event.kind=="correction") dao.deleteCorrection(event.key)
            dao.remove(event.id)
        }
        if (conflict.kind == "day_void") {
            val date = LocalDate.parse(conflict.key)
            dao.deleteDay(conflict.key)
            recalculate(date)
            require(applyRemoteDayVoid(
                conflict.key,
                JsonParser.parseString(conflict.payload).asJsonObject,
                conflict.revision,
            ))
        } else if(conflict.kind=="missing") {
            dao.put(Revision(stream,0))
            val key=stream.substringAfter('/')
            when(stream.substringBefore('/')) {
                "day" -> { dao.deleteDay(key); recalculate(LocalDate.parse(key)) }
                "profile" -> dao.deleteProfile(key)
                "holiday" -> dao.deleteHoliday(key)
                "leave" -> dao.deleteLeave(key)
                "setting" -> dao.deleteSetting(key)
            }
        } else {
            dao.put(Revision(stream,0))
            require(applyRemote(conflict.kind,conflict.key,conflict.payload,conflict.revision))
        }
        dao.clearConflict(stream)
    }

    suspend fun backup(reminderPreferences: Map<String, String>? = null): String = backupStore.backup(reminderPreferences)
    suspend fun restore(backup: String) = backupStore.restore(backup)

    companion object {
        // Absent in historical Day.rules; those closed days keep their original departure policy.
        private const val elapsedOvertimeKey = "elapsedOvertime"
        private const val wholeHourOvertimeKey = "wholeHourOvertime"
        private const val departurePolicyKey="departurePolicyVersion"
        private const val currentDepartureVersion=2
        private val policyKeys=setOf("weekdayStart","saturdayStart","weekdayEnd","saturdayEnd","weekdayEarly","saturdayEarly",
            "firstGraceMinutes","secondGraceMinutes","firstLimit","secondLimit","latestStart","secondShiftStart","secondShiftEnd",
            "secondShiftEnabled","saturdayOtStart","saturdayOtMinimum","weekdayOtMinimum","breakMinutes","workingDays","coffMinutesPerDay","coffExpiryDays")
        internal suspend fun get(context: Context): Store = withContext(Dispatchers.IO) {
            LocalLedgers.open(context, dev.ontime.cloud.Cloud.localLedgerAccountId(context))
        }

        internal fun openDatabase(context: Context, filename: String): Store = Store(Room.databaseBuilder(context.applicationContext,LocalDb::class.java,filename)
                .addCallback(object:RoomDatabase.Callback() {
                    override fun onCreate(db:SupportSQLiteDatabase) {
                        retainedCalendar.forEach { db.execSQL("INSERT INTO holidays(date,name,greeting,enabled) VALUES(?,?,?,?)",
                            arrayOf<Any>(it.date,it.name,it.greeting,if(it.enabled) 1 else 0)) }
                    }
                }).build(), databaseName = filename)

    }
}


fun compOffRemaining(asOf:LocalDate,days:List<Day>,leave:List<Leave>):Double =
    compOffBalance(asOf, days, leave).remaining

internal fun compOffBalance(asOf: LocalDate, days: List<Day>, leave: List<Leave>): LeaveLedger.CompBalance {
    val credits=days.filter { it.coffHalfDays>0 }.map {
        CompCredit(LocalDate.parse(it.date),it.coffHalfDays/2.0,it.coffValidThrough?.let(LocalDate::parse))
    }
    val byDate = days.associateBy { it.date }
    val debits = leave.filter { it.type == "C-OFF" && byDate[it.date]?.hasLeaveConflict(it) != true }
        .map { LeaveEntry(LocalDate.parse(it.date), LeaveKind.C_OFF, it.halfDays / 2.0) }
    return LeaveLedger.reconcileCompOff(asOf, credits, debits)
}


internal fun attendanceTrackingStart(installedOn: LocalDate, days: List<Day>, leave: List<Leave>): LocalDate =
    minOf(installedOn, days.minOfOrNull { LocalDate.parse(it.date) } ?: installedOn,
        leave.minOfOrNull { LocalDate.parse(it.date) } ?: installedOn)
