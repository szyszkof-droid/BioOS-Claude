package com.bioos.domain.products

import com.bioos.domain.dishes.MealType
import com.bioos.domain.format.PolishNumbers
import com.bioos.domain.kitchen.AmountInput
import com.bioos.domain.kitchen.AmountResult

/** Formularz „Dodaj do dziennika” na karcie wyniku skanera (2f3). [meal] = null dopóki użytkownik go nie wybierze (żadnego cichego domyślnego). */
data class DiaryForm(
    val product: ProductData,
    val amountText: String = "",
    val meal: MealType? = null,
    /** Produkt porcjowy: true = pole „Liczba porcji”, false = gramy (tylko gdy znana waga porcji). */
    val portionMode: Boolean = true,
    val portionsText: String = ""
)

sealed class DiaryDecision {
    /** Przycisk nieaktywny; [label] to jego napis („Wybierz posiłek”, „Podaj ilość”…). */
    data class Blocked(val label: String, val detail: String? = null) : DiaryDecision()
    /** Można dodać: [grams] dla zwykłego produktu (i produktu porcjowego w gramach), [portions] dla produktu porcjowego. */
    data class Ready(val grams: Double?, val portions: Double?, val conversionInput: String? = null) : DiaryDecision()
}

/**
 * Reguły „Dodaj do dziennika” ze skanera (2f3; CLAUDE.md decyzja 122): czysta funkcja stanu przycisku. Kolejność powodów: odchylenie od typowej (108) → ilość → posiłek.
 * Niczego nie liczy odżywczo — kcal/makro liczy [com.bioos.data.dishes.DishService] (ten sam silnik co zapis).
 */
object ScannerDiary {
    const val PORTION_STEP = 0.5
    const val MAX_PORTIONS = 20.0

    /** Decyzja 108: produkt z odchyleniem od typowej wartości nie wchodzi do dziennika do „Potwierdzone z opakowaniem” (po potwierdzeniu [TypicalDeviation] go nie dotyczy). */
    fun deviationBlocks(p: ProductData): Boolean = ScannerRules.deviationNote(p) != null

    /** Waga jednej porcji produktu porcjowego (znana → można przełączyć na gramy). */
    fun portionWeightG(p: ProductData): Double? = p.pieceWeightG?.takeIf { it.isFinite() && it > 0.0 }

    fun canSwitchToGrams(p: ProductData): Boolean = p.portionBased && portionWeightG(p) != null

    fun parsePortions(text: String): Double? = text.trim().replace(',', '.').takeIf { it.isNotEmpty() }?.toDoubleOrNull()?.takeIf { it.isFinite() }

    /** Krok „+/−” o 0,5 (puste pole = 0), nie poniżej 0, nie powyżej [MAX_PORTIONS]. */
    fun stepPortions(text: String, up: Boolean): String {
        val cur = parsePortions(text) ?: 0.0
        val next = (cur + if (up) PORTION_STEP else -PORTION_STEP).coerceIn(0.0, MAX_PORTIONS)
        return if (next <= 0.0) "" else PolishNumbers.trimmed(next)
    }

    fun decide(f: DiaryForm): DiaryDecision {
        val p = f.product
        if (deviationBlocks(p)) return DiaryDecision.Blocked("Najpierw potwierdź z opakowaniem", ScannerRules.deviationNote(p))
        if (p.portionBased) {
            if (f.portionMode) {
                val n = parsePortions(f.portionsText) ?: return DiaryDecision.Blocked("Podaj liczbę porcji")
                if (n <= 0.0) return DiaryDecision.Blocked("Podaj liczbę porcji")
                if (n > MAX_PORTIONS) return DiaryDecision.Blocked("Za dużo porcji (max ${MAX_PORTIONS.toInt()})")
                if (f.meal == null) return DiaryDecision.Blocked("Wybierz posiłek")
                return DiaryDecision.Ready(null, n)
            }
            val w = portionWeightG(p) ?: return DiaryDecision.Blocked("Brak wagi porcji — podaj liczbę porcji")
            return when (val r = ScannerRules.amount(p, f.amountText)) {
                null -> DiaryDecision.Blocked("Podaj ilość")
                is AmountResult.Bad -> DiaryDecision.Blocked("Popraw ilość", r.message)
                is AmountResult.Ok -> when {
                    r.grams / w > MAX_PORTIONS -> DiaryDecision.Blocked("Za duża ilość")
                    f.meal == null -> DiaryDecision.Blocked("Wybierz posiłek")
                    else -> DiaryDecision.Ready(null, r.grams / w)
                }
            }
        }
        return when (val r = ScannerRules.amount(p, f.amountText)) {
            null -> DiaryDecision.Blocked("Podaj ilość")
            is AmountResult.Bad -> DiaryDecision.Blocked("Popraw ilość", r.message)
            is AmountResult.Ok -> if (f.meal == null) DiaryDecision.Blocked("Wybierz posiłek") else DiaryDecision.Ready(r.grams, null, AmountInput.conversionInput(f.amountText))
        }
    }

    /** Gramy do podglądu (produkt porcjowy: 100 jednostek = 1 porcja, jak w zapisie); null = brak poprawnej ilości. */
    fun previewGrams(f: DiaryForm): Double? = when (val d = decide(f.copy(meal = f.meal ?: MealType.SNACK))) {
        is DiaryDecision.Ready -> d.grams ?: d.portions?.let { it * UNITS_PER_PORTION }
        is DiaryDecision.Blocked -> null
    }

    /** Wpis z produktu niepotwierdzonego (OFF „do potwierdzenia”) ma znacznik „!”; potwierdzony i własny nie. */
    fun confirmedEntry(p: ProductData): Boolean = p.confirmed

    /** Ta sama stała co w silniku dań (wartości produktu porcjowego żyją „na 100 jednostek = 1 porcja”). */
    const val UNITS_PER_PORTION = 100.0
}
