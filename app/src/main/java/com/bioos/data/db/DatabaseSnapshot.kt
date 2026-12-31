package com.bioos.data.db

import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import java.io.File

/** A standalone Room database. All source reads use one SQLite snapshot, including committed WAL pages. */
internal object DatabaseSnapshot {
    private data class SchemaTable(val name: String, val ddl: String)

    fun create(source: BioDatabase, target: File, includeCycle: Boolean, schemaOnly: Boolean = false): Long {
        require(!target.exists() || target.length() == 0L)
        val sourcePath = requireNotNull(source.openHelper.readableDatabase.path)
        require(target.canonicalFile != File(sourcePath).canonicalFile)
        SQLiteDatabase.openOrCreateDatabase(target, null).use { db ->
            db.disableWriteAheadLogging()
            val journal = DatabaseUtils.stringForQuery(db, "PRAGMA journal_mode=DELETE", null)
            check(journal.equals("delete", ignoreCase = true))
            db.execSQL("ATTACH DATABASE ? AS original", arrayOf(sourcePath))
            // A deferred snapshot reads the active database, and writes only to this private staging file.
            // With WAL disabled on this dedicated handle, every statement uses the same connection.
            db.execSQL("SAVEPOINT bioos_snapshot")
            val tables = db.rawQuery("""
                SELECT name, sql FROM original.sqlite_master WHERE type = 'table'
                AND name NOT GLOB 'sqlite_*' AND name <> 'android_metadata' ORDER BY name
            """.trimIndent(), null).use { cursor ->
                buildList { while (cursor.moveToNext()) add(SchemaTable(cursor.getString(0), cursor.getString(1))) }
            }
            val dataTables = DbBackup.selectTables(tables.map { it.name }, includeCycle).toSet() - "pending_trainer_reset"
            var count = 0L
            for (table in tables) {
                db.execSQL(table.ddl)
                if (table.name !in dataTables || (schemaOnly && table.name != "room_master_table")) continue
                val quoted = "\"" + table.name.replace("\"", "\"\"") + "\""
                db.execSQL("INSERT INTO main.$quoted SELECT * FROM original.$quoted")
                if (table.name != "room_master_table") count += DatabaseUtils.longForQuery(db, "SELECT changes()", null)
            }
            // Keep high-water marks even when the most recently inserted row was subsequently deleted.
            if (!schemaOnly && DatabaseUtils.longForQuery(db, "SELECT count(*) FROM original.sqlite_master WHERE name='sqlite_sequence'", null) > 0) {
                db.execSQL("DELETE FROM main.sqlite_sequence")
                val condition = if (includeCycle) "" else " WHERE name NOT GLOB 'cycle_*'"
                db.execSQL("INSERT INTO main.sqlite_sequence(name,seq) SELECT name,seq FROM original.sqlite_sequence" + condition)
            }
            db.rawQuery("""
                SELECT sql FROM original.sqlite_master WHERE type IN ('index','view','trigger') AND sql IS NOT NULL
                ORDER BY CASE type WHEN 'index' THEN 1 WHEN 'view' THEN 2 ELSE 3 END, name
            """.trimIndent(), null).use { cursor ->
                while (cursor.moveToNext()) db.execSQL(cursor.getString(0))
            }
            val version = DatabaseUtils.longForQuery(db, "PRAGMA original.user_version", null)
            db.execSQL("PRAGMA main.user_version=$version")
            db.execSQL("RELEASE bioos_snapshot")
            db.execSQL("DETACH DATABASE original")
            check(DatabaseUtils.stringForQuery(db, "PRAGMA quick_check", null) == "ok")
            db.rawQuery("PRAGMA foreign_key_check", null).use { check(!it.moveToFirst()) }
            return count
        }
    }
}
