package com.bioos.domain.products

import java.math.BigDecimal
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

/**
 * Sprawdzenie krzyżowe kolumn etykiety: wartość „na 100” musi zgadzać się z wartością „w porcji” × (100 / wielkość porcji), z tolerancją na zaokrąglenia liczoną z PRECYZJI obu wartości
 * (liczba miejsc po przecinku) plus niewielki luz względny na różnice w sposobie zaokrąglania producentów. Zgodność odczytów z kilku zdjęć NIE dowodzi poprawności (trzy zdjęcia mogą być zgodne
 * w tym samym błędzie), dlatego to sprawdzenie jest niezależne od liczby zdjęć. Czysta funkcja, bez OCR i AI.
 */
object LabelCrossCheck {
    /** Luz względny (5%) ponad tolerancję z precyzji: producenci zaokrąglają energię i makro różnymi regułami (np. 704 kcal/100 ml i 105 kcal/15 ml). */
    const val REL = 0.05

    enum class Status { VERIFIED, FAILED, UNVERIFIED }

    /** [issues] = rozbieżności (blokują zapis, z podpowiedzią ÷10/÷100/×10 tylko gdy mieści się w tolerancji); [status] = wynik dla KAŻDEGO pola z kolumny „na 100”. */
    data class Result(val issues: List<FieldIssue>, val status: Map<LabelField, Status>)

    private val PL = Locale("pl", "PL")

    private fun decimals(v: Double): Int = BigDecimal.valueOf(v).stripTrailingZeros().scale().coerceAtLeast(0)
    private fun fmt(v: Double): String = if (v == Math.floor(v) && Math.abs(v) < 1e9) v.toLong().toString() else String.format(PL, "%.1f", v).trimEnd('0').trimEnd(',')
    private fun fmtExpected(v: Double): String = if (v >= 100.0) v.toLong().toString() else String.format(PL, "%.1f", v)
    private fun tolerance(portionValue: Double, per100: Double, factor: Double, expected: Double): Double =
        0.5 * 10.0.pow(-decimals(portionValue)) * factor + 0.5 * 10.0.pow(-decimals(per100)) + REL * abs(expected)

    /**
     * @param per100 wartości z kolumny „na 100” (po ewentualnych poprawkach użytkownika), @param portion wartości z kolumny „w porcji”, @param size wielkość porcji w [sizeUnit] („g”/„ml”),
     * @param basisMl true = kolumna „na 100” jest na 100 ml; @param density gęstość g/ml wpisana przez użytkownika (potrzebna tylko gdy jednostka porcji różni się od jednostki podstawy).
     */
    fun check(per100: Map<LabelField, Double?>, portion: Map<LabelField, Double>, size: Double?, sizeUnit: String?, basisMl: Boolean, density: Double? = null): Result {
        val status = LinkedHashMap<LabelField, Status>()
        val read = per100.filterValues { it != null && it.isFinite() }.mapValues { it.value!! }
        read.keys.forEach { status[it] = Status.UNVERIFIED }
        if (size == null || size <= 0.0 || sizeUnit == null || portion.isEmpty()) return Result(emptyList(), status)
        val basisUnit = if (basisMl) "ml" else "g"
        // wielkość porcji w jednostce podstawy; przeliczenie ml ↔ g tylko z gęstością podaną przez użytkownika
        val sizeInBasis = when {
            sizeUnit == basisUnit -> size
            density != null && density > 0.0 && basisMl && sizeUnit == "g" -> size / density
            density != null && density > 0.0 && !basisMl && sizeUnit == "ml" -> size * density
            else -> return Result(emptyList(), status)
        }
        val factor = 100.0 / sizeInBasis
        val issues = ArrayList<FieldIssue>()
        for ((f, v) in read) {
            val pv = portion[f] ?: continue
            val expected = pv * factor
            val tol = tolerance(pv, v, factor, expected)
            if (abs(v - expected) <= tol) { status[f] = Status.VERIFIED; continue }
            status[f] = Status.FAILED
            val suggestion = listOf(v / 10.0, v / 100.0, v * 10.0).firstOrNull { it >= 0.0 && abs(it - expected) <= tolerance(pv, it, factor, expected) }
            val unit = f.unit
            issues += FieldIssue(
                f, "niezgodne z kolumną porcji: ${f.label.lowercase().removePrefix("w tym ")} ${fmt(v)} vs ${fmt(pv)} $unit w porcji ${fmt(size)} $sizeUnit = ok. ${fmtExpected(expected)} na 100 $basisUnit — sprawdź przecinek",
                suggestion
            )
        }
        return Result(issues, status)
    }
}
