package dev.ontime.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.ontime.cloud.Cloud
import dev.ontime.ui.correctionMinute
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.*
import org.junit.runner.RunWith
import java.time.*
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class StoreTest {
    private val india=ZoneId.of("Asia/Kolkata")
    private var current=LocalDateTime.parse("2026-12-03T08:15")
    private lateinit var db:LocalDb
    private lateinit var store:Store
    private fun epoch(value:LocalDateTime) = value.atZone(india).toInstant().toEpochMilli()
    private val testClock=object:Clock() {
            override fun instant():Instant = Instant.ofEpochMilli(epoch(current))
            override fun getZone():ZoneId = india
            override fun withZone(zone:ZoneId):Clock = Clock.fixed(instant(),zone)
    }
    @Before fun setup() {
        db=Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(),LocalDb::class.java).build()
        store=Store(db,testClock)
    }
    @After fun close(){ db.close() }
    @Test fun cloudProfileUpdatesKeepTheLocallySelectedPhoto() = runBlocking {
        val existingUri = "content://local/photo"
        db.records().put(Profile(name = "Before", photo = existingUri))
        val remote = com.google.gson.Gson().toJson(Profile(name = "After", photo = "content://ignored"))
        Assert.assertTrue(store.applyRemote("profile", "profile", remote, 1))
        val updated = store.profile.first()
        Assert.assertEquals("After", updated.name)
        Assert.assertEquals(existingUri, updated.photo)
    }

    @Test fun punchQueueIsDurableOrderedAndIdempotent() = runBlocking {
        store.punchIn()
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
        current=current.withHour(18)
        store.punchOut()
        Assert.assertTrue(runCatching { store.punchOut() }.isFailure)
        val row=store.days.first().single()
        Assert.assertEquals("FULL_DAY",row.status)
        Assert.assertEquals(60,row.otMinutes)
        Assert.assertEquals(2,store.pendingCount.first())
        val first=store.pending().single()
        store.ack(first.id,11)
        store.ack(first.id,11)
        val second=store.pending().single()
        Assert.assertEquals(11L,second.baseRevision)
        store.block(second.id,"Concurrent edit")
        Assert.assertTrue(store.pending().isEmpty())
        Assert.assertEquals(1,store.blockedCount.first())
    }
    private fun dayVoidBody(date: String, inAt: Long, voided: Long) =
        """{"date":"$date","inAt":$inAt,"voidedRevision":$voided}"""

    @Test fun adminVoidRemovesOnlyExactSyncedOpenPunchAndAllowsReplacement() = runBlocking {
        store.punchIn()
        val old = store.days.first().single()
        val sent = store.pending().single()
        store.ack(sent.id, 47)
        val body = dayVoidBody(old.date, requireNotNull(old.inAt), 47)
        Assert.assertTrue(store.applyRemote("day_void", old.date, body, 49))
        Assert.assertNull(db.records().day(old.date))
        Assert.assertTrue(store.applyRemote("day", old.date, sent.payload, 47))
        Assert.assertNull(db.records().day(old.date))

        current = current.plusMinutes(1)
        store.punchIn()
        val replacement = store.pending().single()
        Assert.assertEquals(0L, replacement.baseRevision)
        store.ack(replacement.id, 55)
        Assert.assertTrue(store.applyRemote("day_void", old.date, body, 49))
        Assert.assertEquals(epoch(current), db.records().day(old.date)?.inAt)
    }

    @Test fun adminVoidDoesNotEraseAnUnsyncedPunchOutOrACompletedDay() = runBlocking {
        store.punchIn()
        val old = store.days.first().single()
        store.ack(store.pending().single().id, 47)
        current = current.withHour(17)
        store.punchOut()
        val completed = store.days.first().single()
        val pendingOut = store.pending().single()
        val body = dayVoidBody(old.date, requireNotNull(old.inAt), 47)
        Assert.assertFalse(store.applyRemote("day_void", old.date, body, 49))
        Assert.assertEquals(pendingOut, store.pending().single())
        Assert.assertEquals(completed, db.records().day(old.date))
        val conflict = store.conflicts.first().single()
        Assert.assertEquals("day/${old.date}", conflict.stream)
        Assert.assertEquals("day_void", conflict.kind)

        store.acceptRemote(conflict.stream)
        Assert.assertTrue(store.pending().isEmpty())
        Assert.assertTrue(store.archived.first().any { it.id == pendingOut.id })
        Assert.assertNull(db.records().day(old.date))
        Assert.assertTrue(store.applyRemote("day_void", old.date, body, 49))
        Assert.assertTrue(store.conflicts.first().isEmpty())
    }

    @Test fun monthReplayKeepsClosedLegacyDayButUpgradesOpenDayOnPunchOut() = runBlocking {
        val dao = db.records()
        val legacyClosed = Day(date = "2026-12-02", inAt = epoch(LocalDateTime.parse("2026-12-02T08:02")),
            outAt = epoch(LocalDateTime.parse("2026-12-02T16:23")), status = "FULL_DAY", workedMinutes = 501)
        val legacyOpen = Day(date = "2026-12-03", inAt = epoch(LocalDateTime.parse("2026-12-03T08:02")),
            rules = """{"weekdayEnd":"16:30"}""")
        dao.put(legacyClosed)
        dao.put(legacyOpen)
        current = LocalDateTime.parse("2026-12-03T16:23")
        store.punchOut()
        Assert.assertEquals(legacyClosed, dao.day(legacyClosed.date))
        val newClosed = requireNotNull(dao.day(legacyOpen.date))
        Assert.assertEquals("HALF_DAY", newClosed.status)
        Assert.assertTrue(newClosed.rules.contains("departurePolicyVersion"))
        Assert.assertTrue(newClosed.rules.contains("16:30"))

        store.correct(legacyClosed.date, requireNotNull(legacyClosed.inAt) + 60_000, legacyClosed.outAt, "Adjusted arrival")
        Assert.assertEquals("FULL_DAY", dao.day(legacyClosed.date)?.status)
        Assert.assertEquals(newClosed, dao.day(legacyOpen.date))
    }

    @Test fun halfDayCanBeCoveredByCreditedCompOffWithoutChangingAttendanceUnits() = runBlocking {
        val dao = db.records()
        dao.put(Day(date = "2026-12-02", inAt = epoch(LocalDateTime.parse("2026-12-02T08:15")),
            outAt = epoch(LocalDateTime.parse("2026-12-02T17:00")), isHoliday = true, extraWork = "C-OFF",
            rules = """{"coffMinutesPerDay":"900"}"""))
        current = LocalDateTime.parse("2026-12-03T08:02")
        store.punchIn()
        current = LocalDateTime.parse("2026-12-03T16:23")
        store.punchOut()
        val date = current.toLocalDate()
        Assert.assertEquals("HALF_DAY", dao.day(date.toString())?.status)
        Assert.assertTrue(store.leave.first().isEmpty())
        store.recordLeave(date.toString(), "C-OFF", 1)
        Assert.assertEquals("HALF_DAY", dao.day(date.toString())?.status)
        Assert.assertEquals(1, store.leave.first().single().halfDays)
        Assert.assertEquals(0.0, compOffRemaining(date, store.days.first(), store.leave.first()), 0.0)
    }

    @Test fun correctionToShiftEndReleasesUnneededPermission() = runBlocking {
        store.punchIn()
        current = current.withHour(16).withMinute(23)
        store.punchOut(permissionMinutes = 60)
        val before = store.days.first().single()
        Assert.assertEquals(60,before.permissionMinutes)
        Assert.assertEquals("FULL_DAY",before.status)
        current = current.withHour(17).withMinute(30)
        store.correct(before.date,requireNotNull(before.inAt),epoch(current.withMinute(0)),"Corrected departure")
        val after = store.days.first().single()
        Assert.assertEquals(0,after.permissionMinutes)
        Assert.assertEquals("FULL_DAY",after.status)
        Assert.assertEquals(1,store.corrections.first().size)
    }

    @Test fun verificationAtShiftEndDoesNotUsePreviouslySelectedPermission() = runBlocking {
        store.punchIn()
        current = current.withHour(17).withMinute(0)
        store.punchOut(permissionMinutes = 60)
        val row = store.days.first().single()
        Assert.assertEquals(0,row.permissionMinutes)
        Assert.assertEquals("FULL_DAY",row.status)
    }

    @Test fun correctionCannotCreatePunchOnFullDayLeave() = runBlocking {
        val day = current.toLocalDate().minusDays(1)
        store.recordLeave(day.toString(),"CL",2)
        val result = runCatching { store.correct(day.toString(),epoch(day.atTime(8,15)),epoch(day.atTime(17,0)),"Overlap") }
        Assert.assertTrue(result.exceptionOrNull()?.message?.contains("overlap")==true)
        Assert.assertTrue(store.days.first().isEmpty())
        Assert.assertTrue(store.corrections.first().isEmpty())
        Assert.assertEquals(1,store.pendingCount.first())
    }

    @Test fun chosenSecondShiftSurvivesStoreReplay() = runBlocking {
        current = LocalDateTime.parse("2026-12-03T11:45")
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
        store.punchIn(shift = dev.ontime.domain.PunchShift.SECOND_SHIFT)
        val initial = store.days.first().single()
        Assert.assertTrue(initial.secondShift)
        current = LocalDateTime.parse("2026-12-03T16:59")
        store.punchOut()
        Assert.assertEquals("ABSENT", store.days.first().single().status)

        current = LocalDateTime.parse("2026-12-03T20:45")
        store.correct(initial.date, requireNotNull(initial.inAt), epoch(current.minusMinutes(1)), "Verified departure")
        Assert.assertEquals("HALF_DAY", store.days.first().single().status)
        store.correct(initial.date, requireNotNull(initial.inAt), epoch(current), "Verified final departure")
        Assert.assertEquals("FULL_DAY", store.days.first().single().status)
    }

    @Test fun secondShiftPermissionIsConsumedOnceAcrossWorkdays() = runBlocking {
        current = LocalDateTime.parse("2026-12-03T10:45")
        store.punchIn(shift = dev.ontime.domain.PunchShift.SECOND_SHIFT)
        current = LocalDateTime.parse("2026-12-03T17:45")
        store.punchOut(permissionMinutes = 120)

        current = LocalDateTime.parse("2026-12-04T12:30")
        store.punchIn(shift = dev.ontime.domain.PunchShift.SECOND_SHIFT)
        current = LocalDateTime.parse("2026-12-04T18:45")
        store.punchOut(permissionMinutes = 120)

        val rows = store.days.first().associateBy { it.date }
        Assert.assertEquals(120, rows.getValue("2026-12-03").permissionMinutes)
        Assert.assertEquals("FULL_DAY", rows.getValue("2026-12-03").status)
        Assert.assertEquals(0, rows.getValue("2026-12-04").permissionMinutes)
        Assert.assertEquals("HALF_DAY", rows.getValue("2026-12-04").status)
    }

    @Test fun returningToSavedPunchMinuteKeepsBothLocationsAndConsumesNoCorrection() = runBlocking {
        current = LocalDateTime.parse("2026-12-03T08:13:45.123")
        store.punchIn(location = Fix(0.0, 0.0, 5f, epoch(current)))
        current = LocalDateTime.parse("2026-12-03T17:00:31.456")
        store.punchOut(location = Fix(0.0, 0.0, 5f, epoch(current)))
        val original = store.days.first().single()
        val queued = store.pending()
        Assert.assertNotNull(original.inLocation)
        Assert.assertNotNull(original.outLocation)

        val workDate = LocalDate.parse(original.date)
        val moved = correctionMinute(original.inAt, workDate.atTime(8, 14), india)
        val restored = correctionMinute(original.inAt, workDate.atTime(8, 13), india)
        Assert.assertNotEquals(original.inAt, moved)
        Assert.assertEquals(original.inAt, restored)

        val failure = runCatching {
            store.correct(original.date, requireNotNull(restored), original.outAt, "Test no-op")
        }.exceptionOrNull()
        Assert.assertEquals("Punch times and classification are unchanged.", failure?.message)
        Assert.assertEquals(original, store.days.first().single())
        Assert.assertTrue(store.corrections.first().isEmpty())
        Assert.assertEquals(queued, store.pending())
    }

    @Test fun failedOrFutureCorrectionsRollBackAndLimitIsAtomic() = runBlocking {
        val start=LocalDateTime.parse("2026-12-02T08:14")
        val end=start.withHour(17)
        for(i in 0..4) store.correct("2026-12-02",epoch(start.plusMinutes(i.toLong())),epoch(end),"Timesheet review")
        Assert.assertTrue(runCatching { store.correct("2026-12-02",epoch(start),epoch(end),"Sixth edit") }.isFailure)
        Assert.assertEquals(5,store.corrections.first().size)
        Assert.assertEquals(5,store.pendingCount.first())
        Assert.assertEquals(epoch(start.plusMinutes(4)),store.days.first().single().inAt)
    }
    @Test fun correctionQuotaResetsAtIndiaMidnightEvenWithADifferentWorkZone() = runBlocking {
        store.setting("timezone", "America/Los_Angeles")
        val workZone = ZoneId.of("America/Los_Angeles")
        val date = LocalDate.parse("2026-12-30")
        val punch = date.atTime(8, 15).atZone(workZone).toInstant().toEpochMilli()
        current = LocalDateTime.parse("2026-12-31T23:59")
        repeat(5) { store.correct(date.toString(), punch + it * 60_000, null, "Before reset") }
        Assert.assertTrue(runCatching {
            store.correct(date.toString(), punch + 300_000, null, "Sixth attempt")
        }.exceptionOrNull()?.message?.contains("Monthly correction limit") == true)
        current = LocalDateTime.parse("2027-01-01T00:00")
        store.correct(date.toString(), punch + 300_000, null, "After reset")
        Assert.assertEquals(mapOf("2026-12" to 5, "2027-01" to 1),
            store.corrections.first().groupingBy { it.actionMonth }.eachCount())
    }

    @Test fun dirtyDaySurvivesConcurrentRemoteAndGuestBindsOnce() = runBlocking {
        store.bindAccount("one")
        Assert.assertTrue(runCatching { store.bindAccount("two") }.isFailure)
        store.punchIn()
        val queued=store.pending().single()
        Assert.assertFalse(store.applyRemote("day",queued.key,queued.payload,20))
        Assert.assertEquals(1,store.days.first().size)
        store.ack(queued.id,21)
        Assert.assertTrue(store.applyRemote("day",queued.key,queued.payload,21))
        Assert.assertEquals(0,store.pendingCount.first())
    }
    @Test fun offlinePunchesAndOutboxSurviveReopeningAndBackupRestore() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "persistence-${uid()}.db"
        fun open() = Room.databaseBuilder(context, LocalDb::class.java, databaseName).build()
        try {
            val firstDb = open()
            val backup = try {
                val writer = Store(firstDb, testClock)
                val results = List(2) { async { runCatching { writer.punchIn() } } }.awaitAll()
                Assert.assertEquals(1, results.count { it.isSuccess })
                writer.backup()
            } finally {
                firstDb.close()
            }
            current = current.withHour(17).withMinute(0)
            val reopenedDb = open()
            try {
                val reopened = Store(reopenedDb, testClock)
                Assert.assertEquals(1, reopened.pendingCount.first())
                Assert.assertNull(reopened.days.first().single().outAt)
                reopened.punchOut()
                Assert.assertEquals("FULL_DAY", reopened.days.first().single().status)
                Assert.assertEquals(2, reopened.pendingCount.first())
            } finally {
                reopenedDb.close()
            }
            // Older version-1 backups predate the immutable punch event list.
            val legacyBackup = org.json.JSONObject(backup).apply { remove("punchEvents") }.toString()
            store.restore(legacyBackup)
            Assert.assertEquals(1, store.pendingCount.first())
            Assert.assertEquals(epoch(current.withHour(8).withMinute(15)), store.days.first().single().inAt)
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test fun shiftChoiceDoesNotBypassCustomPunchInCutoff() = runBlocking {
        store.setting("latestStart", "11:00")
        current = LocalDateTime.parse("2026-12-04T11:15")
        val result = runCatching { store.punchIn(shift = dev.ontime.domain.PunchShift.SECOND_SHIFT) }
        Assert.assertTrue(result.isFailure)
        Assert.assertTrue(store.days.first().isEmpty())
    }

    @Test fun holidaySwapSchedulesOnlyItsDatesAndDoesNotChargeLeave() = runBlocking {
        val sunday = LocalDate.parse("2026-12-06")
        val holiday = LocalDate.parse("2026-12-09")
        val plan = dev.ontime.domain.HolidaySwap(sunday, holiday, extendSaturday = true)
        store.saveHolidaySwap(plan)
        Assert.assertTrue(store.holidays.first().any { it.date == holiday.toString() && it.enabled })
        Assert.assertTrue(runCatching { store.recordLeave(holiday.toString(), "CL", 2) }.isFailure)
        Assert.assertTrue(store.leave.first().isEmpty())
        current = LocalDateTime.parse("2026-12-05T08:15")
        store.punchIn()
        current = LocalDateTime.parse("2026-12-05T17:00")
        store.punchOut()
        val saturdayRecord = store.days.first().first { it.date == "2026-12-05" }
        Assert.assertEquals("FULL_DAY", saturdayRecord.status)
        Assert.assertEquals(0, saturdayRecord.otMinutes)
        Assert.assertTrue(saturdayRecord.rules.contains("\"saturdayEnd\":\"17:00\""))
        Assert.assertTrue(runCatching { store.removeHolidaySwap(sunday) }.isFailure)
        current = LocalDateTime.parse("2026-12-06T08:15")
        store.punchIn()
        current = LocalDateTime.parse("2026-12-06T15:30")
        store.punchOut()
        val sundayRecord = store.days.first().first { it.date == "2026-12-06" }
        Assert.assertEquals("FULL_DAY", sundayRecord.status)
        Assert.assertTrue(sundayRecord.extraWork.isEmpty())
        Assert.assertEquals(0, sundayRecord.otMinutes)
        current = LocalDateTime.parse("2026-12-09T08:15")
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
        current = LocalDateTime.parse("2026-12-13T08:15")
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
    }

    @Test fun independentHolidaySwapEditsAreRebasedOntoTheCloudCalendar() = runBlocking {
        val sunday = LocalDate.parse("2026-12-06")
        val local = dev.ontime.domain.HolidaySwap(sunday, sunday.plusDays(1), false)
        val remote = dev.ontime.domain.HolidaySwap(sunday.plusWeeks(1), sunday.plusDays(8), false)
        store.saveHolidaySwap(local)
        val payload = org.json.JSONObject().put("name", "holidaySwaps")
            .put("value", dev.ontime.domain.encodeHolidaySwaps(listOf(remote))).toString()
        Assert.assertTrue(store.mergeHolidaySwapConflict(payload, 4))
        Assert.assertEquals(dev.ontime.domain.encodeHolidaySwaps(listOf(local, remote)), store.settings.first()["holidaySwaps"])
        Assert.assertEquals(4L, store.pending().single().baseRevision)
        Assert.assertEquals(1, store.archived.first().size)
    }

    @Test fun backupRoundTripsReminderPreferencesWithoutChangingTheDatabaseSchema() = runBlocking {
        val reminders = mapOf("enabled_FIRST" to "false", "time_URGENT" to "08:10")
        val backup = store.backup(reminders)
        Assert.assertEquals(reminders, store.restore(backup))
    }

    @Test fun malformedPunchEventBackupIsRejectedBeforeRestoreMutatesData() = runBlocking {
        store.punchIn()
        val backup = org.json.JSONObject(store.backup())
        val events = backup.getJSONArray("punchEvents")
        events.put(events.getJSONObject(0))

        val targetDb = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), LocalDb::class.java).build()
        try {
            val target = Store(targetDb, testClock)
            Assert.assertTrue(runCatching { target.restore(backup.toString()) }.isFailure)
            Assert.assertTrue(target.days.first().isEmpty())
            Assert.assertTrue(target.pending().isEmpty())
        } finally {
            targetDb.close()
        }
    }

    @Test fun existingHolidayCannotBeUsedAsAReplacementDay() = runBlocking {
        val sunday = LocalDate.parse("2026-12-06")
        val holiday = LocalDate.parse("2026-12-09")
        store.setHoliday(holiday.toString(), "Existing holiday")
        val result = runCatching {
            store.saveHolidaySwap(dev.ontime.domain.HolidaySwap(sunday, holiday, extendSaturday = false))
        }
        Assert.assertEquals("Choose a replacement date that is not already a holiday.", result.exceptionOrNull()?.message)
    }

    @Test fun unrecordedHolidaySwapCanBeRemovedWithoutRemovingAnExistingHoliday() = runBlocking {
        val sunday = LocalDate.parse("2026-12-06")
        val holiday = LocalDate.parse("2026-12-09")
        store.saveHolidaySwap(dev.ontime.domain.HolidaySwap(sunday, holiday, extendSaturday = false))
        store.setHoliday(holiday.toString(), "Existing holiday")
        store.removeHolidaySwap(sunday)
        Assert.assertTrue(store.holidays.first().any { it.date == holiday.toString() && it.name == "Existing holiday" && it.enabled })
        current = LocalDateTime.parse("2026-12-06T08:15")
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
    }

    @Test fun sundayClassificationSurvivesUntilPunchOut() = runBlocking {
        current = LocalDateTime.parse("2026-12-06T14:15")
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
        store.punchIn(extraWork = "C-OFF")
        Assert.assertEquals("C-OFF", store.days.first().single().extraWork)
        current = current.plusHours(2)
        store.punchOut()
        val closed = store.days.first().single()
        Assert.assertEquals("EXTRA_WORK", closed.status)
        Assert.assertEquals(120, closed.workedMinutes)
        Assert.assertEquals(0, closed.coffHalfDays)
    }

    @Test fun rejectingACorrectionWithoutACloudRecordRetainsItsProposal() = runBlocking {
        val date = "2026-12-02"
        val start = epoch(LocalDateTime.parse("${date}T08:15"))
        store.correct(date, start, null, "Missed punch")
        val edit = store.pending().single()
        store.stageConflict("missing", edit.stream, "{}", 0)
        store.block(edit.id, "Monthly correction limit reached")
        store.acceptRemote(edit.stream)
        Assert.assertTrue(store.days.first().isEmpty())
        Assert.assertTrue(store.corrections.first().isEmpty())
        Assert.assertEquals(edit.payload, store.archived.first().single().payload)
    }

    @Test fun offlinePermissionClaimsConvergeInWorkDateOrder() = runBlocking {
        val gson = com.google.gson.Gson()
        val earlier = "2026-12-01"
        val later = "2026-12-02"
        fun claim(date: String) = Day(date = date,
            inAt = epoch(LocalDateTime.parse("${date}T08:15")),
            outAt = epoch(LocalDateTime.parse("${date}T16:15")),
            permissionMinutes = 60, rules = """{"departurePolicyVersion":"2"}""")
        Assert.assertTrue(store.applyRemote("day", later, gson.toJson(claim(later)), 1))
        Assert.assertTrue(store.applyRemote("day", earlier, gson.toJson(claim(earlier)), 2))
        val days = store.days.first().associateBy { it.date }
        Assert.assertEquals(60, days.getValue(earlier).permissionMinutes)
        Assert.assertEquals(0, days.getValue(later).permissionMinutes)
        Assert.assertEquals("HALF_DAY", days.getValue(later).status)
        Assert.assertNotNull(days.getValue(later).outAt)
        Assert.assertEquals(60, org.json.JSONObject(days.getValue(later).rules).optInt("unappliedPermissionMinutes"))
    }

    @Test fun cancellingOverlappingLeaveKeepsPunches() = runBlocking {
        val date = current.toLocalDate().toString()
        store.recordLeave(date, "CL", 1)
        store.punchIn()
        current = current.withHour(17).withMinute(0)
        store.punchOut()
        Assert.assertTrue(store.days.first().single().hasLeaveConflict(store.leave.first().single()))
        store.cancelLeave(date)
        Assert.assertTrue(store.leave.first().isEmpty())
        Assert.assertNotNull(store.days.first().single().outAt)
        Assert.assertTrue(store.pending().any { it.kind == "setting" })
    }

    @Test fun leaveRejectsHolidaysAndWeeklyOffs() = runBlocking {
        store.setHoliday("2026-12-04", "Company holiday")
        for (date in listOf("2026-12-04", "2026-12-06")) {
            Assert.assertTrue(runCatching { store.recordLeave(date, "CL", 2) }.isFailure)
        }
        Assert.assertTrue(store.leave.first().isEmpty())
    }

    @Test fun punchOutAfterMidnightClosesTheOriginalWorkDate() = runBlocking {
        store.punchIn()
        current = LocalDateTime.parse("2026-12-04T00:10")
        store.punchOut(workDate = "2026-12-03")
        val row = store.days.first().single()
        Assert.assertEquals("2026-12-03", row.date)
        Assert.assertEquals("FULL_DAY", row.status)
        Assert.assertEquals(420, row.otMinutes)
        Assert.assertEquals(epoch(current), row.outAt)
    }

    @Test fun correctedOffDayCanChangeExtraWorkClassification() = runBlocking {
        current = LocalDateTime.parse("2026-12-07T08:15")
        val date = "2026-12-06"
        val arrival = epoch(LocalDateTime.parse("${date}T14:00"))
        val departure = epoch(LocalDateTime.parse("${date}T18:00"))
        store.correct(date, arrival, departure, "Recorded missing holiday shift", "OT")
        Assert.assertEquals(240, store.days.first().single().otMinutes)
        store.correct(date, arrival, departure, "Choose compensatory time", "C-OFF")
        val row = store.days.first().single()
        Assert.assertEquals(0, row.otMinutes)
        Assert.assertEquals("C-OFF", row.extraWork)
    }

    @Test fun stagedConflictDoesNotPreventApplyingAnIndependentRecord() = runBlocking {
        store.setting("annualCL", "12")
        val gson = com.google.gson.Gson()
        val competing = gson.toJson(Setting("annualCL", "16"))
        Assert.assertFalse(store.applyRemote("setting", "annualCL", competing, 10))
        Assert.assertTrue(store.applyRemote("setting", "breakMinutes", gson.toJson(Setting("breakMinutes", "15")), 11))
        Assert.assertEquals("15", store.settings.first()["breakMinutes"])
        Assert.assertEquals("12", store.settings.first()["annualCL"])
        store.acceptRemote("setting/annualCL")
        Assert.assertEquals("16", store.settings.first()["annualCL"])
    }

    @Test fun quarantinedEditDoesNotBlockAnotherStream() = runBlocking {
        store.setting("annualCL", "12")
        store.setting("breakMinutes", "10")
        val edits = store.pending()
        store.quarantineOutgoing(edits[0].id, "Rejected")
        Assert.assertEquals(edits[1].id, store.pending().single().id)
        Assert.assertEquals(edits[0].payload, store.archived.first().single().payload)
    }

    @Test fun deletedCloudAccountRetainsAttendanceAndPreventsRebinding() = runBlocking {
        store.bindAccount("old")
        store.punchIn()
        store.detachDeletedAccount()
        Assert.assertEquals("old", store.boundAccount())
        Assert.assertTrue(store.pending().isEmpty())
        Assert.assertEquals(1, store.days.first().size)
        Assert.assertTrue(runCatching { store.bindAccount("new") }.isFailure)
        Assert.assertEquals("old", store.boundAccount())
    }

    @Test fun detachedAccountLedgerRemainsReadableAfterSessionRemoval() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val account = "detached-${UUID.randomUUID()}"
        LocalLedgers.open(context, account).saveProfile(Profile(name = "Deleted account fixture"))
        context.getSharedPreferences("cloud_state", Context.MODE_PRIVATE).edit()
            .clear().putString("detached_account", account).commit()

        Assert.assertEquals(account, Cloud.localLedgerAccountId(context))
        Assert.assertEquals("Deleted account fixture", Store.get(context).profile.first().name)

        context.getSharedPreferences("cloud_state", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test fun missingSecondShiftCorrectionUsesTheSelectedSlot() = runBlocking {
        current = LocalDateTime.parse("2026-12-04T20:45")
        val date = current.toLocalDate()
        val arrival = epoch(date.atTime(11, 30))
        val end = epoch(date.atTime(17, 0))
        Assert.assertTrue(runCatching {
            store.correct(date.toString(), arrival, end, "Missing punch")
        }.isFailure)
        store.correct(date.toString(), arrival, end, "Missing punch", shift = dev.ontime.domain.PunchShift.SECOND_SHIFT)
        Assert.assertEquals("HALF_DAY", db.records().day(date.toString())?.status)
        store.correct(date.toString(), arrival, epoch(date.atTime(19, 45)), "Verified departure")
        Assert.assertEquals("FULL_DAY", db.records().day(date.toString())?.status)
    }

    @Test fun sameInstantPunchOutKeepsTheOpenPunch() = runBlocking {
        store.punchIn()
        Assert.assertTrue(runCatching { store.punchOut() }.isFailure)
        Assert.assertNull(store.days.first().single().outAt)
        Assert.assertEquals(1, store.pending().size)
    }

    @Test fun backdatedCorrectionAndRemoteVoidReplayOnlyTheirWorkMonth() = runBlocking {
        current = LocalDateTime.parse("2027-01-04T18:00")
        val dayDates = listOf("2026-12-28", "2026-12-29", "2026-12-30", "2026-12-31", "2027-01-04")
        fun stamp(date: String, time: String) = epoch(LocalDateTime.parse("${date}T$time"))
        for ((index, date) in dayDates.withIndex()) {
            val row = Day(date = date, inAt = stamp(date, "08:16"),
                outAt = if (index == 0) null else stamp(date, "17:00"))
            Assert.assertTrue(store.applyRemote("day", date, com.google.gson.Gson().toJson(row), index + 1L))
        }
        val corrected = dayDates[1]
        suspend fun allowance(date: String) = store.days.first().single { it.date == date }.allowance
        Assert.assertEquals(2, allowance(dayDates[3]))
        Assert.assertEquals(1, allowance(dayDates[4]))
        store.correct(corrected, stamp(corrected, "08:15"), stamp(corrected, "17:00"), "Verified arrival")
        Assert.assertEquals(1, allowance(dayDates[3]))
        val deleted = dayDates.first()
        Assert.assertTrue(store.applyRemote("day_void", deleted, dayVoidBody(deleted, stamp(deleted, "08:16"), 1), 20))
        Assert.assertTrue(store.days.first().none { it.date == deleted })
        Assert.assertEquals(1, allowance(dayDates[3]))
        Assert.assertEquals(1, allowance(dayDates[4]))
    }

    @Test fun rejectedPunchLeavesNoPartialRecord() = runBlocking {
        current=current.withHour(13)
        Assert.assertTrue(runCatching { store.punchIn() }.isFailure)
        Assert.assertTrue(store.days.first().isEmpty())
        Assert.assertEquals(0,store.pendingCount.first())
    }
}
