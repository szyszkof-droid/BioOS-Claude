package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.body.*
import com.bioos.data.checkin.*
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
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class TargetDecisionRaceTest {
    private enum class Edit { NONE, BEFORE, DURING, REJECT }
    private fun scenario(start: Int, target: Int, mode: Edit, manual: Int) = runBlocking {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, BioDatabase::class.java).build()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val day = LocalDate.of(2026, 9, 24)
        val clock = { day.atTime(8, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
        val week = WeekKeys.of(day.toString())
        val offset = AtomicInteger(start)
        val writes = AtomicInteger()
        try {
            val dao = db.bioDao()
            val profile = RoomProfileDataSource(db)
            profile.upsertProfile(ProfileMapper.toEntity(validProfile().copy(goal = Goal.MASS), 1, clock(), clock()))
            val profiles = ProfileRepository(profile, scope, clock = clock)
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            val training = TrainingService(RoomTrainingDataSource(db), profiles, scope, clock = clock)
            withTimeout(10000) { training.plan.first { it !is PlanState.Loading } }
            val body = BodyRepository(RoomBodyDataSource(dao), profiles, PhotoStorage(app.filesDir), scope, clock = clock)
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), scope, clock = clock)
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, offset::get, clock = clock)
            val change = Change.KcalOffset(3, target, target - start, "Zmiana celu")
            val report = CorrectionReport(Goal.MASS, VerdictKind.CHANGES, "Próba", listOf(change),
                emptyList(), emptyList(), emptyList(), emptyList(), listOf(3))
            val storage = RoomCheckInDataSource(dao)
            storage.saveReport(StoredReport(0, week, day.toString(), clock(), 7.0, report, listOf(ChangeDecision())))
            val source = object : CheckInDataSource by storage {
                override suspend fun updateDecisions(id: Long, decisions: List<ChangeDecision>) {
                    storage.updateDecisions(id, decisions)
                    if (mode == Edit.DURING && decisions.single().status == DecisionStatus.PENDING) offset.set(manual)
                }
            }
            val service = CheckInService(source, profiles, body, training, calories, readiness, offset::get,
                { writes.incrementAndGet(); offset.set(it) }, scope, clock = clock)
            withTimeout(10000) { service.current.first { it != null } }
            if (mode == Edit.BEFORE || mode == Edit.REJECT) offset.set(manual)
            val outcome = service.decide(week, 0, mode != Edit.REJECT)
            val decision = requireNotNull(storage.getReport(week)).decisions.single()
            when (mode) {
                Edit.NONE -> {
                    assertTrue(outcome is CheckInService.DecideOutcome.Applied)
                    assertEquals(target, offset.get())
                    assertEquals(DecisionStatus.ACCEPTED, decision.status)
                    assertFalse(service.decide(week, 0, true) is CheckInService.DecideOutcome.Applied)
                    assertEquals(1, writes.get())
                }
                else -> {
                    assertEquals(manual, offset.get())
                    assertEquals(0, writes.get())
                    assertNotEquals(DecisionStatus.ACCEPTED, decision.status)
                    assertFalse(outcome is CheckInService.DecideOutcome.Applied)
                    if (mode == Edit.REJECT) assertEquals(DecisionStatus.REJECTED, decision.status)
                }
            }
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test fun smallerManualIncreaseIsStillAChange() = scenario(200, 350, Edit.BEFORE, 250)
    @Test fun smallerManualDecreaseIsStillAChange() = scenario(350, 200, Edit.BEFORE, 300)
    @Test fun staleGoalDuringWrite() = scenario(200, 350, Edit.DURING, 400)
    @Test fun staleDecreaseDuringWrite() = scenario(350, 200, Edit.DURING, 150)
    @Test fun explicitRejectionKeepsManualValue() = scenario(350, 200, Edit.REJECT, 250)
    @Test fun unchangedGoalAppliedOnce() = scenario(200, 350, Edit.NONE, 200)
}
