package com.bioos.ui

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.bioos.data.cardio.CardioSessionService
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.SessionType
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.db.TelemetryPointEntity
import com.bioos.data.db.WorkoutSessionEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Usuwanie sesji cardio (3.7b): baza Room W PAMIĘCI — kaskada na ślad GPS, ochrona sesji trwającej i innych typów, brak współrzędnych poza `telemetry_points`. */
@RunWith(AndroidJUnit4::class)
class CardioSessionServiceTests {
    private val ctx: Context get() = ApplicationProvider.getApplicationContext()
    private val db: BioDatabase = Room.inMemoryDatabaseBuilder(ctx, BioDatabase::class.java).allowMainThreadQueries().build()
    private val dao = db.bioDao()
    private val service = CardioSessionService(dao)

    @After fun close() { db.close() }

    private suspend fun cardio(start: Long, ended: Long?, points: Int): Long {
        val id = dao.insertSession(WorkoutSessionEntity(type = SessionType.CARDIO_GPS, startedAtMs = start, endedAtMs = ended, totalDistanceMeters = 1500.0))
        repeat(points) { dao.insertTelemetryPoint(TelemetryPointEntity(sessionId = id, timestampMs = start + it * 3000L, bpm = 120, hrStatus = "LIVE", latitude = 52.2297 + it * 1e-4, longitude = 21.0122, speedMps = 2f)) }
        return id
    }

    @Test fun usuniecieZakonczonejSesjiKasujeJejSladGpsKaskadowoAInnychNieRusza() = runBlocking {
        val a = cardio(1_000L, 2_000L, 5); val b = cardio(5_000L, 9_000L, 4)
        val strength = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 3_000L, endedAtMs = 4_000L))
        dao.insertStrengthSet(StrengthSetEntity(sessionId = strength, exerciseName = "A", weightKg = 10f, reps = 5, rir = 2, restSecondsBeforeSet = 0, peakBpm = null, startBpm = null, timestampMs = 3_500L))
        assertTrue(service.delete(a))
        assertEquals("ślad usuniętej sesji znika (kaskada)", 0, dao.getTelemetryForSession(a).size)
        assertEquals("ślad innej sesji zostaje", 4, dao.getTelemetryForSession(b).size)
        assertEquals(listOf(b), service.observeRecent().first().map { it.id }); assertEquals("sesja siłowa nietknięta", 1, dao.getSetsForSession(strength).size)
    }

    @Test fun sesjiTrwajacejNieUsuwaSerwisAniZapytanie() = runBlocking {
        val active = cardio(1_000L, null, 3)
        assertFalse(service.delete(active)); assertEquals(3, dao.getTelemetryForSession(active).size); assertNotNull(dao.getActiveSession(SessionType.CARDIO_GPS))
        assertTrue(service.observeRecent().first().single().active)
    }

    @Test fun sesjiInnegoTypuNieIstniejacejIPowtornegoUsunieciaNieUsuwa() = runBlocking {
        val strength = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 1L, endedAtMs = 2L))
        assertFalse("sesja siłowa przez usuwanie cardio", service.delete(strength)); assertFalse("nieistniejąca", service.delete(999L))
        val c = cardio(10L, 20L, 1); assertTrue(service.delete(c)); assertFalse("drugi raz", service.delete(c))
    }

    @Test fun listaOstatnichSesjiJestOdNajnowszej() = runBlocking {
        val old = cardio(1_000L, 2_000L, 0); val new = cardio(9_000L, 10_000L, 0)
        assertEquals(listOf(new, old), service.observeRecent().first().map { it.id })
    }

    @Test fun wspolrzedneGpsSaWylacznieWTabeliTelemetryPoints() {
        val sdb = db.openHelper.readableDatabase
        val tables = mutableListOf<String>()
        sdb.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'room_%' AND name NOT LIKE 'android_%'").use { c -> while (c.moveToNext()) tables += c.getString(0) }
        val withCoords = mutableListOf<String>()
        tables.forEach { t ->
            sdb.query("PRAGMA table_info(`$t`)").use { cols ->
                while (cols.moveToNext()) { val col = cols.getString(1).lowercase(); if ("latitude" in col || "longitude" in col || col == "lat" || col == "lon" || col == "lng") withCoords += "$t.$col" }
            }
        }
        assertEquals(listOf("telemetry_points.latitude", "telemetry_points.longitude"), withCoords.sorted())
    }
}
