package com.bioos.modules.nutrition

import android.os.SystemClock
import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Kopie usuniętych wpisów żyją przez okno cofnięcia, również po obrocie ekranu i zmianie zakładki. */
class DiaryDeletions(private val db: BioDatabase, private val scope: CoroutineScope,
                     private val now: () -> Long = SystemClock::elapsedRealtime) {
    companion object { const val UNDO_SECONDS = 10 }
    class Removed(val entry: NutritionLogEntity, val expiresAt: Long)
    private val mutex = Mutex()
    private val removed = MutableStateFlow(emptyList<Removed>())
    val pending = removed.asStateFlow()

    suspend fun delete(expected: NutritionLogEntity): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            val deleted = db.withTransaction {
                val dao = db.bioDao()
                if (dao.getNutritionLog(expected.id) != expected) return@withTransaction false
                dao.deleteNutritionLog(expected.id)
                true
            }
            if (deleted) {
                val token = Removed(expected, now() + UNDO_SECONDS * 1000L)
                removed.update { listOf(token) + it }
                scope.launch {
                    delay((token.expiresAt - now()).coerceAtLeast(0))
                    removed.update { it - token }
                }
            }
            deleted
        }
    }

    suspend fun restore(token: Removed): Boolean = withContext(NonCancellable) {
        mutex.withLock {
            if (token !in removed.value || now() >= token.expiresAt) return@withLock false
            val restored = db.withTransaction {
                val dao = db.bioDao()
                if (dao.getNutritionLog(token.entry.id) != null) return@withTransaction false
                dao.insertNutritionLog(token.entry)
                true
            }
            removed.update { it - token }
            restored
        }
    }
}
