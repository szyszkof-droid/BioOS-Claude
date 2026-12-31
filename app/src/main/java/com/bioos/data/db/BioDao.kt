package com.bioos.data.db

import com.bioos.data.strength.StationSettings
import com.bioos.data.strength.readStoredPlan
import com.bioos.domain.strength.NameNorm
import com.bioos.data.strength.movementKey

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** Wynik zapytania zbiorczego (nie encja). */
data class SessionSetCount(val sessionId: Long, val sets: Int, val hrSets: Int, val volumeKg: Double = 0.0)

data class HistoryExerciseVolume(
    val sessionId: Long, val startedAtMs: Long, val endedAtMs: Long, val exerciseId: String?,
    val exerciseName: String?, val sets: Int, val volumeKg: Double, val peakBpm: Int?
)

@Dao
interface BioDao {

    @Query("SELECT * FROM strength_preferences WHERE movement = :movement")
    suspend fun strengthPreference(movement: String): StrengthPreference?

    @Query("SELECT * FROM strength_preferences")
    fun observeStrengthPreferences(): Flow<List<StrengthPreference>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun writeStrengthPreference(value: StrengthPreference)

    @Transaction
    suspend fun setStrengthPreference(movement: String, payload: String, expectedRevision: Long): Boolean {
        val stored = strengthPreference(movement)
        val current = stored?.revision ?: 0L
        if (current != expectedRevision) return false
        if (stored?.payload == payload) return true
        writeStrengthPreference(StrengthPreference(movement, payload, current + 1))
        return true
    }

    @Query("""SELECT * FROM strength_sets WHERE loadIdentity IS :station AND exerciseId = :exerciseId
        ORDER BY timestampMs DESC, id DESC LIMIT 80""")
    suspend fun catalogSetsOnStation(exerciseId: String, station: String?): List<StrengthSetEntity>

    @Query("SELECT DISTINCT exerciseName FROM strength_sets WHERE exerciseId IS NULL AND loadIdentity IS :station")
    suspend fun ownNamesOnStation(station: String?): List<String>

    @Query("""SELECT * FROM strength_sets WHERE exerciseId IS NULL AND loadIdentity IS :station
        AND exerciseName IN (:names) ORDER BY timestampMs DESC, id DESC LIMIT :limit""")
    suspend fun ownSetsOnStation(names: List<String>, station: String?, limit: Int): List<StrengthSetEntity>

    @Transaction
    suspend fun setsOnStation(exerciseId: String?, name: String, station: String?): List<StrengthSetEntity> =
        if (exerciseId != null) catalogSetsOnStation(exerciseId, station)
        else normalizedSets(name, station, 80)

    // SQLite NOCASE nie składa polskich liter. Wybierz starsze pisownie przed nałożeniem limitu.
    @Transaction
    suspend fun normalizedSets(name: String, station: String?, limit: Int): List<StrengthSetEntity> {
        require(limit >= 0)
        val key = NameNorm.of(name)
        val spellings = ownNamesOnStation(station).filter { NameNorm.of(it) == key }
        val order = compareByDescending<StrengthSetEntity> { it.timestampMs }.thenByDescending { it.id }
        // Zostaw miejsce na pozostałe parametry również na SQLite z limitem 999.
        var newest = emptyList<StrengthSetEntity>()
        for (batch in spellings.chunked(900)) {
            val page = ownSetsOnStation(batch, station, limit)
            newest = if (newest.isEmpty()) page else (newest + page).sortedWith(order).take(limit)
        }
        return newest
    }

    @Update
    suspend fun updateLoggedSet(row: StrengthSetEntity): Int

    @Transaction
    suspend fun reviseTechnique(expected: StrengthSetEntity, issue: Boolean): Boolean {
        if (strengthSetById(expected.id) != expected) return false
        return updateLoggedSet(expected.copy(techniqueIssue = issue)) == 1
    }

    /** Attach a sample once, to the set which started the interval (even after a screen change). */
    @Transaction
    suspend fun recordRecovery(expected: StrengthSetEntity, sampledAt: Long, bpm: Int): Boolean {
        val first = expected.startBpm ?: return false
        if (first !in 1..300 || bpm !in 1..300 || sampledAt - expected.timestampMs !in 58_000L..65_999L) return false
        if (getActiveSession(SessionType.STRENGTH)?.id != expected.sessionId) return false
        if (expected.hrr60DropBpm != null || expected.hrrSampleAtMs != null ||
            latestStrengthSet(expected.sessionId) != expected) return false
        return updateLoggedSet(expected.copy(hrr60DropBpm = (first - bpm).coerceAtLeast(0), hrrSampleAtMs = sampledAt)) == 1
    }


    @Insert
    suspend fun insertSession(session: WorkoutSessionEntity): Long

    @Query("UPDATE workout_sessions SET endedAtMs = :endedAtMs, totalDistanceMeters = :distanceMeters WHERE id = :sessionId")
    suspend fun finishSession(sessionId: Long, endedAtMs: Long, distanceMeters: Double = 0.0)

    @Query("SELECT * FROM workout_sessions WHERE type = :type ORDER BY startedAtMs DESC LIMIT :limit")
    fun observeSessionsByType(type: SessionType, limit: Int = 30): Flow<List<WorkoutSessionEntity>>

    @Query("SELECT * FROM workout_sessions WHERE id = :sessionId AND type = 'STRENGTH' AND endedAtMs IS NOT NULL")
    fun observeFinishedStrengthSession(sessionId: Long): Flow<WorkoutSessionEntity?>

    @Query("""
        SELECT w.id AS sessionId, w.startedAtMs, w.endedAtMs, s.exerciseId, s.exerciseName,
               COUNT(s.id) AS sets, COALESCE(SUM(s.weightKg * s.reps), 0.0) AS volumeKg, MAX(s.peakBpm) AS peakBpm
        FROM workout_sessions w LEFT JOIN strength_sets s ON s.sessionId = w.id
        WHERE w.type = 'STRENGTH' AND w.endedAtMs IS NOT NULL AND w.startedAtMs >= :start AND w.startedAtMs < :end
        GROUP BY w.id, s.exerciseId, s.exerciseName
        ORDER BY w.startedAtMs DESC, w.id DESC, MIN(s.timestampMs), s.exerciseName
    """)
    fun observeStrengthHistory(start: Long, end: Long): Flow<List<HistoryExerciseVolume>>

    @Query("UPDATE workout_sessions SET notes = :notes WHERE id = :sessionId AND type = 'STRENGTH' AND endedAtMs IS NOT NULL AND notes = :previous")
    suspend fun updateStrengthNotes(sessionId: Long, previous: String, notes: String): Int

    @Query("SELECT * FROM workout_sessions WHERE type = :type AND endedAtMs IS NULL ORDER BY startedAtMs DESC LIMIT 1")
    suspend fun getActiveSession(type: SessionType): WorkoutSessionEntity?

    @Query("SELECT * FROM workout_sessions WHERE endedAtMs IS NULL AND type IN ('STRENGTH', 'CARDIO_GPS') ORDER BY startedAtMs DESC, id DESC")
    fun observeOpenWorkouts(): Flow<List<WorkoutSessionEntity>>

    /** Usuwa ZAKOŃCZONĄ sesję cardio razem z jej śladem GPS (kaskada na `telemetry_points`); sesja trwająca i sesje innych typów nie są ruszane. Zwraca liczbę usuniętych sesji (0 albo 1). */
    @Query("DELETE FROM workout_sessions WHERE id = :sessionId AND type = 'CARDIO_GPS' AND endedAtMs IS NOT NULL")
    suspend fun deleteFinishedCardioSession(sessionId: Long): Int

    @Query("SELECT * FROM workout_sessions ORDER BY startedAtMs DESC LIMIT :limit")
    suspend fun getRecentSessions(limit: Int = 10): List<WorkoutSessionEntity>

    @Insert
    suspend fun insertStrengthSet(set: StrengthSetEntity): Long

    /** Liczba serii, serii z pomiarem tętna oraz łączny tonaż na sesję — do listy sesji w historii. */
    @Query("SELECT sessionId AS sessionId, COUNT(*) AS sets, SUM(CASE WHEN peakBpm IS NOT NULL THEN 1 ELSE 0 END) AS hrSets, COALESCE(SUM(weightKg * reps), 0.0) AS volumeKg FROM strength_sets GROUP BY sessionId")
    fun observeSetCounts(): Flow<List<SessionSetCount>>

    @Query("SELECT * FROM strength_sets WHERE id = :id")
    suspend fun strengthSetById(id: Long): StrengthSetEntity?

    @Query("SELECT * FROM workout_sessions WHERE id = :id")
    suspend fun workoutById(id: Long): WorkoutSessionEntity?

    @Query("SELECT * FROM strength_sets WHERE sessionId = :id ORDER BY timestampMs DESC, id DESC LIMIT 1")
    suspend fun latestStrengthSet(id: Long): StrengthSetEntity?

    @Transaction
    suspend fun appendStrengthSet(
        sessionId: Long?, entry: StrengthSetEntity, intent: com.bioos.data.strength.SetWriter.Intent? = null
    ): StrengthSetEntity {
        if (intent != null) {
            if (entry.movementKey != intent.key || entry.planRevision != intent.plan ||
                entry.loadIdentity != intent.context.equipment?.identity)
                throw com.bioos.data.strength.WorkoutChanged()
            // Stan odczytujemy wewnątrz transakcji, zanim ustawimy STOP lub utworzymy sesję.
            val expected = intent.expectedPlan
            if (expected != null) {
                if (intent.plan != expected.createdAtMs || readStoredPlan() != expected ||
                    expected.plan.exercises().none { it.exerciseId == entry.exerciseId })
                    throw com.bioos.data.strength.WorkoutChanged()
            } else if (intent.plan != null) {
                // Starszy klient może przekazać samą metrykę sesji bez lokalnej definicji planu.
                val currentPlan = getTrainingPlan()
                if (currentPlan != null && currentPlan.createdAtMs != intent.plan)
                    throw com.bioos.data.strength.WorkoutChanged()
            }
            val current = strengthPreference(intent.key)?.revision ?: 0L
            val key = com.bioos.data.strength.StationSettings.READINESS
            val status = strengthPreference(key)
            if (current != intent.context.revision || (status?.revision ?: 0L) != intent.context.safetyRevision ||
                com.bioos.data.strength.StationSettings.readiness(status) == com.bioos.domain.strength.ReturnState.STOP)
                throw com.bioos.data.strength.WorkoutChanged()
            if (intent.stop) writeStrengthPreference(StrengthPreference(key,
                com.bioos.domain.strength.ReturnState.STOP.name, intent.context.safetyRevision + 1))
        }
        val active = getActiveSession(SessionType.STRENGTH)
        if (active?.id != sessionId) throw com.bioos.data.strength.WorkoutChanged()
        val now = entry.timestampMs
        val previous = active?.let { latestStrengthSet(it.id) }
        if (intent?.previousSetId != null && intent.previousSetId != (previous?.id ?: 0L))
            throw com.bioos.data.strength.WorkoutChanged()
        val last = previous?.timestampMs
        // Po usunięciu wszystkich serii sprawdź wiek sesji. Pierwsza seria nie ma poprzedniej przerwy.
        val reference = last ?: active?.startedAtMs
        if (reference != null && !com.bioos.data.strength.SetWriter.continuous(reference, now)) {
            throw com.bioos.data.strength.WorkoutChanged()
        }
        val id = active?.id ?: insertSession(WorkoutSessionEntity(type = SessionType.STRENGTH, startedAtMs = now))
        val row = entry.copy(id = 0, sessionId = id, restSecondsBeforeSet = if (last == null) 0 else ((now - last) / 1000).toInt())
        return row.copy(id = insertStrengthSet(row))
    }

    @Transaction
    suspend fun reviseStrengthSet(expected: StrengthSetEntity, ended: Boolean, kg: Float, reps: Int, rir: Int): Boolean {
        val session = workoutById(expected.sessionId) ?: return false
        if (session.type != SessionType.STRENGTH || (session.endedAtMs != null) != ended) return false
        if (strengthSetById(expected.id) != expected) return false
        if (!kg.isFinite() || kg !in 0f..com.bioos.domain.strength.SetEntry.MAX_WEIGHT_KG) return false
        if (kg != expected.weightKg && expected.loadIdentity != null) {
            // Validate the station recorded on the original set, not the current selection.
            val options = StationSettings.from(strengthPreference(expected.movementKey))
                .stations.firstOrNull { it.identity == expected.loadIdentity } ?: return false
            if (options.levels.isNotEmpty() && kg !in options.levels) return false
        }
        return updateStrengthSet(expected.id, kg, reps, rir) == 1
    }

    @Transaction
    suspend fun removeStrengthSet(expected: StrengthSetEntity, ended: Boolean, lastOnly: Boolean): Boolean {
        val session = workoutById(expected.sessionId) ?: return false
        if (session.type != SessionType.STRENGTH || (session.endedAtMs != null) != ended) return false
        if (strengthSetById(expected.id) != expected || (lastOnly && latestStrengthSet(session.id) != expected)) return false
        return deleteStrengthSet(expected.id) == 1
    }

    @Transaction
    suspend fun closeInterruptedStrength(sessionId: Long, lastSeenMs: Long): Boolean {
        val session = getActiveSession(SessionType.STRENGTH) ?: return false
        if (session.id != sessionId || (latestStrengthSet(sessionId)?.timestampMs ?: session.startedAtMs) != lastSeenMs) return false
        finishSession(sessionId, maxOf(session.startedAtMs, lastSeenMs))
        return true
    }

    @Query("DELETE FROM strength_sets WHERE id = :setId")
    suspend fun deleteStrengthSet(setId: Long): Int

    @Query("UPDATE strength_sets SET weightKg = :weightKg, reps = :reps, rir = :rir WHERE id = :setId")
    suspend fun updateStrengthSet(setId: Long, weightKg: Float, reps: Int, rir: Int): Int

    @Query("DELETE FROM strength_sets WHERE sessionId = :sessionId")
    suspend fun deleteSetsForSession(sessionId: Long): Int

    @Query("DELETE FROM workout_sessions WHERE id = :sessionId AND type = 'STRENGTH'")
    suspend fun deleteStrengthSessionRow(sessionId: Long): Int

    @Transaction
    suspend fun deleteStrengthSession(sessionId: Long): Int {
        deleteSetsForSession(sessionId)
        return deleteStrengthSessionRow(sessionId)
    }

    @Query("SELECT * FROM strength_sets WHERE sessionId = :sessionId ORDER BY timestampMs DESC, id DESC")
    fun observeSetsForSession(sessionId: Long): Flow<List<StrengthSetEntity>>

    @Query("SELECT * FROM strength_sets WHERE sessionId = :sessionId ORDER BY timestampMs ASC, id ASC")
    suspend fun getSetsForSession(sessionId: Long): List<StrengthSetEntity>

    @Query("SELECT DISTINCT exerciseName FROM strength_sets ORDER BY timestampMs DESC LIMIT 50")
    fun observeCustomExerciseNames(): Flow<List<String>>

    @Query("SELECT DISTINCT exerciseName FROM strength_sets WHERE exerciseId IS NULL")
    fun observeOwnHistoryNames(): Flow<List<String>>

    /** Historia ćwiczenia z katalogu (po stałym ID), najnowsze pierwsze. */
    @Query("SELECT * FROM strength_sets WHERE exerciseId = :exerciseId ORDER BY timestampMs DESC LIMIT :limit")
    suspend fun getRecentSetsForExerciseId(exerciseId: String, limit: Int = 80): List<StrengthSetEntity>

    /** Historia ćwiczenia własnego (bez ID) po nazwie. */
    @Transaction
    suspend fun getRecentSetsForCustomName(name: String, limit: Int = 80): List<StrengthSetEntity> {
        val key = "custom:" + NameNorm.of(name)
        val station = StationSettings.from(strengthPreference(key)).current
        return normalizedSets(name, station?.identity, limit)
    }

    /** Wszystkie serie od podanej chwili (do wykrywania objawów przemęczenia i objętości tygodnia). */
    @Query("SELECT * FROM strength_sets WHERE timestampMs >= :sinceMs ORDER BY timestampMs ASC")
    suspend fun getSetsSince(sinceMs: Long): List<StrengthSetEntity>

    @Insert
    suspend fun insertTelemetryPoint(point: TelemetryPointEntity): Long

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY timestampMs ASC")
    fun observeTelemetryForSession(sessionId: Long): Flow<List<TelemetryPointEntity>>

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY timestampMs ASC, id ASC")
    suspend fun completeTelemetry(sessionId: Long): List<TelemetryPointEntity>

    @Query("SELECT * FROM telemetry_points WHERE sessionId = :sessionId ORDER BY timestampMs DESC LIMIT 400")
    suspend fun getTelemetryForSession(sessionId: Long): List<TelemetryPointEntity>

    @Transaction
    suspend fun mealRestrictions(): List<com.bioos.domain.kitchen.FoodExclusion> {
        val profile = getProfile() ?: return emptyList()
        val current = checkNotNull(com.bioos.data.profile.ProfileMapper.toDomain(profile, getFoodExclusions()))
        return com.bioos.domain.kitchen.ProfileExclusions.forSuggestions(current)
    }

    @Transaction
    suspend fun insertReviewedMeal(log: NutritionLogEntity, expected: List<com.bioos.domain.kitchen.FoodExclusion>): Boolean {
        if (log.id != 0L || mealRestrictions() != expected) return false
        return insertNutritionLog(log) > 0
    }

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

    /** Wpisy ze składnikami (kolejność opcji wyboru produktu wg użycia). */
    @Query("SELECT * FROM nutrition_logs WHERE ingredientsJson IS NOT NULL ORDER BY timestampMs DESC LIMIT 500")
    suspend fun logsWithIngredients(): List<NutritionLogEntity>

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

    @Query("DELETE FROM body_measurements WHERE dayKey = :dayKey")
    suspend fun deleteMeasurementByDayKey(dayKey: String)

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

    @Query("DELETE FROM weight_log WHERE dayKey = :dayKey")
    suspend fun deleteWeightForDay(dayKey: String)

    @Transaction
    suspend fun changeIntakeStatus(day: String, previous: IncompleteIntakeEntity?, today: String, now: Long): Boolean {
        require(com.bioos.domain.nutrition.DayKeys.parse(day).toString() == day && day <= today)
        val changed = if (previous == null) markIntakeIncomplete(IncompleteIntakeEntity(day, now)) != -1L
            else previous.dayKey == day && unmarkIncompleteIntake(day, previous.markedAtMs) == 1
        if (changed && day < today) refreshFoodGoals(day, now)
        return changed
    }

    suspend fun refreshFoodGoals(day: String, now: Long) {
        val history = com.bioos.data.history.RoomHistoryStore(this)
        com.bioos.data.history.GoalResultsService(history, lookbackDays = 1).recompute(
            com.bioos.domain.nutrition.DayKeys.plusDays(day, 1L), now
        )
    }

    @Query("SELECT * FROM incomplete_intake ORDER BY dayKey")
    fun observeIncompleteIntakes(): Flow<List<IncompleteIntakeEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun markIntakeIncomplete(mark: IncompleteIntakeEntity): Long

    @Query("DELETE FROM incomplete_intake WHERE dayKey = :day AND markedAtMs = :markedAtMs")
    suspend fun unmarkIncompleteIntake(day: String, markedAtMs: Long): Int

    @Query("SELECT * FROM nutrition_logs WHERE dayKey = :day AND dayKey NOT IN (SELECT dayKey FROM incomplete_intake) ORDER BY timestampMs")
    suspend fun intakeForGoals(day: String): List<NutritionLogEntity>

    // Pomijamy dni świadomie niepełne wyłącznie w ocenie, bez zerowania sum w dzienniku.
    @Query("SELECT dayKey, SUM(calories) AS kcal FROM nutrition_logs WHERE dayKey >= :fromDayKey AND dayKey NOT IN (SELECT dayKey FROM incomplete_intake) GROUP BY dayKey")
    suspend fun intakeForAdaptation(fromDayKey: String): List<DayKcalRow>

    // Suma bez filtrowania do wyliczenia automatycznego statusu.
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

    @Query("SELECT dayKey, SUM(proteinG) AS proteinG FROM nutrition_logs WHERE dayKey >= :fromDayKey AND dayKey NOT IN (SELECT dayKey FROM incomplete_intake) GROUP BY dayKey")
    suspend fun getDailyProteinSince(fromDayKey: String): List<DayProteinRow>

    // Łączne gramy i status źródeł z tego samego odczytu. Bez pobierania opisów posiłków.
    @Query("""
        SELECT dayKey, SUM(proteinG) AS proteinG, estimateSource, estimateConfirmed
        FROM nutrition_logs
        WHERE dayKey IN (:days) AND dayKey NOT IN (SELECT dayKey FROM incomplete_intake)
        GROUP BY dayKey, estimateSource, estimateConfirmed
    """)
    suspend fun proteinBySource(days: List<String>): List<ProteinSourceRow>

    // Poranne HRV, sen i gotowość
    @Insert
    suspend fun insertHrvSession(session: HrvSessionEntity): Long

    @Query("SELECT * FROM hrv_session WHERE id = :id")
    suspend fun getHrvSession(id: Long): HrvSessionEntity?

    @Query("SELECT id, startedAtMs, accepted, beatCount, validBeatCount FROM hrv_session WHERE dayKey = :day ORDER BY startedAtMs DESC, id DESC")
    fun observeHrvAttempts(day: String): Flow<List<com.bioos.domain.hrv.HrvAttempt>>

    @Query("SELECT * FROM hrv_session ORDER BY startedAtMs DESC LIMIT :limit")
    suspend fun getHrvSessions(limit: Int): List<HrvSessionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMorningReadiness(row: MorningReadinessEntity)

    @Query("SELECT * FROM morning_readiness WHERE dayKey = :dayKey")
    suspend fun getMorningReadiness(dayKey: String): MorningReadinessEntity?

    @Query("SELECT * FROM morning_readiness WHERE dayKey >= :fromDayKey ORDER BY dayKey ASC")
    suspend fun getMorningReadinessSince(fromDayKey: String): List<MorningReadinessEntity>

    @Query("DELETE FROM morning_readiness WHERE dayKey = :dayKey")
    suspend fun deleteMorningReadiness(dayKey: String)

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

    // A windowed Android cursor may refill its window while the list is materialized.
    @Transaction
    @Query("SELECT * FROM usda_food WHERE hidden = 0 OR :includeHidden = 1 ORDER BY fdcId")
    suspend fun usdaFoods(includeHidden: Boolean): List<UsdaFoodEntity>

    @Query("DELETE FROM usda_food")
    suspend fun clearUsdaFoods()

    @Transaction
    suspend fun replaceUsdaFoods(rows: List<UsdaFoodEntity>, batchSize: Int) {
        require(rows.isNotEmpty() && batchSize > 0)
        clearUsdaFoods()
        for (batch in rows.chunked(batchSize)) {
            insertUsdaFoods(batch)
            kotlinx.coroutines.yield()
        }
    }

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

    @Transaction
    suspend fun replaceCurrentProduct(
        expected: com.bioos.domain.products.ProductData,
        next: com.bioos.domain.products.ProductData,
        nowMs: Long
    ): Boolean {
        require(expected.id == next.id)
        val store = com.bioos.data.products.RoomProductStore(this)
        if (store.get(expected.id) != expected) return false
        store.update(next, nowMs)
        return true
    }

    @Query("UPDATE products SET name = :name, updatedAtMs = :nowMs WHERE id = :id")
    suspend fun renameProduct(id: Long, name: String, nowMs: Long): Int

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

    @Transaction
    suspend fun writeKitchenDraft(value: KitchenDraftEntity, expected: KitchenDraftEntity?, conditional: Boolean): KitchenDraftEntity? {
        val old = getKitchenDraft(value.conversationId)
        if (conditional && old != expected) return null
        if (getKitchenConversation(value.conversationId) == null) return null
        val version = if (old == null) value.updatedAtMs else maxOf(value.updatedAtMs, old.updatedAtMs + 1)
        val next = value.copy(updatedAtMs = version,
            optionsJson = com.bioos.data.kitchen.carryMealReceipt(old, value.optionsJson))
        upsertKitchenDraft(next)
        return next
    }

    @Transaction
    suspend fun removeUnchangedEmptyChat(conversation: KitchenConversationEntity, draft: KitchenDraftEntity?): Boolean {
        val id = conversation.id
        if (getKitchenConversation(id) != conversation || conversation.recipeId != null ||
            getKitchenDraft(id) != draft || getKitchenSummary(id) != null || getKitchenMessages(id).isNotEmpty()
        ) return false
        deleteKitchenConversation(id)
        return true
    }

    @Query("DELETE FROM kitchen_draft WHERE conversationId = :conversationId")
    suspend fun deleteKitchenDraft(conversationId: Long)

    // ---------- historia celów, kroków i wyników (Room v34) ----------

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putGoalSnapshot(e: DailyGoalSnapshotEntity)

    @Query("SELECT * FROM daily_goal_snapshot WHERE dayKey = :dayKey")
    suspend fun goalSnapshot(dayKey: String): DailyGoalSnapshotEntity?

    @Query("SELECT * FROM daily_goal_snapshot WHERE dayKey >= :fromDayKey AND dayKey < :toDayKeyExclusive ORDER BY dayKey")
    suspend fun goalSnapshotsBetween(fromDayKey: String, toDayKeyExclusive: String): List<DailyGoalSnapshotEntity>

    @Query("SELECT * FROM step_history WHERE dayKey = :dayKey")
    suspend fun stepDay(dayKey: String): StepDayEntity?

    @Query("SELECT * FROM step_history WHERE dayKey >= :fromDayKey AND dayKey < :toDayKeyExclusive ORDER BY dayKey")
    suspend fun stepDaysBetween(fromDayKey: String, toDayKeyExclusive: String): List<StepDayEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putStepDay(e: StepDayEntity)

    // Dzienny status zapisów (v35): waga zapisana / zapisy kompletne; brak wiersza = brak wpisów tego dnia
    @Query("SELECT * FROM day_status WHERE dayKey = :dayKey")
    suspend fun dayStatus(dayKey: String): DayStatusEntity?

    @Query("SELECT * FROM day_status WHERE dayKey >= :fromDayKey ORDER BY dayKey ASC")
    suspend fun dayStatusSince(fromDayKey: String): List<DayStatusEntity>

    @Query("SELECT * FROM day_status WHERE dayKey >= :fromDayKey ORDER BY dayKey ASC")
    fun observeDayStatusSince(fromDayKey: String): Flow<List<DayStatusEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putDayStatus(e: DayStatusEntity)

    // Lokalny dziennik poprawek (v36)
    @Insert
    suspend fun insertCorrection(e: CorrectionEventEntity): Long

    @Query("SELECT * FROM correction_event ORDER BY timestampMs DESC")
    suspend fun allCorrections(): List<CorrectionEventEntity>

    @Query("SELECT * FROM correction_event WHERE timestampMs >= :fromMs ORDER BY timestampMs DESC")
    suspend fun correctionsSince(fromMs: Long): List<CorrectionEventEntity>

    @Query("DELETE FROM correction_event WHERE timestampMs < :beforeMs")
    suspend fun purgeCorrectionsBefore(beforeMs: Long): Int

    @Query("DELETE FROM correction_event")
    suspend fun clearCorrections()

    @Query("SELECT * FROM correction_counter WHERE dayKey >= :fromDayKey")
    suspend fun correctionCountersSince(fromDayKey: String): List<CorrectionCounterEntity>

    @Query("SELECT * FROM correction_counter WHERE dayKey = :dayKey")
    suspend fun correctionCounter(dayKey: String): CorrectionCounterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putCorrectionCounter(e: CorrectionCounterEntity)

    @Query("DELETE FROM correction_counter")
    suspend fun clearCorrectionCounters()

    @Query("DELETE FROM correction_counter WHERE dayKey < :beforeDayKey")
    suspend fun purgeCorrectionCounters(beforeDayKey: String): Int

    @Query("DELETE FROM day_status WHERE dayKey = :dayKey")
    suspend fun deleteDayStatus(dayKey: String)

    /** Odcisk serii wagi (liczba wpisów i najnowszy czas) — strumień zmian dla rejestratora statusu dnia. */
    @Query("SELECT COUNT(*) || ':' || COALESCE(MAX(timestampMs), 0) FROM weight_log")
    fun observeWeightFingerprint(): Flow<String>

    /**
     * Zapis kroków dnia bez cofania wartości: w obrębie dnia kroki tylko rosną (zerowa publikacja po starcie ani spóźniony zapis nie zmniejszą dnia);
     * cel zostaje, jeśli nowy jest pusty; flaga „~” pochodzi z większej wartości.
     */
    @Transaction
    suspend fun upsertStepDay(dayKey: String, steps: Int, goal: Int?, approximate: Boolean, nowMs: Long) {
        putStepDay(mergeStepDay(stepDay(dayKey), dayKey, steps, goal, approximate, nowMs))
    }

    /** Jawna, ręczna korekta kroków dnia: nadpisuje zapis także w dół i zdejmuje flagę „~” (cel dnia zostaje). */
    @Transaction
    suspend fun setStepDayExact(dayKey: String, steps: Int, nowMs: Long) {
        putStepDay(exactStepDay(stepDay(dayKey), dayKey, steps, nowMs))
    }

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putGoalResults(rows: List<GoalResultEntity>)

    @Query("SELECT * FROM goal_result WHERE dayKey >= :fromDayKey AND dayKey < :toDayKeyExclusive ORDER BY dayKey, goalType")
    suspend fun goalResultsBetween(fromDayKey: String, toDayKeyExclusive: String): List<GoalResultEntity>

    // ---------- Średnie tętno i próbki sesji cardio w jednym zapytaniu SQL (B7 / Etap 1) ----------
    @Query("SELECT sessionId, CAST(ROUND(AVG(bpm)) AS INTEGER) AS avgBpm FROM telemetry_points WHERE bpm IS NOT NULL AND bpm > 0 GROUP BY sessionId")
    fun observeSessionAvgBpm(): Flow<List<SessionAvgBpm>>

    @Query("SELECT * FROM telemetry_points WHERE sessionId IN (:sessionIds) AND bpm IS NOT NULL AND bpm > 0 ORDER BY sessionId ASC, timestampMs ASC")
    suspend fun getTelemetryForSessions(sessionIds: List<Long>): List<TelemetryPointEntity>

    // ---------- Reset historii trenera (zachowuje profil, wagę, obwody, produkty, dania, przepisy, dziennik diety i historię celów dnia) ----------
    @Query("DELETE FROM strength_sets")
    suspend fun clearAllStrengthSets()

    @Query("DELETE FROM telemetry_points")
    suspend fun clearAllTelemetryPoints()

    @Query("DELETE FROM workout_sessions")
    suspend fun clearAllWorkoutSessions()

    @Query("DELETE FROM training_block")
    suspend fun clearTrainingBlock()

    @Query("DELETE FROM volume_adjustment")
    suspend fun clearAllVolumeAdjustments()

    @Query("DELETE FROM checkin_report")
    suspend fun clearAllCheckInReports()

    @Query("DELETE FROM hrv_session")
    suspend fun clearAllHrvSessions()

    @Query("DELETE FROM morning_readiness")
    suspend fun clearAllMorningReadiness()

    @Query("DELETE FROM calorie_target_state")
    suspend fun clearCalorieTargetState()

    @Query("SELECT itemId FROM photo_receipts WHERE draftId = :draft")
    suspend fun photoItems(draft: String): List<Int>

    @Insert
    suspend fun recordPhotoItem(receipt: PhotoReceiptEntity)

    @Query("SELECT * FROM incomplete_intake WHERE dayKey BETWEEN :start AND :end")
    suspend fun incompleteBetween(start: String, end: String): List<IncompleteIntakeEntity>

    @Transaction
    suspend fun intakeEvidence(start: String, end: String): com.bioos.data.nutrition.IntakeEvidence =
        com.bioos.data.nutrition.IntakeEvidence.capture(
            start, end, getNutritionBetween(start, end), incompleteBetween(start, end), getWeights(), getMeasurements()
        )

    /** Keep writers out between the last check and the synchronous preference commit. */
    @Transaction
    suspend fun commitIfIntakeCurrent(start: String, end: String, expected: String, commit: () -> Unit) {
        check(intakeEvidence(start, end).fingerprint == expected) {
            "Dziennik zmienił się przed zapisem. Przelicz raport."
        }
        commit()
    }

    @Query("SELECT * FROM pending_trainer_reset WHERE id = 1")
    suspend fun pendingReset(): PendingTrainerReset?

    @Insert
    suspend fun recordReset(reset: PendingTrainerReset)

    @Query("DELETE FROM pending_trainer_reset WHERE operation = :operation")
    suspend fun finishReset(operation: String)

    @Query("UPDATE user_profile SET injuries = '' WHERE id = 1")
    suspend fun clearInjuries()

    @Transaction
    suspend fun resetTrainerHistory(reset: PendingTrainerReset, removeInjuries: Boolean) {
        recordReset(reset)
        if (removeInjuries) clearInjuries()
        clearAllStrengthSets()
        clearAllTelemetryPoints()
        clearAllWorkoutSessions()
        deleteTrainingPlan()
        clearTrainingBlock()
        clearAllVolumeAdjustments()
        clearAllCheckInReports()
        clearAllHrvSessions()
        clearAllMorningReadiness()
        clearCalorieTargetState()
    }
}

/** Wynik agregacji `AVG(bpm)` dla sesji w `telemetry_points`. */
data class SessionAvgBpm(
    val sessionId: Long,
    val avgBpm: Int
)
