package com.bioos.domain.products

import kotlin.math.abs

/** Progi kontroli jakości danych (jedno miejsce, bez liczb w kodzie). */
data class QualityParams(
    /** Spójność energii z makroskładnikami: |kcal − (4·B + 4·W + 9·T)| ≤ max([atwaterTolerancePct] × obliczone, [atwaterToleranceKcal]). Luźna, bo alkohol, polialkohole i błonnik zaniżają/zawyżają obliczenie. */
    val atwaterTolerancePct: Double = 0.30,
    val atwaterToleranceKcal: Double = 40.0,
    /** Odchylenie kcal od mediany produktów o TEJ SAMEJ nazwie, od którego wartość jest „nietypowa” (0,5 = ±50%). */
    val medianDeviationPct: Double = 0.50,
    /** Minimalna liczba produktów o tej nazwie, żeby mediana coś znaczyła. */
    val minPeers: Int = 3
)

/**
 * Jakość danych z polskiej bazy społeczności: (1) energia niezgodna z makroskładnikami, (2) wartość odbiegająca od typowej dla tej nazwy (np. „Mleko” 298 i 126 kcal przy medianie ok. 60).
 * Nic nie jest usuwane — wpisy dostają adnotację [ProductData.qualityNote], a w wynikach są sortowane na koniec. Czyste funkcje.
 */
object DataQuality {
    const val NOTE_ATWATER = "kcal nie zgadza się z makroskładnikami"
    const val NOTE_ATYPICAL = "wartość odbiega od typowej"
    /** Rekord z pliku OFF v3 oznaczony `dq` (flaga błędu jakości w OFF) albo `inconsistent` (kJ/kcal/makro/zakres kategorii): widoczny, ale nigdy „pewny”. */
    const val NOTE_OFF_FLAGGED = "dane niespójne w OFF"

    fun atwaterConsistent(n: Nutrients100, params: QualityParams = QualityParams()): Boolean {
        val calc = 4 * n.proteinG + 4 * n.carbsG + 9 * n.fatG
        return abs(n.kcal - calc) <= maxOf(params.atwaterTolerancePct * calc, params.atwaterToleranceKcal)
    }

    /**
     * Kontrola spójności makroskładników dla wyników Open Food Facts online (Ważne 3):
     * uwzględnia błonnik (2 kcal/g zamiast 4 kcal/g) i wyłapuje błędne rekordy społecznościowe
     * (np. ser 347 kcal z wpisanym W = 17 g/100 g → 4B+9T+4W = 415 kcal, różnica 68 kcal > 15%).
     */
    fun onlineOffQualityNote(n: Nutrients100): String? {
        if (n.proteinG + n.fatG + n.carbsG > 102.0) return NOTE_OFF_FLAGGED
        val fiber = (n.fiberG ?: 0.0).coerceIn(0.0, n.carbsG)
        val calc = 4 * n.proteinG + 9 * n.fatG + 4 * (n.carbsG - fiber) + 2 * fiber
        val diff = abs(n.kcal - calc)
        val limit = maxOf(0.15 * maxOf(n.kcal, calc), 25.0)
        return if (diff > limit) NOTE_OFF_FLAGGED else null
    }

    /**
     * Efektywna uwaga jakości produktu (P2-4): uwzględnia także już zapisane, niepotwierdzone
     * rekordy Open Food Facts (również zapisane przed Etapem 8, bez zapisanej kolumny qualityNote).
     */
    fun effectiveQualityNote(p: ProductData): String? =
        p.qualityNote
            ?: if (!p.confirmed && p.source == ProductSource.OFF) onlineOffQualityNote(p.nutrients)
            else if (!ProductSource.isReference(p.source) && !atwaterConsistent(p.nutrients)) NOTE_ATWATER
            else null

    private fun nameKey(p: ProductData) = PolishText.tokens(p.name).joinToString(" ")

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2
    }

    /** Adnotuje [products] (np. wszystkie trafienia o tej samej nazwie) i zwraca je z oznaczonymi na końcu (kolejność wewnątrz grup bez zmian). */
    fun annotate(products: List<ProductData>, params: QualityParams = QualityParams()): List<ProductData> {
        val medians = products.groupBy(::nameKey).filter { it.key.isNotEmpty() && it.value.size >= params.minPeers }.mapValues { median(it.value.map { p -> p.nutrients.kcal }) }
        val marked = products.map { p ->
            val m = medians[nameKey(p)]
            val note = when {
                !atwaterConsistent(p.nutrients, params) -> NOTE_ATWATER
                m != null && m > 0.0 && abs(p.nutrients.kcal - m) / m > params.medianDeviationPct -> NOTE_ATYPICAL
                else -> null
            }
            if (note == null) p else p.copy(qualityNote = note)
        }
        return marked.filter { it.qualityNote == null } + marked.filter { it.qualityNote != null }
    }

    /** Dopisek do wiersza z wartościami (UI): pusty, gdy brak uwag. */
    fun suffix(p: ProductData): String = effectiveQualityNote(p)?.let { " • ⚠ $it" }.orEmpty()
}
