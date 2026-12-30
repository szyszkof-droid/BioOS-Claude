package com.bioos.audit

import android.app.Application
import android.content.Context
import androidx.room.Room
import com.bioos.core.config.ConfigRepository
import com.bioos.data.db.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class Etap14ResetFenceTest {
    private fun pending(explicit: Boolean, fault: Boolean = false) = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(app, BioDatabase::class.java).build()
        try {
            val dao = db.bioDao()
            val original = ConfigRepository(preferences)
            original.commitCheckInOffset(177)
            val operation = PendingTrainerReset(zoneMin = 122, zoneMax = 138)
            original.prepareReset(operation)
            dao.resetTrainerHistory(operation, false)
            val fresh = ConfigRepository(preferences)
            if (fault) {
                val sql = db.openHelper.writableDatabase
                val table = sql.query("SELECT name FROM sqlite_master WHERE type = 'table' AND name LIKE '%reset%'").use {
                    check(it.moveToFirst())
                    it.getString(0)
                }
                sql.execSQL("CREATE TRIGGER refusal BEFORE DELETE ON $table BEGIN SELECT RAISE(ABORT, 'qa'); END")
                assertTrue(runCatching { fresh.recoverReset(dao) }.isFailure)
                sql.execSQL("DROP TRIGGER refusal")
            }
            assertTrue(fresh.resetInterrupted)
            val newer = fresh.config.value.copy(calorieAdjustmentKcal = 91)
            val change = runCatching {
                if (explicit) fresh.updateConfig(newer) else fresh.commitCheckInOffset(91)
            }
            assertTrue("Przyjęto zmianę podczas niepotwierdzonego resetu", change.isFailure)
            assertTrue(change.exceptionOrNull()?.message.orEmpty().contains("reset", true))
            val recovered = ConfigRepository(preferences)
            recovered.recoverReset(dao)
            assertFalse(recovered.resetInterrupted)
            assertNull(recovered.config.value.calorieAdjustmentKcal)
            recovered.commitCheckInOffset(91)
            ConfigRepository(preferences).also {
                it.recoverReset(dao)
                assertEquals(91, it.config.value.calorieAdjustmentKcal)
            }
        } finally {
            db.close()
        }
        Unit
    }

    @Test fun afterSqlRejectsCompetingExplicitOffset() = pending(true)
    @Test fun afterSqlRejectsBackgroundDecision() = pending(false)
    @Test fun afterFailedReceiptStillNeedsConfirmation() = pending(true, true)

    @Test fun failedRefreshKeepsFenceAfterReceiptAndRetriesWithoutDeletingAgain() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication()
        val preferences = app.getSharedPreferences(UUID.randomUUID().toString(), Context.MODE_PRIVATE)
        val db = Room.inMemoryDatabaseBuilder(app, BioDatabase::class.java).build()
        try {
            val dao = db.bioDao()
            val config = ConfigRepository(preferences)
            val operation = PendingTrainerReset(zoneMin = 122, zoneMax = 138)
            config.prepareReset(operation)
            dao.resetTrainerHistory(operation, false)
            assertTrue(runCatching { config.recoverReset(dao) { error("refresh") } }.isFailure)
            assertTrue(config.resetInterrupted)
            assertNull(dao.pendingReset())
            val id = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 1))
            var calls = 0
            repeat(2) {
                config.recoverReset(dao) {
                    assertTrue(config.resetInterrupted)
                    assertTrue(runCatching { config.commitCheckInOffset(91) }.isFailure)
                    calls++
                }
            }
            assertEquals(1, calls)
            assertFalse(config.resetInterrupted)
            assertNotNull(dao.workoutById(id))
        } finally { db.close() }
    }
}
