package com.bioos.audit

import android.app.Application
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.Migrations
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

/** Create the actual published schema. Relabelling the current database leaves future columns behind. */
internal fun createAuditDatabase(input: File, version: Int, seed: (SQLiteDatabase) -> Unit) {
    check(!input.exists())
    val schema = JSONObject(File("schemas/com.bioos.data.db.BioDatabase/$version.json").readText()).getJSONObject("database")
    SQLiteDatabase.openOrCreateDatabase(input, null).use { sql ->
        sql.disableWriteAheadLogging()
        sql.beginTransaction()
        try {
            val rows = schema.getJSONArray("entities")
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                fun ddl(t: JSONObject) = sql.execSQL(t.getString("createSql").replace("\${TABLE_NAME}",row.getString("tableName")))
                ddl(row)
                row.optJSONArray("indices")?.let { ids ->
                    for (j in 0 until ids.length()) ddl(ids.getJSONObject(j))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) sql.execSQL(setup.getString(i))
            seed(sql)
            sql.version = version
            sql.setTransactionSuccessful()
        } finally { sql.endTransaction() }
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class Migration38To39Test {
    private val app get() = RuntimeEnvironment.getApplication()
    private val own = "qa-migrate-" + UUID.randomUUID()
    private val input get() = app.getDatabasePath(own)
    @After fun finish() { app.deleteDatabase(own) }

    private fun fixture(version: Int) = createAuditDatabase(input, version) { sql ->
        sql.execSQL("INSERT INTO weight_log(dayKey,weightKg,timestampMs) VALUES ('2025-02-11',74.125,7)")
        sql.execSQL("INSERT INTO kitchen_conversation(id,title,createdAtMs,updatedAtMs,status) VALUES (19,'Obiad',99,99,'ACTIVE')")
        sql.execSQL("INSERT INTO kitchen_draft(conversationId,name,ingredientsJson,portions,updatedAtMs) VALUES (19,'Tofu','[]',2,99)")
        sql.execSQL("""INSERT INTO saved_dishes(dishName,ingredientsSummary,totalWeightGrams,totalCalories,
            totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,
            totalSeleniumMcg,portions) VALUES ('Danie','Ryż',200,241,6,1,52,0,0,0,0,0,2)""")
        sql.execSQL("INSERT INTO workout_sessions (id,type,startedAtMs,endedAtMs,totalDistanceMeters,notes) VALUES(7,'STRENGTH',10,20,0,'')")
        sql.execSQL("""INSERT INTO strength_sets (sessionId,exerciseName,weightKg,reps,rir,restSecondsBeforeSet,timestampMs)
            VALUES(7,'Wykroki',12.5,8,2,60,15)""")
    }

    @Test fun roomMigrationKeepsHistoryAndStartsWithoutPendingWork() = checkUpgrade(38)
    @Test fun from37Through38() = checkUpgrade(37)
    @Test fun from36Through37And38() = checkUpgrade(36)

    @Test fun from39KeepsLegacyIntentionUnknown() = checkUpgrade(39)

    private fun checkUpgrade(from: Int) {
        input.parentFile!!.mkdirs()
        fixture(from)
        if (from == 39) SQLiteDatabase.openDatabase(input.path, null, SQLiteDatabase.OPEN_READONLY).use { sql ->
            assertEquals(39, sql.version)
        }
        val room = Room.databaseBuilder(app, BioDatabase::class.java, own)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val sql = room.openHelper.writableDatabase
            assertEquals(40, sql.version)
            sql.query("SELECT * FROM strength_sets").use { row ->
                assertTrue(row.moveToFirst())
                assertEquals(12.5, row.getDouble(row.getColumnIndexOrThrow("weightKg")), 0.0)
                for (field in listOf("setRole", "techniqueIssue", "stopped", "loadIdentity", "planRevision", "hrrSampleAtMs")) {
                    assertTrue(row.isNull(row.getColumnIndexOrThrow(field)))
                }
                assertFalse(row.moveToNext())
            }
            fun count(table: String) = sql.query("SELECT COUNT(*) FROM $table").use {
                assertTrue(it.moveToFirst())
                it.getInt(0)
            }
            assertEquals(1, count("weight_log"))
            assertEquals(1, count("kitchen_draft"))
            assertEquals(0, count("pending_trainer_reset"))
            assertEquals(0, count("photo_receipts"))
            sql.query("SELECT exact_kcal, exact_fatG, exact_proteinG, exact_carbsG, totalCalories, portions FROM saved_dishes").use {
                assertTrue(it.moveToFirst())
                for (column in 0..3) assertTrue(it.isNull(column))
                assertEquals(241, it.getInt(4))
                assertEquals(2, it.getInt(5))
                assertFalse(it.moveToNext())
            }
        } finally { room.close() }
    }
}
