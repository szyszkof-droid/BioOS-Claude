package com.bioos.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters

const val BIO_DB_NAME = "biogem_pro.db"
const val BIO_DB_VERSION = 40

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
        StrengthPreference::class,
        TelemetryPointEntity::class,
        NutritionLogEntity::class,
        SavedDishEntity::class,
        BodyMeasurementEntity::class,
        UserProfileEntity::class,
        FoodExclusionEntity::class,
        WeightEntryEntity::class,
        CyclePeriodEntity::class,
        CalorieTargetStateEntity::class,
        TrainingPlanEntity::class,
        PlanDayEntity::class,
        PlanItemEntity::class,
        TrainingBlockEntity::class,
        BodyMeasurementRowEntity::class,
        BodyPhotoEntity::class,
        CheckInReportEntity::class,
        VolumeAdjustmentEntity::class,
        HrvSessionEntity::class,
        MorningReadinessEntity::class,
        ProductEntity::class,
        KitchenConversationEntity::class,
        KitchenMessageEntity::class,
        KitchenSummaryEntity::class,
        KitchenDraftEntity::class,
        ProductMicroEntity::class,
        MicroFillLogEntity::class,
        RecipeEntity::class,
        UsdaFoodEntity::class,
        DailyGoalSnapshotEntity::class,
        StepDayEntity::class,
        GoalResultEntity::class,
        DayStatusEntity::class,
        IncompleteIntakeEntity::class,
        PhotoReceiptEntity::class,
        PendingTrainerReset::class,
        CorrectionEventEntity::class,
        CorrectionCounterEntity::class
    ],
    version = BIO_DB_VERSION,
    exportSchema = true
)
@TypeConverters(BioTypeConverters::class)
abstract class BioDatabase : RoomDatabase() {
    abstract fun bioDao(): BioDao

    companion object {
        @Volatile
        private var INSTANCE: BioDatabase? = null

        // Emulatory mogą utworzyć kolejny proces aplikacji w tym samym środowisku JVM.
        internal fun detach(owner: BioDatabase) = synchronized(this) {
            if (INSTANCE === owner) INSTANCE = null
        }

        fun getInstance(context: Context): BioDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    BioDatabase::class.java,
                    BIO_DB_NAME
                )
                    .addMigrations(*Migrations.ALL)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
