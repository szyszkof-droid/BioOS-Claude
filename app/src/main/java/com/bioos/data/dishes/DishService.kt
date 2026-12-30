package com.bioos.data.dishes

import com.bioos.domain.products.matchesScanSelection
import com.bioos.domain.products.ScannerDiary
import com.bioos.domain.ingredients.TypicalDeviation
import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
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
import com.bioos.domain.dishes.Macros
import com.bioos.domain.products.ProductData
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.dishes.StoredDish
import com.bioos.domain.nutrition.DayKeys
import com.bioos.domain.nutrition.EstimateSource
import kotlin.math.roundToInt

/** Magazyn dań i dziennika (Room w aplikacji, atrapa w testach). */
interface DishStore {
    suspend fun <T> transaction(block: suspend () -> T): T = block()
    suspend fun logTransaction(block: suspend () -> LogMealResult): LogMealResult = transaction(block)
    suspend fun getDish(id: Long): SavedDishEntity?
    suspend fun insertDish(dish: SavedDishEntity): Long
    suspend fun updateDish(dish: SavedDishEntity)
    suspend fun insertLog(log: NutritionLogEntity): Long
    suspend fun getLog(id: Long): NutritionLogEntity?
    /** Zmiana istniejącego wpisu dziennika (edycja składników, v35). Domyślnie nieobsługiwane — implementuje Room. */
    suspend fun updateLog(log: NutritionLogEntity): Unit = throw UnsupportedOperationException("updateLog")
    suspend fun deleteLog(id: Long)
    /** Oznacza danie jako „ostatnio użyte” (po dodaniu porcji do dziennika). Domyślnie nic — atrapy testowe mogą pominąć. */
    suspend fun markUsed(id: Long, nowMs: Long) {}
}

class RoomDishStore(private val db: BioDatabase) : DishStore {
    private val dao = db.bioDao()
    override suspend fun <T> transaction(block: suspend () -> T): T = db.withTransaction { block() }
    // Catch only after Room has rolled back every write, including the usage counter.
    override suspend fun logTransaction(block: suspend () -> LogMealResult): LogMealResult =
        try {
            transaction(block)
        } catch (_: android.database.sqlite.SQLiteException) {
            LogMealResult.Rejected("Nie udało się potwierdzić zapisu. Sprawdź dziennik i spróbuj ponownie.")
        }
    override suspend fun getDish(id: Long) = dao.getSavedDish(id)
    override suspend fun insertDish(dish: SavedDishEntity) = dao.insertSavedDish(dish)
    override suspend fun updateDish(dish: SavedDishEntity) = dao.updateSavedDish(dish)
    override suspend fun insertLog(log: NutritionLogEntity) = dao.insertNutritionLog(log)
    override suspend fun getLog(id: Long) = dao.getNutritionLog(id)
    override suspend fun updateLog(log: NutritionLogEntity) = dao.updateNutritionLog(log)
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

/** Both operations run inside the same Room transaction as the meal insert. */
interface MealConfirmation {
    suspend fun rejection(): String?
    suspend fun record(row: NutritionLogEntity)
}

sealed class LogMealResult {
    data class Logged(val logId: Long, val entry: MealEntry, internal val snapshot: NutritionLogEntity) : LogMealResult()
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
    internal suspend fun cards(refs: List<IngredientRef>): Map<Long, ProductData?> =
        refs.mapNotNull { it.productId }.distinct().associateWith { products.get(it) }

    suspend fun resolve(refs: List<IngredientRef>): List<Ingredient> = refs.map { r ->
        val p = r.productId?.let { products.get(it) }?.takeUnless { it.portionBased }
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
    private fun fmt(v: Double) = v.toBigDecimal().stripTrailingZeros().toPlainString()

    suspend fun portionIngredients(dishId: Long, portion: PortionSpec): PortionDraft {
        val e = dishes.getDish(dishId) ?: return PortionDraft.Failed("Nie ma już takiego dania (zostało usunięte).")
        return portionIngredients(e, portion)
    }

    private fun portionIngredients(e: SavedDishEntity, portion: PortionSpec): PortionDraft {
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
    suspend fun logPortion(dishId: Long, portion: PortionSpec, mealType: MealType?): LogMealResult =
        dishes.logTransaction {
            val entity = dishes.getDish(dishId)
                ?: return@logTransaction LogMealResult.Rejected("Nie ma już takiego dania (zostało usunięte).")
            val refs = (portionIngredients(entity, portion) as? PortionDraft.Ok)?.ingredients
            log(DishMapper.toStored(entity), portion, mealType, dishId, refs?.let(IngredientsJson::encode))
        }.also(::rememberWrite)

    /**
     * „Zjadłem 1 saszetkę” — produkt liczony w porcjach (suplement): wpis do dziennika = liczba porcji × wartości na jedną porcję (kcal, makro, mikro, flagi braków jak przy daniach).
     * Wartości na porcję żyją w kolumnach produktu (bez wagi i bez przeliczania na 100 g); silnik dań liczy je jako „100 jednostek = 1 porcja” tylko wewnętrznie.
     */
    suspend fun logProductPortions(
        productId: Long, count: Double, mealType: MealType?, expected: ProductData? = null
    ): LogMealResult = dishes.logTransaction {
        val current = products.get(productId) ?: return@logTransaction LogMealResult.Rejected("Nie ma już takiego produktu.")
        if (expected != null && !expected.matchesScanSelection(current)) return@logTransaction previewChanged()
        logPortions(current, count, mealType)
    }.also(::rememberWrite)

    private fun previewChanged() = LogMealResult.Rejected("Dane produktu zmieniły się. Sprawdź wartości i potwierdź ponownie.")

    private fun portionDraft(p: ProductData, count: Double): DishDraft {
        val scaled = Ingredient(p.id, p.displayName, ScannerDiary.UNITS_PER_PORTION * count, p.nutrients, p.confirmed, p.micro, p.source)
        return DishDraft(p.displayName, listOf(scaled), null)
    }

    private suspend fun logPortions(p: ProductData, count: Double, mealType: MealType?): LogMealResult {
        if (!p.portionBased) return LogMealResult.Rejected("„${p.displayName}” jest liczony w gramach — dodaj go przez dania albo Kuchnię.")
        if (!count.isFinite() || count <= 0.0) return LogMealResult.Rejected("Liczba porcji musi być większa od 0.")
        if (count > ScannerDiary.MAX_PORTIONS) return LogMealResult.Rejected("Za dużo porcji naraz (max ${ScannerDiary.MAX_PORTIONS.toInt()}) — sprawdź liczbę.")
        // Tylko ta ścieżka przyjmuje liczbę porcji. Nie przepuszczamy ich przez resolver gramów.
        return when (val calc = DishCalc.compute(portionDraft(p, count))) {
            is DishCalculation.Invalid -> LogMealResult.Rejected(calc.messages.joinToString(" "))
            is DishCalculation.Unknown -> LogMealResult.Rejected("Nie znam wartości produktu „${p.displayName}”.")
            is DishCalculation.Ok -> {
                val stored = PortionCalc.storedFrom(calc, p.displayName)
                val ok = PortionCalc.byGrams(stored, stored.weightG.toDouble(), mealType) as? PortionResult.Ok ?: return LogMealResult.Rejected("Nie udało się policzyć porcji.")
                val label = p.portionLabel?.takeIf { it.isNotBlank() } ?: "porcja"
                val entry = ok.entry.copy(description = "${p.displayName}: ${fmtCount(count)} × $label")
                val now = clock()
                insert(entry, now)
            }
        }
    }

    private fun fmtCount(v: Double) = v.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')

    /** Posiłek ze szkicu bez zapisywania dania („dodaj jako moje śniadanie”); [eatenGrams] null = zjedzone całe. */
    suspend fun logDraft(
        spec: DishSpec, mealType: MealType, eatenGrams: Double? = null, description: String? = null,
        expectedProducts: Map<Long, ProductData>? = null,
        confirmation: MealConfirmation? = null
    ): LogMealResult = dishes.logTransaction {
        confirmation?.rejection()?.let { return@logTransaction LogMealResult.Rejected(it) }
        if (expectedProducts != null && spec.ingredients.any { ref ->
                val id = ref.productId
                id == null || id !in expectedProducts || products.get(id) != expectedProducts[id]
            }) {
            return@logTransaction LogMealResult.Rejected("Dane produktu zmieniły się. Sprawdź wartości i potwierdź ponownie.")
        }
        when (val calc = DishCalc.compute(draftOf(spec))) {
            is DishCalculation.Invalid -> LogMealResult.Rejected(calc.messages.joinToString(" "))
            is DishCalculation.Unknown -> LogMealResult.Rejected("Nie znam produktów: ${calc.ingredients.joinToString()} — dodaj je do bazy produktów.")
            is DishCalculation.Ok -> {
                val stored = PortionCalc.storedFrom(calc, spec.name.ifBlank { "Posiłek" })
                val eaten = eatenGrams ?: stored.weightG.toDouble()
                val fraction = if (stored.weightG > 0) (eaten / stored.weightG).coerceIn(0.0, 1.0) else 1.0
                val refsJson = IngredientsJson.encode(spec.ingredients.map { it.copy(grams = Math.round(it.grams * fraction * 10.0) / 10.0) }.filter { it.grams > 0.0 })
                log(stored, PortionSpec.Grams(eaten), mealType, null, refsJson, description).also { result ->
                    if (result is LogMealResult.Logged) confirmation?.record(result.snapshot)
                }
            }
        }
    }.also(::rememberWrite)

    /** Podgląd wpisu z JEDNEGO produktu ze skanera: te same sumy co zapis (ten sam [DishCalc]); [unconfirmed] = produkt z OFF „do potwierdzenia” (znacznik „!” w wpisie). */
    data class ProductPreview(val macros: Macros, val unconfirmed: Boolean, val microIncomplete: Boolean)

    private suspend fun singleProduct(productId: Long, grams: Double): Pair<ProductData, DishSpec>? {
        val p = products.get(productId) ?: return null
        return p to DishSpec(p.displayName, listOf(IngredientRef(p.id, p.displayName, grams)))
    }

    /** Podgląd kcal/B/T/W dla [grams] produktu [productId] (dla produktu porcjowego: 100 jednostek = 1 porcja, jak [logProductPortions]); null = nie da się policzyć. */
    suspend fun previewProduct(productId: Long, grams: Double): ProductPreview? {
        if (!grams.isFinite() || grams <= 0.0) return null
        return previewTransientProduct(products.get(productId) ?: return null, grams)
    }

    /** Podgląd dokładnie tej karty, którą widzi użytkownik. Jednostki porcji wynikają z decyzji skanera. */
    fun previewTransientProduct(product: ProductData, grams: Double): ProductPreview? {
        if (!grams.isFinite() || grams <= 0.0) return null
        if (product.portionBased) {
            val count = grams / ScannerDiary.UNITS_PER_PORTION
            if (count > ScannerDiary.MAX_PORTIONS) return null
            return preview(portionDraft(product, count))
        }
        val draft = DishDraft(
            name = product.name,
            ingredients = listOf(
                Ingredient(
                    product.id.takeIf { it != 0L },
                    product.name,
                    grams,
                    product.nutrients,
                    product.confirmed,
                    product.micro,
                    product.source
                )
            ),
            cookedWeightG = null,
            portions = null
        )
        return preview(draft)
    }

    private fun preview(draft: DishDraft): ProductPreview? {
        val calc = DishCalc.compute(draft) as? DishCalculation.Ok ?: return null
        return ProductPreview(calc.totals.macros, !calc.allProductsConfirmed, calc.totals.micros.incomplete)
    }

    /**
     * Dodanie produktu ze skanera/wyszukiwania do dziennika (2f3): jednoskładnikowe danie BEZ zapisywania dania, ta sama droga co zapis z Kuchni ([logDraft]); czas wpisu = teraz (tylko dziś).
     * Produkt z OFF „do potwierdzenia” dozwolony (wpis ma znacznik „!”), ale produkt z ostrzeżeniem o odchyleniu od typowej wartości (decyzja 108) jest ODRZUCANY do potwierdzenia z opakowaniem.
     */
    suspend fun logProductGrams(
        productId: Long, grams: Double, mealType: MealType, expected: ProductData? = null
    ): LogMealResult {
        val (p, spec) = singleProduct(productId, grams) ?: return LogMealResult.Rejected("Nie ma już takiego produktu (został usunięty).")
        if (expected != null && !expected.matchesScanSelection(p)) return previewChanged()
        if (p.portionBased) return LogMealResult.Rejected("„${p.displayName}” jest liczony w porcjach — podaj liczbę porcji.")
        if (!grams.isFinite() || grams <= 0.0) return LogMealResult.Rejected("Podaj ilość większą od 0.")
        if (grams > MAX_SCAN_GRAMS) return LogMealResult.Rejected("Za duża ilość (max ${MAX_SCAN_GRAMS.toInt()} g) — sprawdź wartość.")
        TypicalDeviation.check(p)?.let { return LogMealResult.Rejected("„${p.displayName}” ${it.message}. Potwierdź liczby z opakowaniem, zanim dodasz do dziennika.") }
        return logDraft(spec, mealType, description = com.bioos.domain.nutrition.ProductLogTitle.format(p.displayName, grams),
            expectedProducts = mapOf(productId to p))
    }

    private suspend fun insert(entry: MealEntry, now: Long, ingredients: String? = null): LogMealResult.Logged {
        val row = DishMapper.toLog(entry, DayKeys.of(now), now).copy(ingredientsJson = ingredients)
        val id = dishes.insertLog(row)
        return LogMealResult.Logged(id, entry, row.copy(id = id))
    }

    // Potwierdzenia tylko z bieżącego procesu. Wygaśnięcie potwierdzenia zawsze blokuje usunięcie.
    private val receipts = object : LinkedHashMap<Long, NutritionLogEntity>() {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, NutritionLogEntity>?) = size > 64
    }

    private fun rememberWrite(result: LogMealResult) {
        if (result is LogMealResult.Logged) synchronized(receipts) { receipts[result.logId] = result.snapshot }
    }

    /** Porównanie całego zapisanego wiersza i usunięcie odbywają się w jednej transakcji Room. */
    suspend fun undoLog(logId: Long): Boolean {
        val expected = synchronized(receipts) { receipts[logId] } ?: return false
        if (expected.estimateSource != EstimateSource.DATABASE) return false
        val removed = dishes.transaction {
            if (dishes.getLog(logId) != expected) return@transaction false
            dishes.deleteLog(logId)
            true
        }
        synchronized(receipts) { receipts.remove(logId, expected) }
        return removed
    }

    private suspend fun log(stored: StoredDish, portion: PortionSpec, mealType: MealType?, dishId: Long? = null, ingredientsJson: String? = null, description: String? = null): LogMealResult {
        val result = when (portion) {
            is PortionSpec.Grams -> PortionCalc.byGrams(stored, portion.grams, mealType)
            is PortionSpec.Portions -> PortionCalc.byPortions(stored, portion.count, mealType)
        }
        return when (result) {
            is PortionResult.Error -> LogMealResult.Rejected(result.message)
            is PortionResult.Ok -> {
                val now = clock()
                // opis wpisu: domyślnie z silnika dań; ścieżka ze skanera podaje własny, krótki (tylko ona)
                val entry = if (description != null) result.entry.copy(description = description) else result.entry
                val logged = insert(entry, now, ingredientsJson)
                dishId?.let { dishes.markUsed(it, now) }
                logged
            }
        }
    }
}

private const val MAX_SCAN_GRAMS = 10_000.0

/** Domain ↔ Room dla dań i wpisów dziennika. */
object DishMapper {
    fun toEntity(c: DishCalculation.Ok, spec: DishSpec, id: Long): SavedDishEntity {
        val s = PortionCalc.storedFrom(c, spec.name.trim())
        return SavedDishEntity(
            id = id, dishName = s.name, exact = s.exact,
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
        name = e.dishName, weightG = e.totalWeightGrams, exact = e.exact,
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

    private fun fmt(v: Double) = if (v == Math.floor(v)) v.toLong().toString() else "%.1f".format(java.util.Locale.US, v).replace('.', ',')
}
