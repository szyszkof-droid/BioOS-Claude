package com.bioos.audit

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import com.bioos.data.db.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class IntakeCompletenessTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val fileName = "qa-completeness-" + UUID.randomUUID()
    private lateinit var db: BioDatabase
    private val dao get() = db.bioDao()
    private val day = "2026-03-30"
    private val today = "2026-03-31"
    private val target = DailyGoalSnapshotEntity(day, 2000, 110, 75, 235, "FORMULA", "MAINTAIN", "AUTO", 18)
    private val historicalName = "$fileName-37"
    private fun open(name: String = fileName) = Room.databaseBuilder(app, BioDatabase::class.java, name).addMigrations(*Migrations.ALL).build()

    @Before fun init() {
        db = open()
        runBlocking {
            dao.putGoalSnapshot(target)
            for (d in listOf(day, today)) dao.insertNutritionLog(
                NutritionLogEntity(dayKey = d, timestampMs = 100L, mealDescription = "Test", calories = 2020,
                    proteinG = 114, carbsG = 213, fatG = 76))
        }
    }

    @After fun close() { db.close(); app.deleteDatabase(fileName); app.deleteDatabase(historicalName) }

    @Test fun omissionNeverErasesFoodOrTargetsAndCanBeReversed() = runBlocking {
        val original = dao.getNutritionForDay(day)
        assertTrue(dao.changeIntakeStatus(day, null, today, 123L))
        assertEquals(original, dao.getNutritionForDay(day))
        assertEquals(2, dao.getDailyKcalSince(day).size)
        assertEquals(listOf(today), dao.intakeForAdaptation(day).map { it.dayKey })
        assertEquals(listOf(today), dao.getDailyProteinSince(day).map { it.dayKey })
        assertEquals("NO_DATA", dao.goalResultsBetween(day, today).single { it.goalType == "KCAL" }.status)
        val marked = dao.observeIncompleteIntakes().first().single()
        assertTrue(dao.changeIntakeStatus(day, marked, today, 190L))
        assertEquals("MET", dao.goalResultsBetween(day, today).single { it.goalType == "KCAL" }.status)
        assertEquals(target, dao.goalSnapshot(day))
        assertEquals(original, dao.intakeForGoals(day))
    }

    @Test fun simultaneousTapsAndOldReversalCannotChangeNewChoice() = runBlocking {
        val results = (1..2).map { async(Dispatchers.IO) { dao.changeIntakeStatus(day, null, today, 120L) } }.awaitAll()
        assertEquals(1, results.count { it })
        val old = dao.observeIncompleteIntakes().first().single()
        assertTrue(dao.changeIntakeStatus(day, old, today, 180L))
        assertTrue(dao.changeIntakeStatus(day, null, today, 250L))
        assertFalse(dao.changeIntakeStatus(day, old, today, 260L))
        assertFalse(dao.changeIntakeStatus(today, old, today, 300L))
        assertEquals(250L, dao.observeIncompleteIntakes().first().single().markedAtMs)
    }

    @Test fun version37RoomMigrationKeepsHistoryAndStartsWithoutFlags() = runBlocking(Dispatchers.IO) {
        db.close()
        val input = app.getDatabasePath(historicalName)
        createAuditDatabase(input, 37) { sql ->
            sql.execSQL("INSERT INTO daily_goal_snapshot VALUES (?,2000,110,75,235,'FORMULA','MAINTAIN','AUTO',18)", arrayOf(day))
            for (d in listOf(day, today)) {
                sql.execSQL("""INSERT INTO nutrition_logs(dayKey,timestampMs,mealDescription,calories,proteinG,fatG,carbsG,
                    fiberG,potassiumMg,magnesiumMg,sodiumMg,zincMg,seleniumMcg,vitaminDIu,omega3Mg,needsAiSync)
                    VALUES (?,100,'Test',2020,114,76,213,0,0,0,0,0,0,0,0,0)""", arrayOf(d))
            }
        }
        db = open(historicalName)
        assertTrue(dao.observeIncompleteIntakes().first().isEmpty())
        assertEquals(target, dao.goalSnapshot(day))
        assertEquals(2, dao.getDailyProteinSince(day).size)
        assertTrue(dao.changeIntakeStatus(day, null, today, 320L))
        db.close()
        db = open(historicalName)
        assertEquals(BIO_DB_VERSION, db.openHelper.writableDatabase.version)
        assertEquals(day, dao.observeIncompleteIntakes().first().single().dayKey)
    }

    @Test fun restoreCandidateIncludesTheExplicitChoice() = runBlocking(Dispatchers.IO) {
        assertTrue(dao.changeIntakeStatus(day, null, today, 222L))
        val copy = File(app.cacheDir, "$fileName.sqlite")
        try {
            DatabaseSnapshot.create(db, copy, true)
            val prepared = DatabaseRestore.prepare(app, db, Uri.fromFile(copy))
            try {
                assertEquals(BIO_DB_VERSION, prepared.sourceVersion)
                SQLiteDatabase.openDatabase(prepared.candidate.path, null, SQLiteDatabase.OPEN_READONLY).use { sql ->
                    sql.rawQuery("SELECT dayKey, markedAtMs FROM incomplete_intake", null).use {
                        assertTrue(it.moveToFirst())
                        assertEquals(day, it.getString(0))
                        assertEquals(222L, it.getLong(1))
                        assertFalse(it.moveToNext())
                    }
                }
            } finally { SQLiteDatabase.deleteDatabase(prepared.candidate) }
        } finally { SQLiteDatabase.deleteDatabase(copy) }
    }
}
