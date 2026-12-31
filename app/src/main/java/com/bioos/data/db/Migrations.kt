package com.bioos.data.db

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migracje Room. Zasada: każda zmiana schematu = nowa migracja + test (patrz Migration7To8Test).
 * Brak destructive fallback — brak ścieżki migracji = świadomy błąd, a nie utrata danych.
 */
object Migrations {

    private fun SupportSQLiteDatabase.tableExists(table: String): Boolean =
        query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = ?", arrayOf(table)).use { it.moveToFirst() }

    private fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean =
        query("PRAGMA table_info(`$table`)").use { c ->
            val nameIdx = c.getColumnIndex("name")
            while (c.moveToNext()) if (c.getString(nameIdx) == column) return true
            false
        }

    private fun SupportSQLiteDatabase.addColumnIfMissing(table: String, column: String, definition: String) {
        if (tableExists(table) && !hasColumn(table, column)) {
            execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
        }
    }

    /**
     * Stara ścieżka 3..6 → 7 (odziedziczona). Dawniej połykała błędy przez runCatching;
     * teraz każdy krok jest idempotentny (dodaje kolumnę tylko jeśli jej brakuje), a błędy nie są ukrywane.
     * Starszych schematów (<3) nie obsługujemy.
     */
    private fun upgradeLegacyTo7(db: SupportSQLiteDatabase) {
        db.addColumnIfMissing("nutrition_logs", "zincMg", "REAL NOT NULL DEFAULT 0.0")
        db.addColumnIfMissing("nutrition_logs", "seleniumMcg", "INTEGER NOT NULL DEFAULT 0")
        db.addColumnIfMissing("nutrition_logs", "vitaminDIu", "INTEGER NOT NULL DEFAULT 0")
        db.addColumnIfMissing("nutrition_logs", "omega3Mg", "INTEGER NOT NULL DEFAULT 0")
        db.addColumnIfMissing("nutrition_logs", "needsAiSync", "INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `saved_dishes` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`dishName` TEXT NOT NULL, " +
                "`ingredientsSummary` TEXT NOT NULL, " +
                "`totalWeightGrams` INTEGER NOT NULL, " +
                "`totalCalories` INTEGER NOT NULL, " +
                "`totalProteinG` INTEGER NOT NULL, " +
                "`totalFatG` INTEGER NOT NULL, " +
                "`totalCarbsG` INTEGER NOT NULL, " +
                "`totalFiberG` INTEGER NOT NULL, " +
                "`totalPotassiumMg` INTEGER NOT NULL, " +
                "`totalMagnesiumMg` INTEGER NOT NULL, " +
                "`totalZincMg` REAL NOT NULL, " +
                "`totalSeleniumMcg` INTEGER NOT NULL)"
        )
    }

    private val MIG_3_7 = object : Migration(3, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeLegacyTo7(db) }
    private val MIG_4_7 = object : Migration(4, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeLegacyTo7(db) }
    private val MIG_5_7 = object : Migration(5, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeLegacyTo7(db) }
    private val MIG_6_7 = object : Migration(6, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeLegacyTo7(db) }

    val MIG_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V7_TO_V8.forEach { db.execSQL(it) }
        }
    }

    val MIG_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V8_TO_V9.forEach { db.execSQL(it) }
        }
    }

    val MIG_9_10 = object : Migration(9, 10) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V9_TO_V10.forEach { db.execSQL(it) }
        }
    }

    val MIG_10_11 = object : Migration(10, 11) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V10_TO_V11.forEach { db.execSQL(it) }
        }
    }

    val MIG_11_12 = object : Migration(11, 12) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.v11ToV12().forEach { db.execSQL(it) }
        }
    }

    val MIG_12_13 = object : Migration(12, 13) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V12_TO_V13.forEach { db.execSQL(it) }
        }
    }

    val MIG_13_14 = object : Migration(13, 14) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V13_TO_V14.forEach { db.execSQL(it) }
        }
    }

    val MIG_14_15 = object : Migration(14, 15) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V14_TO_V15.forEach { db.execSQL(it) }
        }
    }

    val MIG_15_16 = object : Migration(15, 16) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V15_TO_V16.forEach { db.execSQL(it) }
        }
    }

    val MIG_16_17 = object : Migration(16, 17) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V16_TO_V17.forEach { db.execSQL(it) }
        }
    }

    val MIG_17_18 = object : Migration(17, 18) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V17_TO_V18.forEach { db.execSQL(it) }
        }
    }

    val MIG_18_19 = object : Migration(18, 19) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V18_TO_V19.forEach { db.execSQL(it) }
        }
    }

    val MIG_19_20 = object : Migration(19, 20) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V19_TO_V20.forEach { db.execSQL(it) }
        }
    }

    val MIG_20_21 = object : Migration(20, 21) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V20_TO_V21.forEach { db.execSQL(it) }
        }
    }

    val MIG_21_22 = object : Migration(21, 22) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V21_TO_V22.forEach { db.execSQL(it) }
        }
    }

    val MIG_22_23 = object : Migration(22, 23) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V22_TO_V23.forEach { db.execSQL(it) }
        }
    }

    val MIG_23_24 = object : Migration(23, 24) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V23_TO_V24.forEach { db.execSQL(it) }
        }
    }

    val MIG_24_25 = object : Migration(24, 25) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V24_TO_V25.forEach { db.execSQL(it) }
        }
    }

    val MIG_25_26 = object : Migration(25, 26) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V25_TO_V26.forEach { db.execSQL(it) }
        }
    }

    val MIG_26_27 = object : Migration(26, 27) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V26_TO_V27.forEach { db.execSQL(it) }
        }
    }

    val MIG_27_28 = object : Migration(27, 28) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V27_TO_V28.forEach { db.execSQL(it) }
        }
    }

    val MIG_28_29 = object : Migration(28, 29) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V28_TO_V29.forEach { db.execSQL(it) }
        }
    }

    val MIG_29_30 = object : Migration(29, 30) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V29_TO_V30.forEach { db.execSQL(it) }
        }
    }

    val MIG_30_31 = object : Migration(30, 31) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V30_TO_V31.forEach { db.execSQL(it) }
        }
    }

    val MIG_31_32 = object : Migration(31, 32) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V31_TO_V32.forEach { db.execSQL(it) }
        }
    }

    val MIG_32_33 = object : Migration(32, 33) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V32_TO_V33.forEach { db.execSQL(it) }
        }
    }

    val MIG_33_34 = object : Migration(33, 34) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V33_TO_V34.forEach { db.execSQL(it) }
        }
    }

    val MIG_34_35 = object : Migration(34, 35) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V34_TO_V35.forEach { db.execSQL(it) }
        }
    }

    val MIG_35_36 = object : Migration(35, 36) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V35_TO_V36.forEach { db.execSQL(it) }
        }
    }

    val MIG_36_37 = object : Migration(36, 37) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V36_TO_V37.forEach { db.execSQL(it) }
        }
    }

    // Starsze wersje (3..6) migrują do 7, a dalej łańcuchem 7→8→…→29 (Room składa ścieżkę sam).
    val MIG_37_38 = object : Migration(37, 38) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V37_TO_V38.forEach { db.execSQL(it) }
        }
    }

    val MIG_38_39 = object : Migration(38, 39) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V38_TO_V39.forEach { db.execSQL(it) }
            val columns = db.query("PRAGMA table_info(saved_dishes)").use { cursor ->
                buildSet { while (cursor.moveToNext()) add(cursor.getString(1)) }
            }
            for (name in MigrationSql.exactDishColumns - columns) {
                db.execSQL("ALTER TABLE saved_dishes ADD COLUMN $name REAL")
            }
        }
    }

    val MIG_39_40 = object : Migration(39, 40) {
        override fun migrate(db: SupportSQLiteDatabase) {
            MigrationSql.V39_TO_V40.forEach { db.execSQL(it) }
        }
    }

    val ALL: Array<Migration> = arrayOf(MIG_3_7, MIG_4_7, MIG_5_7, MIG_6_7, MIG_7_8, MIG_8_9, MIG_9_10, MIG_10_11, MIG_11_12, MIG_12_13, MIG_13_14, MIG_14_15, MIG_15_16, MIG_16_17, MIG_17_18, MIG_18_19, MIG_19_20, MIG_20_21, MIG_21_22, MIG_22_23, MIG_23_24, MIG_24_25, MIG_25_26, MIG_26_27, MIG_27_28, MIG_28_29, MIG_29_30, MIG_30_31, MIG_31_32, MIG_32_33, MIG_33_34, MIG_34_35, MIG_35_36, MIG_36_37, MIG_37_38, MIG_38_39, MIG_39_40)
}
