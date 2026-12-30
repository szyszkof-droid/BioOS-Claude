package com.bioos.data.products

import android.app.Application
import androidx.room.Room
import com.bioos.data.db.BioDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
class UsdaReplacementRoomTest {
    @Test fun failedSecondBatchDoesNotPublishHalfACatalog() = runBlocking(Dispatchers.IO) {
        val db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), BioDatabase::class.java).build()
        try {
            val store = RoomUsdaStore(db.bioDao())
            val flag = object : RefreshFlag {
                var version = -1
                override fun done(version: Int) = this.version == version
                override fun markDone(version: Int) { this.version = version }
            }
            val previous = listOf(UsdaRow(1, 1, "QA", false, "Poprzedni", "QA"))
            store.insert(previous)
            val sql = db.openHelper.writableDatabase
            sql.execSQL("""CREATE TRIGGER reject_batch BEFORE INSERT ON usda_food
                WHEN (SELECT count(*) FROM usda_food) >= 500 BEGIN SELECT RAISE(ABORT, 'qa'); END""")
            val importer = UsdaCatalogImporter(store, { File("src/main/assets/usda_sr_legacy.tsv").inputStream() }, flag)
            assertTrue(runCatching { importer.importIfNeeded() }.isFailure)
            assertEquals(-1, flag.version)
            assertEquals(1, store.count())
            assertEquals(previous, store.rows(true))
            sql.execSQL("DROP TRIGGER reject_batch")
            assertEquals(7793, importer.importIfNeeded().rows)
            assertEquals(6781, store.rows(false).size)
            assertTrue(importer.importIfNeeded().skipped)
        } finally { db.close() }
    }
}
