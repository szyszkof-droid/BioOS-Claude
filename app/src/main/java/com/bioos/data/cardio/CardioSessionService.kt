package com.bioos.data.cardio

import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.domain.cardio.CardioSessionRow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/**
 * Lista i usuwanie sesji cardio (3.7b). Usunięcie kasuje sesję WRAZ z jej śladem GPS (telemetria ma klucz obcy z `ON DELETE CASCADE`); sesji trwającej ani sesji innego typu
 * ten serwis nie usuwa (warunek jest w samym zapytaniu, więc nie zależy od stanu ekranu).
 */
class CardioSessionService(private val dao: BioDao) {
    fun observeRecent(limit: Int = 20): Flow<List<CardioSessionRow>> =
        combine(
            dao.observeSessionsByType(SessionType.CARDIO_GPS, limit),
            dao.observeSessionAvgBpm()
        ) { list, avgRows ->
            val avgBySession = avgRows.associate { it.sessionId to it.avgBpm }
            list.map { session ->
                CardioSessionRow(
                    session.id,
                    session.startedAtMs,
                    session.endedAtMs,
                    session.totalDistanceMeters,
                    avgBpm = avgBySession[session.id]?.takeIf { it > 0 }
                )
            }
        }

    /** true = usunięto sesję (i jej ślad); false = sesja trwa, nie jest sesją cardio albo już jej nie ma. */
    suspend fun delete(sessionId: Long): Boolean = dao.deleteFinishedCardioSession(sessionId) > 0
}
