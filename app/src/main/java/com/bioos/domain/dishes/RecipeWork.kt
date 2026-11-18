package com.bioos.domain.dishes

import kotlin.math.abs
import kotlin.math.roundToInt

/** Przepis w jednej chwili: tak wygląda oryginał zapisany w bazie albo bieżący szkic rozmowy. */
data class RecipeSnapshot(
    val name: String,
    val portions: Int?,
    val ingredients: List<IngredientRef>,
    val steps: List<String>,
    val cookedWeightG: Double? = null
)

/** Skalowanie porcji: gramatury (i waga gotowego dania) rosną proporcjonalnie. Liczby odżywcze liczy potem kod z produktów — tu tylko gramy. */
object RecipeScaling {
    const val MAX_PORTIONS = 50

    fun factor(from: Int, to: Int): Double = to.toDouble() / from

    /** Gramatura po skalowaniu zaokrąglona do 0,1 g (nie do pełnych gramów: 1,5 g soli nie może zniknąć). */
    fun scaleGrams(grams: Double, from: Int, to: Int): Double = (grams * factor(from, to) * 10.0).roundToInt() / 10.0

    /** null = nie da się skalować (brak liczby porcji w przepisie albo liczba poza zakresem 1–50). */
    fun scale(s: RecipeSnapshot, to: Int): RecipeSnapshot? {
        val from = s.portions?.takeIf { it > 0 } ?: return null
        if (to !in 1..MAX_PORTIONS) return null
        return s.copy(
            portions = to,
            ingredients = s.ingredients.map { it.copy(grams = scaleGrams(it.grams, from, to)) },
            cookedWeightG = s.cookedWeightG?.let { scaleGrams(it, from, to) }
        )
    }
}

enum class IngredientChangeKind { ADDED, REMOVED, AMOUNT_CHANGED }

/** Zmiana składnika względem oryginału. [oldGrams]/[newGrams] null dla dodanego/usuniętego. */
data class IngredientChange(val kind: IngredientChangeKind, val name: String, val oldGrams: Double?, val newGrams: Double?)

enum class StepChangeKind { ADDED, REMOVED, CHANGED }

/** Zmiana kroku: [number] = numer (od 1) w oryginale dla usuniętego/zmienionego, w nowej wersji dla dodanego. */
data class StepChange(val kind: StepChangeKind, val number: Int, val old: String?, val new: String?)

data class Macros4(val kcal: Double, val proteinG: Double, val fatG: Double, val carbsG: Double) {
    operator fun minus(o: Macros4) = Macros4(kcal - o.kcal, proteinG - o.proteinG, fatG - o.fatG, carbsG - o.carbsG)
}

/** Różnica nowej wersji względem oryginału. Makro to sumy całego dania liczone z produktów (nie od modelu); null = nie da się policzyć (nieznany składnik). */
data class RecipeDiff(
    val oldPortions: Int?, val newPortions: Int?,
    val nameChanged: Pair<String, String>?,
    val ingredients: List<IngredientChange>,
    val steps: List<StepChange>,
    val oldMacros: Macros4?, val newMacros: Macros4?
) {
    val isEmpty: Boolean get() = oldPortions == newPortions && nameChanged == null && ingredients.isEmpty() && steps.isEmpty()
    val macroDelta: Macros4? get() = if (oldMacros != null && newMacros != null) newMacros - oldMacros else null
}

object RecipeDiffer {
    private const val EPS = 0.05

    fun diff(original: RecipeSnapshot, current: RecipeSnapshot, oldMacros: Macros4?, newMacros: Macros4?): RecipeDiff = RecipeDiff(
        original.portions, current.portions,
        if (original.name.trim() != current.name.trim() && current.name.isNotBlank()) original.name to current.name else null,
        ingredientChanges(original.ingredients, current.ingredients), stepChanges(original.steps, current.steps), oldMacros, newMacros
    )

    private fun key(i: IngredientRef) = i.productId?.let { "p$it" } ?: "n${i.name.trim().lowercase()}"

    fun ingredientChanges(old: List<IngredientRef>, new: List<IngredientRef>): List<IngredientChange> {
        val oldBy = old.groupBy { key(it) }.mapValues { e -> e.value.sumOf { it.grams } to e.value.first().name }
        val newBy = new.groupBy { key(it) }.mapValues { e -> e.value.sumOf { it.grams } to e.value.first().name }
        val out = ArrayList<IngredientChange>()
        for ((k, v) in oldBy) {
            val n = newBy[k]
            when {
                n == null -> out += IngredientChange(IngredientChangeKind.REMOVED, v.second, v.first, null)
                abs(n.first - v.first) > EPS -> out += IngredientChange(IngredientChangeKind.AMOUNT_CHANGED, n.second, v.first, n.first)
            }
        }
        for ((k, v) in newBy) if (k !in oldBy) out += IngredientChange(IngredientChangeKind.ADDED, v.second, null, v.first)
        return out
    }

    /** Różnica kroków przez najdłuższy wspólny podciąg; sąsiadująca para „usunięty + dodany” to jeden krok ZMIENIONY. */
    fun stepChanges(old: List<String>, new: List<String>): List<StepChange> {
        val a = old.map { it.trim() }; val b = new.map { it.trim() }
        val lcs = Array(a.size + 1) { IntArray(b.size + 1) }
        for (i in a.indices.reversed()) for (j in b.indices.reversed()) lcs[i][j] = if (a[i] == b[j]) lcs[i + 1][j + 1] + 1 else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        val removed = ArrayList<Pair<Int, String>>(); val added = ArrayList<Pair<Int, String>>()
        val ops = ArrayList<Triple<Char, Int, String>>()      // ' ' wspólny, '-' usunięty, '+' dodany
        var i = 0; var j = 0
        while (i < a.size || j < b.size) {
            when {
                i < a.size && j < b.size && a[i] == b[j] -> { ops += Triple(' ', i + 1, a[i]); i++; j++ }
                j < b.size && (i == a.size || lcs[i][j + 1] >= lcs[i + 1][j]) -> { ops += Triple('+', j + 1, b[j]); j++ }
                else -> { ops += Triple('-', i + 1, a[i]); i++ }
            }
        }
        val out = ArrayList<StepChange>()
        var k = 0
        while (k < ops.size) {
            val op = ops[k]
            if (op.first == ' ') { k++; continue }
            // blok kolejnych zmian: sparuj usunięte z dodanymi po kolei
            val rem = ArrayList<Triple<Char, Int, String>>(); val add = ArrayList<Triple<Char, Int, String>>()
            while (k < ops.size && ops[k].first != ' ') { if (ops[k].first == '-') rem += ops[k] else add += ops[k]; k++ }
            val pairs = minOf(rem.size, add.size)
            for (p in 0 until pairs) out += StepChange(StepChangeKind.CHANGED, rem[p].second, rem[p].third, add[p].third)
            for (p in pairs until rem.size) out += StepChange(StepChangeKind.REMOVED, rem[p].second, rem[p].third, null)
            for (p in pairs until add.size) out += StepChange(StepChangeKind.ADDED, add[p].second, null, add[p].third)
        }
        removed.clear(); added.clear()
        return out
    }
}

/** Nazwa wariantu: „Zupa (wariant)”, a gdy taka jest — „Zupa (wariant 2)”. */
object RecipeVariants {
    fun name(original: String, existing: Collection<String>): String {
        val base = original.trim().replace(Regex("\\s*\\(wariant( \\d+)?\\)$"), "")
        val taken = existing.map { com.bioos.domain.products.PolishText.fold(it) }.toSet()
        var candidate = "$base (wariant)"; var n = 2
        while (com.bioos.domain.products.PolishText.fold(candidate) in taken) { candidate = "$base (wariant $n)"; n++ }
        return candidate
    }
}
