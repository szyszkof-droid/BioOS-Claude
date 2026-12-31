package com.bioos.domain.nutrition

import android.content.SharedPreferences
import com.bioos.core.ai.GeneratedDayMeal
import com.bioos.core.ai.GeneratedFullDayMenu
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.dishes.MealEntry
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.kitchen.IngredientDictation
import com.bioos.domain.micro.Micro
import com.bioos.domain.products.ProductData
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt

/** Zapisany na dany dzień wygenerowany jadłospis AI oraz propozycja pojedynczego posiłku. */
data class AiMenuDaySnapshot(
    val dayKey: String,
    val menu: GeneratedFullDayMenu? = null,
    val mealSuggestion: String = ""
)

/** Czysto-kotlinowy kodek JSON do utrwalania jadłospisu AI i pojedynczej propozycji posiłku na cały dzień. */
object AiMenuCacheCodec {
    fun encode(snapshot: AiMenuDaySnapshot): String {
        val root = JSONObject()
            .put("dayKey", snapshot.dayKey)
            .put("mealSuggestion", snapshot.mealSuggestion)
        snapshot.menu?.let { m ->
            val menuObj = JSONObject()
                .put("isVegetarian", m.isVegetarian)
                .put("shoppingList", m.shoppingList)
                .put("estimateSource", m.estimateSource)
            val mealsArr = JSONArray()
            m.meals.forEach { meal ->
                val missingArr = JSONArray()
                meal.missingMicro.forEach { missingArr.put(it.name) }
                mealsArr.put(
                    JSONObject()
                        .put("slot", meal.slot)
                        .put("title", meal.title)
                        .put("ingredients", meal.ingredients)
                        .put("calories", meal.calories)
                        .put("proteinG", meal.proteinG)
                        .put("fatG", meal.fatG)
                        .put("carbsG", meal.carbsG)
                        .put("potassiumMg", meal.potassiumMg)
                        .put("magnesiumMg", meal.magnesiumMg)
                        .put("zincMg", meal.zincMg.toDouble())
                        .put("seleniumMcg", meal.seleniumMcg)
                        .put("missingMicro", missingArr)
                )
            }
            menuObj.put("meals", mealsArr)
            root.put("menu", menuObj)
        }
        return root.toString()
    }

    fun decode(raw: String?, expectedDayKey: String): AiMenuDaySnapshot {
        if (raw.isNullOrBlank()) return AiMenuDaySnapshot(expectedDayKey)
        return runCatching {
            val root = JSONObject(raw)
            if (root.optString("dayKey") != expectedDayKey) return AiMenuDaySnapshot(expectedDayKey)
            val suggestion = root.optString("mealSuggestion", "")
            val menuObj = root.optJSONObject("menu")
            val menu = if (menuObj != null) {
                val mealsArr = menuObj.optJSONArray("meals") ?: JSONArray()
                val meals = buildList {
                    for (i in 0 until mealsArr.length()) {
                        val o = mealsArr.optJSONObject(i) ?: continue
                        val missingArr = o.optJSONArray("missingMicro")
                        val missing = buildSet {
                            if (missingArr != null) {
                                for (j in 0 until missingArr.length()) {
                                    runCatching { Micro.valueOf(missingArr.optString(j)) }.getOrNull()?.let(::add)
                                }
                            }
                        }
                        add(
                            GeneratedDayMeal(
                                slot = o.optString("slot"),
                                title = o.optString("title"),
                                ingredients = AiMenuIngredients.normalizeIngredientsString(o.optString("ingredients")),
                                calories = o.optInt("calories"),
                                proteinG = o.optInt("proteinG"),
                                fatG = o.optInt("fatG"),
                                carbsG = o.optInt("carbsG"),
                                potassiumMg = o.optInt("potassiumMg"),
                                magnesiumMg = o.optInt("magnesiumMg"),
                                zincMg = o.optDouble("zincMg", 0.0).toFloat(),
                                seleniumMcg = o.optInt("seleniumMcg"),
                                missingMicro = missing
                            )
                        )
                    }
                }
                if (meals.isEmpty()) null else GeneratedFullDayMenu(
                    isVegetarian = menuObj.optBoolean("isVegetarian", false),
                    meals = meals,
                    shoppingList = menuObj.optString("shoppingList", ""),
                    estimateSource = menuObj.optString("estimateSource", EstimateSource.AI)
                )
            } else null
            AiMenuDaySnapshot(dayKey = expectedDayKey, menu = menu, mealSuggestion = suggestion)
        }.getOrDefault(AiMenuDaySnapshot(expectedDayKey))
    }
}

/** Trwały magazyn wygenerowanego jadłospisu AI i pojedynczej propozycji na dany dzień (SharedPreferences). */
class AiMenuDayStore(private val prefs: SharedPreferences) {
    companion object {
        private const val KEY_SNAPSHOT = "ai_menu_day_snapshot_v1"
    }

    fun load(dayKey: String): AiMenuDaySnapshot =
        AiMenuCacheCodec.decode(prefs.getString(KEY_SNAPSHOT, null), dayKey)

    fun saveMenu(dayKey: String, menu: GeneratedFullDayMenu?) {
        val current = load(dayKey)
        save(current.copy(dayKey = dayKey, menu = menu))
    }

    fun saveSuggestion(dayKey: String, suggestion: String) {
        val current = load(dayKey)
        save(current.copy(dayKey = dayKey, mealSuggestion = suggestion))
    }

    private fun save(snapshot: AiMenuDaySnapshot) {
        prefs.edit().putString(KEY_SNAPSHOT, AiMenuCacheCodec.encode(snapshot)).apply()
    }
}

enum class AmountCorrection { NONE, APPLIED, NEEDS_UNIT }

/** Jeden składnik z posiłku wygenerowanego przez AI — może zostać opisem szacowanym lub zostać podmieniony na produkt z bazy. */
data class EditableMenuIngredient(
    val id: Int,
    val rawText: String,
    val gramsText: String = "",
    val product: ProductData? = null,
    val localCandidates: List<ProductData> = emptyList(),
    val correction: AmountCorrection = AmountCorrection.NONE,
    val previewCatalogId: Long? = null,
    val conflict: String? = null,
    val manualGrams: Boolean = false,
    // Source ambiguity belongs to this position even if a neighboring row is deleted.
    val needsScopeConfirmation: Boolean = false
) {
    internal fun requireScopeChoice(): EditableMenuIngredient = copy(
        needsScopeConfirmation = true, product = null, previewCatalogId = null,
        localCandidates = product?.let { listOf(it) } ?: localCandidates,
        conflict = conflict ?: "Sprawdź początek wypowiedzi. Jeśli chcesz dodać ten składnik, wybierz go z listy."
    )

    internal fun editDescription(text: String) = copy(
        rawText = text, gramsText = "", manualGrams = false, product = null, localCandidates = emptyList(),
        previewCatalogId = null, conflict = null
    ).let { if (needsScopeConfirmation) it.requireScopeChoice() else it }

    fun editGrams(value: String) = copy(gramsText = value, manualGrams = true)

    val parsedGrams: Double?
        get() = gramsText.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 && it <= 5000.0 }

    val isDbMatched: Boolean
        get() = !needsScopeConfirmation && product != null && !product.portionBased && conflict == null && parsedGrams != null

    /** Edycja opisu może ponownie usunąć jednostkę. Sprawdzamy bieżący tekst, bez trwałego odblokowania. */
    val needsUnitConfirmation: Boolean
        get() {
            if (correction != AmountCorrection.NEEDS_UNIT) return false
            val parsed = IngredientDictation.parse(rawText)
            val grams = parsed.entries.singleOrNull()?.amount?.quantity?.grams
            return parsed.leadingFix != null || parsed.unrecognized.isNotEmpty() ||
                grams == null || !grams.isFinite() || grams <= 0.0 || grams > 5000.0
        }
}

/** Dokładne makro i mikro policzone w kodzie dla jednego lub wielu produktów z bazy. */
data class ExactIngredientMacros(
    val kcal: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int,
    val fiberG: Int,
    val potassiumMg: Int,
    val magnesiumMg: Int,
    val sodiumMg: Int,
    val zincMg: Float,
    val seleniumMcg: Int,
    val vitaminDIu: Int,
    val omega3Mg: Int
)

/** Orientacyjne makro wyczytane wprost z pokazanej użytkownikowi opcji posiłku AI. */
data class ApproxMealMacros(
    val kcal: Int,
    val proteinG: Int,
    val fatG: Int,
    val carbsG: Int
)

/** Jedna wyodrębniona opcja z tekstowej propozycji pojedynczego posiłku AI. */
data class SuggestedMealOption(
    val title: String,
    val details: String,
    val ingredientsText: String,
    val approxMacros: ApproxMealMacros? = null
)

object AiMenuIngredients {
    private val gramUnitRegex = Regex("""(?i)(\d+(?:[.,]\d+)?)\s*(g|gr|gram(?:ów|y)?|kg|dag|ml)\b""")
    private val pieceHintRegex = Regex("""(?i)\b(\d+(?:[.,]\d+)?)\s*(szt\.?|jajk[aouię]?|jaj(?:a|ek)?|kromk[aię]?|łyżk[aię]?|łyżeczk[aię]?|plasterk[iówa]?|szklank[aię]?)\b""")
    private val leadingQtyStrip = Regex(
        """(?i)^\s*(?:ok\.?\s*)?\d+(?:[.,]\d+)?(?:\s*[-–]\s*\d+(?:[.,]\d+)?)?\s*(?:(?:g|gr|gram(?:ów|y)?|kg|ml|l|szt\.?|kromk[aię]?|łyżk[aię]?|łyżeczk[aię]?|szklank[aię]?|plasterk[iówa]?|opak\.?|opakowani[ae]?|garś[ćc]i?|porcj[aię]?)(?!\p{L}))?\s*"""
    )

    /**
     * Dzieli opis składników (np. "3 jajka, 2 kromki chleba żytniego, 10g masła, 100g twarogu")
     * lub pełny opis wpisu ("Śniadanie: Jajecznica (3 jajka, 10g masła)") na listę edytowalnych składników.
     */
    /** Rozpakowuje surową tablicę JSON (np. ["4 jajka","10g masła"]) do czystego tekstu rozdzielonego przecinkami. */
    fun normalizeIngredientsString(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
            val arr = runCatching { JSONArray(trimmed) }.getOrNull()
            if (arr != null) {
                val items = buildList {
                    for (i in 0 until arr.length()) {
                        val s = arr.optString(i).trim()
                        if (s.isNotEmpty()) add(s)
                    }
                }
                if (items.isNotEmpty()) return items.joinToString(", ")
            }
        }
        return trimmed
    }

    fun splitIngredients(raw: String): List<EditableMenuIngredient> {
        val cleaned = normalizeIngredientsString(extractCoreIngredientsText(raw))
        if (cleaned.isBlank()) return emptyList()
        val parts = IngredientDictation.normalizeFractions(cleaned)
            .split(IngredientDictation.listSeparator)
            .map { it.trim().trimStart('-', '*', '•', '"', '[').trimEnd('"', ']').trim() }
            .filter { it.isNotEmpty() }
        return parts.mapIndexed { idx, part ->
            EditableMenuIngredient(
                id = idx + 1,
                rawText = part,
                gramsText = extractGramsHint(part)
            )
        }
    }

    /** Wyciąga listę składników z opisu posiłku (np. "Śniadanie: Jajecznica (3 jajka, 10g masła)" → "3 jajka, 10g masła"). */
    fun extractCoreIngredientsText(raw: String): String {
        val trimmed = normalizeIngredientsString(raw)
        if (trimmed.isEmpty()) return ""
        val openIdx = trimmed.indexOf('(')
        val closeIdx = trimmed.lastIndexOf(')')
        if (openIdx >= 0 && closeIdx > openIdx) {
            val inside = normalizeIngredientsString(trimmed.substring(openIdx + 1, closeIdx))
            if (IngredientDictation.listSeparator.containsMatchIn(inside) || gramUnitRegex.containsMatchIn(inside)) {
                return inside
            }
        }
        val colonIdx = trimmed.indexOf(':')
        if (colonIdx in 1..32) {
            val after = normalizeIngredientsString(trimmed.substring(colonIdx + 1))
            if (IngredientDictation.listSeparator.containsMatchIn(after)) {
                return after
            }
        }
        return trimmed
    }

    // Procent porcji określa udział, a procent na etykiecie należy do nazwy produktu.
    private val servingShare = Regex("""(?i)^\s*(\d+(?:[.,]\d+)?)\s*(?:%|procent(?:a|ów|ow)?)\s+(?:całej\s+)?porcji\b\s*""")

    internal fun servingFactor(text: String): String? =
        servingShare.find(text)?.groupValues?.get(1)?.replace(',', '.')?.toBigDecimalOrNull()
            ?.movePointLeft(2)?.stripTrailingZeros()?.toPlainString()?.replace('.', ',')

    /** Podpowiada czystą nazwę do wyszukiwarki bazy produktów (np. "100g twarogu półtłustego" → "twarogu półtłustego"). */
    fun searchQueryFor(rawText: String): String {
        val stripped = rawText.trim()
            .replaceFirst(servingShare, "")
            .replace(leadingQtyStrip, "")
            .replace(Regex("""[()]"""), " ")
            .replace(gramUnitRegex, "")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '–', ':', ',', '.')
        return stripped.ifBlank { rawText.trim() }
    }

    /** Wyciąga wstępną gramaturę jako podpowiedź (g/ml lub szacunek ze sztuk/kromek), zawsze do edycji przez użytkownika. */
    fun extractGramsHint(rawText: String): String {
        if (servingFactor(rawText) != null) return ""
        val q = com.bioos.domain.dishes.QuantityParser.parse(IngredientDictation.normalizeFractions(rawText))
        q.grams?.takeIf { it.isFinite() && it > 0 }?.let { return formatGrams(it) }
        q.ml?.takeIf { it.isFinite() && it > 0 }?.let { return formatGrams(it) }
        val piece = pieceHintRegex.find(rawText)
        if (piece != null) {
            val count = piece.groupValues[1].replace(',', '.').toDoubleOrNull() ?: 1.0
            val unit = piece.groupValues[2].lowercase()
            val gramsPerUnit = when {
                unit.startsWith("jaj") -> 60.0
                unit.startsWith("kromk") -> 35.0
                unit.startsWith("łyżeczk") -> 5.0
                unit.startsWith("łyżk") -> 15.0
                unit.startsWith("szklank") -> 250.0
                unit.startsWith("plaster") -> 20.0
                else -> return ""
            }
            return formatGrams(count * gramsPerUnit)
        }
        return ""
    }

    fun formatGrams(grams: Double): String =
        if (kotlin.math.abs(grams - grams.roundToInt()) < 0.05) grams.roundToInt().toString()
        else String.format(java.util.Locale.US, "%.1f", grams)

    private val emptyMacros = ExactIngredientMacros(0, 0, 0, 0, 0, 0, 0, 0, 0f, 0, 0, 0)

    private fun MealEntry.exact() = ExactIngredientMacros(kcal, proteinG, fatG, carbsG, fiberG,
        potassiumMg, magnesiumMg, sodiumMg, zincMg, seleniumMcg, vitaminDIu, omega3Mg)

    private fun ingredient(product: ProductData, grams: Double): Ingredient {
        require(!product.portionBased) { "Podaj masę porcji przed przeliczeniem na gramy." }
        return Ingredient(product.id, product.displayName, grams, product.nutrients, product.confirmed,
            product.micro, product.source)
    }

    private fun wholeMeal(ingredients: List<Ingredient>, description: String): MealEntry {
        val calculation = DishCalc.compute(DishDraft(description, ingredients))
        check(calculation is DishCalculation.Ok) { "Sprawdź dane składników." }
        return PortionCalc.whole(calculation, description)
    }

    fun exactNutrients(product: ProductData, grams: Double): ExactIngredientMacros =
        if (grams.isFinite() && grams > 0) wholeMeal(listOf(ingredient(product, grams)), "").exact() else emptyMacros

    internal fun exactMeal(items: List<EditableMenuIngredient>, description: String): MealEntry {
        val ingredients = items.map {
            check(it.isDbMatched)
            ingredient(checkNotNull(it.product), checkNotNull(it.parsedGrams))
        }
        return wholeMeal(ingredients, description)
    }

    fun sumExactDbItems(items: List<EditableMenuIngredient>): ExactIngredientMacros {
        val valid = items.filter { it.isDbMatched }
        return if (valid.isEmpty()) emptyMacros else exactMeal(valid, "").exact()
    }

    /** Dopasowuje nazwę pory posiłku z menu AI do typu posiłku w Dzienniku. */
    fun inferMealTypeFromSlot(slot: String): String? {
        val s = slot.lowercase()
        return when {
            "drugie" in s -> MealType.SECOND_BREAKFAST.id
            "śniad" in s || "sniad" in s -> MealType.BREAKFAST.id
            "obiad" in s -> MealType.LUNCH.id
            "kolacj" in s -> MealType.DINNER.id
            "przekąs" in s || "przekas" in s || "potrening" in s -> MealType.SNACK.id
            else -> null
        }
    }

    /** Rozbija odpowiedź AI dla „Zasugeruj 1 posiłek” na konkretne opcje (np. Opcja 1 / Opcja 2) gotowe do dodania lub edycji z bazy. */
    fun parseSuggestedMeals(raw: String): List<SuggestedMealOption> {
        val text = raw.replace("\r\n", "\n").trim()
        if (text.isEmpty()) return emptyList()
        // Jeśli to komunikat błędu offline (brak AI), nie dzielimy na sztuczne opcje do dodania
        if (text.startsWith("Brak połączenia") || text.startsWith("Nie udało się")) return emptyList()

        val optionHeader = Regex("""(?im)^(?:#{1,4}\s*|\*{0,2})(Opcja\s*\d+[^\n]*)(?:\*{0,2})\s*$""")
        val matches = optionHeader.findAll(text).toList()
        if (matches.isEmpty()) {
            val firstLine = text.lines().firstOrNull { it.isNotBlank() }?.replace("**", "")?.trim().orEmpty()
            return listOf(
                SuggestedMealOption(
                    title = firstLine.take(64).ifBlank { "Propozycja posiłku AI" },
                    details = text,
                    ingredientsText = extractIngredientsLines(text),
                    approxMacros = extractApproxMacros(text)
                )
            )
        }
        return matches.mapIndexed { idx, m ->
            val start = m.range.last + 1
            val end = if (idx + 1 < matches.size) matches[idx + 1].range.first else text.length
            val body = text.substring(start, end).trim()
            val title = m.groupValues[1].replace("**", "").trim()
            SuggestedMealOption(
                title = title,
                details = body,
                ingredientsText = extractIngredientsLines(body).ifBlank { body },
                approxMacros = extractApproxMacros(body)
            )
        }.filter { it.details.isNotBlank() }
    }

    /** Wyciąga orientacyjne kcal i B/T/W bezpośrednio z tekstu opcji posiłku AI (gdy model je podał). */
    fun extractApproxMacros(body: String): ApproxMealMacros? {
        val clean = body.replace("**", "").replace("\r\n", "\n")
        val kcal = Regex("""(?i)(\d{2,4})\s*kcal\b""").find(clean)?.groupValues?.get(1)?.toIntOrNull() ?: return null
        if (kcal <= 0) return null

        fun findMacro(vararg patterns: Regex): Int? {
            for (r in patterns) {
                val v = r.find(clean)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
                if (v != null && v >= 0.0) return v.roundToInt()
            }
            return null
        }

        val prot = findMacro(
            Regex("""(?i)\b(?:białk[oa]|bialk[oa]|b)\s*[:=]\s*~?(\d+(?:[.,]\d+)?)\s*g?\b"""),
            Regex("""(?i)(\d+(?:[.,]\d+)?)\s*g\s*(?:białk|bialk)""")
        )
        val carbs = findMacro(
            Regex("""(?i)\b(?:węglowodan[yów]*|weglowodan[yów]*|węgle|wegle|w)\s*[:=]\s*~?(\d+(?:[.,]\d+)?)\s*g?\b"""),
            Regex("""(?i)(\d+(?:[.,]\d+)?)\s*g\s*(?:węgl|wegl)""")
        )
        val fat = findMacro(
            Regex("""(?i)\b(?:tłuszcz[eu]*|tluszcz[eu]*|t)\s*[:=]\s*~?(\d+(?:[.,]\d+)?)\s*g?\b"""),
            Regex("""(?i)(\d+(?:[.,]\d+)?)\s*g\s*(?:tłuszcz|tluszcz)""")
        )
        if (prot == null || carbs == null || fat == null) return null
        return ApproxMealMacros(kcal = kcal, proteinG = prot, fatG = fat, carbsG = carbs)
    }

    private fun isMetaLine(line: String): Boolean {
        val lower = line.lowercase()
        return "kcal" in lower ||
            lower.startsWith("orientacyjn") ||
            lower.startsWith("makro") ||
            lower.startsWith("przygotowan") ||
            lower.startsWith("czas:") ||
            lower.startsWith("sposób przygotowania") ||
            lower.startsWith("sposob przygotowania")
    }

    private fun extractIngredientsLines(body: String): String {
        val lines = body.lines().map { it.replace("**", "").trim() }.filter { it.isNotEmpty() }
        // 1. Sekcja po "Składniki:" (w tej samej linii albo w kolejnych liniach do Przygotowania/Makro)
        val ingIdx = lines.indexOfFirst { it.startsWith("Składniki:", ignoreCase = true) || it.startsWith("Skladniki:", ignoreCase = true) }
        if (ingIdx >= 0) {
            val inline = lines[ingIdx].substringAfter(":").trim()
            if (inline.isNotEmpty()) {
                return inline.split('·').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
            }
            val collected = mutableListOf<String>()
            for (i in (ingIdx + 1) until lines.size) {
                val l = lines[i]
                if (isMetaLine(l)) break
                val cleaned = l.trimStart('-', '*', '•', ' ').trim()
                if (cleaned.isNotEmpty()) collected += cleaned
            }
            if (collected.isNotEmpty()) return collected.joinToString(", ")
        }
        // 2. Wypunktowane składniki
        val bulletLines = lines.filter {
            (it.startsWith("-") || it.startsWith("*") || it.startsWith("•")) && !isMetaLine(it)
        }.map { it.trimStart('-', '*', '•', ' ').trim() }.filter { it.isNotEmpty() }
        if (bulletLines.isNotEmpty()) return bulletLines.joinToString(", ")
        // 3. Wiersz z separatorem '·' i gramaturami (np. "Pierś z kurczaka: 250 g · Makaron: 150 g")
        val dotLine = lines.firstOrNull { '·' in it && !isMetaLine(it) && (gramUnitRegex.containsMatchIn(it) || pieceHintRegex.containsMatchIn(it)) }
        if (dotLine != null) {
            return dotLine.split('·').map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")
        }
        // 4. Wiersze zawierające gramatury lub sztuki (bez kropek/myślników)
        val qtyLines = lines.filter { !isMetaLine(it) && (gramUnitRegex.containsMatchIn(it) || pieceHintRegex.containsMatchIn(it)) }
        if (qtyLines.isNotEmpty()) return qtyLines.joinToString(", ")
        return lines.filterNot(::isMetaLine).take(4).joinToString(", ")
    }
}
