package com.bioos.data.dishes

import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealEntry
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.dishes.StoredDish
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.EstimateSource
import kotlin.math.roundToInt

/** Magazyn dań i dziennika (Room w aplikacji, atrapa w testach). */
interface DishStore {
    suspend fun getDish(id: Long): SavedDishEntity?
    suspend fun insertDish(dish: SavedDishEntity): Long
    suspend fun updateDish(dish: SavedDishEntity)
    suspend fun insertLog(log: NutritionLogEntity): Long
    suspend fun getLog(id: Long): NutritionLogEntity?
    suspend fun deleteLog(id: Long)
    /** Oznacza danie jako „ostatnio użyte” (po dodaniu porcji do dziennika). Domyślnie nic — atrapy testowe mogą pominąć. */
    suspend fun markUsed(id: Long, nowMs: Long) {}
}

class RoomDishStore(private val dao: BioDao) : DishStore {
    override suspend fun getDish(id: Long) = dao.getSavedDish(id)
    override suspend fun insertDish(dish: SavedDishEntity) = dao.insertSavedDish(dish)
    override suspend fun updateDish(dish: SavedDishEntity) = dao.updateSavedDish(dish)
    override suspend fun insertLog(log: NutritionLogEntity) = dao.insertNutritionLog(log)
    override suspend fun getLog(id: Long) = dao.getNutritionLog(id)
    override suspend fun deleteLog(id: Long) = dao.deleteNutritionLog(id)
    override suspend fun markUsed(id: Long, nowMs: Long) = dao.markSavedDishUsed(id, nowMs)
}

/** Danie z odwołaniami do produktów (zanim wartości zostaną pobrane z bazy produktów). */
data class DishSpec(val name: String, val ingredients: List<IngredientRef>, val cookedWeightG: Double? = null, val portions: Int? = null, val meta: com.bioos.domain.dishes.RecipeMeta = com.bioos.domain.dishes.RecipeMeta(), val sourceRecipeId: Long? = null)

sealed class PortionDraft {
    data class Ok(val ingredients: List<IngredientRef>, val description: String) : PortionDraft()
    data class Failed(val message: String) : PortionDraft()
}

sealed class PortionSpec {
    data class Grams(val grams: Double) : PortionSpec()
    data class Portions(val count: Double) : PortionSpec()
}

sealed class SaveDishResult {
    data class Saved(val id: Long, val calculation: DishCalculation.Ok) : SaveDishResult()
    /** Składniki bez produktu w bazie (lub bez wartości) — nic nie zapisano. */
    data class Unknown(val ingredients: List<String>) : SaveDishResult()
    data class Rejected(val messages: List<String>) : SaveDishResult()
}

sealed class LogMealResult {
    data class Logged(val logId: Long, val entry: MealEntry) : LogMealResult()
    data class Rejected(val message: String) : LogMealResult()
}

/**
 * Jedyne miejsce, które zapisuje dania i posiłki z silnika dań. Wartości odżywcze zawsze pochodzą z bazy produktów (liczy [DishCalc]),
 * a posiłek trafia do `nutrition_logs` — tej samej tabeli, z której czytają Dieta i Dziś (jedno źródło prawdy).
 */
class DishService(
    private val dishes: DishStore,
    private val products: ProductStore,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Zamiana odwołań na składniki z wartościami z bazy produktów; produkt usunięty lub nieznany = składnik „nieznany”. */
    suspend fun resolve(refs: List<IngredientRef>): List<Ingredient> = refs.map { r ->
        val p = r.productId?.let { products.get(it) }
        Ingredient(r.productId, p?.name ?: r.name, r.grams, p?.nutrients, p?.confirmed ?: true, p?.micro.orEmpty(), p?.source)
    }

    private suspend fun draftOf(spec: DishSpec) = DishDraft(spec.name, resolve(spec.ingredients), spec.cookedWeightG, portions = spec.portions)

    /** Zapis nowego dania (albo zmiana istniejącego, gdy [existingId] podane). Zapisuje tylko, gdy wszystkie składniki są znane. */
    suspend fun saveDish(spec: DishSpec, existingId: Long? = null): SaveDishResult {
        if (spec.name.trim().length < 2) return SaveDishResult.Rejected(listOf("Podaj nazwę dania (min. 2 znaki)."))
        val existing = existingId?.let { dishes.getDish(it) ?: return SaveDishResult.Rejected(listOf("Nie ma już takiego dania (zostało usunięte).")) }
        return when (val calc = DishCalc.compute(draftOf(spec))) {
            is DishCalculation.Invalid -> SaveDishResult.Rejected(calc.messages)
            is DishCalculation.Unknown -> SaveDishResult.Unknown(calc.ingredients)
            is DishCalculation.Ok -> {
                // zmiana istniejącego dania zachowuje ulubione i „ostatnio użyte”; sumy zawsze z DishCalc (jedna logika sum)
                val entity = DishMapper.toEntity(calc, spec, id = existing?.id ?: 0L).copy(favorite = existing?.favorite ?: false, lastUsedAtMs = existing?.lastUsedAtMs)
                val id = if (existing == null) dishes.insertDish(entity) else { dishes.updateDish(entity); existing.id }
                SaveDishResult.Saved(id, calc)
            }
        }
    }

    /**
     * „Zjadłem …” → SZKIC w Kuchni: składniki dania w proporcji do zjedzonej części (gramy względem wagi gotowego dania albo sumy surowych; porcje względem liczby porcji).
     * Szkic nie zmienia dziennika — zapis dopiero po potwierdzeniu w Kuchni.
     */
    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)

    suspend fun portionIngredients(dishId: Long, portion: PortionSpec): PortionDraft {
        val e = dishes.getDish(dishId) ?: return PortionDraft.Failed("Nie ma już takiego dania (zostało usunięte).")
        val refs = IngredientsJson.decode(e.ingredientsJson)?.takeIf { it.isNotEmpty() } ?: return PortionDraft.Failed("To danie nie ma składników z bazy produktów — dodaj je do dziennika przyciskiem „Do dziennika”.")
        val whole = (e.cookedWeightGrams?.toDouble() ?: refs.sumOf { it.grams }).takeIf { it > 0.0 } ?: return PortionDraft.Failed("Danie nie ma wagi.")
        val (fraction, label) = when (portion) {
            is PortionSpec.Grams -> portion.grams / whole to "${fmt(portion.grams)} g"
            is PortionSpec.Portions -> {
                val n = e.portions ?: return PortionDraft.Failed("To danie nie ma podziału na porcje — podaj gramy.")
                portion.count / n to "${fmt(portion.count)} z $n porcji"
            }
        }
        if (!fraction.isFinite() || fraction <= 0.0) return PortionDraft.Failed("Ilość musi być większa od 0.")
        if (fraction > 1.0001) return PortionDraft.Failed("To więcej niż całe danie (${fmt(whole)} g).")
        val scaled = refs.map { it.copy(grams = Math.round(it.grams * fraction * 10.0) / 10.0) }.filter { it.grams > 0.0 }
        return PortionDraft.Ok(scaled, "${e.dishName}: $label")
    }

    /** „Zjadłem 150 g dania X” albo „2 z 4 porcji” — proporcjonalnie do zapisanych sum, do dziennika z typem posiłku. */
    suspend fun logPortion(dishId: Long, portion: PortionSpec, mealType: MealType?): LogMealResult {
        val entity = dishes.getDish(dishId) ?: return LogMealResult.Rejected("Nie ma już takiego dania (zostało usunięte).")
        return log(DishMapper.toStored(entity), portion, mealType, dishId)
    }

    /**
     * „Zjadłem 1 saszetkę” — produkt liczony w porcjach (suplement): wpis do dziennika = liczba porcji × wartości na jedną porcję (kcal, makro, mikro, flagi braków jak przy daniach).
     * Wartości na porcję żyją w kolumnach produktu (bez wagi i bez przeliczania na 100 g); silnik dań liczy je jako „100 jednostek = 1 porcja” tylko wewnętrznie.
     */
    suspend fun logProductPortions(productId: Long, count: Double, mealType: MealType?): LogMealResult {
        val p = products.get(productId) ?: return LogMealResult.Rejected("Nie ma już takiego produktu (został usunięty).")
        if (!p.portionBased) return LogMealResult.Rejected("„${p.displayName}” jest liczony w gramach — dodaj go przez dania albo Kuchnię.")
        if (!count.isFinite() || count <= 0.0) return LogMealResult.Rejected("Liczba porcji musi być większa od 0.")
        if (count > MAX_PRODUCT_PORTIONS) return LogMealResult.Rejected("Za dużo porcji naraz (max ${MAX_PRODUCT_PORTIONS.toInt()}) — sprawdź liczbę.")
        val spec = DishSpec(p.displayName, listOf(IngredientRef(p.id, p.name, UNITS_PER_PORTION * count)))
        return when (val calc = DishCalc.compute(draftOf(spec))) {
            is DishCalculation.Invalid -> LogMealResult.Rejected(calc.messages.joinToString(" "))
            is DishCalculation.Unknown -> LogMealResult.Rejected("Nie znam wartości produktu „${p.displayName}”.")
            is DishCalculation.Ok -> {
                val stored = PortionCalc.storedFrom(calc, p.displayName)
                val ok = PortionCalc.byGrams(stored, stored.weightG.toDouble(), mealType) as? PortionResult.Ok ?: return LogMealResult.Rejected("Nie udało się policzyć porcji.")
                val label = p.portionLabel?.takeIf { it.isNotBlank() } ?: "porcja"
                val entry = ok.entry.copy(description = "${p.displayName}: ${fmtCount(count)} × $label")
                val now = clock()
                val id = dishes.insertLog(DishMapper.toLog(entry, DayKeys.of(now), now))
                LogMealResult.Logged(id, entry)
            }
        }
    }

    private fun fmtCount(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v).replace('.', ',')

    /** Posiłek ze szkicu bez zapisywania dania („dodaj jako moje śniadanie”); [eatenGrams] null = zjedzone całe. */
    suspend fun logDraft(spec: DishSpec, mealType: MealType, eatenGrams: Double? = null): LogMealResult =
        when (val calc = DishCalc.compute(draftOf(spec))) {
            is DishCalculation.Invalid -> LogMealResult.Rejected(calc.messages.joinToString(" "))
            is DishCalculation.Unknown -> LogMealResult.Rejected("Nie znam produktów: ${calc.ingredients.joinToString()} — dodaj je do bazy produktów.")
            is DishCalculation.Ok -> {
                val stored = PortionCalc.storedFrom(calc, spec.name.ifBlank { "Posiłek" })
                log(stored, PortionSpec.Grams(eatenGrams ?: stored.weightG.toDouble()), mealType)
            }
        }

    /**
     * Cofnięcie zapisu: usuwa wpis dziennika [logId], ale TYLKO taki, który powstał z silnika dań (źródło `DATABASE`) — nie rusza wpisów
     * wpisanych ręcznie ani szacunków AI. Zwraca false, gdy wpisu nie ma albo nie wolno go cofnąć.
     */
    suspend fun undoLog(logId: Long): Boolean {
        val log = dishes.getLog(logId) ?: return false
        if (log.estimateSource != EstimateSource.DATABASE) return false
        dishes.deleteLog(logId)
        return true
    }

    private suspend fun log(stored: StoredDish, portion: PortionSpec, mealType: MealType?, dishId: Long? = null): LogMealResult {
        val result = when (portion) {
            is PortionSpec.Grams -> PortionCalc.byGrams(stored, portion.grams, mealType)
            is PortionSpec.Portions -> PortionCalc.byPortions(stored, portion.count, mealType)
        }
        return when (result) {
            is PortionResult.Error -> LogMealResult.Rejected(result.message)
            is PortionResult.Ok -> {
                val now = clock()
                val id = dishes.insertLog(DishMapper.toLog(result.entry, DayKeys.of(now), now))
                dishId?.let { dishes.markUsed(it, now) }
                LogMealResult.Logged(id, result.entry)
            }
        }
    }
}

private const val MAX_PRODUCT_PORTIONS = 20.0
/** Wewnętrzny mnożnik: produkt porcjowy ma wartości na porcję w kolumnach „na 100”, więc 1 porcja = 100 jednostek w silniku dań. */
private const val UNITS_PER_PORTION = 100.0

/** Domain ↔ Room dla dań i wpisów dziennika. */
object DishMapper {
    fun toEntity(c: DishCalculation.Ok, spec: DishSpec, id: Long): SavedDishEntity {
        val s = PortionCalc.storedFrom(c, spec.name.trim())
        return SavedDishEntity(
            id = id, dishName = s.name,
            ingredientsSummary = c.draft.ingredients.joinToString(", ") { "${it.name} ${fmt(it.grams)} g" },
            totalWeightGrams = s.weightG, totalCalories = s.kcal, totalProteinG = s.proteinG, totalFatG = s.fatG, totalCarbsG = s.carbsG,
            totalFiberG = s.fiberG, totalPotassiumMg = s.potassiumMg, totalMagnesiumMg = s.magnesiumMg, totalZincMg = s.zincMg, totalSeleniumMcg = s.seleniumMcg,
            estimateSource = s.estimateSource, estimateConfirmed = s.estimateConfirmed,
            ingredientsJson = IngredientsJson.encode(c.draft.ingredients.map { it.ref() }),
            cookedWeightGrams = spec.cookedWeightG?.roundToInt(), portions = spec.portions,
            steps = com.bioos.domain.dishes.RecipeMetaCodec.encodeSteps(spec.meta.steps), prepMinutes = spec.meta.prepMinutes, notes = spec.meta.notes.trim(),
            tags = com.bioos.domain.dishes.RecipeMetaCodec.encodeTags(spec.meta.tags), origin = spec.meta.origin,
            totalSodiumMg = s.sodiumMg, totalVitaminDIu = s.vitaminDIu, totalOmega3Mg = s.omega3Mg, microIncomplete = s.microIncomplete, sourceRecipeId = spec.sourceRecipeId,
            microExtra = com.bioos.domain.micro.MicroCodec.encodeValues(s.extra), microMissing = com.bioos.domain.micro.MicroCodec.encodeSet(s.missing), microAi = com.bioos.domain.micro.MicroCodec.encodeSet(s.ai)
        )
    }

    /** Wspólne dla dań z silnika i starszych (szacunki AI): porcje zawsze z zapisanych sum. */
    fun toStored(e: SavedDishEntity) = StoredDish(
        name = e.dishName, weightG = e.totalWeightGrams,
        kcal = e.totalCalories, proteinG = e.totalProteinG, fatG = e.totalFatG, carbsG = e.totalCarbsG, fiberG = e.totalFiberG,
        potassiumMg = e.totalPotassiumMg, magnesiumMg = e.totalMagnesiumMg, zincMg = e.totalZincMg, seleniumMcg = e.totalSeleniumMcg,
        sodiumMg = e.totalSodiumMg, vitaminDIu = e.totalVitaminDIu, omega3Mg = e.totalOmega3Mg,
        portions = e.portions, microIncomplete = e.microIncomplete,
        weightApproximate = e.ingredientsJson != null && e.cookedWeightGrams == null,
        estimateSource = e.estimateSource, estimateConfirmed = e.estimateConfirmed,
        extra = com.bioos.domain.micro.MicroCodec.decodeValues(e.microExtra), missing = com.bioos.domain.micro.MicroCodec.decodeSet(e.microMissing), ai = com.bioos.domain.micro.MicroCodec.decodeSet(e.microAi)
    )

    fun toLog(m: MealEntry, dayKey: String, nowMs: Long) = NutritionLogEntity(
        dayKey = dayKey, timestampMs = nowMs, mealDescription = m.description,
        calories = m.kcal, proteinG = m.proteinG, fatG = m.fatG, carbsG = m.carbsG, fiberG = m.fiberG,
        potassiumMg = m.potassiumMg, magnesiumMg = m.magnesiumMg, sodiumMg = m.sodiumMg, zincMg = m.zincMg,
        seleniumMcg = m.seleniumMcg, vitaminDIu = m.vitaminDIu, omega3Mg = m.omega3Mg,
        needsAiSync = false, estimateSource = m.estimateSource, estimateConfirmed = m.estimateConfirmed,
        mealType = m.mealType?.id, microIncomplete = m.microIncomplete,
        microExtra = com.bioos.domain.micro.MicroCodec.encodeValues(m.extra), microMissing = com.bioos.domain.micro.MicroCodec.encodeSet(m.missing), microAi = com.bioos.domain.micro.MicroCodec.encodeSet(m.ai)
    )

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v)
}
