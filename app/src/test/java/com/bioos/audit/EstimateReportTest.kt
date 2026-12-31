package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.body.*
import com.bioos.data.checkin.*
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.EstimateSource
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
class EstimateReportTest {
    @Test fun mixedEntriesCountTheDayOnceAndIgnoreEstimatesOutsideTheWindow() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try {
            val day = "2026-03-04"
            val yesterday = "2026-03-03"
            val dao = db.bioDao()
            val source = RoomCheckInDataSource(dao)
            val row = NutritionLogEntity(dayKey = day, timestampMs = 101L, mealDescription = "Składnik",
                calories = 214, proteinG = 11, fatG = 10, carbsG = 20, estimateConfirmed = false)
            for (origin in listOf(EstimateSource.AI, EstimateSource.OFFLINE, EstimateSource.DATABASE, EstimateSource.USER)) {
                dao.insertNutritionLog(row.copy(estimateSource = origin))
            }
            dao.insertNutritionLog(row.copy(dayKey = yesterday, estimateSource = EstimateSource.USER))
            dao.insertNutritionLog(row.copy(dayKey = "2026-03-05", estimateSource = EstimateSource.AI))
            val sample = source.proteinEvidence(listOf(day, yesterday))
            assertEquals(listOf(day), sample.estimatedDays)
            assertEquals(mapOf(day to 44, yesterday to 11), sample.grams)
        } finally {
            db.close()
        }
    }

    @Test fun changingOnlyEvidenceQualitySurvivesReopeningTheReport() = runBlocking {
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
            val body = BodyRepository(RoomBodyDataSource(dao), profiles, PhotoStorage(app.filesDir), scope, clock = clock)
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), scope, clock = clock)
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, offset::get, clock = clock)
            val storage = RoomCheckInDataSource(dao)
            val service = CheckInService(storage, profiles, body, training, calories, readiness, offset::get,
                { writes.incrementAndGet(); offset.set(it) }, scope, clock = clock)
            val yesterday = day.minusDays(1).toString()
            val sample = NutritionLogEntity(dayKey = yesterday, timestampMs = clock() - 86400000L,
                mealDescription = "Owsianka", calories = 370, proteinG = 28, carbsG = 42, fatG = 10,
                estimateSource = EstimateSource.OFFLINE, estimateConfirmed = true)
            val id = dao.insertNutritionLog(sample)
            suspend fun report(): CorrectionReport {
                assertTrue(service.generate(true) is CheckInService.GenerateOutcome.Created)
                return requireNotNull(RoomCheckInDataSource(dao).getReport(week)).report
            }
            val confirmed = report()
            dao.updateNutritionLog(sample.copy(id = id, estimateConfirmed = false))
            val estimated = report()
            assertEquals(confirmed.proteinWindow, estimated.proteinWindow)
            assertNotEquals(confirmed.trends, estimated.trends)
            assertTrue(estimated.trends.any { "szacun" in it.lowercase() })
            assertEquals(confirmed.changes, estimated.changes)
            assertEquals(emptyList<String>(), confirmed.estimatedProteinDays)
            assertEquals(listOf(yesterday), estimated.estimatedProteinDays)
            val change = Change.KcalOffset(3, start + 150, 150, "Propozycja")
            val proposal = estimated.copy(verdictKind = VerdictKind.CHANGES, changes = listOf(change))
            storage.saveReport(StoredReport(0, week, day.toString(), clock(), 7.0, proposal, listOf(ChangeDecision())))
            dao.updateNutritionLog(sample.copy(id = id))
            val outcome = service.decide(week, 0, true)
            assertTrue(outcome.toString(), outcome is CheckInService.DecideOutcome.Failed)
            assertEquals(0, writes.get())
            assertEquals(DecisionStatus.PENDING, requireNotNull(storage.getReport(week)).decisions.single().status)
            dao.updateNutritionLog(sample.copy(id = id, estimateConfirmed = false))
            assertTrue(dao.changeIntakeStatus(yesterday, null, day.toString(), clock()))
            val skipped = report()
            assertNull(requireNotNull(skipped.proteinWindow).first())
            assertEquals(emptyList<String>(), skipped.estimatedProteinDays)
            assertFalse(skipped.trends.any { "szacun" in it.lowercase() })
            assertFalse(skipped.trends.any { yesterday in it })
            assertEquals(28, dao.getNutritionForDay(yesterday).single().proteinG)
            assertEquals(0, writes.get())
        } finally {
            scope.coroutineContext.job.cancelAndJoin()
            db.close()
        }
    }
}
