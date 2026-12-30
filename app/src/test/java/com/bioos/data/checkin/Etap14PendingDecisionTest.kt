package com.bioos.data.checkin

import android.app.Application
import android.content.Context
import com.bioos.core.config.ConfigRepository
import androidx.room.Room
import com.bioos.data.body.BodyRepository
import com.bioos.data.body.PhotoStorage
import com.bioos.data.body.RoomBodyDataSource
import com.bioos.data.db.*
import com.bioos.domain.body.*
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.PlanDay
import com.bioos.domain.strength.PlanItem
import com.bioos.domain.strength.SplitType
import com.bioos.domain.strength.TrainingPlan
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
class Etap14PendingDecisionTest {
    private val today = LocalDate.of(2026, 12, 28)
    private fun day(ago: Int) = today.minusDays(ago.toLong()).toString()
    private var now = today.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private fun meal(ago: Int, name: String, kcal: Int, protein: Int) =
        NutritionLogEntity(dayKey = day(ago), timestampMs = now - ago * 86_400_000L,
            mealDescription = name, calories = kcal, proteinG = protein, fatG = 20, carbsG = 0)

    private enum class Event { OIL, DAY, WAIST, WEIGHT, MANUAL, RESERVED, WRITTEN, REVERSE, UNCHANGED, PLAN_CHANGED, GROUP_REMOVED, PRIOR_DAY, REJECT_STALE }

    private fun scenario(event: Event, volume: Boolean? = null) = runBlocking(Dispatchers.IO) {
        val goal = Goal.MASS
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        val job = SupervisorJob()
        val workers = CoroutineScope(job + Dispatchers.IO)
        try {
            val dao = db.bioDao()
            val profile = RoomProfileDataSource(db)
            profile.upsertProfile(ProfileMapper.toEntity(validProfile().copy(goal = goal), 1, now, now))
            for (ago in 0..21) {
                val kg = when {
                    ago < 7 -> 82f
                    ago < 14 -> 81.4f
                    else -> 81f
                }
                dao.upsertWeight(WeightEntryEntity(day(ago), kg, now))
            }
            val source = RoomBodyDataSource(dao)
            for (ago in listOf(14, 0)) {
                val waist = if (ago == 14) 84.0 else 85.3
                val arm = if (ago == 14) 35.0 else 35.6
                source.upsertMeasurement(BodyMeasurement(day(ago), now - ago * 86_400_000L,
                    mapOf(Site.WAIST to Reading(waist, waist), Site.BICEPS to Reading(arm, arm))))
            }
            for (ago in 1..14) dao.insertNutritionLog(meal(ago, "Obiad", 2500, 170))
            val oil = dao.insertNutritionLog(meal(1, "Olej", 180, 0))
            val profiles = ProfileRepository(profile, workers, clock = { now })
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            val plans = RoomTrainingDataSource(db)
            suspend fun replacePlan(group: MuscleGroup, time: Long) {
                val key = if (group == MuscleGroup.BICEPS) "curl_db" else "bench_bb"
                plans.replacePlan(TrainingPlan(SplitType.entries.first(),
                    listOf(PlanDay("Trening", listOf(PlanItem(key, group))))), time, "Plan")
                assertEquals(group, plans.loadPlan()!!.plan.days.single().items.single().group)
            }
            // The synthetic volume proposal below needs a real active group.
            replacePlan(MuscleGroup.BICEPS, now - 1)
            val training = TrainingService(plans, profiles, workers, clock = { now })
            withTimeout(10000) { training.plan.first { it !is PlanState.Loading } }
            val body = BodyRepository(source, profiles, PhotoStorage(RuntimeEnvironment.getApplication().filesDir), workers, clock = { now })
            withTimeout(10000) { body.measurements.first { it.size == 2 } }
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), workers, clock = { now })
            val prefs = RuntimeEnvironment.getApplication().getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
            val config = ConfigRepository(prefs)
            config.commitCheckInOffset(350)
            fun offset() = config.config.value.calorieAdjustmentKcal
            var writes = 0
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, { offset() }, clock = { now })
            val room = RoomCheckInDataSource(dao)
            val service = CheckInService(room, profiles, body, training, calories, readiness,
                { offset() }, { error("Expected compare-and-set") }, workers, clock = { now },
                commitIfCurrent = { from, to ->
                    if (event == Event.RESERVED) error("Przerwa przed zapisem")
                    config.commitCheckInOffsetIfCurrent(from, to)
                    writes++
                    if (event == Event.WRITTEN) error("Przerwa po zapisie")
                })
            val result = service.generate() as CheckInService.GenerateOutcome.Created
            val key = result.report.weekKey
            suspend fun read() = requireNotNull(room.getReport(key))
            val first = read()
            val kcal = first.report.changes.filterIsInstance<Change.KcalOffset>().single()
            assertEquals(200, kcal.newOffsetKcal)
            // Wymuszone dwie propozycje, z prawdziwym wyliczeniem zmiany celu i obydwoma zapisami.
            val more = Change.Volume(4, MuscleGroup.BICEPS, 2, false, "Dodatkowe serie")
            room.saveReport(first.copy(report = first.report.copy(changes = listOf(more, kcal)),
                decisions = List(2) { ChangeDecision() }))
            val both = read()
            suspend fun decide(idx: Int, accept: Boolean = true) = service.decide(key, idx, accept, read())
            if (event in setOf(Event.PLAN_CHANGED, Event.GROUP_REMOVED, Event.PRIOR_DAY, Event.REJECT_STALE)) {
                if (event == Event.PRIOR_DAY) now += 86_400_000
                else if (event == Event.GROUP_REMOVED) dao.deleteTrainingPlan()
                else replacePlan(MuscleGroup.CHEST, now + 1)
                val result = decide(0, event != Event.REJECT_STALE)
                if (event == Event.REJECT_STALE) {
                    assertEquals(CheckInService.DecideOutcome.Rejected, result)
                    assertEquals(DecisionStatus.REJECTED, read().decisions[0].status)
                } else {
                    assertTrue(result.toString(), result is CheckInService.DecideOutcome.Failed)
                    assertEquals(DecisionStatus.PENDING, read().decisions[0].status)
                }
                assertTrue(plans.getVolumeAdjustments().isEmpty())
                assertEquals(0, writes)
                return@runBlocking
            }
            if (volume != null) {
                val v = decide(0, volume)
                assertTrue(v.toString(), if (volume) v is CheckInService.DecideOutcome.Applied else v == CheckInService.DecideOutcome.Rejected)
                assertTrue(service.decide(key, 1, true, both) is CheckInService.DecideOutcome.Failed)
                assertEquals(0, writes)
            }
            val previous = read().decisions[0]
            val previousVolume = training.adjustments.value
            if (event == Event.REVERSE) {
                assertTrue(decide(1) is CheckInService.DecideOutcome.Applied)
                now += 86_400_000
                val stale = decide(0)
                assertTrue(stale.toString(), stale is CheckInService.DecideOutcome.Failed)
                assertEquals(DecisionStatus.ACCEPTED, read().decisions[1].status)
                assertEquals(previousVolume, training.adjustments.value)
                assertEquals(1, writes)
                return@runBlocking
            }
            when (event) {
                Event.OIL -> dao.deleteNutritionLog(oil)
                Event.DAY -> now += 86_400_000
                Event.WAIST -> source.upsertMeasurement(BodyMeasurement(day(0), now,
                    mapOf(Site.WAIST to Reading(79.0, 79.0), Site.BICEPS to Reading(35.6, 35.6))))
                Event.WEIGHT -> dao.upsertWeight(WeightEntryEntity(day(0), 76f, now))
                Event.MANUAL -> config.commitCheckInOffset(400)
                Event.RESERVED, Event.WRITTEN -> {
                    assertTrue(decide(1) is CheckInService.DecideOutcome.Failed)
                    assertNotNull(read().decisions[1].operationId)
                    assertEquals(DecisionStatus.PENDING, read().decisions[1].status)
                    dao.deleteNutritionLog(oil)
                }
                else -> Unit
            }
            val outcome = decide(1)
            assertEquals(previousVolume, training.adjustments.value)
            assertEquals(previous, read().decisions[0])
            if (event == Event.WRITTEN || event == Event.UNCHANGED) {
                assertTrue(outcome.toString(), outcome is CheckInService.DecideOutcome.Applied)
                assertEquals(1, writes)
                assertEquals(DecisionStatus.ACCEPTED, read().decisions[1].status)
                assertEquals(200, offset())
            } else {
                assertTrue(outcome.toString(), outcome is CheckInService.DecideOutcome.Failed)
                assertEquals(if (event == Event.MANUAL) 400 else 350, offset())
                assertEquals(0, writes)
                assertEquals(DecisionStatus.PENDING, read().decisions[1].status)
                if (volume != null || event == Event.RESERVED) {
                    val message = (outcome as CheckInService.DecideOutcome.Failed).message
                    assertFalse(message, message.contains("przelicz", true))
                    assertTrue(message, message.contains("2027-01-04") || message.contains("04.01.2027"))
                    assertTrue(service.generate(force = true) is CheckInService.GenerateOutcome.Existing)
                }
            }
        } finally {
            job.cancelAndJoin()
            db.close()
        }
        Unit
    }

    @Test fun staleEnergyAfterMoreVolume() = scenario(Event.OIL, true)
    @Test fun staleEnergyAfterRejectedVolume() = scenario(Event.OIL, false)
    @Test fun nextDayDoesNotReuseVolume() = scenario(Event.REVERSE)
    @Test fun nextDayAfterVolume() = scenario(Event.DAY, true)
    @Test fun reservationDoesNotCountAsApplied() = scenario(Event.RESERVED)
    @Test fun appliedWithoutReceiptIsNotAppliedTwice() = scenario(Event.WRITTEN)
    @Test fun rereadWaistFromRoom() = scenario(Event.WAIST)
    @Test fun rereadWeightFromRoom() = scenario(Event.WEIGHT)
    @Test fun manualChangeWins() = scenario(Event.MANUAL)
    @Test fun twoValidDecisionsSameDay() = scenario(Event.UNCHANGED, true)

    @Test fun replacementBeforeFirstDecisionCannotGetOrphanSets() = scenario(Event.PLAN_CHANGED)
    @Test fun removedPlanCannotReceiveSets() = scenario(Event.GROUP_REMOVED)
    @Test fun firstVolumeDecisionExpiresWithTheDay() = scenario(Event.PRIOR_DAY)
    @Test fun rejectionOfStaleRecommendationDoesNotWriteSets() = scenario(Event.REJECT_STALE)

    // Generate both recommendations from the measurements. No injected changes in this fixture.
    private fun generated(event: Event) = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(app, BioDatabase::class.java).build()
        val job = SupervisorJob()
        val workers = CoroutineScope(job + Dispatchers.IO)
        try {
            val dao = db.bioDao()
            val profile = RoomProfileDataSource(db)
            profile.upsertProfile(ProfileMapper.toEntity(validProfile(), 1, now, now))
            val measurements = RoomBodyDataSource(dao)
            for (i in 0..21) dao.upsertWeight(WeightEntryEntity(day(i), 80f, now - i * 86400000L))
            for (i in listOf(14, 0)) measurements.upsertMeasurement(BodyMeasurement(day(i), now - i * 86400000L,
                mapOf(Site.WAIST to Reading(85.0, 85.0), Site.BICEPS to Reading(35.0, 35.0))))
            for (i in 1..14) dao.insertNutritionLog(meal(i, "Obiad", 2500, 170))
            val oil = dao.insertNutritionLog(meal(1, "Olej", 180, 0))
            val plans = RoomTrainingDataSource(db)
            val arms = PlanItem("curl_db", MuscleGroup.BICEPS)
            val plan = TrainingPlan(SplitType.entries.first(), List(4) { PlanDay("D$it", listOf(arms)) })
            plans.replacePlan(plan, now - 25 * 86400000L, "A")
            for (i in 1..4) {
                val at = now - i * 86400000L
                val id = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH,
                    startedAtMs = at, endedAtMs = at + 600000))
                dao.insertStrengthSet(StrengthSetEntity(sessionId = id, exerciseId = arms.exerciseId,
                    exerciseName = ExerciseRef.fromKey(arms.exerciseId).name, weightKg = 10f, reps = 8, rir = 2,
                    restSecondsBeforeSet = 0, peakBpm = null, startBpm = null, timestampMs = at + 60000))
            }
            val profiles = ProfileRepository(profile, workers, clock = { now })
            withTimeout(10000) { profiles.state.first { it is ProfileState.Ready } }
            val training = TrainingService(plans, profiles, workers, clock = { now })
            withTimeout(10000) { training.plan.first { it is PlanState.Ready } }
            val body = BodyRepository(measurements, profiles, PhotoStorage(app.filesDir), workers, clock = { now })
            withTimeout(10000) { body.measurements.first { it.size == 2 } }
            val readiness = ReadinessRepository(RoomReadinessDataSource(dao), workers, clock = { now })
            val config = ConfigRepository(app.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE))
            config.commitCheckInOffset(200)
            fun offset() = config.config.value.calorieAdjustmentKcal
            val calories = CalorieTargetService(RoomCalorieDataSource(dao), profiles, { offset() }, clock = { now })
            val room = RoomCheckInDataSource(dao)
            val service = CheckInService(room, profiles, body, training, calories, readiness, { offset() },
                { error("Expected compare-and-set") }, workers, clock = { now },
                commitIfCurrent = { from, to -> config.commitCheckInOffsetIfCurrent(from, to) })
            val created = service.generate() as CheckInService.GenerateOutcome.Created
            val key = created.report.weekKey
            suspend fun read() = requireNotNull(room.getReport(key))
            val original = read()
            val changes = original.report.changes
            val v = changes.indexOfFirst { it is Change.Volume }
            val c = changes.indexOfFirst { it is Change.KcalOffset }
            assertTrue(changes.toString(), v >= 0 && c >= 0)
            assertEquals(2, (changes[v] as Change.Volume).extraSets)
            assertEquals(MuscleGroup.BICEPS, (changes[v] as Change.Volume).group)
            suspend fun accept(index: Int) = service.decide(key, index, true, read())
            when (event) {
                Event.PLAN_CHANGED, Event.GROUP_REMOVED -> {
                    val next = if (event == Event.PLAN_CHANGED) plan else
                        TrainingPlan(SplitType.entries.first(), listOf(PlanDay("B", listOf(PlanItem("bench_bb", MuscleGroup.CHEST)))))
                    val replaced = CompletableDeferred<Unit>()
                    val decision = async {
                        replaced.await()
                        service.decide(key, v, true, original)
                    }
                    plans.replacePlan(next, now + 1, "B")
                    replaced.complete(Unit)
                    assertTrue(decision.await() is CheckInService.DecideOutcome.Failed)
                    assertEquals(original, read())
                    assertTrue(plans.getVolumeAdjustments().isEmpty())
                }
                Event.OIL -> {
                    assertTrue(accept(v) is CheckInService.DecideOutcome.Applied)
                    dao.deleteNutritionLog(oil)
                    assertTrue(accept(c) is CheckInService.DecideOutcome.Failed)
                    assertEquals(DecisionStatus.ACCEPTED, read().decisions[v].status)
                    assertEquals(DecisionStatus.PENDING, read().decisions[c].status)
                    assertEquals(2, plans.getVolumeAdjustments().single().extraSets)
                    assertEquals(200, offset())
                }
                Event.REVERSE -> {
                    assertTrue(accept(c) is CheckInService.DecideOutcome.Applied)
                    now += 86400000L
                    assertTrue(accept(v) is CheckInService.DecideOutcome.Failed)
                    assertEquals(DecisionStatus.ACCEPTED, read().decisions[c].status)
                    assertTrue(plans.getVolumeAdjustments().isEmpty())
                }
                Event.UNCHANGED -> {
                    assertTrue(accept(v) is CheckInService.DecideOutcome.Applied)
                    assertFalse(accept(v) is CheckInService.DecideOutcome.Applied)
                    assertEquals(2, plans.getVolumeAdjustments().single().extraSets)
                }
                else -> error("Unknown scenario")
            }
            Unit
        } finally {
            job.cancelAndJoin()
            db.close()
        }
    }

    @Test fun generatedDecisionCannotRaceGroupRemoval() = generated(Event.GROUP_REMOVED)
    @Test fun generatedDecisionNeedsCurrentPlanEvenForSameGroup() = generated(Event.PLAN_CHANGED)
    @Test fun generatedVolumeBeforeOilRemoval() = generated(Event.OIL)
    @Test fun generatedCaloriesBeforeDayChange() = generated(Event.REVERSE)
    @Test fun generatedVolumeOnlyOnce() = generated(Event.UNCHANGED)
}
