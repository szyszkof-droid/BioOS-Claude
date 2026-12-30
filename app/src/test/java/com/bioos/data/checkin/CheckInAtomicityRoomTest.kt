package com.bioos.data.checkin

import android.app.Application
import androidx.room.Room
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.WeightEntryEntity
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.domain.nutrition.CalorieTargetState
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.nutrition.RoomCalorieDataSource
import com.bioos.data.profile.*
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.data.readiness.RoomReadinessDataSource
import com.bioos.data.strength.*
import com.bioos.domain.checkin.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.PlanDay
import com.bioos.domain.strength.PlanItem
import com.bioos.domain.strength.SplitType
import com.bioos.domain.strength.TrainingPlan
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** CF11 on the real Room tables. The failure happens in SQLite, independent of the service implementation. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CheckInAtomicityRoomTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val day = "2026-12-27"
    private val week = WeekKeys.of(day)
    private var now = LocalDate.parse(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private var offset: Int? = null
    private var writes = 0
    private var rejectConfiguration = false
    private var interruptAfterOffset = false

    private inner class Fixture(name: String) {
        val db = Room.databaseBuilder(app, BioDatabase::class.java, name).build()
        val room = RoomCheckInDataSource(db.bioDao())
        val volume = RoomTrainingDataSource(db)
        val profile = RoomProfileDataSource(db)
        private val job = SupervisorJob()
        private val scope = CoroutineScope(job + Dispatchers.IO)
        lateinit var training: TrainingService
        lateinit var calories: CalorieTargetService
        lateinit var service: CheckInService
        suspend fun start() {
            val profiles = ProfileRepository(profile, scope, clock = { now })
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            training = TrainingService(volume, profiles, scope, clock = { now })
            withTimeout(10000) { training.plan.first { it !is PlanState.Loading } }
            val body = BodyRepository(RoomBodyDataSource(db.bioDao()), profiles, PhotoStorage(app.filesDir), scope, clock = { now })
            calories = CalorieTargetService(RoomCalorieDataSource(db.bioDao()), profiles, { offset }, clock = { now })
            val readiness = ReadinessRepository(RoomReadinessDataSource(db.bioDao()), scope, clock = { now })
            service = CheckInService(room, profiles, body, training, calories, readiness, { offset },
                {
                    check(!rejectConfiguration) { "configuration unavailable" }
                    writes++
                    offset = it
                    check(!interruptAfterOffset) { "interrupted before calorie refresh" }
                }, scope, clock = { now })
        }

        suspend fun seed(changes: List<Change>) {
            profile.upsertProfile(ProfileMapper.toEntity(validProfile(), 1, now, now))
            // Exercise the transactional write and its injected faults with a valid plan.
            val items = changes.filterIsInstance<Change.Volume>().map {
                val key = when (it.group) {
                    MuscleGroup.BICEPS -> "curl_db"
                    MuscleGroup.CHEST -> "bench_bb"
                    MuscleGroup.QUADS -> "squat_bb"
                    else -> error("Add a matching exercise for this fixture")
                }
                PlanItem(key, it.group)
            }
            if (items.isNotEmpty()) volume.replacePlan(
                TrainingPlan(SplitType.entries.first(), listOf(PlanDay("QA", items))), now - 1, "QA")
            val report = CorrectionReport(Goal.MASS, VerdictKind.CHANGES, "QA", changes,
                emptyList(), emptyList(), emptyList(), emptyList(), changes.map { it.rule })
            room.saveReport(StoredReport(0, week, day, now, 5.0, report, changes.map { ChangeDecision() }))
        }

        fun failAt(target: String) {
            db.openHelper.writableDatabase.execSQL(
                "CREATE TRIGGER stop_cf BEFORE $target BEGIN SELECT RAISE(ABORT, 'cf fault'); END"
            )
        }

        suspend fun close() {
            job.cancelAndJoin()
            db.close()
        }
        suspend fun sets() = volume.getVolumeAdjustments().sumOf { it.extraSets }
        suspend fun status() = checkNotNull(room.getReport(week)).decisions.single().status
    }

    private fun increase(n: Int = 2, group: MuscleGroup = MuscleGroup.BICEPS) =
        Change.Volume(5, group, n, false, "QA")

    private fun retry(fault: String?, reopen: Boolean, change: Change.Volume = increase()) = runBlocking {
        val name = "decision-" + UUID.randomUUID() + ".db"
        var f = Fixture(name)
        try {
            f.seed(listOf(change))
            f.start()
            if (fault != null) f.failAt(fault)
            val one = f.service.decide(week, 0, true)
            val status = f.status()
            val first = f.sets()
            if (fault != null) f.db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_cf")
            if (reopen) {
                f.close()
                f = Fixture(name)
                f.start()
            }
            assertEquals(status, f.status())
            assertEquals(first, f.sets())
            val two = f.service.decide(week, 0, true)
            println("CF11 $fault $reopen 1 $one $status $first 2 $two ${f.status()} ${f.sets()}")
            assertEquals(fault == null, one is CheckInService.DecideOutcome.Applied)
            assertEquals(fault != null, two is CheckInService.DecideOutcome.Applied)
            assertEquals(DecisionStatus.ACCEPTED, f.status())
            assertEquals(change.extraSets, f.sets())
            assertEquals(change.extraSets, f.training.adjustments.value.single().extraSets)
            assertEquals(if (fault == null) change.extraSets else 0, first)
        } finally { f.close() }
    }

    private val decisions = "UPDATE OF decisionsJson ON checkin_report"
    private val volume = "INSERT ON volume_adjustment"
    @Test fun noFailure() = retry(null, false)
    @Test fun noFailureReopen() = retry(null, true)
    @Test fun volumeInsertFails() = retry(volume, false)
    @Test fun volumeInsertFailsReopen() = retry(volume, true)
    @Test fun decisionUpdateFails() = retry(decisions, false)
    @Test fun decisionUpdateFailsReopen() = retry(decisions, true)
    @Test fun oneExtraChestSet() = retry(decisions, true, increase(1, MuscleGroup.CHEST))
    @Test fun oneExtraQuadSet() = retry(decisions, false, increase(1, MuscleGroup.QUADS))

    @Test fun twoIndependentChoicesAreAppliedOnceEach() = runBlocking {
        val f = Fixture("two-" + UUID.randomUUID() + ".db")
        try {
            f.seed(listOf(increase(1), increase(1, MuscleGroup.CHEST)))
            f.start()
            for (i in 0..1) {
                assertTrue(f.service.decide(week, i, true) is CheckInService.DecideOutcome.Applied)
                assertTrue(f.service.decide(week, i, true) is CheckInService.DecideOutcome.Failed)
            }
            assertEquals(2, f.sets())
            assertEquals(2, f.volume.getVolumeAdjustments().size)
        } finally { f.close() }
    }

    private fun includingNonVolume(change: Change, fail: Boolean) = runBlocking {
        val name = "other-" + UUID.randomUUID() + ".db"
        var f = Fixture(name)
        try {
            f.seed(listOf(change))
            f.start()
            val oldBlock = f.volume.getBlock()
            if (fail) f.failAt(decisions)
            val one = f.service.decide(week, 0, true)
            if (fail) {
                f.db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_cf")
                assertTrue(one is CheckInService.DecideOutcome.Failed)
                assertEquals(DecisionStatus.PENDING, f.status())
                assertEquals(oldBlock, f.volume.getBlock())
                assertEquals(0, writes)
            } else assertTrue(one is CheckInService.DecideOutcome.Applied)

            f.close()
            f = Fixture(name)
            f.start()
            val second = f.service.decide(week, 0, true)
            assertEquals(fail, second is CheckInService.DecideOutcome.Applied)
            assertEquals(DecisionStatus.ACCEPTED, f.status())
            if (change is Change.KcalOffset) {
                assertEquals(1, writes)
                assertEquals(change.newOffsetKcal, offset)
            } else assertNotNull(f.volume.getBlock())
        } finally { f.close() }
    }

    @Test fun deloadDecisionAbort() = includingNonVolume(Change.Deload(text = "QA"), true)
    @Test fun deloadNoFault() = includingNonVolume(Change.Deload(text = "QA"), false)
    @Test fun kcalDecisionAbort() = includingNonVolume(Change.KcalOffset(2, 275, 75, "QA"), true)
    @Test fun kcalNoFault() = includingNonVolume(Change.KcalOffset(2, 275, 75, "QA"), false)

    private fun failedConfiguration(retryDays: Long, manualOverride: Int? = null, reject: Boolean = false) = runBlocking {
        val name = "pending-" + UUID.randomUUID() + ".db"
        var f = Fixture(name)
        try {
            f.seed(listOf(Change.KcalOffset(2, 285, 85, "QA")))
            f.start()
            rejectConfiguration = true
            assertTrue(f.service.decide(week, 0, true) is CheckInService.DecideOutcome.Failed)
            assertEquals(0, writes)
            assertNull(offset)
            val operation = f.room.getReport(week)!!.decisions.single().operationId
            assertNotNull(operation)
            f.close()

            now += retryDays * 86_400_000L
            rejectConfiguration = false
            offset = manualOverride
            f = Fixture(name)
            f.start()
            val outcome = f.service.decide(week, 0, !reject)
            val result = f.room.getReport(week)!!.decisions.single()
            when {
                reject -> {
                    assertTrue(outcome is CheckInService.DecideOutcome.Rejected)
                    assertEquals(DecisionStatus.REJECTED, result.status)
                    assertNull(offset)
                    assertEquals(0, writes)
                }
                manualOverride != null -> {
                    assertTrue(outcome is CheckInService.DecideOutcome.Failed)
                    assertEquals(DecisionStatus.PENDING, result.status)
                    assertEquals(manualOverride, offset)
                    assertEquals(0, writes)
                }
                else -> {
                    assertTrue(outcome is CheckInService.DecideOutcome.Applied)
                    assertEquals(DecisionStatus.ACCEPTED, result.status)
                    assertEquals(285, offset)
                    assertEquals(1, writes)
                    assertEquals(operation, result.operationId)
                    assertEquals(LocalDate.parse(day).plusDays(retryDays).toString(), result.decidedOnDayKey)
                }
            }
        } finally { f.close() }
    }

    @Test fun retryNextWeekUsesActualChangeDate() = failedConfiguration(1)
    @Test fun delayedRetryStartsItsOwnInterval() = failedConfiguration(6)
    @Test fun sameDayRetry() = failedConfiguration(0)
    @Test fun manualChangeDuringInterruptionWins() = failedConfiguration(1, manualOverride = 300)
    @Test fun mayDeclineWhenNoChangeWasMade() = failedConfiguration(2, reject = true)

    @Test fun interruptedAfterConfigurationWrite() = runBlocking {
        val name = "cross-" + UUID.randomUUID() + ".db"
        var f = Fixture(name)
        try {
            f.seed(listOf(Change.KcalOffset(2, 320, 120, "QA")))
            f.start()
            f.failAt("$decisions WHEN NEW.decisionsJson LIKE '%ACCEPTED%'")
            val first = f.service.decide(week, 0, true)
            assertTrue(first is CheckInService.DecideOutcome.Failed)
            f.db.openHelper.writableDatabase.execSQL("DROP TRIGGER stop_cf")
            assertEquals(1, writes)
            assertEquals(320, offset)
            f.close()
            now += 86_400_000L
            f = Fixture(name)
            f.start()
            f.service.decide(week, 0, true)
            assertEquals(DecisionStatus.ACCEPTED, f.status())
            assertEquals(day, f.room.getReport(week)?.decisions?.single()?.decidedOnDayKey)
            assertEquals(1, writes)
        } finally { f.close() }
    }

    private fun resumeTarget(interrupt: Boolean, days: Long, newer: Boolean = false) = runBlocking {
        val name = "target-" + UUID.randomUUID() + ".db"
        var f = Fixture(name)
        try {
            f.seed(listOf(Change.KcalOffset(2, 320, 120, "QA")))
            val dao = f.db.bioDao()
            for (i in 0..28) {
                val key = LocalDate.parse(day).minusDays(i.toLong()).toString()
                val at = now - i * 86_400_000L
                dao.upsertWeight(WeightEntryEntity(key, 80f - 0.3f * (i / 7), at))
                if (i > 0) dao.insertNutritionLog(NutritionLogEntity(
                    dayKey = key, timestampMs = at, mealDescription = "QA", calories = 2800,
                    proteinG = 200, fatG = 80, carbsG = 320
                ))
            }
            f.start()
            assertEquals(2738, f.calories.refresh()!!.targetKcal)
            interruptAfterOffset = interrupt
            val result = f.service.decide(week, 0, true)
            assertEquals(interrupt, result is CheckInService.DecideOutcome.Failed)
            assertEquals(320, offset)
            assertEquals(1, writes)
            assertEquals(if (interrupt) DecisionStatus.PENDING else DecisionStatus.ACCEPTED, f.status())
            val state = RoomCalorieDataSource(dao)
            if (newer) state.saveState(CalorieTargetState(2811, "2026-12-28", Goal.MASS, 2738))
            f.close()

            interruptAfterOffset = false
            now += days * 86_400_000L
            f = Fixture(name)
            f.start()
            f.service.resetTrainerState()
            val expected = if (newer) CalorieTargetState(2811, "2026-12-28", Goal.MASS, 2738)
                else CalorieTargetState(2783, day, Goal.MASS, 2738)
            assertEquals(expected, RoomCalorieDataSource(f.db.bioDao()).getState())
            if (days >= 6) {
                // Przerwa bez pomiarów przełącza prezentację na wzór. Nie może skasować utrwalonego celu.
                assertEquals(CalorieMode.FORMULA, f.calories.refresh()!!.mode)
                assertEquals(expected, RoomCalorieDataSource(f.db.bioDao()).getState())
                val resumed = f.db.bioDao()
                for (i in 0 until days) {
                    val key = LocalDate.parse(day).plusDays(i).toString()
                    val at = now - (days - i) * 86_400_000L
                    if (i > 0) resumed.upsertWeight(WeightEntryEntity(key, 80f, at))
                    resumed.insertNutritionLog(NutritionLogEntity(
                        dayKey = key, timestampMs = at, mealDescription = "QA", calories = 2800,
                        proteinG = 200, fatG = 80, carbsG = 320
                    ))
                }
                f.close()
                f = Fixture(name)
                f.start()
                f.service.resetTrainerState()
                assertEquals(CalorieMode.ADAPTIVE, f.calories.preview()!!.mode)
            }
            assertEquals(expected.targetKcal, f.calories.refresh()!!.targetKcal)
            assertEquals(1, writes)
            if (!newer) {
                assertEquals(DecisionStatus.ACCEPTED, f.status())
                assertEquals(day, f.room.getReport(week)!!.decisions.single().decidedOnDayKey)
                assertFalse(f.calories.kcalChangeAllowed())
                f.service.resetTrainerState()
                assertEquals(expected, RoomCalorieDataSource(f.db.bioDao()).getState())
            }
        } finally { f.close() }
    }

    @Test fun offsetBeforeRefreshSurvivesWeekChange() = resumeTarget(true, 1)
    @Test fun offsetBeforeRefreshSurvivesLateRestart() = resumeTarget(true, 6)
    @Test fun directCommitAndRestartHaveSameTarget() = resumeTarget(false, 1)
    @Test fun doNotOverwriteNewerTargetOnRecovery() = resumeTarget(true, 1, newer = true)

    private fun jointStep(initial: Int, morning: Int, requested: Int, accepted: Int, delayDays: Long) = runBlocking {
        val f = Fixture("joint-" + UUID.randomUUID() + ".db")
        try {
            f.seed(listOf(Change.KcalOffset(3, requested, requested - 275, "QA")))
            val dao = f.db.bioDao()
            val state = RoomCalorieDataSource(dao)
            val date = LocalDate.parse(day)
            state.saveState(CalorieTargetState(initial, date.minusDays(10).toString(), Goal.MASS, initial - 100))
            for (i in 0..20) {
                val key = date.minusDays(i.toLong()).toString()
                val at = now - i * 86_400_000L
                dao.upsertWeight(WeightEntryEntity(key, 80f, at))
                if (i in 1..14) dao.insertNutritionLog(NutritionLogEntity(
                    dayKey = key, timestampMs = at, mealDescription = "QA", calories = 2700,
                    proteinG = 180, fatG = 80, carbsG = 320
                ))
            }
            f.start()
            assertEquals(morning, f.calories.refresh()!!.targetKcal)
            assertEquals(initial, state.getState()!!.previousKcal)
            now += delayDays * 86_400_000L
            val outcome = f.service.decide(week, 0, true)
            assertTrue(outcome.toString(), outcome is CheckInService.DecideOutcome.Applied)
            assertEquals(requested, offset)
            assertEquals(1, writes)
            assertEquals(DecisionStatus.ACCEPTED, f.status())
            assertEquals(accepted, state.getState()!!.targetKcal)
            assertEquals(date.plusDays(delayDays).toString(), state.getState()!!.changedOnDayKey)
            repeat(2) { assertEquals(accepted, f.calories.refresh()!!.targetKcal) }
            val saved = state.getState()
            val decisionTime = now
            for (days in listOf(1, 6, 7)) {
                now = decisionTime + days * 86_400_000L
                assertEquals("day $days", days == 7, f.calories.kcalChangeAllowed())
                f.calories.preview()
                assertEquals(saved, state.getState())
            }
        } finally { f.close() }
    }

    @Test fun morningUsesFullStepBeforeSundayCheckIn() = jointStep(2500, 2750, 350, 2750, 0)
    @Test fun mondayAcceptanceCannotRepeatSundayStep() = jointStep(2500, 2750, 350, 2750, 1)
    @Test fun loweringCannotRepeatFullMorningStep() = jointStep(3400, 3150, 200, 3150, 0)
    @Test fun offsetCanUseRemainderOfMorningStep() = jointStep(2750, 2945, 350, 3000, 0)
    @Test fun checkInMayReverseMorningDirection() = jointStep(2750, 2945, 200, 2870, 0)
}
