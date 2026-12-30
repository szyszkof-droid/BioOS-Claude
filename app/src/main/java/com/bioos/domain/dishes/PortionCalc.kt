package com.bioos.domain.dishes

import com.bioos.domain.nutrition.EstimateSource
import kotlin.math.roundToInt

/** Sumy w chwili zapisu dania, przed zaokrągleniem do wartości widocznych w karcie. */
data class DishMacros(val kcal: Double, val proteinG: Double, val fatG: Double, val carbsG: Double)


/**
 * Danie w postaci zapisanej w bazie (`saved_dishes`): całkowite sumy dla [weightG] gramów. Wspólna reprezentacja dla dań
 * z silnika (składniki z bazy produktów) i starszych dań (szacunki AI) — porcje liczymy zawsze proporcjonalnie z tych sum.
 */
data class StoredDish(
    val name: String,
    val weightG: Int,
    val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val fiberG: Int,
    val potassiumMg: Int, val magnesiumMg: Int, val zincMg: Float, val seleniumMcg: Int,
    val sodiumMg: Int, val vitaminDIu: Int, val omega3Mg: Int,
    val portions: Int?,
    /** true: choć jeden składnik nie miał wartości mikro/błonnika — zapisane 0 oznacza „brak danych”, nie „zero”. */
    val microIncomplete: Boolean,
    val weightApproximate: Boolean,
    val estimateSource: String,
    val estimateConfirmed: Boolean,
    /** Siedem dodatkowych mikro (Fe, Ca, P, B12, C, E, foliany) — całe danie; brak klucza = brak danych. */
    val extra: Map<com.bioos.domain.micro.Micro, Double> = emptyMap(),
    /** Składniki (z 15) bez pełnych danych w produktach. Dla starszych dań: dodatkowe 7 = brak danych. */
    val missing: Set<com.bioos.domain.micro.Micro> = com.bioos.domain.micro.MicroCodec.decodeSet(com.bioos.domain.micro.MicroCodec.DEFAULT_MISSING),
    /** Składniki, w których sumie są szacunki AI. */
    val ai: Set<com.bioos.domain.micro.Micro> = emptySet(),
    val exact: DishMacros? = null
)

/** Wpis do dziennika (domain); do `nutrition_logs` mapuje go warstwa danych. */
data class MealEntry(
    /** null = typ posiłku nie został wybrany (np. szybkie „Zjedz Xg” w Moich Daniach). */
    val mealType: MealType?,
    val description: String,
    val grams: Double,
    val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val fiberG: Int,
    val potassiumMg: Int, val magnesiumMg: Int, val zincMg: Float, val seleniumMcg: Int,
    val sodiumMg: Int, val vitaminDIu: Int, val omega3Mg: Int,
    val microIncomplete: Boolean,
    val estimateSource: String,
    val estimateConfirmed: Boolean,
    val extra: Map<com.bioos.domain.micro.Micro, Double> = emptyMap(),
    val missing: Set<com.bioos.domain.micro.Micro> = com.bioos.domain.micro.MicroCodec.decodeSet(com.bioos.domain.micro.MicroCodec.DEFAULT_MISSING),
    val ai: Set<com.bioos.domain.micro.Micro> = emptySet()
)

sealed class PortionResult {
    data class Ok(val entry: MealEntry) : PortionResult()
    data class Error(val message: String) : PortionResult()
}

/** „Zjadłem 150 g dania” i „zjadłem 2 z 4 porcji” — proporcjonalnie do zapisanych sum. */
object PortionCalc {

    /** Zamiana wyniku silnika na postać zapisywaną (zaokrąglone sumy; źródło = baza produktów). */
    fun storedFrom(c: DishCalculation.Ok, name: String): StoredDish {
        val m = c.totals.macros; val u = c.totals.micros
        return StoredDish(
            exact = DishMacros(m.kcal, m.proteinG, m.fatG, m.carbsG),
            name = name, weightG = c.weightG.roundToInt().coerceAtLeast(1),
            kcal = m.kcal.roundToInt(), proteinG = m.proteinG.roundToInt(), fatG = m.fatG.roundToInt(), carbsG = m.carbsG.roundToInt(),
            fiberG = u.fiberG.value.roundToInt(), potassiumMg = u.potassiumMg.value.roundToInt(), magnesiumMg = u.magnesiumMg.value.roundToInt(),
            zincMg = (u.zincMg.value * 100).roundToInt() / 100f, seleniumMcg = u.seleniumMcg.value.roundToInt(),
            sodiumMg = u.sodiumMg.value.roundToInt(), vitaminDIu = u.vitaminDIu.value.roundToInt(), omega3Mg = u.omega3Mg.value.roundToInt(),
            portions = c.draft.portions, microIncomplete = u.incomplete, weightApproximate = c.weightApproximate,
            estimateSource = EstimateSource.DATABASE, estimateConfirmed = c.allProductsConfirmed,
            // Suma bez żadnego pomiaru wynosi technicznie zero. W dzienniku musi zostać brakiem.
            extra = u.extra.filterKeys { m -> c.draft.ingredients.any { it.micro[m]?.value != null } }
                .mapValues { it.value.value },
            missing = u.missingKeys(), ai = u.aiKeys()
        )
    }

    /** Całość obliczonego dania, bez ponownego dzielenia zaokrąglonej masy. */
    fun whole(c: DishCalculation.Ok, description: String): MealEntry =
        scale(storedFrom(c, description), 1.0, c.weightG, null, description)
            .copy(zincMg = c.totals.micros.zincMg.value.toFloat())

    fun byGrams(dish: StoredDish, grams: Double, mealType: MealType?): PortionResult {
        if (!grams.isFinite() || grams <= 0.0) return PortionResult.Error("Podaj porcję większą od 0 g.")
        if (dish.weightG <= 0) return PortionResult.Error("Danie „${dish.name}” nie ma wagi — nie da się policzyć porcji.")
        if (grams > dish.weightG + 1e-9) {
            return PortionResult.Error("Porcja (${fmt(grams)} g) jest większa niż całe danie (${dish.weightG} g).")
        }
        val approx = if (dish.weightApproximate) " ~" else ""
        return PortionResult.Ok(scale(dish, grams / dish.weightG, grams, mealType, "${dish.name} (${fmt(grams)} g z ${dish.weightG} g$approx)"))
    }

    /** [count] porcji z [StoredDish.portions] (np. 2 z 4 albo 0,5). */
    fun byPortions(dish: StoredDish, count: Double, mealType: MealType?): PortionResult {
        val total = dish.portions ?: return PortionResult.Error("Danie „${dish.name}” nie ma podziału na porcje — podaj porcję w gramach.")
        if (!count.isFinite() || count <= 0.0) return PortionResult.Error("Liczba porcji musi być większa od 0.")
        if (count > total + 1e-9) return PortionResult.Error("Danie ma tylko $total porcji, a podano ${fmt(count)}.")
        if (dish.weightG <= 0) return PortionResult.Error("Danie „${dish.name}” nie ma wagi — nie da się policzyć porcji.")
        val ratio = count / total
        val approx = if (dish.weightApproximate) " ~" else ""
        return PortionResult.Ok(scale(dish, ratio, dish.weightG * ratio, mealType, "${dish.name} (${fmt(count)} z $total porcji$approx)"))
    }

    private fun scale(d: StoredDish, r: Double, grams: Double, type: MealType?, description: String) = MealEntry(
        mealType = type, description = description, grams = grams,
        kcal = portion(d.exact?.kcal, d.kcal, r),
        proteinG = portion(d.exact?.proteinG, d.proteinG, r),
        fatG = portion(d.exact?.fatG, d.fatG, r),
        carbsG = portion(d.exact?.carbsG, d.carbsG, r), fiberG = (d.fiberG * r).roundToInt(),
        potassiumMg = (d.potassiumMg * r).roundToInt(), magnesiumMg = (d.magnesiumMg * r).roundToInt(),
        zincMg = ((d.zincMg * r * 100).roundToInt() / 100.0).toFloat(), seleniumMcg = (d.seleniumMcg * r).roundToInt(),
        sodiumMg = (d.sodiumMg * r).roundToInt(), vitaminDIu = (d.vitaminDIu * r).roundToInt(), omega3Mg = (d.omega3Mg * r).roundToInt(),
        microIncomplete = d.microIncomplete, estimateSource = d.estimateSource, estimateConfirmed = d.estimateConfirmed,
        extra = d.extra.mapValues { it.value * r }, missing = d.missing, ai = d.ai
    )

    private fun portion(exact: Double?, stored: Int, ratio: Double): Int {
        val value = exact?.takeIf { it.isFinite() && it >= 0.0 && it.roundToInt() == stored } ?: stored.toDouble()
        return (value * ratio).roundToInt()
    }

    private fun fmt(v: Double): String = v.toBigDecimal().stripTrailingZeros().toPlainString().replace('.', ',')
}
