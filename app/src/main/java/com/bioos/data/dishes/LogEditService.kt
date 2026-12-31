package com.bioos.data.dishes

import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.products.ProductData
import com.bioos.domain.nutrition.DiaryEnergy
import kotlin.math.roundToInt

enum class PortionEnergySource { LABEL, MACROS }

data class PortionEnergyOptions(val labelKcal: Int, val macroKcal: Int, val source: PortionEnergySource) {
    fun kcalFor(choice: PortionEnergySource) = if (choice == PortionEnergySource.LABEL) labelKcal else macroKcal
}

/** Składnik wpisu do edycji: odwołanie zapisane przy wpisie + czy produkt nadal istnieje w bazie. */
data class EditLine(val ref: IngredientRef, val productKnown: Boolean, val displayName: String)

/** Podgląd sum wpisu po zmianach (bez zapisu): liczy ten sam silnik co zapis. */
sealed class LogEditPreview {
    data class Ok(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val kcalBefore: Int,
                  val energyOptions: PortionEnergyOptions? = null,
                  internal val originalRow: NutritionLogEntity? = null,
                  internal val ingredients: List<IngredientRef> = emptyList(),
                  internal val cards: Map<Long, ProductData?> = emptyMap()) : LogEditPreview()
    data class Rejected(val message: String) : LogEditPreview()
}

sealed class LogEditResult {
    data class Ok(val entry: NutritionLogEntity, val kcalBefore: Int, val kcalAfter: Int) : LogEditResult()
    data class Rejected(val message: String) : LogEditResult()
}

/**
 * Edycja składników wpisu dziennika (v35): zmiana gramatury i ponowny wybór produktu BEZ wpisywania liczb. Sumy liczy WYŁĄCZNIE silnik dań (`DishCalc` + `PortionCalc`, jedno źródło prawdy);
 * wpis zachowuje identyfikator, czas, dzień, opis i typ posiłku. Wpis bez zapisanych składników (ręczny, szacunek AI, sprzed v35) nie jest przeliczany — tylko „Popraw liczby”.
 */
class LogEditService(private val dishes: DishStore, private val dishService: DishService) {
    suspend fun load(logId: Long): List<EditLine>? {
        val log = dishes.getLog(logId) ?: return null
        val refs = IngredientsJson.decode(log.ingredientsJson)?.takeIf { it.isNotEmpty() } ?: return null
        val resolved = dishService.resolve(refs)
        return refs.mapIndexed { i, r -> EditLine(r, resolved[i].nutrients != null, resolved[i].name) }
    }

    /** Wspólne liczenie dla zapisu i podglądu: walidacja + silnik dań. Zwraca nowy wpis (jeszcze niezapisany) albo komunikat. */
    private suspend fun build(log: NutritionLogEntity, refs: List<IngredientRef>, refreshWhole: Boolean = true): Pair<NutritionLogEntity?, String?> {
        if (log.ingredientsJson.isNullOrBlank()) return null to "Ten wpis nie ma zapisanych składników — popraw liczby ręcznie (przycisk „Popraw liczby”)."
        if (refs.isEmpty()) return null to "Wpis musi mieć co najmniej jeden składnik (cały wpis możesz usunąć)."
        if (refs.any { !it.grams.isFinite() || it.grams <= 0.0 }) return null to "Gramatura każdego składnika musi być większa od 0."
        if (refs.any { it.grams > MAX_INGREDIENT_G }) return null to "Gramatura składnika nie może przekraczać ${MAX_INGREDIENT_G.toInt()} g."
        val draft = DishDraft(log.mealDescription, dishService.resolve(refs), cookedWeightG = null, portions = null)
        val calc = when (val c = DishCalc.compute(draft)) {
            is DishCalculation.Ok -> c
            is DishCalculation.Unknown -> return null to "Nie znam produktów: ${c.ingredients.joinToString()} — wybierz produkt z bazy."
            is DishCalculation.Invalid -> return null to c.messages.joinToString(" ")
        }
        val stored = PortionCalc.storedFrom(calc, log.mealDescription.ifBlank { "Posiłek" })
        val entry = when (val r = PortionCalc.byGrams(stored, stored.weightG.toDouble(), MealType.fromId(log.mealType))) {
            is PortionResult.Ok -> r.entry
            is PortionResult.Error -> return null to r.message
        }
        val fresh = DishMapper.toLog(entry, log.dayKey, log.timestampMs)
        val title = com.bioos.domain.nutrition.ProductLogTitle.current(log, refs, refreshWhole)
        val updated = fresh.copy(id = log.id, mealDescription = title, mealType = log.mealType, needsAiSync = false, ingredientsJson = IngredientsJson.encode(refs))
        val keepMacroEnergy = DiaryEnergy.original(log) != null && DiaryEnergy.productId(log) == DiaryEnergy.productId(updated)
        return (if (keepMacroEnergy) DiaryEnergy.fromMacros(updated) else updated) to null
    }

    /** Zapisuje nowy skład wpisu. [refs] = pełna lista (gramatura i produkty już poprawione). */
    internal data class CopyPreview(val row: NutritionLogEntity, val refs: List<IngredientRef>, val cards: Map<Long, ProductData?>)

    /** Ten sam przelicznik co przy edycji, bez zapisu ani zmiany wczorajszego wpisu. */
    internal suspend fun previewCopy(row: NutritionLogEntity, refs: List<IngredientRef>): CopyPreview? {
        if (refs.size !in 1..com.bioos.domain.nutrition.LogAdd.MAX_INGREDIENTS) return null
        val cards = dishService.cards(refs)
        if (refs.any { cards[it.productId]?.name != it.name }) return null
        val updated = build(row, refs).first ?: return null
        return CopyPreview(updated, refs.toList(), cards)
    }

    suspend fun save(logId: Long, refs: List<IngredientRef>): LogEditResult = dishes.transaction {
        saveCurrent(logId, refs)
    }

    private suspend fun saveCurrent(logId: Long, refs: List<IngredientRef>): LogEditResult {
        val log = dishes.getLog(logId) ?: return LogEditResult.Rejected("Nie ma już tego wpisu (został usunięty).")
        val (updated, err) = build(log, refs, refreshWhole = false)
        if (updated == null) return LogEditResult.Rejected(err ?: "Nie udało się przeliczyć wpisu.")
        dishes.updateLog(updated)
        return LogEditResult.Ok(updated, log.calories, updated.calories)
    }

    /**
     * Zapis edycji wpisu w JEDNYM zapisie (2e2): nowy skład ([refs], null = bez zmiany składników — liczby nie są wtedy ruszane) i/albo zmiana typu posiłku i godziny ([meta]).
     * Typ i godzina zmieniają WYŁĄCZNIE pola `mealType` i `timestampMs` ([com.bioos.domain.nutrition.LogMeta]); `dayKey`, kcal/makro/mikro i opis zostają.
     * Błąd któregokolwiek elementu = nic nie jest zapisane.
     */
    suspend fun saveEdit(logId: Long, refs: List<IngredientRef>?, meta: com.bioos.domain.nutrition.LogMetaEdit?, nowMs: Long, zone: java.time.ZoneId = java.time.ZoneId.systemDefault(),
                         energySource: PortionEnergySource? = null, expectedPreview: LogEditPreview.Ok? = null): LogEditResult = dishes.transaction {
        saveCurrentEdit(logId, refs, meta, nowMs, zone, energySource, expectedPreview)
    }

    private suspend fun saveCurrentEdit(
        logId: Long, refs: List<IngredientRef>?, meta: com.bioos.domain.nutrition.LogMetaEdit?, nowMs: Long,
        zone: java.time.ZoneId, energySource: PortionEnergySource?, expectedPreview: LogEditPreview.Ok?
    ): LogEditResult {
        val log = dishes.getLog(logId) ?: return LogEditResult.Rejected("Nie ma już tego wpisu (został usunięty).")
        var updated = log
        if ((refs != null || energySource != null) && !com.bioos.domain.nutrition.LogMeta.isToday(log.dayKey, nowMs, zone))
            return LogEditResult.Rejected("Porcję i źródło kcal można zmieniać tylko we wpisach z dzisiaj.")
        if (refs != null) {
            // składniki (zmiana gramatury, ponowny wybór produktu, dodanie nowego składnika — 2e3) tylko we wpisach z dzisiaj (decyzja 113)
            if (refs.size > com.bioos.domain.nutrition.LogAdd.MAX_INGREDIENTS) return LogEditResult.Rejected("Wpis może mieć najwyżej ${com.bioos.domain.nutrition.LogAdd.MAX_INGREDIENTS} składników.")
            // Without a reviewed preview the legacy API preserves the original
            // whole-dish description. The diary still projects its current weight.
            val (built, err) = build(log, refs, refreshWhole = expectedPreview != null)
            if (built == null) return LogEditResult.Rejected(err ?: "Nie udało się przeliczyć wpisu.")
            updated = built
        }
        if (energySource != null || expectedPreview != null) {
            val current = previewOf(updated, log)
            if (expectedPreview != null && current != expectedPreview)
                return LogEditResult.Rejected("Dane zmieniły się. Otwórz wpis ponownie, aby sprawdzić aktualne wartości.")
            if (energySource != null) {
                val options = current.energyOptions ?: return LogEditResult.Rejected("Wybór źródła kcal jest niedostępny dla tej porcji.")
                if (energySource != options.source) updated = when (energySource) {
                    PortionEnergySource.LABEL -> DiaryEnergy.fromLabel(updated, options.labelKcal)
                    PortionEnergySource.MACROS -> DiaryEnergy.fromMacros(updated)
                }
            }
        }
        if (meta != null) {
            when (val m = com.bioos.domain.nutrition.LogMeta.apply(log.dayKey, log.timestampMs, log.mealType, meta, nowMs, zone)) {
                is com.bioos.domain.nutrition.LogMetaResult.Rejected -> return LogEditResult.Rejected(m.message)
                is com.bioos.domain.nutrition.LogMetaResult.Ok -> updated = updated.copy(mealType = m.mealTypeId, timestampMs = m.timestampMs)
            }
        }
        if (updated != log) dishes.updateLog(updated)
        return LogEditResult.Ok(updated, log.calories, updated.calories)
    }

    /** „Razem po zmianach”: sumy wpisu dla [refs] bez zapisu (ten sam silnik co [save], żadnych własnych obliczeń). */
    suspend fun preview(logId: Long, refs: List<IngredientRef>?): LogEditPreview = dishes.transaction {
        previewCurrent(logId, refs)
    }

    private suspend fun previewCurrent(logId: Long, refs: List<IngredientRef>?): LogEditPreview {
        val log = dishes.getLog(logId) ?: return LogEditPreview.Rejected("Nie ma już tego wpisu (został usunięty).")
        if (refs == null) return previewOf(log, log)
        val (updated, err) = build(log, refs)
        return if (updated == null) LogEditPreview.Rejected(err ?: "Nie udało się przeliczyć wpisu.")
        else previewOf(updated, log)
    }

    private suspend fun previewOf(row: NutritionLogEntity, before: NutritionLogEntity): LogEditPreview.Ok {
        val refs = IngredientsJson.decode(row.ingredientsJson).orEmpty()
        val cards = dishService.cards(refs)
        val original = DiaryEnergy.original(row)
        val mismatch = DiaryEnergy.mismatch(row)
        val options = when {
            original != null -> PortionEnergyOptions(original, row.calories, PortionEnergySource.MACROS)
            mismatch != null && DiaryEnergy.productId(row) != null -> {
                if (DiaryEnergy.isLabel(refs.singleOrNull()?.productId?.let { cards[it]?.source }))
                    PortionEnergyOptions(row.calories, mismatch.roundToInt(), PortionEnergySource.LABEL) else null
            }
            else -> null
        }
        return LogEditPreview.Ok(row.calories, row.proteinG, row.fatG, row.carbsG, before.calories, options, before, refs, cards)
    }

    /** Zmiana gramatury jednego składnika. */
    suspend fun changeGrams(logId: Long, index: Int, grams: Double): LogEditResult {
        val refs = IngredientsJson.decode(dishes.getLog(logId)?.ingredientsJson) ?: return LogEditResult.Rejected("Ten wpis nie ma zapisanych składników.")
        if (index !in refs.indices) return LogEditResult.Rejected("Nie ma takiego składnika.")
        return save(logId, refs.toMutableList().also { it[index] = it[index].copy(grams = grams) })
    }

    /** Ponowny wybór produktu dla składnika: gramatura zostaje, zmienia się produkt (liczby z jego danych). */
    suspend fun replaceProduct(logId: Long, index: Int, product: ProductData): LogEditResult {
        val refs = IngredientsJson.decode(dishes.getLog(logId)?.ingredientsJson) ?: return LogEditResult.Rejected("Ten wpis nie ma zapisanych składników.")
        if (index !in refs.indices) return LogEditResult.Rejected("Nie ma takiego składnika.")
        val old = refs[index]
        return save(logId, refs.toMutableList().also { it[index] = it[index].copy(productId = product.id, name = product.displayName) }).also { r ->
            if (r is LogEditResult.Ok && old.productId != product.id) com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.JOURNAL, old.name, com.bioos.domain.quality.OriginalStatus.SURE, old.productId, null,
                com.bioos.domain.quality.ChosenKind.PRODUCT, product.id, product.source, com.bioos.domain.ingredients.ProductRefs.of(product), product.name, originalName = old.name)
        }
    }

    /** Usunięcie jednego składnika (ostatniego nie wolno — wtedy usuwa się cały wpis). */
    suspend fun removeIngredient(logId: Long, index: Int): LogEditResult {
        val refs = IngredientsJson.decode(dishes.getLog(logId)?.ingredientsJson) ?: return LogEditResult.Rejected("Ten wpis nie ma zapisanych składników.")
        if (index !in refs.indices) return LogEditResult.Rejected("Nie ma takiego składnika.")
        val old = refs[index]
        return save(logId, refs.toMutableList().also { it.removeAt(index) }).also { r ->
            if (r is LogEditResult.Ok) com.bioos.domain.quality.CorrectionRecorder.correction(com.bioos.domain.quality.CorrectionContext.JOURNAL, old.name, com.bioos.domain.quality.OriginalStatus.SURE, old.productId, null, com.bioos.domain.quality.ChosenKind.REMOVED, originalName = old.name)
        }
    }

    private companion object { const val MAX_INGREDIENT_G = 5000.0 }
}
