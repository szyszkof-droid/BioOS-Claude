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
class ResetRecovery131Test {
    private fun interrupted(afterCommit: Boolean) = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication()
        val name = "reset-" + UUID.randomUUID()
        val preferences = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        fun open() = Room.databaseBuilder(app, BioDatabase::class.java, name).build()
        var db = open()
        try {
            val dao = db.bioDao()
            ConfigRepository(preferences).commitCheckInOffset(177)
            dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 10, endedAtMs = 20))
            dao.upsertCalorieTargetState(CalorieTargetStateEntity(1, 2377, "2026-01-01", "MASS", 2200))
            assertTrue(DatabaseRestore.saveUndoSnapshot(app, db))
            if (afterCommit) dao.resetTrainerHistory()
            // Simulate process death at the boundary, before any preference write.
            db.close()
            db = open()
            val fresh = ConfigRepository(preferences)
            assertEquals(if (afterCommit) 0 else 1, db.bioDao().getRecentSessions(1).size)
            assertEquals(!afterCommit, db.bioDao().getCalorieTargetState() != null)
            assertEquals(if (afterCommit) null else 177, fresh.config.value.calorieAdjustmentKcal)
            assertTrue(DatabaseRestore.hasUndo(app))
            fresh.commitCheckInOffset(91)
            db.close()
            db = open()
            val next = ConfigRepository(preferences)
            assertEquals(91, next.config.value.calorieAdjustmentKcal)
        } finally {
            db.close()
            app.deleteDatabase(name)
        }
    }

    @Test fun afterSnapshotBeforeCommitKeepsBoth() = interrupted(false)
    @Test fun afterCommitBeforePreferencesCompletesBoth() = interrupted(true)
}
