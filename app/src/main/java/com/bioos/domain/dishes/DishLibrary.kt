package com.bioos.domain.dishes

import kotlin.math.roundToInt
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductSearch

/** Skąd pochodzi danie: ręcznie, z czatu („Zapisz jako przepis”) albo z wklejonego tekstu (AI porządkuje w strukturę). */
object DishOrigin {
    const val MANUAL = "MANUAL"
    const val CHAT = "CHAT"
    const val PASTE = "PASTE"
    /** Danie utworzone z przepisu przyciskiem „Zrobiłem”. */
    const val RECIPE = "RECIPE"
}

/**
 * Opcjonalne rozszerzenie dania do przepisu: kroki, czas, notatki, tagi, pochodzenie. „Przepis” = danie z krokami (to samo danie, ta sama tabela i te same sumy z [DishCalc]).
 */
data class RecipeMeta(
    val steps: List<String> = emptyList(),
    val prepMinutes: Int? = null,
    val notes: String = "",
    val tags: List<String> = emptyList(),
    val origin: String = DishOrigin.MANUAL
)

/** Kodowanie kroków i tagów w kolumnach tekstowych (kroki: jedna linia = jeden krok; tagi: małe litery po przecinku). */
object RecipeMetaCodec {
    const val MAX_TAGS = 12
    const val MAX_TAG_LEN = 24
    const val MAX_STEPS = 40

    fun encodeSteps(steps: List<String>): String = steps.map { it.trim().replace('\n', ' ') }.filter { it.isNotEmpty() }.joinToString("\n")
    fun decodeSteps(text: String): List<String> = text.split('\n').map { it.trim() }.filter { it.isNotEmpty() }

    /** „Szybkie, obiad ,SZYBKIE” → [szybkie, obiad]. */
    fun parseTags(raw: String): List<String> = raw.split(',', ';').map { it.trim().lowercase() }.filter { it.isNotEmpty() && it.length <= MAX_TAG_LEN }.distinct().take(MAX_TAGS)
    fun encodeTags(tags: List<String>): String = tags.joinToString(",")
    fun decodeTags(text: String): List<String> = parseTags(text)
}

/** Danie w widoku listy (Moje dania / Moje przepisy). Sumy to ZAPISANE sumy całego dania (policzone przez [DishCalc] przy zapisie). */
data class DishCard(
    val id: Long,
    val name: String,
    val ingredientsSummary: String,
    val weightG: Int,
    val kcal: Int,
    val proteinG: Int,
    val portions: Int?,
    val prepMinutes: Int?,
    val steps: List<String>,
    val notes: String,
    val tags: List<String>,
    val origin: String,
    val favorite: Boolean,
    val lastUsedAtMs: Long?,
    /** Danie ma składniki z bazy produktów (można edytować składniki); starsze dania z szacunków AI mają tylko sumy. */
    val hasIngredients: Boolean,
    val estimateConfirmed: Boolean,
    /** Ostatnie otwarcie w Kuchni lub w trybie gotowania. */
    val lastOpenedAtMs: Long? = null,
    val weightApproximate: Boolean = false
) {
    val isRecipe: Boolean get() = steps.isNotEmpty()
    val proteinPerPortionG: Double get() = proteinG.toDouble() / (portions?.takeIf { it > 0 } ?: 1)
    val kcalPerPortion: Double get() = kcal.toDouble() / (portions?.takeIf { it > 0 } ?: 1)

    private val approx get() = if (weightApproximate) "ok. " else ""
    val energyBasis: String? get() {
        if (weightG <= 0 || kcal < 0) return null
        val per100 = String.format(java.util.Locale.forLanguageTag("pl-PL"), "%.2f", 100.0 * kcal / weightG)
        return "${approx}$per100 kcal/100 g · całość ${approx}$weightG g"
    }

    fun portionLabel(amount: Double?, byPortions: Boolean): String? {
        if (amount == null || !amount.isFinite() || amount <= 0 || weightG <= 0 || kcal < 0) return null
        val whole = if (byPortions) portions?.takeIf { it > 0 } ?: return null else weightG
        if (amount > whole) return null
        val fraction = amount / whole
        val grams = com.bioos.domain.format.PolishNumbers.trimmed(weightG * fraction)
        val energy = (kcal * fraction).roundToInt()
        return "Wybrana ilość · ${approx}$grams g · ${approx}$energy kcal"
    }
}

enum class DishSort(val label: String) { RECENT("Ostatnio użyte"), FAVORITES("Ulubione na górze"), NAME("Nazwa"), PROTEIN("Białko na porcję") }

/** Filtry listy: wyszukiwanie, ulubione, czas przygotowania (maks. minut) i białko na porcję (min. gramów). */
data class DishFilter(
    val query: String = "",
    val favoritesOnly: Boolean = false,
    val maxPrepMinutes: Int? = null,
    val minProteinPerPortionG: Int? = null,
    val recipesOnly: Boolean = false
)

/** Czysta logika list dań i przepisów (bez Androida): wyszukiwanie, filtry, sortowanie, „ostatnio użyte”. */
object DishLibrary {
    private const val MIN_TOKEN_SCORE = 0.6

    fun matchesQuery(card: DishCard, query: String): Boolean {
        val q = PolishText.tokens(query)
        if (q.isEmpty()) return true
        val hay = PolishText.tokens(card.name + " " + card.tags.joinToString(" ") + " " + card.ingredientsSummary).distinct()
        return q.all { t -> hay.any { ProductSearch.tokenScore(t, it) >= MIN_TOKEN_SCORE } }
    }

    fun filter(cards: List<DishCard>, f: DishFilter): List<DishCard> = cards.filter { c ->
        (!f.recipesOnly || c.isRecipe) &&
            (!f.favoritesOnly || c.favorite) &&
            (f.maxPrepMinutes == null || (c.prepMinutes != null && c.prepMinutes <= f.maxPrepMinutes)) &&   // brak czasu ≠ szybkie
            (f.minProteinPerPortionG == null || c.proteinPerPortionG >= f.minProteinPerPortionG) &&
            matchesQuery(c, f.query)
    }

    fun sort(cards: List<DishCard>, sort: DishSort): List<DishCard> = when (sort) {
        DishSort.RECENT -> cards.sortedWith(compareByDescending<DishCard> { it.lastUsedAtMs ?: Long.MIN_VALUE }.thenByDescending { it.id })
        DishSort.FAVORITES -> cards.sortedWith(compareByDescending<DishCard> { it.favorite }.thenByDescending { it.lastUsedAtMs ?: Long.MIN_VALUE }.thenBy { PolishText.fold(it.name) })
        DishSort.NAME -> cards.sortedBy { PolishText.fold(it.name) }
        DishSort.PROTEIN -> cards.sortedByDescending { it.proteinPerPortionG }
    }

    fun apply(cards: List<DishCard>, f: DishFilter, sort: DishSort): List<DishCard> = sort(filter(cards, f), sort)

    /** „Ostatnio otwierane” (w Kuchni lub w trybie gotowania), od najnowszego. */
    fun recentlyOpened(cards: List<DishCard>, n: Int = 3): List<DishCard> = cards.filter { it.lastOpenedAtMs != null }.sortedByDescending { it.lastOpenedAtMs }.take(n)

    /** „Ostatnio użyte”: do [n] dań faktycznie użytych (dodanych do dziennika), od najnowszego. */
    fun recent(cards: List<DishCard>, n: Int = 3): List<DishCard> = cards.filter { it.lastUsedAtMs != null }.sortedByDescending { it.lastUsedAtMs }.take(n)

    /** Sekcje listy bez duplikatów: „Ostatnio otwierane”, „Ostatnio użyte” (bez dań już wyżej) i „pozostałe” (bez dań z obu sekcji); przy filtrowaniu sekcji nie ma. */
    data class Sections(val opened: List<DishCard>, val recent: List<DishCard>, val rest: List<DishCard>) {
        val hasPreview: Boolean get() = opened.isNotEmpty() || recent.isNotEmpty()
    }

    fun sections(opened: List<DishCard>, recent: List<DishCard>, shown: List<DishCard>, filtering: Boolean): Sections {
        if (filtering) return Sections(emptyList(), emptyList(), shown)
        val openedIds = opened.map { it.id }.toSet()
        val recentOnly = recent.filter { it.id !in openedIds }
        val used = openedIds + recentOnly.map { it.id }
        return Sections(opened, recentOnly, shown.filter { it.id !in used })
    }

    /** Nazwa kopii: „Zupa (kopia)”, a gdy taka jest — „Zupa (kopia 2)” itd. */
    fun copyName(name: String, existing: Collection<String>): String {
        val base = name.trim().replace(Regex("\\s*\\(kopia( \\d+)?\\)$"), "")
        val taken = existing.map { PolishText.fold(it) }.toSet()
        var candidate = "$base (kopia)"; var n = 2
        while (PolishText.fold(candidate) in taken) { candidate = "$base (kopia $n)"; n++ }
        return candidate
    }
}
