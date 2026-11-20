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

    @Query("SELECT * FROM nutrition_logs WHERE id = :id")
    suspend fun getNutritionLog(id: Long): NutritionLogEntity?

    @Query("DELETE FROM nutrition_logs WHERE id = :id")
    suspend fun deleteNutritionLog(id: Long)

    @Query("SELECT * FROM nutrition_logs WHERE dayKey = :dayKey ORDER BY timestampMs DESC")
    fun observeNutritionForDay(dayKey: String): Flow<List<NutritionLogEntity>>

    @Query("SELECT * FROM nutrition_logs WHERE dayKey >= :fromDayKey AND dayKey <= :toDayKey ORDER BY timestampMs ASC")
    suspend fun getNutritionBetween(fromDayKey: String, toDayKey: String): List<NutritionLogEntity>

    @Query("SELECT * FROM nutrition_logs WHERE dayKey = :dayKey ORDER BY timestampMs ASC")
    suspend fun getNutritionForDay(dayKey: String): List<NutritionLogEntity>

    @Query("SELECT * FROM nutrition_logs ORDER BY dayKey DESC, timestampMs DESC LIMIT 300")
    fun observeAllNutritionLogs(): Flow<List<NutritionLogEntity>>

    @Query("SELECT * FROM nutrition_logs WHERE needsAiSync = 1 ORDER BY timestampMs ASC")
    suspend fun getPendingAiSyncMeals(): List<NutritionLogEntity>

    // Moje Dania / Garnki (zapisane potrawy z waga calosci do wyliczania porcji w gramach)
    @Insert
    suspend fun insertSavedDish(dish: SavedDishEntity): Long

    @Update
    suspend fun updateSavedDish(dish: SavedDishEntity)

    @Query("DELETE FROM saved_dishes WHERE id = :id")
    suspend fun deleteSavedDish(id: Long)

    @Query("SELECT * FROM saved_dishes WHERE id = :id")
    suspend fun getSavedDish(id: Long): SavedDishEntity?

    @Query("UPDATE saved_dishes SET lastOpenedAtMs = :ms WHERE id = :id")
    suspend fun markSavedDishOpened(id: Long, ms: Long)

    @Query("UPDATE saved_dishes SET lastUsedAtMs = :ms WHERE id = :id")
    suspend fun markSavedDishUsed(id: Long, ms: Long)

    @Query("SELECT * FROM saved_dishes ORDER BY id DESC")
    fun observeSavedDishes(): Flow<List<SavedDishEntity>>

    @Query("SELECT * FROM saved_dishes ORDER BY id DESC")
    suspend fun getAllSavedDishes(): List<SavedDishEntity>

    // Przepisy (v32) — osobna tabela od dań
    @Insert
    suspend fun insertRecipe(r: RecipeEntity): Long

    @Update
    suspend fun updateRecipe(r: RecipeEntity)

    @Query("DELETE FROM recipes WHERE id = :id")
    suspend fun deleteRecipe(id: Long)

    @Query("SELECT * FROM recipes WHERE id = :id")
    suspend fun getRecipe(id: Long): RecipeEntity?

    @Query("SELECT * FROM recipes ORDER BY updatedAtMs DESC, id DESC")
    fun observeRecipes(): Flow<List<RecipeEntity>>

    @Query("SELECT * FROM recipes ORDER BY id")
    suspend fun getAllRecipes(): List<RecipeEntity>

    @Query("UPDATE recipes SET lastOpenedAtMs = :ms WHERE id = :id")
    suspend fun markRecipeOpened(id: Long, ms: Long)

    @Query("UPDATE recipes SET lastUsedAtMs = :ms WHERE id = :id")
    suspend fun markRecipeUsed(id: Long, ms: Long)

    // Pomiary obwodów (jedno źródło: body_measurements; `body_metrics` to archiwum po migracji, bez zapisów i odczytów)
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMeasurement(entry: BodyMeasurementRowEntity): Long

    @Query("SELECT * FROM body_measurements ORDER BY dayKey ASC")
    suspend fun getMeasurements(): List<BodyMeasurementRowEntity>

    @Insert
    suspend fun insertBodyPhoto(photo: BodyPhotoEntity): Long

    @Query("SELECT * FROM body_photos ORDER BY dayKey ASC, id ASC")
    suspend fun getBodyPhotos(): List<BodyPhotoEntity>

    @Query("DELETE FROM body_photos WHERE id = :id")
    suspend fun deleteBodyPhoto(id: Long)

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

    // Tygodniowa korekta: raporty, dodatkowe serie, białko dzienne
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCheckInReport(report: CheckInReportEntity): Long

    @Query("SELECT * FROM checkin_report WHERE weekKey = :weekKey")
    suspend fun getCheckInReport(weekKey: String): CheckInReportEntity?

    @Query("SELECT * FROM checkin_report ORDER BY weekKey DESC LIMIT :limit")
    suspend fun getCheckInReports(limit: Int): List<CheckInReportEntity>

    @Query("UPDATE checkin_report SET decisionsJson = :decisionsJson WHERE id = :id")
    suspend fun updateCheckInDecisions(id: Long, decisionsJson: String)

    @Query("SELECT * FROM volume_adjustment")
    suspend fun getVolumeAdjustments(): List<VolumeAdjustmentEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertVolumeAdjustment(adjustment: VolumeAdjustmentEntity)

    @Query("DELETE FROM volume_adjustment WHERE groupName = :groupName")
    suspend fun deleteVolumeAdjustment(groupName: String)

    @Query("SELECT dayKey, SUM(proteinG) AS proteinG FROM nutrition_logs WHERE dayKey >= :fromDayKey GROUP BY dayKey")
    suspend fun getDailyProteinSince(fromDayKey: String): List<DayProteinRow>

    // Poranne HRV, sen i gotowość
    @Insert
    suspend fun insertHrvSession(session: HrvSessionEntity): Long

    @Query("SELECT * FROM hrv_session WHERE id = :id")
    suspend fun getHrvSession(id: Long): HrvSessionEntity?

    @Query("SELECT * FROM hrv_session ORDER BY startedAtMs DESC LIMIT :limit")
    suspend fun getHrvSessions(limit: Int): List<HrvSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMorningReadiness(row: MorningReadinessEntity)

    @Query("SELECT * FROM morning_readiness WHERE dayKey = :dayKey")
    suspend fun getMorningReadiness(dayKey: String): MorningReadinessEntity?

    @Query("SELECT * FROM morning_readiness WHERE dayKey >= :fromDayKey ORDER BY dayKey ASC")
    suspend fun getMorningReadinessSince(fromDayKey: String): List<MorningReadinessEntity>

    @Query("SELECT * FROM training_block WHERE id = 1")
    suspend fun getTrainingBlock(): TrainingBlockEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrainingBlock(block: TrainingBlockEntity)

    // ---------- baza produktów (V2-1) ----------
    // ---- cykl (v22) ----
    @Query("SELECT * FROM cycle_period ORDER BY startDayKey ASC")
    fun observeCyclePeriods(): Flow<List<CyclePeriodEntity>>

    @Query("SELECT * FROM cycle_period ORDER BY startDayKey ASC")
    suspend fun getCyclePeriods(): List<CyclePeriodEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCyclePeriod(e: CyclePeriodEntity)

    @Query("UPDATE cycle_period SET endDayKey = :endDayKey WHERE startDayKey = :startDayKey")
    suspend fun setCyclePeriodEnd(startDayKey: String, endDayKey: String?)

    @Query("DELETE FROM cycle_period WHERE startDayKey = :startDayKey")
    suspend fun deleteCyclePeriod(startDayKey: String)

    @Query("DELETE FROM cycle_period")
    suspend fun deleteAllCyclePeriods()

    // ---------- pełny USDA SR Legacy (v33, tabela referencyjna) ----------
    @Query("SELECT COUNT(*) FROM usda_food")
    suspend fun usdaFoodCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertUsdaFoods(rows: List<UsdaFoodEntity>)

    @Query("SELECT * FROM usda_food WHERE hidden = 0 OR :includeHidden = 1 ORDER BY fdcId")
    suspend fun usdaFoods(includeHidden: Boolean): List<UsdaFoodEntity>

    @Query("DELETE FROM usda_food")
    suspend fun clearUsdaFoods()

    @Query("SELECT * FROM products ORDER BY name COLLATE NOCASE ASC")
    fun observeProducts(): Flow<List<ProductEntity>>

    /** Najnowsze nazwy produktów własnych (podpowiedź słownikowa dla rozpoznawania mowy; tylko nazwy, bez wartości). */
    @Query("SELECT name FROM products WHERE portionBased = 0 ORDER BY id DESC LIMIT 200")
    suspend fun recentProductNames(): List<String>

    /** Marki własnych produktów (najnowsze pierwsze) — podpowiedź słownikowa i cele dopasowania fonetycznego przy głosie. */
    @Query("SELECT DISTINCT brand FROM products WHERE brand IS NOT NULL AND brand != '' ORDER BY id DESC LIMIT 300")
    suspend fun productBrands(): List<String>

    @Query("SELECT * FROM products WHERE barcode = :barcode LIMIT 1")
    suspend fun getProductByBarcode(barcode: String): ProductEntity?

    @Query("SELECT * FROM products WHERE id = :id")
    suspend fun getProduct(id: Long): ProductEntity?

    @Query("SELECT * FROM products WHERE name = :name AND source = :source LIMIT 1")
    suspend fun getProductByNameSource(name: String, source: String): ProductEntity?

    @Insert
    suspend fun insertProduct(product: ProductEntity): Long

    @Update
    suspend fun updateProduct(product: ProductEntity)

    @Query("DELETE FROM products WHERE id = :id")
    suspend fun deleteProduct(id: Long)

    // ---------- mikroelementy produktów (v25) ----------
    @Query("SELECT * FROM product_micro")
    fun observeProductMicro(): Flow<List<ProductMicroEntity>>

    @Query("SELECT * FROM product_micro WHERE productId = :productId")
    suspend fun getProductMicro(productId: Long): List<ProductMicroEntity>

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun upsertProductMicro(rows: List<ProductMicroEntity>)

    @Query("DELETE FROM product_micro WHERE productId = :productId AND nutrient = :nutrient")
    suspend fun deleteProductMicro(productId: Long, nutrient: String)

    @Query("SELECT * FROM micro_fill_log WHERE productKey = :key")
    suspend fun getMicroLog(key: String): MicroFillLogEntity?

    @Insert(onConflict = androidx.room.OnConflictStrategy.REPLACE)
    suspend fun putMicroLog(row: MicroFillLogEntity)

    @Query("SELECT COUNT(*) FROM micro_fill_log WHERE aiAsked = 1 AND attemptedAtMs >= :sinceMs")
    suspend fun countMicroAiSince(sinceMs: Long): Int

    // ---------- Kuchnia Live (V2-3) ----------
    @Insert
    suspend fun insertKitchenConversation(c: KitchenConversationEntity): Long

    @Update
    suspend fun updateKitchenConversation(c: KitchenConversationEntity)

    @Query("SELECT * FROM kitchen_conversation WHERE id = :id")
    suspend fun getKitchenConversation(id: Long): KitchenConversationEntity?

    @Query("SELECT * FROM kitchen_conversation ORDER BY updatedAtMs DESC")
    fun observeKitchenConversations(): Flow<List<KitchenConversationEntity>>

    @Query("DELETE FROM kitchen_conversation WHERE id = :id")
    suspend fun deleteKitchenConversation(id: Long)

    @Insert
    suspend fun insertKitchenMessage(m: KitchenMessageEntity): Long

    @Query("SELECT * FROM kitchen_message WHERE conversationId = :conversationId ORDER BY id ASC")
    suspend fun getKitchenMessages(conversationId: Long): List<KitchenMessageEntity>

    @Query("SELECT * FROM kitchen_message WHERE conversationId = :conversationId ORDER BY id ASC")
    fun observeKitchenMessages(conversationId: Long): Flow<List<KitchenMessageEntity>>

    @Query("DELETE FROM kitchen_message WHERE conversationId = :conversationId")
    suspend fun deleteKitchenMessages(conversationId: Long)

    @Query("SELECT * FROM kitchen_summary WHERE conversationId = :conversationId")
    suspend fun getKitchenSummary(conversationId: Long): KitchenSummaryEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKitchenSummary(s: KitchenSummaryEntity)

    @Query("DELETE FROM kitchen_summary WHERE conversationId = :conversationId")
    suspend fun deleteKitchenSummary(conversationId: Long)

    @Query("SELECT * FROM kitchen_draft WHERE conversationId = :conversationId")
    suspend fun getKitchenDraft(conversationId: Long): KitchenDraftEntity?

    @Query("SELECT * FROM kitchen_draft WHERE conversationId = :conversationId")
    fun observeKitchenDraft(conversationId: Long): Flow<KitchenDraftEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKitchenDraft(d: KitchenDraftEntity)

    @Query("DELETE FROM kitchen_draft WHERE conversationId = :conversationId")
    suspend fun deleteKitchenDraft(conversationId: Long)
}
