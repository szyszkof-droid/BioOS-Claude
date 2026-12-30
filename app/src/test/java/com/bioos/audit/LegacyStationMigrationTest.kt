package com.bioos.audit

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.Migrations
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class LegacyStationMigrationTest {
    @Test fun noInferredEquipmentOrRoleForHistoricalSets() = runBlocking(Dispatchers.IO) {
        val app = RuntimeEnvironment.getApplication()
        for (version in 7..39) {
            val name = "qa-legacy-" + UUID.randomUUID()
            try {
                createAuditDatabase(app.getDatabasePath(name), version) { sql ->
                    sql.execSQL("""INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes)
                        VALUES (7,'STRENGTH',10,20,0,'')""")
                    sql.execSQL("""INSERT INTO strength_sets (id,sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,timestampMs)
                        VALUES (4,7,'Wykroki',12.5,8,2,60,15)""")
                }
                val db = Room.databaseBuilder(app, BioDatabase::class.java, name).addMigrations(*Migrations.ALL).build()
                try {
                    val row = requireNotNull(db.bioDao().strengthSetById(4))
                    assertEquals(7L, row.sessionId)
                    assertEquals(12.5f, row.weightKg, 0f)
                    assertEquals(8, row.reps)
                    assertEquals(2, row.rir)
                    assertNull(row.loadIdentity)
                    assertNull(row.setRole)
                    assertNull(row.planRevision)
                    assertNull(row.hrrSampleAtMs)
                    assertNull(row.techniqueIssue)
                    assertNull(row.stopped)
                    val sql = db.openHelper.readableDatabase
                    sql.query("PRAGMA integrity_check").use { assertTrue(it.moveToFirst()); assertEquals("ok", it.getString(0)) }
                    sql.query("PRAGMA foreign_key_check").use { assertFalse(it.moveToFirst()) }
                    println("Legacy station migration OK from $version")
                } finally { db.close() }
            } catch (e: Throwable) {
                throw AssertionError("Migration from $version", e)
            } finally { app.deleteDatabase(name) }
        }
    }
}
