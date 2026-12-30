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

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class Migration38To39Test {
    private val app get() = RuntimeEnvironment.getApplication()
    private val own = "qa-migrate-" + UUID.randomUUID()
    private val input get() = app.getDatabasePath(own)
    @After fun finish() { app.deleteDatabase(own) }

    private fun fixture(version: Int) {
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
                sql.execSQL("INSERT INTO weight_log(dayKey,weightKg,timestampMs) VALUES ('2025-02-11',74.125,7)")
                sql.execSQL("INSERT INTO kitchen_conversation(id,title,createdAtMs,updatedAtMs,status) VALUES (19,'Obiad',99,99,'ACTIVE')")
                sql.execSQL("INSERT INTO kitchen_draft(conversationId,name,ingredientsJson,portions,updatedAtMs) VALUES (19,'Tofu','[]',2,99)")
                sql.execSQL("""INSERT INTO saved_dishes(dishName,ingredientsSummary,totalWeightGrams,totalCalories,
                    totalProteinG,totalFatG,totalCarbsG,totalFiberG,totalPotassiumMg,totalMagnesiumMg,totalZincMg,
                    totalSeleniumMcg,portions) VALUES ('Danie','Ryż',200,241,6,1,52,0,0,0,0,0,2)""")
                sql.version = version
                sql.setTransactionSuccessful()
            } finally { sql.endTransaction() }
        }
    }

    @Test fun roomMigrationKeepsHistoryAndStartsWithoutPendingWork() = checkUpgrade(38)
    @Test fun from37Through38() = checkUpgrade(37)
    @Test fun from36Through37And38() = checkUpgrade(36)

    private fun checkUpgrade(from: Int) {
        input.parentFile!!.mkdirs()
        fixture(from)
        val room = Room.databaseBuilder(app, BioDatabase::class.java, own)
            .addMigrations(*Migrations.ALL).allowMainThreadQueries().build()
        try {
            val sql = room.openHelper.writableDatabase
            assertEquals(39, sql.version)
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
