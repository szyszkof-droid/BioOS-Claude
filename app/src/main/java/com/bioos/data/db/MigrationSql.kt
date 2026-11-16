package com.bioos.data.db

/**
 * SQL migracji w czystym Kotlinie (bez Androida), żeby dało się je przetestować na JVM
 * (sqlite-jdbc) na schemacie z `app/schemas/.../7.json` i `8.json`.
 */
object MigrationSql {

    /**
     * 7 → 8:
     *  - usunięcie sesji SLEEP wraz z danymi zależnymi (moduł SleepLab został usunięty),
     *  - przebudowa `telemetry_points` bez kolumn audioDbfs / audioEventType / cameraMotionPercent
     *    (SQLite na Androidzie 10 nie ma DROP COLUMN).
     * Definicja tabeli musi być identyczna z tą, którą Room zapisuje w schemacie 8.json.
     */
    val V7_TO_V8: List<String> = listOf(
        "DELETE FROM telemetry_points WHERE sessionId IN (SELECT id FROM workout_sessions WHERE type = 'SLEEP')",
        "DELETE FROM strength_sets WHERE sessionId IN (SELECT id FROM workout_sessions WHERE type = 'SLEEP')",
        "DELETE FROM workout_sessions WHERE type = 'SLEEP'",
        "CREATE TABLE IF NOT EXISTS `telemetry_points_new` (" +
            "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
            "`sessionId` INTEGER NOT NULL, " +
            "`timestampMs` INTEGER NOT NULL, " +
            "`bpm` INTEGER, " +
            "`rmssdMs` REAL, " +
            "`hrStatus` TEXT NOT NULL, " +
            "`latitude` REAL, " +
            "`longitude` REAL, " +
            "`speedMps` REAL, " +
            "FOREIGN KEY(`sessionId`) REFERENCES `workout_sessions`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )",
        "INSERT INTO telemetry_points_new (id, sessionId, timestampMs, bpm, rmssdMs, hrStatus, latitude, longitude, speedMps) " +
            "SELECT id, sessionId, timestampMs, bpm, rmssdMs, hrStatus, latitude, longitude, speedMps FROM telemetry_points",
        "DROP TABLE telemetry_points",
        "ALTER TABLE telemetry_points_new RENAME TO telemetry_points",
        "CREATE INDEX IF NOT EXISTS `index_telemetry_points_sessionId` ON `telemetry_points` (`sessionId`)",
        "CREATE INDEX IF NOT EXISTS `index_telemetry_points_timestampMs` ON `telemetry_points` (`timestampMs`)"
    )
}
