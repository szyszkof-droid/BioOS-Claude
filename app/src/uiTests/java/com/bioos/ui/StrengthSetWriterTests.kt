package com.bioos.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.SessionType
import com.bioos.data.strength.SetWriter
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Zapis serii siłowej (3.0): baza Room W PAMIĘCI (dane z telefonu nie są ruszane) — pierwsza seria tworzy sesję, kolejne dopisują się do niej, przerwa i tętno. */
@RunWith(AndroidJUnit4::class)
class StrengthSetWriterTests {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val db: BioDatabase = Room.inMemoryDatabaseBuilder(ctx, BioDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.bioDao()
    private val writer = SetWriter(dao)

    @After fun close() { db.close() }

    @Test fun pierwszaSeriaTworzySesjeZPrzerwa0IWolaCallbackPrzedZapisemSerii() = runBlocking {
        var setsAtCallback = -1
        val saved = writer.save(
            activeSessionId = null, lastLoggedMs = 0L, nowMs = 1_000_000L, exerciseName = "Przysiad ze sztangą", exerciseId = "squat_bb",
            weightKg = 47.5f, reps = 9, rir = 2, peakBpm = null, liveBpm = 118, hrr60DropBpm = null
        ) { sid -> setsAtCallback = runBlocking { dao.getSetsForSession(sid).size } }
        assertTrue(saved.newSession); assertEquals(0, saved.restSeconds); assertEquals("callback po zapisie sesji, przed zapisem serii", 0, setsAtCallback)
        val s = dao.getSetsForSession(saved.sessionId).single()
        assertEquals("Przysiad ze sztangą", s.exerciseName); assertEquals("squat_bb", s.exerciseId); assertEquals(47.5f, s.weightKg); assertEquals(9, s.reps); assertEquals(2, s.rir)
        assertEquals("szczyt = bieżące tętno, gdy brak szczytu", 118, s.peakBpm); assertEquals(118, s.startBpm); assertEquals(0, s.restSecondsBeforeSet); assertEquals(1_000_000L, s.timestampMs)
        val session = dao.getActiveSession(SessionType.STRENGTH)!!
        assertEquals(saved.sessionId, session.id); assertNull("sesja trwa", session.endedAtMs)
    }

    @Test fun kolejnaSeriaDopisujeSieDoSesjiZPrzerwaIWlasnymCwiczeniem() = runBlocking {
        val first = writer.save(null, 0L, 1_000_000L, "Przysiad ze sztangą", "squat_bb", 50f, 8, 2, null, null, null)
        var called = false
        val second = writer.save(first.sessionId, 1_000_000L, 1_000_000L + 95_000L, "przysiady", null, 50f, 8, 1, 140, 120, 15) { called = true }
        assertFalse(second.newSession); assertFalse("callback tylko przy nowej sesji", called); assertEquals(first.sessionId, second.sessionId); assertEquals(95, second.restSeconds)
        val sets = dao.getSetsForSession(first.sessionId)
        assertEquals(2, sets.size)
        val own = sets.single { it.exerciseName == "przysiady" }
        assertNull("ćwiczenie własne: brak ID", own.exerciseId); assertEquals(140, own.peakBpm); assertEquals(120, own.startBpm); assertEquals(15, own.hrr60DropBpm); assertEquals(95, own.restSecondsBeforeSet)
        assertNotNull(dao.getActiveSession(SessionType.STRENGTH))
    }

    @Test fun ujemnaPrzerwaZegaraJestObcinanaDoZera() = runBlocking {
        val saved = writer.save(5L.let { dao.insertSession(com.bioos.data.db.WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 10L)) }, 2_000_000L, 1_000_000L, "A", null, 0f, 1, 0, null, null, null)
        assertEquals(0, saved.restSeconds)
    }
}
