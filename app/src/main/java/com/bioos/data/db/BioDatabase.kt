package com.bioos.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class BioTypeConverters {
    @TypeConverter
    fun fromSessionType(value: SessionType): String = value.name

    @TypeConverter
    fun toSessionType(value: String): SessionType = SessionType.valueOf(value)
}

@Database(
    entities = [
        WorkoutSessionEntity::class,
        StrengthSetEntity::class,
        TelemetryPointEntity::class,
        NutritionLogEntity::class,
        SavedDishEntity::class,
        BodyMeasurementEntity::class
    ],
    version = 7,
    exportSchema = false
)
@TypeConverters(BioTypeConverters::class)
abstract class BioDatabase : RoomDatabase() {
    abstract fun bioDao(): BioDao

    companion object {
        @Volatile
        private var INSTANCE: BioDatabase? = null

        private fun upgradeAllColumnsAndTables(db: SupportSQLiteDatabase) {
            runCatching { db.execSQL("ALTER TABLE nutrition_logs ADD COLUMN zincMg REAL NOT NULL DEFAULT 0.0") }
            runCatching { db.execSQL("ALTER TABLE nutrition_logs ADD COLUMN seleniumMcg INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE nutrition_logs ADD COLUMN vitaminDIu INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE nutrition_logs ADD COLUMN omega3Mg INTEGER NOT NULL DEFAULT 0") }
            runCatching { db.execSQL("ALTER TABLE nutrition_logs ADD COLUMN needsAiSync INTEGER NOT NULL DEFAULT 0") }
            runCatching {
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
        }

        private val MIG_3_7 = object : Migration(3, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeAllColumnsAndTables(db) }
        private val MIG_4_7 = object : Migration(4, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeAllColumnsAndTables(db) }
        private val MIG_5_7 = object : Migration(5, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeAllColumnsAndTables(db) }
        private val MIG_6_7 = object : Migration(6, 7) { override fun migrate(db: SupportSQLiteDatabase) = upgradeAllColumnsAndTables(db) }

        fun getInstance(context: Context): BioDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BioDatabase::class.java,
                    "biogem_pro.db"
                )
                    .addMigrations(MIG_3_7, MIG_4_7, MIG_5_7, MIG_6_7)
                    .fallbackToDestructiveMigration()
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}