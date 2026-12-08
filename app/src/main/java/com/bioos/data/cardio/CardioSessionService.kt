package com.bioos.data.cardio

import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.domain.cardio.CardioIndicators
import com.bioos.domain.cardio.CardioSample
import com.bioos.domain.cardio.CardioSessionMetrics
import com.bioos.domain.cardio.CardioSessionRow
import com.bioos.domain.cardio.DriftKind
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn

/**
 * Lista i usuwanie sesji cardio (3.7b + Etap 1: wskaźniki % w Z2, dryf Pa:HR/HR oraz m/skurcz).
 * Telemetria ZAKOŃCZONEJ sesji (`endedAtMs != null`) nie zmienia się już w bazie, dlatego wskaźniki dla zakończonych
 * sesji są pamiętane w [metricsCache] po kluczu `(sessionId, zone2Min, zone2Max)` i liczone poza wątkiem UI (`flowOn(Dispatchers.Default)`).
 */
class CardioSessionService(private val dao: BioDao) {
    private data class CacheKey(val sessionId: Long, val z2Min: Int, val z2Max: Int)
    private val metricsCache = ConcurrentHashMap<CacheKey, CardioSessionMetrics>()

    fun observeRecent(limit: Int = 20, zone2: IntRange? = null): Flow<List<CardioSessionRow>> =
        combine(
            dao.observeSessionsByType(SessionType.CARDIO_GPS, limit),
            dao.observeSessionAvgBpm()
        ) { list, avgRows ->
            val avgBySession = avgRows.associate { it.sessionId to it.avgBpm }
            if (zone2 != null) {
                val missingFinishedIds = list
                    .filter { it.endedAtMs != null && !metricsCache.containsKey(CacheKey(it.id, zone2.first, zone2.last)) }
                    .map { it.id }
                if (missingFinishedIds.isNotEmpty()) {
                    val telemetryBySession = dao.getTelemetryForSessions(missingFinishedIds).groupBy { it.sessionId }
                    for (session in list) {
                        val endMs = session.endedAtMs ?: continue
                        if (session.id !in missingFinishedIds) continue
                        val pts = telemetryBySession[session.id].orEmpty().map {
                            CardioSample(it.timestampMs, it.bpm, it.speedMps)
                        }
                        val analyzed = CardioIndicators.analyze(
                            samples = pts,
                            startedAtMs = session.startedAtMs,
                            endedAtMs = endMs,
                            totalDistanceMeters = session.totalDistanceMeters,
                            zone2 = zone2
                        )
                        metricsCache[CacheKey(session.id, zone2.first, zone2.last)] = analyzed
                    }
                }
            }
            list.map { session ->
                val metrics = if (zone2 != null && session.endedAtMs != null) {
                    metricsCache[CacheKey(session.id, zone2.first, zone2.last)]
                } else null
                CardioSessionRow(
                    id = session.id,
                    startedAtMs = session.startedAtMs,
                    endedAtMs = session.endedAtMs,
                    distanceMeters = session.totalDistanceMeters,
                    avgBpm = metrics?.avgBpm ?: avgBySession[session.id]?.takeIf { it > 0 },
                    zone2Pct = metrics?.zone2Pct,
                    hrDriftPct = metrics?.hrDriftPct,
                    driftKind = metrics?.driftKind ?: DriftKind.NONE,
                    metersPerBeat = metrics?.metersPerBeat
                )
            }
        }.flowOn(Dispatchers.Default)

    /** true = usunięto sesję (i jej ślad); false = sesja trwa, nie jest sesją cardio albo już jej nie ma. */
    suspend fun delete(sessionId: Long): Boolean {
        val removed = dao.deleteFinishedCardioSession(sessionId) > 0
        if (removed) {
            metricsCache.keys.removeIf { it.sessionId == sessionId }
        }
        return removed
    }
}
