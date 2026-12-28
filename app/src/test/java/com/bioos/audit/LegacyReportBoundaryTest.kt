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
class LegacyReportBoundaryTest {
    private enum class Action { GENERATE, ACCEPT, REJECT, HISTORIC }
    private fun legacy(action: Action) = runBlocking {
        val start = 200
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
            for (age in listOf(98L, 84L, 0L)) {
                dao.upsertMeasurement(com.bioos.data.db.BodyMeasurementRowEntity(
                    dayKey = day.minusDays(age).toString(), timestampMs = clock() - age * 86400000L,
                    waistA = if (age == 0L) null else 80 + age / 10f, chestA = if (age == 0L) 94f else null))
            }
            val body = BodyRepository(RoomBodyDataSource(dao), profiles, PhotoStorage(app.filesDir), scope, clock = clock)
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), scope, clock = clock)
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, offset::get, clock = clock)
            val signals = SignalsBuilder.build(day.toString(), emptyList(),
                withTimeout(10000) { body.measurements.first { it.size == 3 } }, heightCm = 180)
            assertNull(signals.currentWaistCm)
            assertNull(signals.waist2w)

            // Freeze the old wire format independently of the current encoder.
            val report = """{"goal":"MASS","kind":"CHANGES","verdict":"archiwum",
                "changes":[{"type":"kcal","rule":3,"text":"propozycja","newOffset":350,"delta":150}],
                "deferred":[],"unchanged":[],"advice":[],"trends":[],"matched":[3]}"""
            val state = if (action == Action.HISTORIC) "REJECTED" else "PENDING"
            val decisions = """[{"status":"$state","note":null}]"""
            val id = dao.upsertCheckInReport(com.bioos.data.db.CheckInReportEntity(
                weekKey = week, dayKey = day.toString(), createdAtMs = clock() - 300000L, goal = "MASS",
                verdictKind = "CHANGES", verdict = "archiwum", reportJson = report,
                decisionsJson = decisions, sleepHours = 7f))
            val storage = RoomCheckInDataSource(dao)
            assertEquals(id, requireNotNull(storage.getReport(week)).id)
            val service = CheckInService(storage, profiles, body, training, calories, readiness, offset::get,
                { writes.incrementAndGet(); offset.set(it) }, scope, clock = clock)
            withTimeout(10000) { service.current.first { it != null } }
            when (action) {
                Action.GENERATE -> {
                    assertTrue(service.generate() is CheckInService.GenerateOutcome.Created)
                    assertNotEquals("archiwum", requireNotNull(storage.getReport(week)).report.verdict)
                }
                Action.ACCEPT -> {
                    val result = service.decide(week, 0, true)
                    assertTrue(result.toString(), result is CheckInService.DecideOutcome.Failed)
                    assertNotEquals(DecisionStatus.ACCEPTED, requireNotNull(storage.getReport(week)).decisions.single().status)
                }
                Action.REJECT -> {
                    assertTrue(service.decide(week, 0, false) is CheckInService.DecideOutcome.Rejected)
                    assertEquals(DecisionStatus.REJECTED, requireNotNull(storage.getReport(week)).decisions.single().status)
                }
                Action.HISTORIC -> {
                    assertTrue(service.generate(true) is CheckInService.GenerateOutcome.Existing)
                    val kept = requireNotNull(storage.getReport(week))
                    assertEquals(id, kept.id)
                    assertEquals("archiwum", kept.report.verdict)
                    assertEquals(DecisionStatus.REJECTED, kept.decisions.single().status)
                }
            }
            assertEquals(start, offset.get())
            assertEquals(0, writes.get())
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }

    @Test fun oldPendingReportIsRebuilt() = legacy(Action.GENERATE)
    @Test fun staleActionCannotApply() = legacy(Action.ACCEPT)
    @Test fun canStillRefuse() = legacy(Action.REJECT)
    @Test fun finalHistoryIsNotRewritten() = legacy(Action.HISTORIC)
}
