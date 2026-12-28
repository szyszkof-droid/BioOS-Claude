package com.bioos.audit

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import androidx.room.Room
import com.bioos.BioOsApp
import com.bioos.data.db.*
import java.io.File
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.util.ReflectionHelpers

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class TrainerSnapshotTest {
    private val host get() = RuntimeEnvironment.getApplication()
    private val id = "qa-" + UUID.randomUUID().toString().take(7)
    private val root by lazy { File(host.cacheDir, id).also { check(it.mkdir()) } }
    private val prefs by lazy { host.getSharedPreferences(id, Context.MODE_PRIVATE) }
    private val failOnce = AtomicBoolean(false)
    private lateinit var db: BioDatabase
    private val isolated = object : ContextWrapper(host) {
        override fun getDatabasePath(name: String): File = File(root, name)
        override fun getSharedPreferences(name: String?, mode: Int): SharedPreferences {
            if (name != "bioos_restore") return super.getSharedPreferences(name, mode)
            return object : SharedPreferences by prefs {
                override fun edit(): SharedPreferences.Editor {
                    val real = prefs.edit()
                    return object : SharedPreferences.Editor by real {
                        override fun putString(key: String?, value: String?) = apply { real.putString(key, value) }
                        override fun commit(): Boolean {
                            val ok = real.commit()
                            // SharedPreferences can publish to memory before disk persistence fails.
                            return !failOnce.compareAndSet(true, false) && ok
                        }
                    }
                }
            }
        }
    }

    @Before fun init() {
        db = Room.databaseBuilder(host, BioDatabase::class.java, id).allowMainThreadQueries().build()
    }
    @After fun close() {
        db.close()
        host.deleteDatabase(id)
        host.deleteSharedPreferences(id)
        check(root.canonicalFile.parentFile == host.cacheDir.canonicalFile && root.name == id)
        root.deleteRecursively()
    }

    private fun snapshot(): Boolean {
        val ok = DatabaseRestore.saveUndoSnapshot(isolated, db)
        if (!ok) {
            val cause = org.robolectric.shadows.ShadowLog.getLogsForTag("BioRestore").lastOrNull()?.throwable
            if (cause != null) throw AssertionError("Unexpected snapshot failure", cause)
        }
        return ok
    }

    @Test fun snapshotReadWithIndependentHandle() {
        val file = File(root, "independent")
        DatabaseSnapshot.create(db, file, includeCycle = true)
        assertTrue(file.length() > 0L)
    }

    @Test fun queuedUndoStillPointsToACompleteSnapshot() {
        assertTrue(snapshot())
        DatabaseRestore.queue(isolated)
        val old = requireNotNull(prefs.getString("source", null))
        val queued = File(File(root, "bioos_restore"), old)
        val bytes = queued.readBytes()
        assertFalse(DatabaseRestore.saveUndoSnapshot(isolated, db))
        assertEquals(old, prefs.getString("source", null))
        assertArrayEquals(bytes, queued.readBytes())
    }

    @Test fun failedFirstPreferenceCommitLeavesNoUndo() {
        failOnce.set(true)
        assertFalse(DatabaseRestore.saveUndoSnapshot(isolated, db))
        assertFalse(failOnce.get())
        assertFalse(DatabaseRestore.hasUndo(isolated))
        assertNull(prefs.getString("undo", null))
    }

    @Test fun failedPointerReplacementKeepsPriorSnapshot() {
        assertTrue(snapshot())
        val old = requireNotNull(prefs.getString("undo", null))
        failOnce.set(true)
        assertFalse(DatabaseRestore.saveUndoSnapshot(isolated, db))
        assertFalse(failOnce.get())
        assertEquals(old, prefs.getString("undo", null))
        assertTrue(DatabaseRestore.hasUndo(isolated))
    }

    @Test fun ordinarySnapshotCanBeQueued() {
        assertTrue(snapshot())
        assertTrue(DatabaseRestore.hasUndo(isolated))
        DatabaseRestore.queue(isolated)
        assertEquals(prefs.getString("undo", null), prefs.getString("source", null))
    }

    private fun refuseReset(clearInjuries: Boolean, rejectFile: Boolean) = runBlocking {
        // Only the database is attached. No real app initialization, services, sensors or profile.
        val app = BioOsApp()
        ReflectionHelpers.callInstanceMethod<Unit>(ContextWrapper::class.java, app, "attachBaseContext",
            ReflectionHelpers.ClassParameter.from(Context::class.java, isolated))
        ReflectionHelpers.setField(app, "database", db)
        val dao = db.bioDao()
        val sid = dao.insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = 10000))
        if (rejectFile) {
            check(File(root, "bioos_restore").createNewFile())
        } else {
            failOnce.set(true)
        }
        val result = runCatching { app.resetTrainerHistory(clearInjuries) }
        assertEquals(sid, dao.getActiveSession(SessionType.STRENGTH)?.id)
        assertFalse(failOnce.get())
        assertFalse(DatabaseRestore.hasUndo(app))
        assertFalse(result.exceptionOrNull() is UninitializedPropertyAccessException)
    }

    @Test fun cannotResetAfterStorageFailure() = refuseReset(false, true)
    @Test fun cannotResetAfterMetadataFailure() = refuseReset(true, false)
}
