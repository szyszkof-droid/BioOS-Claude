package com.bioos.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

enum class SessionType {
    STRENGTH,
    CARDIO_GPS,
    EVALUATION
}

@Entity(tableName = "workout_sessions")
data class WorkoutSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val type: SessionType,
    val startedAtMs: Long,
    val endedAtMs: Long? = null,
    val totalDistanceMeters: Double = 0.0,
    val notes: String = ""
)

@Entity(
    tableName = "strength_sets",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId"), Index("exerciseName"), Index("exerciseId")]
)
data class StrengthSetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val exerciseName: String,
    val weightKg: Float,
    val reps: Int,
    val rir: Int,
    val restSecondsBeforeSet: Int,
    val peakBpm: Int?,
    val startBpm: Int?,
    val hrr60DropBpm: Int? = null,
    val timestampMs: Long,
    /** Stałe ID z katalogu ćwiczeń; null = ćwiczenie własne (identyfikowane po [exerciseName]). Dodane w v12. */
    val exerciseId: String? = null,
    /** NULL on a historical row means the athlete did not declare the intent. */
    val setRole: String? = null,
    val loadIdentity: String? = null,
    val planRevision: Long? = null,
    val techniqueIssue: Boolean? = null,
    val stopped: Boolean? = null,
    val hrrSampleAtMs: Long? = null
)

@Entity(tableName = "strength_preferences")
data class StrengthPreference(
    @PrimaryKey val movement: String,
    val payload: String,
    val revision: Long
)

@Entity(
    tableName = "telemetry_points",
    foreignKeys = [
        ForeignKey(
            entity = WorkoutSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["sessionId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("sessionId"), Index("timestampMs")]
)
data class TelemetryPointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val sessionId: Long,
    val timestampMs: Long,
    val bpm: Int? = null,
    val rmssdMs: Double? = null,
    val hrStatus: String = "",
    val latitude: Double? = null,
    val longitude: Double? = null,
    val speedMps: Float? = null
)

@Entity(tableName = "nutrition_logs", indices = [Index("dayKey")])
data class NutritionLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dayKey: String,
    val timestampMs: Long,
    val mealDescription: String,
    val calories: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    val fiberG: Int = 0,
    val potassiumMg: Int = 0,
    val magnesiumMg: Int = 0,
    val sodiumMg: Int = 0,
    val zincMg: Float = 0f,
    val seleniumMcg: Int = 0,
    val vitaminDIu: Int = 0,
    val omega3Mg: Int = 0,
    val needsAiSync: Boolean = false,
    /** Skąd liczby: AI / OFFLINE (katalog) / USER (poprawione ręcznie) / UNKNOWN (wpis sprzed oznaczeń). Patrz `domain/nutrition/Estimates`. */
    @ColumnInfo(defaultValue = "'UNKNOWN'") val estimateSource: String = "UNKNOWN",
    /** false = szacunek czeka na potwierdzenie albo poprawkę użytkownika. */
    @ColumnInfo(defaultValue = "1") val estimateConfirmed: Boolean = true,
    /** Identyfikator z `MealType.id`. NULL oznacza wpis bez typu posiłku. */
    val mealType: String? = null,
    /** true: część wartości mikro/błonnika to brak danych (zapisane 0 ≠ zero). Dotyczy wpisów z silnika dań. */
    @ColumnInfo(defaultValue = "0") val microIncomplete: Boolean = false,
    /** v26: dodatkowe mikro (Fe, Ca, P, B12, C, E, foliany) jako „klucz=wartość;…”; brak klucza = brak danych. */
    @ColumnInfo(defaultValue = "''") val microExtra: String = "",
    /** v26: klucze mikro (z 15) bez pełnych danych; dla starszych wpisów domyślnie 7 dodatkowych (nie mają tych sum). */
    @ColumnInfo(defaultValue = "'zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany'") val microMissing: String = "zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany",
    /** v26: klucze mikro, w których sumie są szacunki AI. */
    @ColumnInfo(defaultValue = "''") val microAi: String = "",
    /**
     * v35: składniki zjedzonej porcji (`IngredientsJson`: productId, nazwa, gramy) — pozwalają edytować gramaturę i ponownie wybrać produkt bez wpisywania liczb. NULL = wpis bez składników
     * (ręczny, szacunek AI, wpis sprzed v35): liczb nie da się wtedy przeliczyć, tylko poprawić ręcznie.
     */
    val ingredientsJson: String? = null
)

@Entity(tableName = "saved_dishes")
data class SavedDishEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dishName: String,
    val ingredientsSummary: String,
    val totalWeightGrams: Int,
    val totalCalories: Int,
    val totalProteinG: Int,
    val totalFatG: Int,
    val totalCarbsG: Int,
    val totalFiberG: Int = 0,
    val totalPotassiumMg: Int = 0,
    val totalMagnesiumMg: Int = 0,
    val totalZincMg: Float = 0f,
    val totalSeleniumMcg: Int = 0,
    @ColumnInfo(defaultValue = "'UNKNOWN'") val estimateSource: String = "UNKNOWN",
    @ColumnInfo(defaultValue = "1") val estimateConfirmed: Boolean = true,
    /** Składniki dania jako JSON z odwołaniami do produktów (`IngredientsJson`); NULL = starsze danie bez składników. */
    val ingredientsJson: String? = null,
    /** Waga gotowego dania (zważona); NULL = nie podano (porcje liczone z sumy wag surowych — przybliżenie). */
    val cookedWeightGrams: Int? = null,
    /** Na ile równych porcji dzielimy danie; NULL = bez podziału. */
    val portions: Int? = null,
    @ColumnInfo(defaultValue = "0") val totalSodiumMg: Int = 0,
    @ColumnInfo(defaultValue = "0") val totalVitaminDIu: Int = 0,
    @ColumnInfo(defaultValue = "0") val totalOmega3Mg: Int = 0,
    /** true: część wartości mikro/błonnika to brak danych (zapisane 0 ≠ zero). */
    @ColumnInfo(defaultValue = "0") val microIncomplete: Boolean = false,
    @ColumnInfo(defaultValue = "''") val microExtra: String = "",
    @ColumnInfo(defaultValue = "'zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany'") val microMissing: String = "zelazo,wapn,fosfor,b12,wit_c,wit_e,foliany",
    @ColumnInfo(defaultValue = "''") val microAi: String = "",
    /** v28: kroki przepisu (jedna linia = jeden krok); puste = zwykłe danie, niepuste = „przepis”. */
    @ColumnInfo(defaultValue = "''") val steps: String = "",
    val prepMinutes: Int? = null,
    @ColumnInfo(defaultValue = "''") val notes: String = "",
    /** v28: tagi małymi literami po przecinku. */
    @ColumnInfo(defaultValue = "''") val tags: String = "",
    /** v28: MANUAL / CHAT / PASTE (`DishOrigin`). */
    @ColumnInfo(defaultValue = "'MANUAL'") val origin: String = "MANUAL",
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    /** v28: kiedy ostatnio dodano porcję do dziennika; NULL = nigdy. */
    val lastUsedAtMs: Long? = null,
    /** v29: kiedy ostatnio otwarto przepis w Kuchni albo w trybie gotowania. */
    val lastOpenedAtMs: Long? = null,
    /** v32: przepis, z którego danie powstało („Zrobiłem”) albo z którego skopiowano je w migracji; NULL = danie samodzielne. */
    val sourceRecipeId: Long? = null,
    @androidx.room.Embedded(prefix = "exact_") val exact: com.bioos.domain.dishes.DishMacros? = null
)

@Entity(tableName = "body_metrics", indices = [Index("timestampMs")])
data class BodyMeasurementEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val timestampMs: Long,
    val weightKg: Float,
    val waistCm: Float,
    val chestCm: Float,
    val bicepsCm: Float,
    val morningRestingBpm: Int? = null,
    val morningRmssdMs: Float? = null
)

/** Profil użytkownika — dokładnie jeden wiersz (id = 1). Enumy zapisane jako nazwy (TEXT). */
@Entity(tableName = "user_profile")
data class UserProfileEntity(
    @PrimaryKey val id: Int = 1,
    val ageYears: Int,
    val heightCm: Int,
    val weightKg: Float,
    val targetWeightKg: Float?,
    val goal: String,
    val paceKgPerWeek: Float,
    val experience: String,
    val trainingDays: Int,
    val equipment: String,
    val injuries: String,
    val diet: String,
    val lactoseFree: Boolean,
    val maxCookMinutes: Int,
    val hrMaxBpm: Int?,
    val disclaimerAcceptedAtMs: Long,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    // Priorytety treningu 0–3 (dodane w v10; kolumny na końcu, bo ALTER TABLE ADD COLUMN dopisuje na końcu).
    @ColumnInfo(defaultValue = "2") val priorityStrength: Int = 2,
    @ColumnInfo(defaultValue = "1") val priorityZone2: Int = 1,
    @ColumnInfo(defaultValue = "1") val priorityIntervals: Int = 1,
    // v21: płeć (NULL = jeszcze nie wybrano — bez wartości domyślnej), ustawienie małych skoków ciężaru (NULL = automatycznie), zastrzeżenie „Rozumiem”.
    val sex: String? = null,
    val smallStepsOverride: Boolean? = null,
    @ColumnInfo(defaultValue = "0") val safetyAck: Boolean = false
)

/**
 * Początki (i opcjonalnie końce) miesiączki — dziennik cyklu (v22). Tabela jest JEDYNYM miejscem z danymi cyklu; prefiks `cycle_` pozwala
 * [DbBackup] pominąć ją w kopii, gdy użytkownik wyłączy przełącznik „Uwzględnij dane cyklu w kopii zapasowej”.
 */
@Entity(tableName = "cycle_period")
data class CyclePeriodEntity(
    @PrimaryKey val startDayKey: String,
    val endDayKey: String? = null,
    val createdAtMs: Long
)

/** Wykluczenia żywieniowe (alergie / nie jem / nie lubię) — twarde filtry dla kodu i LLM. */
@Entity(
    tableName = "food_exclusions",
    indices = [Index(value = ["kind", "term"], unique = true)]
)
data class FoodExclusionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val kind: String,
    val term: String
)

/**
 * Seria wagi: JEDEN wpis na dzień (klucz "yyyy-MM-dd"). To jedyne źródło serii wagi dla trendu i adaptacyjnego TDEE.
 * `body_metrics.weightKg` to tylko migawka z chwili pomiaru obwodów; `user_profile.weightKg` = najnowszy wpis stąd.
 */
@Entity(tableName = "weight_log")
data class WeightEntryEntity(
    @PrimaryKey val dayKey: String,
    val weightKg: Float,
    val timestampMs: Long
)

/** Ostatnio zastosowany cel kcal w trybie adaptacyjnym (jeden wiersz, id = 1). */
@Entity(tableName = "calorie_target_state")
data class CalorieTargetStateEntity(
    @PrimaryKey val id: Int = 1,
    val targetKcal: Int,
    val changedOnDayKey: String,
    val goal: String,
    val previousKcal: Int
)

/** Wynik zapytania: suma kcal z dnia (nie jest tabelą). */
data class DayKcalRow(val dayKey: String, val kcal: Int)

/** Aktywny plan siłowy (jeden wiersz, id = 1). [nextDayIndex] = który dzień planu jest następny (rotacja). */
@Entity(tableName = "training_plan")
data class TrainingPlanEntity(
    @PrimaryKey val id: Int = 1,
    val createdAtMs: Long,
    val splitType: String,
    val nextDayIndex: Int,
    /** Podpis ustawień profilu, z których plan wygenerowano (do podpowiedzi „plan jest nieaktualny”). */
    val signature: String
)

@Entity(
    tableName = "plan_day",
    foreignKeys = [ForeignKey(entity = TrainingPlanEntity::class, parentColumns = ["id"], childColumns = ["planId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("planId")]
)
data class PlanDayEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val planId: Int = 1,
    val dayIndex: Int,
    val name: String
)

@Entity(
    tableName = "plan_item",
    foreignKeys = [ForeignKey(entity = PlanDayEntity::class, parentColumns = ["id"], childColumns = ["dayId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("dayId")]
)
data class PlanItemEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dayId: Long,
    val position: Int,
    val exerciseId: String,
    val groupName: String
)

/**
 * Pełny pomiar obwodów z jednego dnia (jeden wiersz na dzień). Każde miejsce ma dwa odczyty (A, B) — średnią liczy domena.
 * Waga NIE jest tutaj (jedyna seria wagi to `weight_log`). Zastępuje `body_metrics`, której wiersze zmigrowano (tabela zostaje jako archiwum).
 */
@Entity(tableName = "body_measurements", indices = [Index(value = ["dayKey"], unique = true)])
data class BodyMeasurementRowEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dayKey: String,
    val timestampMs: Long,
    val waistA: Float? = null, val waistB: Float? = null,
    val chestA: Float? = null, val chestB: Float? = null,
    val bicepsA: Float? = null, val bicepsB: Float? = null,
    val forearmA: Float? = null, val forearmB: Float? = null,
    val thighA: Float? = null, val thighB: Float? = null,
    val calfA: Float? = null, val calfB: Float? = null,
    val hipsA: Float? = null, val hipsB: Float? = null,
    val neckA: Float? = null, val neckB: Float? = null,
    val shouldersA: Float? = null, val shouldersB: Float? = null,
    val morningRestingBpm: Int? = null,
    val morningRmssdMs: Float? = null
)

/** Zdjęcie sylwetki w prywatnym katalogu aplikacji (nie w galerii). [fileName] względem `filesDir/photos`. */
@Entity(tableName = "body_photos", indices = [Index("dayKey")])
data class BodyPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dayKey: String,
    val timestampMs: Long,
    val angle: String,
    val fileName: String
)

/**
 * Raport tygodniowej korekty (jeden na tydzień, klucz = poniedziałek). Raport i decyzje użytkownika są zapisane jako JSON
 * (struktura w `ReportCodec`), żeby historia była odtwarzalna dokładnie tak, jak ją użytkownik widział.
 */
@Entity(tableName = "checkin_report", indices = [Index(value = ["weekKey"], unique = true)])
data class CheckInReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val weekKey: String,
    val dayKey: String,
    val createdAtMs: Long,
    val goal: String,
    val verdictKind: String,
    val verdict: String,
    val reportJson: String,
    val decisionsJson: String,
    val sleepHours: Float?
)

/** Dodatkowe serie tygodniowo dla grupy (z zaakceptowanej korekty). Jeden wiersz na grupę. */
@Entity(tableName = "volume_adjustment")
data class VolumeAdjustmentEntity(
    @PrimaryKey val groupName: String,
    val extraSets: Int,
    val moveFirst: Boolean,
    val sinceDayKey: String
)

/**
 * Sesja pomiaru HRV (poranny protokół) z SUROWYMI odstępami R-R w jednostkach 1/1024 s ("816,820,…") — bezstratnie, także dla odrzuconych
 * pomiarów ([accepted] = false), żeby można było je później ocenić ponownie.
 */
@Entity(tableName = "hrv_session", indices = [Index("dayKey")])
data class HrvSessionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dayKey: String,
    val startedAtMs: Long,
    val durationSec: Int,
    val beatCount: Int,
    val validBeatCount: Int,
    val artifactFraction: Double,
    val rmssdMs: Double?,
    val restingBpm: Int?,
    val accepted: Boolean,
    val rrRaw: String
)

/** Poranny zapis dnia (jeden na dzień): HRV i tętno spoczynkowe z protokołu, sen i gotowość 1–10 wpisane ręcznie. */
@Entity(tableName = "morning_readiness")
data class MorningReadinessEntity(
    @PrimaryKey val dayKey: String,
    val timestampMs: Long,
    val rmssdMs: Double?,
    val restingBpm: Int?,
    val hrvSessionId: Long?,
    val sleepHours: Double?,
    val readiness: Int?
)

/** Wynik zapytania: białko z dnia (nie jest tabelą). */
data class DayProteinRow(val dayKey: String, val proteinG: Int)

data class ProteinSourceRow(
    val dayKey: String,
    val proteinG: Int,
    val estimateSource: String,
    val estimateConfirmed: Boolean
)

/** Blok treningowy (narastanie + deload), jeden wiersz (id = 1). */
@Entity(tableName = "training_block")
data class TrainingBlockEntity(
    @PrimaryKey val id: Int = 1,
    val startDayKey: String,
    val accumulationWeeks: Int,
    val deloadStartDayKey: String?
)

/**
 * Pełny USDA SR Legacy (v33): tabela REFERENCYJNA (tylko do odczytu dla użytkownika), osobno od `products`, żeby 7,8 tys. pozycji nie trafiało do każdej emisji listy produktów.
 * [row] to oryginalny wiersz zwartego assetu `usda_sr_legacy.tsv` (wszystkie wartości, nic nie jest przeliczane); [hidden] = kategoria nieogólna (dania sieciowe, żywność dla niemowląt…):
 * ukryta w wynikach, dopóki użytkownik nie włączy „pokaż też” w Ustawieniach; wiersze nie są usuwane.
 */
@Entity(tableName = "usda_food", indices = [Index("hidden")])
data class UsdaFoodEntity(
    @PrimaryKey val fdcId: Long,
    val categoryId: Int,
    val category: String,
    val hidden: Boolean,
    val description: String,
    val row: String
)

/**
 * Baza produktów (V2-1): wartości na 100 g. Własne, z etykiety i bufor Open Food Facts w jednej tabeli.
 * Mikro opcjonalne (NULL = brak danych, nie zero). Aliasy rozdzielone znakiem `|`. Kod kreskowy unikalny (wielokrotny NULL dozwolony).
 * Nie jest powiązana z dziennikiem (`nutrition_logs`) — ten jest bez zmian.
 */
@Entity(tableName = "products", indices = [Index(value = ["barcode"], unique = true)])
data class ProductEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    val brand: String?,
    val barcode: String?,
    @ColumnInfo(defaultValue = "''") val aliases: String = "",
    val kcal100: Double,
    val protein100: Double,
    val fat100: Double,
    val carbs100: Double,
    val fiber100: Double?,
    val sodiumMg100: Double?,
    val potassiumMg100: Double?,
    val magnesiumMg100: Double?,
    val zincMg100: Double?,
    val seleniumMcg100: Double?,
    val vitaminDIu100: Double?,
    val omega3Mg100: Double?,
    /** OWN / OFF / LABEL — patrz `ProductSource`. */
    val source: String,
    @ColumnInfo(defaultValue = "1") val confirmed: Boolean = true,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    /** Waga jednej sztuki w gramach (np. jajko) — NULL = nie podano (asystent zapyta, nie zgaduje). Na końcu: kolejność kolumn = ALTER TABLE w migracji 19→20. */
    val pieceWeightG: Double? = null,
    /** v23: 1 = waga sztuki jest domyślna (z USDA), nie wpisana przez użytkownika. */
    @ColumnInfo(defaultValue = "0") val pieceWeightDefault: Boolean = false,
    /** v24: 1 = waga sztuki to szacunek AI. */
    @ColumnInfo(defaultValue = "0") val pieceWeightAi: Boolean = false,
    /** v30: miary domowe z pliku porcji USDA (g na 1 szklankę / łyżkę / łyżeczkę) i gęstość g/ml; NULL = brak danych. */
    val cupG: Double? = null,
    val tbspG: Double? = null,
    val tspG: Double? = null,
    val densityGPerMl: Double? = null,
    /** v31: produkt liczony w porcjach (suplementy) — wartości w kolumnach to wartości na JEDNĄ porcję. */
    @ColumnInfo(defaultValue = "0") val portionBased: Boolean = false,
    val portionLabel: String? = null
)


/**
 * „Kuchnia Live” (V2-3): rozmowy z asystentem. Zapisujemy wyłącznie TEKST (transkrypty) — nigdy dźwięk.
 * Usunięcie rozmowy kasuje kaskadowo wiadomości, streszczenie i szkic.
 */
@Entity(tableName = "kitchen_conversation", indices = [Index("updatedAtMs")])
data class KitchenConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    /** ACTIVE / ARCHIVED. */
    val status: String,
    /** v29: powiązanie z przepisem (`saved_dishes.id`); NULL = zwykła rozmowa. Bez klucza obcego: usunięcie przepisu nie kasuje rozmów. */
    val recipeId: Long? = null
)

@Entity(
    tableName = "kitchen_message",
    foreignKeys = [ForeignKey(entity = KitchenConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("conversationId")]
)
data class KitchenMessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val conversationId: Long,
    /** USER / ASSISTANT. */
    val role: String,
    val text: String,
    val timestampMs: Long,
    /** Wynik wykonania akcji (co dodano do szkicu, co zignorowano) jako JSON — do pokazania po wznowieniu rozmowy; NULL gdy brak. */
    val detailsJson: String? = null
)

/** Streszczenie kroczące (jedno na rozmowę): starsze wiadomości są zastępowane streszczeniem w oknie kontekstu. */
@Entity(
    tableName = "kitchen_summary",
    foreignKeys = [ForeignKey(entity = KitchenConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)]
)
data class KitchenSummaryEntity(
    @PrimaryKey val conversationId: Long,
    val text: String,
    /** Streszczenie obejmuje wiadomości do tego id włącznie. */
    val coversUpToMessageId: Long,
    val updatedAtMs: Long
)

/** Szkic dania powiązany z rozmową (jeden na rozmowę); składniki to odwołania do produktów (`IngredientsJson`). */
@Entity(
    tableName = "kitchen_draft",
    foreignKeys = [ForeignKey(entity = KitchenConversationEntity::class, parentColumns = ["id"], childColumns = ["conversationId"], onDelete = ForeignKey.CASCADE)]
)
data class KitchenDraftEntity(
    @PrimaryKey val conversationId: Long,
    val name: String,
    val ingredientsJson: String,
    val cookedWeightG: Double?,
    val portions: Int?,
    val updatedAtMs: Long,
    /** v29: kroki przepisu (jedna linia = jeden krok). */
    @ColumnInfo(defaultValue = "''") val steps: String = "",
    /** v37: opcje pozycji „do wyboru” (id produktów i etykiety, `DraftOptionsJson`); pusty = brak. */
    @ColumnInfo(defaultValue = "''") val optionsJson: String = ""
)

/**
 * v25: pochodzenie mikroelementów produktu. Dla mikro spoza kolumn produktu ([com.bioos.domain.micro.Micro.legacy] = false) tu leży też WARTOŚĆ;
 * dla pozostałych wiersz niesie tylko źródło i pewność (wartość w kolumnie produktu, [value] = NULL).
 */
@Entity(
    tableName = "product_micro",
    primaryKeys = ["productId", "nutrient"],
    foreignKeys = [ForeignKey(entity = ProductEntity::class, parentColumns = ["id"], childColumns = ["productId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("productId")]
)
data class ProductMicroEntity(
    val productId: Long,
    val nutrient: String,
    val value: Double?,
    /** MANUAL / OFF / USDA / USDA_CATEGORY / AI_ESTIMATE. */
    val source: String,
    /** LOW / MEDIUM / HIGH. */
    val confidence: String,
    val updatedAtMs: Long
)

/** v25: cache „już próbowano uzupełnić mikro tego produktu” (klucz = znormalizowana nazwa + marka) i licznik zapytań AI na dobę. */
@Entity(tableName = "micro_fill_log")
data class MicroFillLogEntity(
    @PrimaryKey val productKey: String,
    val attemptedAtMs: Long,
    val aiAsked: Boolean
)


/**
 * v32: PRZEPIS osobno od dania. Składniki w mierze z przepisu („2 łyżki słonecznika”) z gramaturą w nawiasie i odwołaniem do produktu (`RecipeIngredientsJson`;
 * format zgodny wstecz z `saved_dishes.ingredientsJson`), kroki, czas, temperatura, porcje lub liczba sztuk, źródło. Danie powstaje z przepisu dopiero po „Zrobiłem”.
 * [status] READY / DRAFT (szkic importu: trwały od pierwszego podglądu, widoczny na liście). [legacyDishId] = danie z krokami, z którego przepis skopiowano w migracji 31→32.
 */
@Entity(tableName = "recipes", indices = [Index("updatedAtMs")])
data class RecipeEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val name: String,
    @ColumnInfo(defaultValue = "'[]'") val ingredientsJson: String = "[]",
    /** Jedna linia = jeden krok (jak `saved_dishes.steps`). */
    @ColumnInfo(defaultValue = "''") val steps: String = "",
    val prepMinutes: Int? = null,
    /** Temperatura piekarnika / gotowania w °C, jeśli przepis ją podaje. */
    val tempC: Int? = null,
    val portions: Int? = null,
    /** Liczba sztuk (np. „6 bułek”), jeśli przepis podaje sztuki zamiast porcji. */
    val pieces: Int? = null,
    val sourceUrl: String? = null,
    @ColumnInfo(defaultValue = "''") val notes: String = "",
    @ColumnInfo(defaultValue = "''") val tags: String = "",
    @ColumnInfo(defaultValue = "'MANUAL'") val origin: String = "MANUAL",
    @ColumnInfo(defaultValue = "0") val favorite: Boolean = false,
    val lastUsedAtMs: Long? = null,
    val lastOpenedAtMs: Long? = null,
    @ColumnInfo(defaultValue = "'READY'") val status: String = "READY",
    val createdAtMs: Long = 0L,
    val updatedAtMs: Long = 0L,
    val legacyDishId: Long? = null
)

/**
 * Dzienna migawka celu (Room v34): cel kcal i makro obowiązujące danego dnia, zapisywany przy zmianie dnia i po zmianie celu (ostatnia wartość dnia zostaje).
 * Bez niej nie da się policzyć „cel spełniony” dla dni z przeszłości (cel zmienia się co 7 dni, a makro nie były zapisywane). Dane zbierane od wersji 34 — wstecz nie odtwarzamy.
 */
@Entity(tableName = "daily_goal_snapshot")
data class DailyGoalSnapshotEntity(
    @PrimaryKey val dayKey: String,
    val targetKcal: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    /** ADAPTIVE (cel z adaptacyjnego TDEE) albo FORMULA (wzór). */
    val mode: String,
    /** MASS / CUT / MAINTAIN. */
    val goal: String,
    /** AUTO albo USER_OVERRIDE (ręczny naddatek/deficyt z ustawień przy trybie wzoru). */
    val source: String,
    val updatedAtMs: Long
)

/** Historia kroków (Room v34): jeden wiersz na dzień; brak wiersza = brak danych (nie 0). [goal] = cel kroków, jeśli ustawiony (dziś brak celu); [approximate] = szacunek „~”. */
@Entity(tableName = "step_history")
data class StepDayEntity(
    @PrimaryKey val dayKey: String,
    val steps: Int,
    val goal: Int?,
    val approximate: Boolean,
    val updatedAtMs: Long
)

/**
 * Dzienne wyniki celów (Room v34): dzień × typ celu (KCAL, PROTEIN, FAT, CARBS, STEPS) → cel, wartość, procent i status
 * (MET w celu / MET_WITH_NOTE w celu z uwagą / MISSED wpadka / NO_DATA brak danych). Liczone dla dni zakończonych; odznak na razie nie ma.
 */
@Entity(tableName = "goal_result", primaryKeys = ["dayKey", "goalType"])
data class GoalResultEntity(
    val dayKey: String,
    val goalType: String,
    val target: Double?,
    val actual: Double?,
    val percent: Int?,
    val status: String,
    val note: String,
    val updatedAtMs: Long
)

/**
 * Scalenie zapisu kroków dnia ze zwykłym wierszem: w obrębie dnia kroki tylko rosną (zerowa publikacja po starcie ani spóźniony zapis nie zmniejszą dnia);
 * cel zostaje, jeśli nowy jest pusty; flaga „~” pochodzi z większej wartości.
 */
fun mergeStepDay(old: StepDayEntity?, dayKey: String, steps: Int, goal: Int?, approximate: Boolean, nowMs: Long): StepDayEntity =
    if (old == null) StepDayEntity(dayKey, steps, goal, approximate, nowMs)
    else StepDayEntity(dayKey, maxOf(old.steps, steps), goal ?: old.goal, if (steps > old.steps) approximate else old.approximate, nowMs)

/** Jawna, ręczna korekta kroków dnia: nadpisuje zapis także w dół i zdejmuje oznaczenie „~” (zachowuje cel). */
fun exactStepDay(old: StepDayEntity?, dayKey: String, steps: Int, nowMs: Long): StepDayEntity =
    StepDayEntity(dayKey, steps, old?.goal, approximate = false, updatedAtMs = nowMs)

/** Jawna decyzja o pominięciu spożycia w ocenie dnia. Niezależna od wyliczonego day_status. */
@Entity(tableName = "incomplete_intake")
data class IncompleteIntakeEntity(@PrimaryKey val dayKey: String, val markedAtMs: Long)

/**
 * Dzienny status zapisów (Room v35; zbieranie danych pod serie/odznaki, bez UI): [weightLogged] = jest wpis wagi z tego dnia, [entriesComplete] = zalogowane >= 1000 kcal
 * (ta sama reguła co `AdaptiveCalories`/`GoalEvaluator`), [loggedKcal] = suma zalogowanych kcal w chwili zapisu. Brak wiersza = brak jakichkolwiek wpisów tego dnia (NIE „0”).
 */
@Entity(tableName = "day_status")
data class DayStatusEntity(
    @PrimaryKey val dayKey: String,
    val weightLogged: Boolean,
    val entriesComplete: Boolean,
    val loggedKcal: Int,
    val updatedAtMs: Long
)

/**
 * Lokalny dziennik poprawek (Room v36): zdarzenie = użytkownik zmienił/usunął/pominął przypisanie produktu do frazy (albo „Dodaj jednak” przy niepewnej wypowiedzi z mowy). BEZ dźwięku, danych zdrowotnych i danych cyklu;
 * tylko fraza kulinarna i identyfikatory produktów. Retencja 12 miesięcy, kasowanie i eksport na żądanie w Ustawieniach, dane nie opuszczają telefonu.
 * [context]: IMPORT / CHAT / SPEECH / JOURNAL; [originalStatus]: SURE / CHOOSE / UNKNOWN; [chosenKind]: PRODUCT / REMOVED / SKIPPED / ADDED_ANYWAY; [risk]: FAT / DAIRY / STATE / MEASURE / OTHER.
 */
@Entity(tableName = "correction_event")
data class CorrectionEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMs: Long,
    val context: String,
    val phraseKey: String,
    val phrase: String,
    val originalProductId: Long?,
    val originalSource: String?,
    val originalStatus: String,
    val chosenKind: String,
    val chosenProductId: Long?,
    val chosenSource: String?,
    /** Odwołanie do wybranego produktu (`ProductRefs`) i jego nazwa — do propozycji „zapamiętaj jako domyślne”; null dla usunięcia/pominięcia. */
    val chosenRef: String?,
    val chosenName: String?,
    val risk: String
)

/** Licznik „Zatwierdź pewne” bez zmian (dzień → liczba zatwierdzonych bez poprawki); zdarzeń w takim przypadku NIE zapisujemy. */
@Entity(tableName = "correction_counter")
data class CorrectionCounterEntity(
    @PrimaryKey val dayKey: String,
    val confirmedUnchanged: Int
)

/** Per-row receipt survives process death and later deletion of the logged meal. */
@Entity(tableName = "photo_receipts", primaryKeys = ["draftId", "itemId"])
data class PhotoReceiptEntity(val draftId: String, val itemId: Int, val logId: Long)

/** Local outbox. Only a committed history reset may publish a preference change. */
@Entity(tableName = "pending_trainer_reset")
data class PendingTrainerReset(
    @PrimaryKey val id: Int = 1,
    val operation: String = java.util.UUID.randomUUID().toString(),
    val zoneMin: Int? = null,
    val zoneMax: Int? = null
)
