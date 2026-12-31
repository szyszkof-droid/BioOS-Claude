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
}
