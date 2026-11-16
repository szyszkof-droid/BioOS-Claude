package com.bioos.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BioDao {

    @Insert
    suspend fun insertSession(session: WorkoutSessionEntity): Long

    @Query("UPDATE workout_sessions SET endedAtMs = :endedAtMs, totalDistanceMeters = :distanceMeters WHERE id = :sessionId")
    suspend fun finishSession(sessionId: Long, endedAtMs: Long, distanceMeters: Double = 0.0)

    @Query("SELECT * FROM workout_sessions WHERE type = :type ORDER BY startedAtMs DESC LIMIT :limit")
    fun observeSessionsByType(type: SessionType, limit: Int = 30): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sessions WHERE type = :type AND endedAtMs IS NULL ORDER BY startedAtMs DESC LIMIT 1")
    suspend fun getActiveSession(type: SessionType): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions ORDER BY startedAtMs DESC LIMIT :limit")
    suspend fun getRecentSessions(limit: Int = 10): List<WorkoutSessionEntity>

    @Insert
    suspend fun insertStrengthSet(set: StrengthSetEntity): Long

    @Query("SELECT * FROM strength_sets WHERE sessionId = :sessionId ORDER BY timestampMs DESC")
    fun observeSetsForSession(sessionId: Long): Flow<List<StrengthSetEntity>>

    @Query("SELECT * FROM strength_sets WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    suspend fun getSetsForSession(sessionId: Long): List<StrengthSetEntity>

    @Query("SELECT * FROM strength_sets WHERE LOWER(exerciseName) = LOWER(:exerciseName) ORDER BY timestampMs DESC LIMIT 1")
    suspend fun getLastSetForExercise(exerciseName: String): StrengthSetEntity?

    @Query("SELECT * FROM strength_sets WHERE LOWER(exerciseName) = LOWER(:exerciseName) ORDER BY timestampMs DESC LIMIT 6")
    suspend fun getRecentSetsForExercise(exerciseName: String): List<StrengthSetEntity>

    @Query("SELECT DISTINCT exerciseName FROM strength_sets ORDER BY timestampMs DESC LIMIT 50")
    fun observeCustomExerciseNames(): Flow<List<String>>

    /** Historia ćwiczenia z katalogu (po stałym ID), najnowsze pierwsze. */
    @Query("SELECT * FROM strength_sets WHERE exerciseId = :exerciseId ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentSetsForExerciseId(exerciseId: String, limit: Int = 80): List<StrengthSetEntity>

    /** Historia ćwiczenia własnego (bez ID) po nazwie. */
    @Query("SELECT * FROM strength_sets WHERE exerciseId IS NULL AND LOWER(exerciseName) = LOWER(:name) ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentSetsForCustomName(name: String, limit: Int = 80): List<StrengthSetEntity>

    /** Wszystkie serie od podanej chwili (do wykrywania objawów przemęczenia i objętości tygodnia). */
    @Query("SELECT * FROM strength_sets WHERE timestampMs >= :sinceMs ORDER BY timestampMs ASC")
    suspend fun getSetsSince(sinceMs: Long): List<StrengthSetEntity>

    @Insert
    suspend fun insertTelemetryPoint(point: TelemetryPointEntity): Long

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    fun observeTelemetryForSession(sessionId: Long): Flow<List<TelemetryPointEntity>>

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY timestampMs DESC LIMIT 400")
    suspend fun getTelemetryForSession(sessionId: Long): List<TelemetryPointEntity>

    @Insert
    suspend fun insertNutritionLog(log: NutritionLogEntity): Long

    @Update
    suspend fun updateNutritionLog(log: NutritionLogEntity)

    @Query("DELETE FROM nutrition_logs WHERE id = :id")
    suspend fun deleteNutritionLog(id: Long)

    @Query("SELECT * FROM nutrition_logs WHERE dayKey = :dayKey ORDER BY timestampMs DESC")
    fun observeNutritionForDay(dayKey: String): Flow<List<NutritionLogEntity>>

    @Query("SELECT * FROM nutrition_logs WHERE dayKey = :dayKey ORDER BY timestampMs ASC")
    suspend fun getNutritionForDay(dayKey: String): List<NutritionLogEntity>

    @Query("SELECT * FROM nutrition_logs ORDER BY dayKey DESC, timestampMs DESC LIMIT 300")
    fun observeAllNutritionLogs(): Flow<List<NutritionLogEntity>>

    @Query("SELECT * FROM nutrition_logs WHERE needsAiSync = 1 ORDER BY timestampMs ASC")
    suspend fun getPendingAiSyncMeals(): List<NutritionLogEntity>

    // Moje Dania / Garnki (zapisane potrawy z waga calosci do wyliczania porcji w gramach)
    @Insert
    suspend fun insertSavedDish(dish: SavedDishEntity): Long

    @Query("DELETE FROM saved_dishes WHERE id = :id")
    suspend fun deleteSavedDish(id: Long)

    @Query("SELECT * FROM saved_dishes ORDER BY id DESC")
    fun observeSavedDishes(): Flow<List<SavedDishEntity>>

    @Query("SELECT * FROM saved_dishes ORDER BY id DESC")
    suspend fun getAllSavedDishes(): List<SavedDishEntity>

    @Insert
    suspend fun insertBodyMeasurement(entry: BodyMeasurementEntity): Long

    @Query("SELECT * FROM body_metrics ORDER BY timestampMs DESC LIMIT :limit")
    fun observeBodyMeasurements(limit: Int = 30): Flow<List<BodyMeasurementEntity>>

    @Query("SELECT * FROM body_metrics ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentBodyMeasurements(limit: Int = 14): List<BodyMeasurementEntity>

    // Profil użytkownika (jeden wiersz, id = 1) i wykluczenia żywieniowe
    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun getProfile(): UserProfileEntity?

    @Query("SELECT * FROM food_exclusions ORDER BY id ASC")
    suspend fun getFoodExclusions(): List<FoodExclusionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: UserProfileEntity)

    @Query("DELETE FROM food_exclusions")
    suspend fun clearFoodExclusions()

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFoodExclusions(items: List<FoodExclusionEntity>)

    @Query("UPDATE user_profile SET weightKg = :weightKg, updatedAtMs = :nowMs WHERE id = 1")
    suspend fun updateProfileWeight(weightKg: Float, nowMs: Long)

    // Seria wagi (jeden wpis na dzień)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertWeight(entry: WeightEntryEntity)

    @Query("SELECT * FROM weight_log ORDER BY dayKey ASC")
    suspend fun getWeights(): List<WeightEntryEntity>

    // Kalorie: suma na dzień (do adaptacyjnego TDEE)
    @Query("SELECT dayKey, SUM(calories) AS kcal FROM nutrition_logs WHERE dayKey >= :fromDayKey GROUP BY dayKey")
    suspend fun getDailyKcalSince(fromDayKey: String): List<DayKcalRow>

    // Stan adaptacyjnego celu kcal
    @Query("SELECT * FROM calorie_target_state WHERE id = 1")
    suspend fun getCalorieTargetState(): CalorieTargetStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCalorieTargetState(state: CalorieTargetStateEntity)

    // Plan siłowy (plan → dni → pozycje; kasowanie planu kaskadowo usuwa dni i pozycje)
    @Query("SELECT * FROM training_plan WHERE id = 1")
    suspend fun getTrainingPlan(): TrainingPlanEntity?

    @Query("SELECT * FROM plan_day WHERE planId = 1 ORDER BY dayIndex ASC")
    suspend fun getPlanDays(): List<PlanDayEntity>

    @Query("SELECT * FROM plan_item ORDER BY dayId ASC, position ASC")
    suspend fun getPlanItems(): List<PlanItemEntity>

    @Query("DELETE FROM training_plan")
    suspend fun deleteTrainingPlan()

    @Insert
    suspend fun insertTrainingPlan(plan: TrainingPlanEntity)

    @Insert
    suspend fun insertPlanDay(day: PlanDayEntity): Long

    @Insert
    suspend fun insertPlanItems(items: List<PlanItemEntity>)

    @Query("UPDATE plan_item SET exerciseId = :exerciseId WHERE position = :position AND dayId = (SELECT id FROM plan_day WHERE planId = 1 AND dayIndex = :dayIndex)")
    suspend fun updatePlanItemExercise(dayIndex: Int, position: Int, exerciseId: String)

    @Query("UPDATE training_plan SET nextDayIndex = :nextDayIndex WHERE id = 1")
    suspend fun updateNextPlanDay(nextDayIndex: Int)

    @Query("SELECT * FROM training_block WHERE id = 1")
    suspend fun getTrainingBlock(): TrainingBlockEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrainingBlock(block: TrainingBlockEntity)
}