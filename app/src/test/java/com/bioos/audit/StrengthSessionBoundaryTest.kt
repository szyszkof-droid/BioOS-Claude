package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.SessionType
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.data.strength.SetWriter
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class StrengthSessionBoundaryTest {
    private lateinit var db: BioDatabase
    private val dao get() = db.bioDao()
    private val time = LocalDate.of(2026, 4, 17).atTime(23, 55).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val strength = SessionType.STRENGTH

    @Before fun init() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
    }
    @After fun close() = db.close()

    private suspend fun save(session: Long? = null, now: Long = time, created: (Long) -> Unit = {}) =
        SetWriter(dao).save(session, time, now, "Wiosłowanie", "row_db", 21f, 9, 2, null, null, null, created)

    private suspend fun failAtInsert() = withContext(Dispatchers.IO) {
        db.openHelper.writableDatabase.execSQL(
            "CREATE TRIGGER reject_test_set BEFORE INSERT ON strength_sets BEGIN SELECT RAISE(ABORT,'test set failure'); END"
        )
    }

    @Test fun noOrphanSessionOnFirstSetFailure() = runBlocking {
        failAtInsert()
        val notifications = mutableListOf<Long>()
        val failed = runCatching { save { notifications.add(it) } }
        assertTrue(failed.isFailure)
        assertTrue(dao.observeSessionsByType(strength).first().isEmpty())
        assertTrue(notifications.isEmpty())
    }

    @Test fun existingSessionSurvivesFailedSet() = runBlocking {
        val first = save()
        val old = dao.getSetsForSession(first.sessionId)
        assertEquals(1, old.size)
        failAtInsert()
        assertTrue(runCatching { save(first.sessionId, time + 90000) }.isFailure)
        assertEquals(first.sessionId, dao.getActiveSession(strength)?.id)
        assertEquals(old, dao.getSetsForSession(first.sessionId))
    }

    @Test fun lateCallbackCannotAppendAfterFinishingWorkout() = runBlocking {
        val first = save()
        val old = dao.getSetsForSession(first.sessionId)
        dao.finishSession(first.sessionId, time + 120000)
        val attempt = runCatching { save(first.sessionId, time + 125000) }
        assertEquals(old, dao.getSetsForSession(first.sessionId))
        assertTrue(attempt.isFailure)
        assertNull(dao.getActiveSession(strength))
    }

    @Test fun noMixingModesOnStaleSessionId() = runBlocking {
        val id = dao.insertSession(WorkoutSessionEntity(type = SessionType.CARDIO_GPS, startedAtMs = time))
        val attempt = runCatching { save(id, time + 40000) }
        assertTrue(dao.getSetsForSession(id).isEmpty())
        assertTrue(attempt.isFailure)
    }

    @Test fun twoParallelStartsCannotCreateTwoOpenSessions() = runBlocking {
        val gate = CompletableDeferred<Unit>()
        val jobs = List(2) { async(Dispatchers.IO) { gate.await(); runCatching { save() } } }
        gate.complete(Unit)
        val results = jobs.awaitAll()
        assertEquals(1, results.count { it.isSuccess })
        val existing = dao.observeSessionsByType(strength).first().single()
        assertEquals(1, dao.getSetsForSession(existing.id).size)
    }

    @Test fun staleSessionDoesNotAbsorbNewSetsSilently() = runBlocking {
        val first = save()
        val before = dao.getSetsForSession(first.sessionId)
        val result = runCatching { save(first.sessionId, time + 48 * 3600000L) }
        assertEquals(before, dao.getSetsForSession(first.sessionId))
        assertTrue(result.isFailure)
        assertEquals(first.sessionId, dao.getActiveSession(strength)?.id)
    }

    @Test fun outdatedReviewNoLongerDeletesOrChangesRow() = runBlocking {
        val session = save()
        val seen = dao.getSetsForSession(session.sessionId).single()
        assertTrue(dao.reviseStrengthSet(seen, false, 24f, 10, 3))
        assertFalse(dao.removeStrengthSet(seen, false, false))
        assertFalse(dao.reviseStrengthSet(seen, false, 35f, 5, 0))
        assertEquals(24f, dao.getSetsForSession(session.sessionId).single().weightKg, 0.001f)
    }

    @Test fun staleUndoCannotTargetNextSet() = runBlocking {
        val session = save()
        val seen = dao.getSetsForSession(session.sessionId).single()
        save(session.sessionId, time + 90000)
        assertFalse(dao.removeStrengthSet(seen, false, true))
        assertFalse(dao.closeInterruptedStrength(session.sessionId, seen.timestampMs))
        assertEquals(2, dao.getSetsForSession(session.sessionId).size)
    }

    @Test fun interruptedWorkoutEndsAtLastSetAndKeepsHistory() = runBlocking {
        val session = save()
        val id = session.sessionId
        save(id, time + 60000)
        assertTrue(dao.closeInterruptedStrength(id, time + 60000))
        assertEquals(time + 60000, dao.workoutById(id)?.endedAtMs)
        assertEquals(2, dao.getSetsForSession(id).size)
        assertNotEquals(id, save(now = time + 48 * 3600000L).sessionId)
    }

    @Test fun twentyMinutesAcrossMidnightKeepsOneSession() = runBlocking {
        val starts = mutableListOf<Long>()
        val first = save { starts += it }
        val next = save(first.sessionId, time + 1200000) { starts += it }
        assertEquals(first.sessionId, next.sessionId)
        assertEquals(listOf(first.sessionId), starts)
        assertEquals(1200, next.restSeconds)
        assertEquals(2, dao.getSetsForSession(first.sessionId).size)
    }
}
