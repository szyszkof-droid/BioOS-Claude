package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.*
import com.bioos.data.strength.SetWriter
import com.bioos.data.strength.WorkoutChanged
import com.bioos.reminder.StrengthRestTimer
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class StrengthCommit131Test {
    private fun room(test: suspend BioDatabase.() -> Unit) = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try { db.test() } finally { db.close() }
    }

    private suspend fun BioDatabase.first(callback: (Long) -> Unit) =
        SetWriter(bioDao()).save(null, 0, 1000, "A", null, 25f, 4, 1, null, null, null, callback)

    @Test fun callbackAfterCommitSeesExactlyItsOwnSet() = room {
        val calls = mutableListOf<Long>()
        val saved = first { id ->
            assertFalse(inTransaction())
            calls += runBlocking { bioDao().getSetsForSession(id).single().id }
        }
        assertFalse(saved.observerFailed)
        assertEquals(listOf(saved.setId), calls)
        assertEquals(saved.sessionId, bioDao().getActiveSession(SessionType.STRENGTH)!!.id)
    }

    @Test fun databaseErrorLeavesNoSessionOrCallback() = room {
        openHelper.writableDatabase.execSQL("CREATE TRIGGER stop BEFORE INSERT ON strength_sets BEGIN SELECT RAISE(ABORT, 'qa'); END")
        var called = false
        assertTrue(runCatching { first { called = true } }.isFailure)
        assertFalse(called)
        assertNull(bioDao().getActiveSession(SessionType.STRENGTH))
        assertTrue(bioDao().getSetsSince(0).isEmpty())
    }

    private fun failedBelt(error: Exception) = room {
        var calls = 0
        val saved = first { calls++; throw error }
        val rest = StrengthRestTimer.Rest(saved.sessionId, saved.setId, 1000L, 95)
        assertTrue(saved.newSession)
        assertTrue(saved.observerFailed)
        val app = RuntimeEnvironment.getApplication()
        StrengthRestTimer.update(app, rest)
        assertEquals(rest, StrengthRestTimer.restore(app, saved.sessionId, saved.setId, rest.startMs))
        assertEquals(1, calls)
        assertTrue(runCatching { first { fail() } }.exceptionOrNull() is WorkoutChanged)
        assertEquals(rest.setId, bioDao().getSetsSince(0).single().id)
        assertEquals(saved.sessionId, bioDao().getRecentSessions(5).single().id)
    }

    @Test fun bluetoothPermissionLostAfterCommit() = failedBelt(SecurityException("H9"))
    @Test fun serviceStartRefusedAfterCommit() = failedBelt(IllegalStateException("H9"))
}
