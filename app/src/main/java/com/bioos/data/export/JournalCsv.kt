package com.bioos.data.export

import android.database.Cursor
import com.bioos.data.db.BioDatabase
import java.io.Writer

internal enum class JournalCsv(val title: String, val fileName: String, private val query: String) {
    TRAINING("Treningi i serie", "trening_serie.csv", """
        SELECT w.id AS trening_id, w.type AS typ, w.startedAtMs AS start_unix_ms,
               w.endedAtMs AS koniec_unix_ms, w.totalDistanceMeters AS dystans_m,
               s.id AS seria_id, s.exerciseId AS cwiczenie_id, s.exerciseName AS nazwa_w_serii,
               s.weightKg AS ciezar_kg, s.reps AS powtorzenia, s.rir AS rir,
               s.restSecondsBeforeSet AS przerwa_s, s.peakBpm AS tetno_szczytowe,
               s.timestampMs AS seria_unix_ms
        FROM workout_sessions w LEFT JOIN strength_sets s ON s.sessionId = w.id
        ORDER BY w.startedAtMs, w.id, s.timestampMs, s.id
    """),
    BODY("Waga i obwody", "pomiary_ciala.csv", """
        SELECT d.dayKey AS dzien, w.weightKg AS waga_kg,
               b.waistA AS talia_1_cm, b.waistB AS talia_2_cm, b.chestA AS klatka_1_cm, b.chestB AS klatka_2_cm,
               b.bicepsA AS biceps_1_cm, b.bicepsB AS biceps_2_cm, b.thighA AS udo_1_cm, b.thighB AS udo_2_cm,
               b.forearmA AS przedramie_1_cm, b.forearmB AS przedramie_2_cm, b.calfA AS lydka_1_cm, b.calfB AS lydka_2_cm,
               b.hipsA AS biodra_1_cm, b.hipsB AS biodra_2_cm, b.neckA AS kark_1_cm, b.neckB AS kark_2_cm,
               b.shouldersA AS barki_1_cm, b.shouldersB AS barki_2_cm
        FROM (SELECT dayKey FROM weight_log UNION SELECT dayKey FROM body_measurements) d
        LEFT JOIN weight_log w ON w.dayKey = d.dayKey LEFT JOIN body_measurements b ON b.dayKey = d.dayKey
        ORDER BY d.dayKey
    """),
    MEALS("Dziennik posiłków i makro", "dieta_dziennik.csv", """
        SELECT dayKey AS dzien, timestampMs AS czas_unix_ms, mealType AS posilek, mealDescription AS opis,
               calories AS kcal, proteinG AS bialko_g, fatG AS tluszcz_g, carbsG AS weglowodany_g
        FROM nutrition_logs ORDER BY dayKey, timestampMs, id
    """);

    fun datedFileName(date: java.time.LocalDate = java.time.LocalDate.now()): String =
        "bioos_${fileName.removeSuffix(".csv")}_${date.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE)}.csv"

    fun write(db: BioDatabase, writer: Writer): Int {
        db.openHelper.readableDatabase.query(query).use { cursor ->
            writer.appendLine(cursor.columnNames.joinToString(","))
            val columns = 0 until cursor.columnCount
            var rows = 0
            while (cursor.moveToNext()) {
                for (i in columns) {
                    if (i > 0) writer.append(',')
                    when (cursor.getType(i)) {
                        Cursor.FIELD_TYPE_NULL -> Unit
                        Cursor.FIELD_TYPE_STRING -> writer.append(csvText(cursor.getString(i)))
                        else -> writer.append(cursor.getString(i))
                    }
                }
                writer.appendLine()
                rows++
            }
            return rows
        }
    }
}

private fun csvText(text: String): String {
    // Spreadsheet programs can evaluate formula-like text even inside a quoted CSV cell.
    val protect = text.trimStart().firstOrNull() in listOf('=', '+', '-', '@') || text.firstOrNull() in listOf('\t', '\r', '\n')
    val cell = (if (protect) "'" else "") + text.replace("\"", "\"\"")
    return "\"" + cell + "\""
}
