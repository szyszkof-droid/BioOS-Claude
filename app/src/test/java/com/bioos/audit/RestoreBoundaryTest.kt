package com.bioos.audit

import android.app.Application
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.room.Room
import com.bioos.data.db.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.UUID

@RunWith(RobolectricTestRunner::class)
@Config(application=Application::class,sdk=[34])
class RestoreBoundaryTest {
    private val app get()=RuntimeEnvironment.getApplication()
    private val own="qa-restore-"+UUID.randomUUID()
    private lateinit var db:BioDatabase
    private lateinit var input:File

    @Before fun init(){
        input=File(app.cacheDir,"$own.sqlite")
        db=Room.databaseBuilder(app,BioDatabase::class.java,own).allowMainThreadQueries().build()
        db.openHelper.writableDatabase.execSQL("INSERT INTO weight_log(dayKey,weightKg,timestampMs) VALUES ('2025-01-03',89.5,10)")
    }
    @After fun finish(){
        db.close()
        app.deleteDatabase(own)
        SQLiteDatabase.deleteDatabase(input)
    }
    private fun fixture(version:Int,modify:(SQLiteDatabase)->Unit={}){
        val schema=JSONObject(File("schemas/com.bioos.data.db.BioDatabase/$version.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(input,null).use { sql ->
            sql.disableWriteAheadLogging()
            sql.beginTransaction()
            try {
                val rows=schema.getJSONArray("entities")
                for(i in 0 until rows.length()){
                    val row=rows.getJSONObject(i)
                    fun ddl(t:JSONObject)=sql.execSQL(t.getString("createSql").replace("\${TABLE_NAME}",row.getString("tableName")))
                    ddl(row)
                    row.optJSONArray("indices")?.let{ids->for(j in 0 until ids.length())ddl(ids.getJSONObject(j))}
                }
                val setup=schema.getJSONArray("setupQueries")
                for(i in 0 until setup.length()) sql.execSQL(setup.getString(i))
                sql.execSQL("INSERT INTO weight_log(dayKey,weightKg,timestampMs) VALUES ('2025-02-11',74.125,7)")
                sql.execSQL("INSERT INTO kitchen_conversation(id,title,createdAtMs,updatedAtMs,status) VALUES (19,'Obiad',99,99,'ACTIVE')")
                sql.execSQL("INSERT INTO kitchen_draft(conversationId,name,ingredientsJson,portions,updatedAtMs) VALUES (19,'Tofu','[]',2,99)")
                sql.version=version
                modify(sql)
                sql.setTransactionSuccessful()
            } finally { sql.endTransaction() }
        }
    }
    private fun intact(){
        db.openHelper.readableDatabase.query("SELECT weightKg FROM weight_log").use { c->
            assertTrue(c.moveToFirst())
            assertEquals(89.5,c.getDouble(0),0.0)
            assertFalse(c.moveToNext())
        }
    }
    private fun accepted(version:Int){
        fixture(version)
        val before=input.readBytes()
        val preview=DatabaseRestore.prepare(app,db,Uri.fromFile(input))
        try {
            assertArrayEquals(before,input.readBytes())
            assertEquals(1L,preview.incoming.last())
            SQLiteDatabase.openDatabase(preview.candidate.path,null,SQLiteDatabase.OPEN_READONLY).use { copy->
                assertEquals(BIO_DB_VERSION,copy.version)
                assertEquals(1L,DatabaseUtils.longForQuery(copy,"SELECT count(*) FROM weight_log WHERE weightKg=74.125",null))
                assertEquals(1L,DatabaseUtils.longForQuery(copy,"SELECT count(*) FROM kitchen_draft WHERE conversationId=19 AND name='Tofu' AND optionsJson='' AND portions=2",null))
                assertEquals("ok",DatabaseUtils.stringForQuery(copy,"PRAGMA quick_check",null))
            }
            intact()
        } finally {SQLiteDatabase.deleteDatabase(preview.candidate)}
    }
    private fun rejected(){
        val before=input.readBytes()
        assertTrue(runCatching {DatabaseRestore.prepare(app,db,Uri.fromFile(input))}.isFailure)
        assertArrayEquals(before,input.readBytes())
        intact()
    }
    @Test fun version38CanBeImported() = accepted(38)

    @Test fun importedDatabaseCannotRequestPreferenceReset() {
        fixture(39) { it.execSQL("INSERT INTO pending_trainer_reset(id,operation) VALUES(1,'external')") }
        rejected()
    }

    @Test fun previousVersionMigratesOnlyThePrivateCandidate()=accepted(36)
    @Test fun currentVersionKeepsTheOriginalAndTargetUntouched()=accepted(37)
    @Test fun fakeVersionCannotReplaceSourceColumns(){
        fixture(36){it.version=37}
        rejected()
    }
    @Test fun oldFileWithMissingTableNeverTouchesTarget(){
        fixture(36){it.execSQL("DROP TABLE weight_log")}
        rejected()
    }
    @Test fun oldOrphanedDraftIsRejected(){
        fixture(36){it.execSQL("DELETE FROM kitchen_conversation WHERE id=19")}
        rejected()
    }
    @Test fun futureVersionIsNotAssumedCompatible(){
        fixture(37){it.version=99}
        rejected()
    }
    @Test fun incompleteFileIsRejected(){
        input.writeText("SQLite format 3\u0000")
        rejected()
    }
}
