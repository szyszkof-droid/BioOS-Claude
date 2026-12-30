package com.bioos.data.strength

import com.bioos.data.db.BioDao
import com.bioos.data.db.StrengthSetEntity

class WorkoutChanged : IllegalStateException("Zmieniona lub przerwana sesja treningowa")

/** Utworzenie sesji i dodanie pierwszej serii stanowią jeden zapis. */
class SetWriter(private val dao: BioDao) {
    companion object {
        // Przerwa całodobowa wymaga decyzji. Sama zmiana daty nie kończy treningu.
        internal fun continuous(lastMs: Long, nowMs: Long): Boolean =
            nowMs >= lastMs && nowMs - lastMs in 0 until 24L * 3_600_000
    }

    data class Saved(val sessionId: Long, val newSession: Boolean, val restSeconds: Int, val setId: Long,
                     val observerFailed: Boolean = false)

    @Suppress("UNUSED_PARAMETER") // zachowaj wywołania z lastLoggedMs, czas ostatniej serii pochodzi z transakcji
    suspend fun save(
        activeSessionId: Long?, lastLoggedMs: Long, nowMs: Long,
        exerciseName: String, exerciseId: String?, weightKg: Float, reps: Int, rir: Int,
        peakBpm: Int?, liveBpm: Int?, hrr60DropBpm: Int?,
        onSessionCreated: (Long) -> Unit = {}
    ): Saved {
        val row = dao.appendStrengthSet(activeSessionId, StrengthSetEntity(
            sessionId = activeSessionId ?: 0L, exerciseName = exerciseName, weightKg = weightKg, reps = reps, rir = rir,
            restSecondsBeforeSet = 0, peakBpm = peakBpm ?: liveBpm, startBpm = liveBpm,
            hrr60DropBpm = hrr60DropBpm, timestampMs = nowMs, exerciseId = exerciseId
        ))
        // The Room transaction is complete. An observer failure must never suggest retrying the insert.
        val observerFailed = try {
            if (activeSessionId == null) onSessionCreated(row.sessionId)
            false
        } catch (_: Exception) {
            true
        }
        return Saved(row.sessionId, activeSessionId == null, row.restSecondsBeforeSet, row.id, observerFailed)
    }
}
