package com.bioos.core.ai

import com.bioos.core.config.UserProfileConfig
import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.data.db.TelemetryPointEntity
import com.bioos.data.db.WorkoutSessionEntity
import com.bioos.domain.profile.validProfile
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Proxy

/**
 * Prywatność sesji cardio: do dostawcy AI idzie TYLKO typ, data i godzina startu, dystans i średnie tętno — nigdy współrzędne GPS ani prędkość.
 * Test z prawdziwą sesją cardio i punktami o rozpoznawalnych współrzędnych (dotychczasowy test payloadu używał DAO bez sesji).
 */
class AiPayloadCardioPrivacyTest {
    private val lat = 52.2297123; private val lon = 21.0122456

    private val dao: BioDao = Proxy.newProxyInstance(BioDao::class.java.classLoader, arrayOf(BioDao::class.java)) { _, m, _ ->
        val isSuspend = m.parameterTypes.lastOrNull()?.name == "kotlin.coroutines.Continuation"
        when (m.name) {
            "getRecentSessions" -> listOf(WorkoutSessionEntity(id = 7, type = SessionType.CARDIO_GPS, startedAtMs = 1_700_000_000_000L, endedAtMs = 1_700_000_900_000L, totalDistanceMeters = 3210.0, notes = "trasa przy domu"))
            "getTelemetryForSession" -> (1..5).map { TelemetryPointEntity(id = it.toLong(), sessionId = 7, timestampMs = 1_700_000_000_000L + it * 3000L, bpm = 120 + it, hrStatus = "LIVE", latitude = lat + it * 0.0001, longitude = lon + it * 0.0001, speedMps = 2.5f) }
            else -> if (isSuspend || List::class.java.isAssignableFrom(m.returnType)) emptyList<Any>() else null
        }
    } as BioDao

    private fun payload(): String = runBlocking {
        AiPayloadBuilder.buildSanitizedJson(dao, UserProfileConfig(), validProfile(), dailyTargetKcal = 2800, stepsToday = 5000, rhythmJumps = 0)
    }

    @Test fun `sesja cardio w payloadzie ma dystans i srednie tetno, bez wspolrzednych i predkosci`() {
        val text = payload()
        val json = JSONObject(text); check(!json.has("error_type")) { text }
        val s = json.getJSONArray("recentSessions").getJSONObject(0)
        assertEquals("CARDIO_GPS", s.getString("type")); assertEquals(3.21, s.getDouble("distanceKm"), 0.001); assertEquals(123, s.getInt("avgBpm"))
        assertEquals("tylko dozwolone pola sesji cardio", setOf("sessionId", "type", "startedAt", "distanceKm", "avgBpm"), s.keys().asSequence().toSet())
        val low = text.lowercase()
        listOf("52.22", "21.01", "latitude", "longitude", "speed", "lat\"", "lon\"", "trasa przy domu", "notes").forEach { assertFalse("w payloadzie: $it", it in low) }
        assertTrue(text.isNotBlank())
    }
}
