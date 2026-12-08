package com.bioos.data.strength

import com.bioos.data.db.BioDao
import com.bioos.data.db.SessionType
import com.bioos.data.db.StrengthSetEntity
import com.bioos.data.db.WorkoutSessionEntity

/**
 * Zapis jednej serii siłowej (etap 3.0: wyciągnięte z `StrengthModule` bez zmiany zachowania): przy pierwszej serii powstaje sesja (callback [onSessionCreated] wywoływany
 * zaraz po zapisie sesji, PRZED zapisem serii — tu włącza się pas H9), przerwa przed serią liczona od [lastLoggedMs] (nowa sesja = 0 s), szczyt tętna = [peakBpm] albo bieżące tętno.
 * Wywołujący ma osłonić całość `withContext(NonCancellable)` (jak dotąd), żeby przerwane kompozycje nie gubiły serii.
 */
class SetWriter(private val dao: BioDao) {
    data class Saved(val sessionId: Long, val newSession: Boolean, val restSeconds: Int)

    suspend fun save(
        activeSessionId: Long?, lastLoggedMs: Long, nowMs: Long,
        exerciseName: String, exerciseId: String?, weightKg: Float, reps: Int, rir: Int,
        peakBpm: Int?, liveBpm: Int?, hrr60DropBpm: Int?,
        onSessionCreated: (Long) -> Unit = {}
    ): Saved {
        var lastLogged = lastLoggedMs
        var created = false
        val sid = activeSessionId ?: dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = nowMs)).also {
            created = true; lastLogged = nowMs; onSessionCreated(it)
        }
        val restSec = if (lastLogged > 0L) ((nowMs - lastLogged) / 1000L).toInt().coerceAtLeast(0) else 0
        dao.insertStrengthSet(
            StrengthSetEntity(
                sessionId = sid, exerciseName = exerciseName, weightKg = weightKg, reps = reps, rir = rir,
                restSecondsBeforeSet = restSec, peakBpm = peakBpm ?: liveBpm,
                startBpm = liveBpm, hrr60DropBpm = hrr60DropBpm, timestampMs = nowMs,
                exerciseId = exerciseId
            )
        )
        return Saved(sid, created, restSec)
    }
}
