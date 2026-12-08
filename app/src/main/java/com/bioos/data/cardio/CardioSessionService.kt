package com.bioos.data.cardio

import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.domain.cardio.CardioIndicators
import com.bioos.domain.cardio.CardioSample
import com.bioos.domain.cardio.CardioSessionRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Lista i usuwanie sesji cardio (3.7b + Etap 1: wskaźniki % w Z2 oraz dryf Pa:HR).
 * Usunięcie kasuje sesję WRAZ z jej śladem GPS (telemetria ma klucz obcy z `ON DELETE CASCADE`);
 * sesji trwającej ani sesji innego typu ten serwis nie usuwa.
 */
class CardioSessionService(private val dao: BioDao) {
    fun observeRecent(limit: Int = 20, zone2: IntRange? = null): Flow<List<CardioSessionRow>> =
        combine(
            dao.observeSessionsByType(SessionType.CARDIO_GPS, limit),
            dao.observeSessionAvgBpm()
        ) { list, avgRows ->
            val avgBySession = avgRows.associate { it.sessionId to it.avgBpm }
            val telemetryBySession = if (zone2 != null && list.isNotEmpty()) {
                dao.getTelemetryForSessions(list.map { it.id }).groupBy { it.sessionId }
            } else {
                emptyMap()
            }
            list.map { session ->
                val metrics = if (zone2 != null && session.endedAtMs != null) {
                    val pts = telemetryBySession[session.id].orEmpty().map {
                        CardioSample(it.timestampMs, it.bpm, it.speedMps)
                    }
                    if (pts.isNotEmpty()) {
                        CardioIndicators.analyze(
                            samples = pts,
                            startedAtMs = session.startedAtMs,
                            endedAtMs = session.endedAtMs,
                            totalDistanceMeters = session.totalDistanceMeters,
                            zone2 = zone2
                        )
                    } else null
                } else null
                CardioSessionRow(
                    id = session.id,
                    startedAtMs = session.startedAtMs,
                    endedAtMs = session.endedAtMs,
                    distanceMeters = session.totalDistanceMeters,
                    avgBpm = metrics?.avgBpm ?: avgBySession[session.id]?.takeIf { it > 0 },
                    zone2Pct = metrics?.zone2Pct,
                    hrDriftPct = metrics?.hrDriftPct
                )
            }
        }

    /** true = usunięto sesję (i jej ślad); false = sesja trwa, nie jest sesją cardio albo już jej nie ma. */
    suspend fun delete(sessionId: Long): Boolean = dao.deleteFinishedCardioSession(sessionId) > 0
}
