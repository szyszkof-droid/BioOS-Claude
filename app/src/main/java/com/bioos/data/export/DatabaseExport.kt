package com.bioos.data.export

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.DatabaseSnapshot
import com.bioos.data.db.DbBackup
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal enum class DatabaseFormat(val extension: String, val mime: String) {
    SQLITE("sqlite", "application/vnd.sqlite3"), JSON("json", "application/json");
    fun fileName(): String {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
        return "GPT-BioOS-$stamp.$extension"
    }
}

internal data class DatabaseExportResult(val rows: Long, val bytes: Long)

internal fun exportDatabase(context: Context, database: BioDatabase, includeCycle: Boolean,
                            format: DatabaseFormat, destination: Uri): DatabaseExportResult {
    val directory = Files.createTempDirectory(context.cacheDir.toPath(), "db-export-").toFile()
    try {
        val snapshot = File(directory, "snapshot.sqlite")
        val count = DatabaseSnapshot.create(database, snapshot, includeCycle)
        val file = when (format) {
            DatabaseFormat.SQLITE -> snapshot
            DatabaseFormat.JSON -> File(directory, "snapshot.json").also { out ->
                SQLiteDatabase.openDatabase(snapshot.path, null, SQLiteDatabase.OPEN_READONLY).use {
                    DbBackup.writeJson(it, it.version, out, includeCycle)
                }
            }
        }
        val bytes = file.length()
        val sink = context.contentResolver.openOutputStream(destination, "wt") ?: throw IOException("Brak dostępu do pliku")
        sink.use { output -> file.inputStream().use { check(it.copyTo(output) == bytes) } }
        return DatabaseExportResult(count, bytes)
    } finally {
        directory.deleteRecursively()
    }
}
