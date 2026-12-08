package com.bioos.data.cardio

import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.domain.cardio.CardioSessionRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Lista i usuwanie sesji cardio (3.7b). Usunięcie kasuje sesję WRAZ z jej śladem GPS (telemetria ma klucz obcy z `ON DELETE CASCADE`); sesji trwającej ani sesji innego typu
 * ten serwis nie usuwa (warunek jest w samym zapytaniu, więc nie zależy od stanu ekranu).
 */
class CardioSessionService(private val dao: BioDao) {
    fun observeRecent(limit: Int = 20): Flow<List<CardioSessionRow>> =
        dao.observeSessionsByType(SessionType.CARDIO_GPS, limit).map { list ->
            list.map { session ->
                val pts = dao.getTelemetryForSession(session.id)
                val bpms = pts.mapNotNull { it.bpm?.takeIf { b -> b > 0 } }
                val avgBpm = if (bpms.isNotEmpty()) Math.round(bpms.average()).toInt() else null
                CardioSessionRow(session.id, session.startedAtMs, session.endedAtMs, session.totalDistanceMeters, avgBpm = avgBpm)
            }
        }

    /** true = usunięto sesję (i jej ślad); false = sesja trwa, nie jest sesją cardio albo już jej nie ma. */
    suspend fun delete(sessionId: Long): Boolean = dao.deleteFinishedCardioSession(sessionId) > 0
}
