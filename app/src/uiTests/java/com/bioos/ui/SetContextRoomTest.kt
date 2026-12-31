package com.bioos.ui

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.*
import com.bioos.data.strength.*
import com.bioos.domain.strength.*
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetContextRoomTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), BioDatabase::class.java)
        .allowMainThreadQueries().build()
    private val dao = db.bioDao()
    private val source = RoomTrainingDataSource(db)
    private val ref = ExerciseRef.fromKey("bench_bb")
    private val plan = TrainingPlan(SplitType.FULL_BODY,
        listOf(PlanDay("A", listOf(PlanItem(ref.key, MuscleGroup.CHEST)))))
    private val gear = LoadOptions.ladder("A", LoadUnit.TOTAL, 50f, 5f, 60f)
    @After fun close() = db.close()

    private suspend fun write(intent: SetWriter.Intent, movement: ExerciseRef = ref) =
        SetWriter(dao).save(null, 0, 1000, movement.name, movement.id, 60f, 10, 2, null, null, null, intent)

    @Test fun replacementBeforeSqlRejectsOldSetAndStopTogether() = runBlocking {
        source.replacePlan(plan, 10, "old")
        val prepared = SetWriter.Intent(ref.key, dao.trainingContext(ref), SetRole.WORK,
            source.loadPlan()!!.createdAtMs, stop = true)
        source.replacePlan(plan, 11, "new")
        assertTrue(runCatching { write(prepared) }.exceptionOrNull() is WorkoutChanged)
        assertNull(dao.getActiveSession(SessionType.STRENGTH))
        assertNull(dao.strengthPreference(StationSettings.READINESS))
        assertEquals(11L, source.loadPlan()!!.createdAtMs)
    }

    @Test fun deliberateOneOffIsNotAttributedToAPlan() = runBlocking {
        val other = ExerciseRef.fromName("Przenoszenie QA")
        source.replacePlan(plan, 10, "old")
        val prepared = SetWriter.Intent(other.key, dao.trainingContext(other), SetRole.WORK, null)
        source.replacePlan(plan, 11, "new")
        val saved = write(prepared, other)
        val row = dao.getSetsForSession(saved.sessionId).single()
        assertNull(row.planRevision)
        assertEquals(other.key, row.movementKey)
        assertEquals(plan, source.loadPlan()!!.plan)
    }

    @Test fun staleMovementCannotStopUnrelatedExercise() = runBlocking {
        val prepared = SetWriter.Intent(ref.key, dao.trainingContext(ref), SetRole.WORK, null, stop = true)
        assertTrue(runCatching { write(prepared, ExerciseRef.fromKey("squat_bb")) }.exceptionOrNull() is WorkoutChanged)
        assertNull(dao.strengthPreference(StationSettings.READINESS))
        assertNull(dao.getActiveSession(SessionType.STRENGTH))
    }

    @Test fun identicalPreferenceIsIdempotentButStaleRevisionCannotWrite() = runBlocking {
        val first = StationSettings().select(gear)
        assertTrue(dao.setStrengthPreference(ref.key, first.encode(), 0))
        val row = dao.strengthPreference(ref.key)!!
        assertTrue(dao.setStrengthPreference(ref.key, first.encode(), row.revision))
        assertEquals(row, dao.strengthPreference(ref.key))
        assertFalse(dao.setStrengthPreference(ref.key, first.select(null).encode(), 0))
        assertTrue(dao.setStrengthPreference(ref.key, first.select(gear.copy(unit = LoadUnit.PER_HAND)).encode(), 1))
        assertEquals(2L, dao.trainingContext(ref).revision)
    }

    @Test fun legacyHistoryIsFilteredBeforeLimitWithTiesAndNewerNoise() = runBlocking {
        val own = ExerciseRef.fromName("Łódź Żuraw QA")
        val sid = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 1))
        val ids = mutableListOf<Long>()
        source.inTransaction {
            repeat(1200) { n ->
                val name = when {
                    n < 101 -> if (n % 2 == 0) "  łódź   ŻURAW qa " else "ŁÓDŹ Żuraw QA"
                    n == 101 -> "Łódź Żurawka QA"
                    n == 102 -> "Lodz Zuraw QA"
                    else -> "Inny ruch $n"
                }
                val id = dao.insertStrengthSet(StrengthSetEntity(sessionId = sid, exerciseName = name,
                    weightKg = 15f, reps = 8, rir = 2, restSecondsBeforeSet = 0, peakBpm = null,
                    startBpm = null, timestampMs = 10 + n / 2L))
                if (n < 101) ids.add(id)
            }
        }
        val start = System.nanoTime()
        val rows = dao.setsOnStation(null, own.name, null)
        println("Room own history 1200 rows ns=${System.nanoTime() - start}")
        assertEquals(ids.asReversed().take(80), rows.map { it.id })
        assertEquals(ids.last(), dao.getRecentSetsForCustomName(own.name, 1).single().id)
        assertEquals(80, source.movement(ExerciseRef.fromKey(own.key)).rows.size)
        assertTrue(source.movement(own).rows.all { it.exerciseKey == own.key })
        assertEquals(1200, dao.getSetsForSession(sid).size)
    }

    @Test fun equivalentLevelsPreserveTheSelectedStationAndItsRevision() {
        val irregular = LoadOptions("B", LoadUnit.TOTAL, listOf(14.5f, 19.5f, 30f))
        val data = StationSettings(listOf(irregular, gear), irregular.identity, 9L)
        val same = data.select(irregular.copy(weights = listOf(19.5f, 14.5f, 30f, 19.5f)))
        assertSame(data, same)
        assertNotEquals(data, data.select(irregular.copy(unit = LoadUnit.PER_HAND)))
        assertNotEquals(data, data.select(irregular.copy(stepKg = 2.5f)))
    }

    @Test fun changedExerciseWithOriginalTimestampInvalidatesPreparedSet() = runBlocking {
        source.replacePlan(plan, 10, "unchanged")
        val prepared = SetWriter.Intent(ref.key, dao.trainingContext(ref), SetRole.WORK, 10,
            stop = true, expectedPlan = source.loadPlan())
        source.updateItemExercise(0, 0, "squat_bb")
        assertEquals(10L, source.loadPlan()!!.createdAtMs)
        assertTrue(runCatching { write(prepared) }.exceptionOrNull() is WorkoutChanged)
        assertNull(dao.getActiveSession(SessionType.STRENGTH))
        assertNull(dao.strengthPreference(StationSettings.READINESS))
    }

    @Test fun deletedPlanDoesNotTurnThePreparedExerciseIntoAdHoc() = runBlocking {
        source.replacePlan(plan, 12, "planned")
        val prepared = SetWriter.Intent(ref.key, dao.trainingContext(ref), SetRole.WORK, 12,
            expectedPlan = source.loadPlan())
        dao.deleteTrainingPlan()
        assertTrue(runCatching { write(prepared) }.exceptionOrNull() is WorkoutChanged)
        assertNull(dao.getActiveSession(SessionType.STRENGTH))
    }

    @Test fun previousRowIdentityProtectsAgainstDoubleTapAtSameTime() = runBlocking {
        val first = SetWriter.Intent(ref.key, dao.trainingContext(ref), SetRole.WORK, null, previousSetId = 0)
        val saved = write(first)
        val next = first.copy(previousSetId = saved.setId)
        suspend fun append() = SetWriter(dao).save(saved.sessionId, 1000, 1000, ref.name, ref.id,
            60f, 10, 2, null, null, null, next)
        val second = append()
        assertTrue(runCatching { append() }.exceptionOrNull() is WorkoutChanged)
        assertEquals(listOf(saved.setId, second.setId), dao.getSetsForSession(saved.sessionId).map { it.id })
    }

    @Test fun manyLegacySpellingsAreMergedBeforeSelectingNewestRows() = runBlocking {
        val name = "Skłon QA"
        val sid = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 1))
        val expected = mutableListOf<Long>()
        source.inTransaction {
            repeat(1010) { n ->
                val key = "Skłon" + " ".repeat(n / 32 + 1) + "QA" + " ".repeat(n % 32)
                val id = dao.insertStrengthSet(StrengthSetEntity(sessionId = sid, exerciseName = key,
                    weightKg = 15f, reps = 8, rir = 2, restSecondsBeforeSet = 0, peakBpm = null,
                    startBpm = null, timestampMs = 100L + n % 103))
                if (n % 103 == 102) expected.add(id)
            }
        }
        assertEquals(1010, dao.ownNamesOnStation(null).size)
        assertEquals(expected.asReversed(), dao.getRecentSetsForCustomName(name, expected.size).map { it.id })
    }
}
