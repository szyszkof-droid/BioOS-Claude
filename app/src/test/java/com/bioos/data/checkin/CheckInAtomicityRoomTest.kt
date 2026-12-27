package com.bioos.data.checkin

import android.app.Application
import androidx.room.Room
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.db.BioDatabase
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

    private inner class Fixture(name: String) {
        val db = Room.databaseBuilder(app, BioDatabase::class.java, name).build()
        val room = RoomCheckInDataSource(db.bioDao())
        val volume = RoomTrainingDataSource(db)
        val profile = RoomProfileDataSource(db)
        private val job = SupervisorJob()
        private val scope = CoroutineScope(job + Dispatchers.IO)
        lateinit var training: TrainingService
        lateinit var service: CheckInService
        suspend fun start() {
            val profiles = ProfileRepository(profile, scope, clock = { now })
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            training = TrainingService(volume, profiles, scope, clock = { now })
            withTimeout(10000) { training.plan.first { it !is PlanState.Loading } }
            val body = BodyRepository(RoomBodyDataSource(db.bioDao()), profiles, PhotoStorage(app.filesDir), scope, clock = { now })
            val calories = CalorieTargetService(RoomCalorieDataSource(db.bioDao()), profiles, { offset }, clock = { now })
            val readiness = ReadinessRepository(RoomReadinessDataSource(db.bioDao()), scope, clock = { now })
            service = CheckInService(room, profiles, body, training, calories, readiness, { offset },
                { writes++; offset = it }, scope, clock = { now })
        }

        suspend fun seed(changes: List<Change>) {
            profile.upsertProfile(ProfileMapper.toEntity(validProfile(), 1, now, now))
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
}
