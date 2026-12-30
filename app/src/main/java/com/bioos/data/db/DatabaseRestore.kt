package com.bioos.data.db

import android.content.Context
import android.database.DatabaseUtils
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.provider.OpenableColumns
import android.system.Os
import java.io.File
import java.util.UUID

internal data class RestorePreview(
    val candidate: File, val name: String, val size: Long, val current: List<Long>, val incoming: List<Long>,
    val sourceVersion: Int = BIO_DB_VERSION
)

internal object DatabaseRestore {
    val counters = linkedMapOf("Treningi" to "workout_sessions", "Serie" to "strength_sets",
        "Wpisy żywieniowe" to "nutrition_logs", "Pomiary HRV" to "hrv_session", "Pomiary masy" to "weight_log")
    private fun directory(context: Context) = File(context.getDatabasePath(BIO_DB_NAME).parentFile, "bioos_restore")
    private fun prefs(context: Context) = context.getSharedPreferences("bioos_restore", Context.MODE_PRIVATE)
    // Zostaw miejsce na przyrostki SQLite („-journal”, „-wal”) także pod długim katalogiem aplikacji.
    private fun id() = UUID.randomUUID().toString().replace("-", "")
    private fun count(db: SQLiteDatabase, query: String) = DatabaseUtils.longForQuery(db, query, null)
    private fun scalar(db: SQLiteDatabase, query: String) = DatabaseUtils.stringForQuery(db, query, null)

    fun prepare(context: Context, room: BioDatabase, uri: Uri): RestorePreview {
        val dir = directory(context).apply { mkdirs() }
        val raw = File.createTempFile("input-", ".tmp", dir)
        val candidate = File(dir, "c-" + id())
        try {
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Kopia SQLite"
            context.contentResolver.openInputStream(uri)!!.use { input ->
                raw.outputStream().use { output -> input.copyTo(output) }
            }
            val header = ByteArray(16)
            raw.inputStream().use { java.io.DataInputStream(it).readFully(header) }
            require(header.contentEquals("SQLite format 3\u0000".toByteArray()))
            DatabaseSnapshot.create(room, candidate, includeCycle = true, schemaOnly = true)
            val sourceVersion: Int
            val incoming = SQLiteDatabase.openDatabase(candidate.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                db.disableWriteAheadLogging()
                check(scalar(db, "PRAGMA journal_mode=DELETE").equals("delete", true))
                db.execSQL("PRAGMA trusted_schema=OFF")
                db.execSQL("ATTACH DATABASE ? AS incoming", arrayOf(raw.path))
                sourceVersion = count(db, "PRAGMA incoming.user_version").toInt()
                val from36 = sourceVersion == 36
                require(sourceVersion in 36..BIO_DB_VERSION && BIO_DB_VERSION == 40)
                fun tableNames(schema: String) = db.rawQuery(
                    "SELECT name FROM $schema.sqlite_master WHERE type='table' AND name NOT GLOB 'sqlite_*' AND name!='android_metadata'", null
                ).use { cursor -> buildSet { while (cursor.moveToNext()) add(cursor.getString(0)) } }
                val tables = tableNames("main")
                val incomingTables = tables.filterNot { name ->
                    (sourceVersion < 38 && name == "incomplete_intake") ||
                        (sourceVersion < 39 && name in setOf("photo_receipts", "pending_trainer_reset")) ||
                        (sourceVersion < 40 && name == "strength_preferences")
                }.toSet()
                require(tableNames("incoming") == incomingTables)
                // Only local Room DDL is installed. No index, trigger or view from the selected file is executed.
                val roomId = "SELECT identity_hash FROM %s.room_master_table WHERE id=42"
                // v36 lacks draft options, and neither v36 nor v37 includes manual intake flags.
                // Project the known columns into local tables. Never run DDL from the selected file.
                val expectedId = when (sourceVersion) {
                    36 -> "ef662f725e42bbb200e8e3121311b683"
                    37 -> "6ee567debd3a337d0b2b53fb504a802c"
                    38 -> "e9da1027b108a8a799221349546612e4"
                    39 -> "3f40dccf581886e3c5140f33bb9dc96d"
                    else -> scalar(db, roomId.format("main"))
                }
                require(scalar(db, roomId.format("incoming")) == expectedId)
                db.beginTransaction()
                try {
                    for (table in incomingTables - "room_master_table") {
                        val quoted = "\"" + table.replace("\"", "\"\"") + "\""
                        val ddl = DatabaseUtils.stringForQuery(db, "SELECT sql FROM incoming.sqlite_master WHERE name=?", arrayOf(table))
                        require(ddl.trimStart().startsWith("CREATE TABLE", ignoreCase = true))
                        val columns = db.rawQuery("SELECT * FROM main.$quoted LIMIT 0", null).use { it.columnNames }
                        val incomingColumns = db.rawQuery("SELECT * FROM incoming.$quoted NOT INDEXED LIMIT 0", null).use { it.columnNames }
                        val copyColumns = columns.filterNot {
                            (from36 && table == "kitchen_draft" && it == "optionsJson") ||
                                (sourceVersion < 39 && table == "saved_dishes" && it in MigrationSql.exactDishColumns) ||
                                (sourceVersion < 40 && table == "strength_sets" && it in MigrationSql.strengthContext)
                        }
                        require(copyColumns.toSet() == incomingColumns.toSet())
                        // Never let an imported file instruct the app to change local settings.
                        if (table == "pending_trainer_reset") {
                            require(count(db, "SELECT count(*) FROM incoming.pending_trainer_reset") == 0L)
                            continue
                        }
                        val fields = copyColumns.joinToString { "\"" + it.replace("\"", "\"\"") + "\"" }
                        db.execSQL("INSERT INTO main.$quoted ($fields) SELECT $fields FROM incoming.$quoted NOT INDEXED")
                    }
                    db.execSQL("DELETE FROM main.sqlite_sequence")
                    db.execSQL("INSERT INTO main.sqlite_sequence(name,seq) SELECT name,seq FROM incoming.sqlite_sequence")
                    db.rawQuery("PRAGMA main.foreign_key_check", null).use { require(!it.moveToFirst()) }
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
                db.execSQL("DETACH DATABASE incoming")
                check(scalar(db, "PRAGMA main.quick_check") == "ok")
                counters.values.map { count(db, "SELECT count(*) FROM $it") }
            }
            val sql = counters.values.joinToString { "(SELECT count(*) FROM $it)" }
            val current = room.openHelper.readableDatabase.query("SELECT $sql").use { c ->
                check(c.moveToFirst())
                List(c.columnCount) { c.getLong(it) }
            }
            return RestorePreview(candidate, name, raw.length(), current, incoming, sourceVersion)
        } catch (e: Exception) {
            SQLiteDatabase.deleteDatabase(candidate)
            throw e
        } finally { SQLiteDatabase.deleteDatabase(raw) }
    }

    fun result(context: Context): String? = prefs(context).getString("result", null)
    fun dismiss(context: Context) { prefs(context).edit().remove("result").apply() }
    fun hasUndo(context: Context) = prefs(context).getString("undo", null)?.let { File(directory(context), it).isFile } == true

    /** Zapisuje pełną migawkę bieżącej bazy jako punkt cofnięcia (np. przed resetem historii trenera). */
    @Synchronized fun saveUndoSnapshot(context: Context, room: BioDatabase): Boolean {
        val prefs = prefs(context)
        if (prefs.contains("source")) return false
        val previous = prefs.getString("undo", null)
        val dir = directory(context)
        val file = File(dir, "r-" + id())
        var published = false
        try {
            val path = room.openHelper.readableDatabase.path
            if (path.isNullOrBlank() || path == ":memory:") return false
            check(dir.isDirectory || dir.mkdirs())
            DatabaseSnapshot.create(room, file, includeCycle = true, schemaOnly = false)
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { copy ->
                check(copy.version == BIO_DB_VERSION && scalar(copy, "PRAGMA quick_check") == "ok")
            }
            // commit() can publish in memory before returning false for the disk write.
            published = prefs.edit().putString("undo", file.name).commit()
            if (published && previous != null) File(dir, previous).delete()
            return published
        } catch (e: Exception) {
            android.util.Log.e("BioRestore", "Nie udało się utworzyć migawki przed resetem", e)
            return false
        } finally {
            if (!published) {
                if (prefs.getString("undo", null) == file.name) {
                    if (!prefs.edit().putString("undo", previous).commit()) {
                        android.util.Log.e("BioRestore", "Nie potwierdzono powrotu do poprzedniego wskaźnika migawki")
                    }
                }
                if (file.exists()) SQLiteDatabase.deleteDatabase(file)
            }
        }
    }

    @Synchronized fun queue(context: Context, candidate: File? = null) {
        val prefs = prefs(context)
        check(!prefs.contains("source"))
        val source = candidate ?: File(directory(context), requireNotNull(prefs.getString("undo", null)))
        require(source.parentFile == directory(context) && source.isFile)
        val point = "b-" + id()
        var saved = false
        try {
            saved = prefs.edit().putString("source", source.name).putBoolean("reverting", candidate == null)
                .putString("safety", point).commit()
            check(saved)
        } finally {
            if (!saved && prefs.getString("safety", null) == point) {
                if (!prefs.edit().remove("source").remove("safety").remove("reverting").commit()) {
                    android.util.Log.e("BioRestore", "Nie potwierdzono wycofania zlecenia przywracania")
                }
            }
        }
    }

    /** Called before the first Room open. A pending rename can be replayed after process death. */
    fun applyAtStartup(context: Context) {
        val prefs = prefs(context)
        val dir = directory(context)
        val source = prefs.getString("source", null)?.let { File(dir, it) }
        if (source != null) {
            val live = context.getDatabasePath(BIO_DB_NAME)
            val safety = File(dir, requireNotNull(prefs.getString("safety", null)))
            val reverting = prefs.getBoolean("reverting", false)
            val result = prefs.edit().remove("source").remove("safety").remove("reverting")
            if (source.exists()) {
                try {
                    SQLiteDatabase.openDatabase(live.path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
                        db.disableWriteAheadLogging()
                        check(scalar(db, "PRAGMA journal_mode=DELETE").equals("delete", true))
                        // A pending operation may have been queued just before an app update.
                        // Both files are local snapshots. Room migrates the chosen file on its first open.
                        require(db.version in 36..BIO_DB_VERSION)
                    }
                    check(listOf("-wal", "-journal").none { File(live.path + it).length() > 0L })
                    if (!safety.exists()) {
                        try {
                            Os.link(live.path, safety.path)
                        } catch (e: android.system.ErrnoException) {
                            // Some Android filesystems disallow hard links. Publish only a complete copy.
                            val tmp = File(dir, safety.name + ".tmp")
                            live.inputStream().use { input -> tmp.outputStream().use { output ->
                                check(input.copyTo(output) == live.length())
                                output.fd.sync()
                            } }
                            Os.rename(tmp.path, safety.path)
                        }
                    }
                    Os.rename(source.path, live.path)
                } catch (e: Exception) {
                    android.util.Log.e("BioRestore", "Nie udało się podmienić pliku bazy", e)
                    check(result.putString("result", "failed").commit())
                    safety.delete()
                    return
                }
            }
            check(live.isFile && safety.isFile)
            if (reverting) result.remove("undo") else result.putString("undo", safety.name)
            check(result.putString("result", if (reverting) "undone" else "restored").commit())
        }
        // Unconfirmed previews, superseded undo files and interrupted input copies are private and disposable.
        val keep = prefs.getString("undo", null)
        dir.listFiles()?.filter { it.isFile && it.name != keep }?.forEach { it.delete() }
    }
}
