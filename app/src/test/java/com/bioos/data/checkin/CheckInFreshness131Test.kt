package com.bioos.data.checkin

import android.app.Application
import androidx.room.Room
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.db.*
import com.bioos.domain.body.*
import com.bioos.domain.nutrition.CalorieMode
import com.bioos.data.nutrition.CalorieTargetService
import com.bioos.data.nutrition.RoomCalorieDataSource
import com.bioos.data.profile.*
import com.bioos.data.readiness.ReadinessRepository
import com.bioos.data.readiness.RoomReadinessDataSource
import com.bioos.data.strength.*
import com.bioos.domain.checkin.*
import com.bioos.domain.profile.Goal
import com.bioos.domain.profile.validProfile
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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class CheckInFreshness131Test {
    private val today = LocalDate.of(2026, 12, 28)
    private fun day(ago: Int) = today.minusDays(ago.toLong()).toString()
    private val now = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun meal(ago: Int, name: String, kcal: Int, protein: Int) =
        NutritionLogEntity(dayKey = day(ago), timestampMs = now - ago * 86_400_000L,
            mealDescription = name, calories = kcal, proteinG = protein, fatG = 20, carbsG = 0)

    private fun scenario(
        recomp: Boolean = false, accept: Boolean = false, duplicateBefore: Boolean = false,
        mutate: suspend BioDao.(oil: Long) -> Unit = {}
    ) = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        val job = SupervisorJob()
        val workers = CoroutineScope(job + Dispatchers.IO)
        try {
            val dao = db.bioDao()
            val profile = RoomProfileDataSource(db)
            profile.upsertProfile(ProfileMapper.toEntity(validProfile().copy(goal = Goal.MASS), 1, now, now))
            for (ago in 0..21) {
                val kg = when {
                    recomp || ago < 7 -> 82f
                    ago < 14 -> 81.4f
                    else -> 81f
                }
                dao.upsertWeight(WeightEntryEntity(day(ago), kg, now))
            }
            val source = RoomBodyDataSource(dao)
            for (ago in listOf(14, 0)) {
                val waist = if (ago == 14 || recomp) 84.0 else 85.3
                val arm = if (ago == 14) 35.0 else 35.6
                source.upsertMeasurement(BodyMeasurement(day(ago), now - ago * 86_400_000L,
                    mapOf(Site.WAIST to Reading(waist, waist), Site.BICEPS to Reading(arm, arm))))
            }
            for (ago in 1..14) dao.insertNutritionLog(meal(ago, "Obiad", 2500, 170))
            val oil = dao.insertNutritionLog(meal(1, "Olej", 180, 0))
            if (duplicateBefore) dao.insertNutritionLog(meal(1, "Olej", 180, 0))
            val profiles = ProfileRepository(profile, workers, clock = { now })
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            val training = TrainingService(RoomTrainingDataSource(db), profiles, workers, clock = { now })
            withTimeout(10000) { training.plan.first { it !is PlanState.Loading } }
            val body = BodyRepository(source, profiles, PhotoStorage(RuntimeEnvironment.getApplication().filesDir), workers, clock = { now })
            withTimeout(10000) { body.measurements.first { it.size == 2 } }
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), workers, clock = { now })
            var offset: Int? = 350
            var writes = 0
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, { offset }, clock = { now })
            val room = RoomCheckInDataSource(dao)
            val service = CheckInService(room, profiles, body, training, calories, readiness,
                { offset }, { writes++; offset = it }, workers, clock = { now })
            val generated = service.generate() as CheckInService.GenerateOutcome.Created
            val stored = room.getReport(generated.report.weekKey)!!
            val idx = stored.report.changes.indexOfFirst { it is Change.KcalOffset }
            if (duplicateBefore) {
                assertTrue(stored.report.trends.toString(), stored.report.trends.any { "powiel" in it.lowercase() })
                assertTrue(calories.preview()!!.explanation.first().contains("powiel"))
                assertEquals(2, dao.getNutritionForDay(day(1)).count { it.mealDescription == "Olej" })
                assertEquals(0, writes)
                return@runBlocking
            }
            assertEquals(CalorieMode.ADAPTIVE, calories.preview()!!.mode)
            if (recomp) {
                assertEquals(stored.report.toString(), -1, idx)
                assertFalse(stored.report.verdictKind == VerdictKind.INSUFFICIENT_DATA)
                assertTrue(stored.report.verdict, stored.report.verdict.contains("Rekompozycja", ignoreCase = true))
                assertEquals(0, writes)
                return@runBlocking
            }
            assertTrue(stored.report.toString(), idx >= 0)
            val change = stored.report.changes[idx] as Change.KcalOffset
            assertTrue(change.deltaKcal < 0)
            dao.mutate(oil)
            val result = service.decide(stored.weekKey, idx, true, stored)
            val status = room.getReport(stored.weekKey)!!.decisions[idx].status
            if (accept) {
                assertTrue(result.toString(), result is CheckInService.DecideOutcome.Applied)
                assertEquals(DecisionStatus.ACCEPTED, status)
                assertEquals(change.newOffsetKcal, offset)
                val target = dao.getCalorieTargetState()!!
                dao.deleteNutritionLog(oil)
                calories.refresh()
                assertEquals(target, dao.getCalorieTargetState())
                assertEquals(DecisionStatus.ACCEPTED, room.getReport(stored.weekKey)!!.decisions[idx].status)
                assertTrue(service.decide(stored.weekKey, idx, true) is CheckInService.DecideOutcome.Failed)
                assertEquals(1, writes)
            } else {
                assertTrue(result.toString(), result is CheckInService.DecideOutcome.Failed)
                assertEquals(0, writes)
                assertEquals(350, offset)
                assertEquals(DecisionStatus.PENDING, status)
                assertNull(dao.getCalorieTargetState())
            }
        } finally {
            job.cancelAndJoin()
            db.close()
        }
        Unit
    }

    @Test fun lateEditIsCaughtAtThePreferenceBoundary() = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try {
            val dao = db.bioDao()
            val source = RoomCalorieDataSource(dao)
            val before = source.evidence(day(14), day(1))
            var calls = 0
            source.commitIfCurrent(day(14), day(1), before.fingerprint) { calls++ }
            dao.insertNutritionLog(meal(3, "Dodatek", 160, 0))
            val failure = runCatching {
                source.commitIfCurrent(day(14), day(1), before.fingerprint) { calls++ }
            }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(1, calls)
        } finally { db.close() }
    }

    @Test fun s07RealProposalFollowedByDeletion() = scenario(accept = true)
    @Test fun recompositionDoesNotProposeOffset() = scenario(recomp = true)
    @Test fun oilRemovedNoProteinChange() = scenario { deleteNutritionLog(it) }
    @Test fun onlyEnergyChanged() = scenario { updateNutritionLog(getNutritionLog(it)!!.copy(calories = 90)) }
    @Test fun duplicateAfterReport() = scenario { insertNutritionLog(getNutritionLog(it)!!.copy(id = 0)) }
    @Test fun duplicateBeforeReportPromptsReview() = scenario(duplicateBefore = true)
    @Test fun incompleteDayWithinProteinWeek() = scenario { markIntakeIncomplete(IncompleteIntakeEntity(day(3), now)) }
    @Test fun incompleteDayBeyondProteinWeek() = scenario { markIntakeIncomplete(IncompleteIntakeEntity(day(12), now)) }
    @Test fun dayFourteenCountsForEnergy() = scenario { insertNutritionLog(meal(14, "Dodatek", 100, 0)) }
    @Test fun unrelatedDayOutsideWindow() = scenario(accept = true) { insertNutritionLog(meal(15, "Wczesny", 60, 0)) }
    @Test fun currentPartialDayIsExcluded() = scenario(accept = true) { insertNutritionLog(meal(0, "Dziś", 60, 0)) }
}
