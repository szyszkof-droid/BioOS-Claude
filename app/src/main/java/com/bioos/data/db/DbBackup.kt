package com.bioos.data.db

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Base64
import android.util.JsonWriter
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Eksport całej bazy do JSON PRZED migracją schematu (bezpiecznik na dane użytkownika).
 *
 * Działa na surowym pliku SQLite w trybie tylko-do-odczytu, więc nie zależy od encji Room
 * (zrzuca dowolny schemat). Wywołaj przed pierwszym użyciem [BioDatabase.getInstance].
 * Plik: `<external files>/backup/bioos_backup_v<wersja>_<data>.json` (fallback: filesDir/backup).
 * Jeśli eksport się nie uda, rzuca wyjątek — lepiej nie migrować niż migrować bez kopii.
 */
object DbBackup {

    /** @return plik z kopią albo null, gdy kopia niepotrzebna (brak bazy, baza już aktualna, kopia już istnieje). */
    /** Tabele cyklu (prefiks `cycle_`) trafiają do kopii tylko przy włączonym przełączniku „Uwzględnij dane cyklu w kopii zapasowej”. Pozostałe tabele zawsze. */
    fun selectTables(all: List<String>, includeCycle: Boolean): List<String> =
        if (includeCycle) all else all.filterNot { it.startsWith(CYCLE_TABLE_PREFIX) }

    const val CYCLE_TABLE_PREFIX = "cycle_"

    fun exportIfNeeded(context: Context, dbName: String = BIO_DB_NAME, targetVersion: Int = BIO_DB_VERSION, includeCycle: Boolean = true): File? {
        val dbFile = context.getDatabasePath(dbName)
        if (!dbFile.exists()) return null

        val db = SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
        try {
            val version = db.version
            if (version <= 0 || version >= targetVersion) return null

            val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "backup").apply { mkdirs() }
            val prefix = "bioos_backup_v${version}_"
            if (dir.listFiles()?.any { it.name.startsWith(prefix) && it.name.endsWith(".json") } == true) return null

            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val tmp = File(dir, "$prefix$stamp.json.tmp")
            val target = File(dir, "$prefix$stamp.json")
            writeJson(db, version, tmp, includeCycle)
            check(tmp.renameTo(target)) { "Nie udało się zapisać kopii bazy: ${target.path}" }
            return target
        } finally {
            db.close()
        }
    }

    internal fun writeJson(db: SQLiteDatabase, version: Int, out: File, includeCycle: Boolean) {
        JsonWriter(out.bufferedWriter(Charsets.UTF_8)).use { w ->
            w.setIndent("")
            w.beginObject()
            w.name("app").value("BioOS")
            w.name("dbVersion").value(version.toLong())
            w.name("exportedAtMs").value(System.currentTimeMillis())
            w.name("tables").beginObject()
            for (table in selectTables(userTables(db), includeCycle)) {
                w.name(table).beginArray()
                db.rawQuery("SELECT * FROM `$table`", null).use { c -> writeRows(w, c) }
                w.endArray()
            }
            w.endObject()
            w.endObject()
        }
    }

    private fun userTables(db: SQLiteDatabase): List<String> =
        db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table' " +
                "AND name NOT LIKE 'sqlite_%' AND name NOT LIKE 'android_%' AND name <> 'room_master_table' ORDER BY name",
            null
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    private fun writeRows(w: JsonWriter, c: Cursor) {
        val names = c.columnNames
        while (c.moveToNext()) {
            w.beginObject()
            for (i in names.indices) {
                w.name(names[i])
                when (c.getType(i)) {
                    Cursor.FIELD_TYPE_NULL -> w.nullValue()
                    Cursor.FIELD_TYPE_INTEGER -> w.value(c.getLong(i))
                    Cursor.FIELD_TYPE_FLOAT -> w.value(c.getDouble(i))
                    Cursor.FIELD_TYPE_BLOB -> w.value(Base64.encodeToString(c.getBlob(i), Base64.NO_WRAP))
                    else -> w.value(c.getString(i))
                }
            }
            w.endObject()
        }
    }
}
