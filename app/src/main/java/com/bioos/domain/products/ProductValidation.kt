package com.bioos.domain.products

import com.bioos.domain.nutrition.Estimates
import kotlin.math.roundToInt

/** Wynik walidacji: [errors] blokują zapis, [warnings] tylko ostrzegają (użytkownik decyduje). */
data class ProductCheck(val errors: List<String>, val warnings: List<String>) {
    val ok: Boolean get() = errors.isEmpty()
}

object ProductValidation {
    const val MAX_KCAL_100G = 905.0 // czysty tłuszcz ≈ 900–902 kcal/100 g (np. smalec Lard w USDA = 902 kcal)
    const val MAX_PIECE_WEIGHT_G = 2000.0

    /** Komunikat błędu dla wagi sztuki albo null. */
    fun pieceWeightError(g: Double?): String? =
        if (g == null || (g.isFinite() && g > 0.0 && g <= MAX_PIECE_WEIGHT_G)) null else "Waga sztuki: od 0 do ${MAX_PIECE_WEIGHT_G.toInt()} g."

    /** Produkt liczony w PORCJACH: wartości są na porcję, więc limit „na 100 g” nie obowiązuje (porcja może ważyć więcej niż 100 g); zostają rozsądne górne granice i ostrzeżenie o niespójności kcal z makro. */
    const val MAX_PORTION_KCAL = 5000.0
    const val MAX_PORTION_MACRO_G = 1000.0

    fun checkPortion(name: String, portionLabel: String?, n: Nutrients100): ProductCheck {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (name.trim().length < 2) errors += "Podaj nazwę produktu (min. 2 znaki)."
        if (portionLabel.isNullOrBlank()) errors += "Podaj etykietę porcji (np. „1 saszetka (8 tabletek)”) — bez niej nie wiadomo, co oznacza „1 porcja”."
        if (n.kcal < 0 || n.kcal > MAX_PORTION_KCAL) errors += "Kalorie na porcję: od 0 do ${MAX_PORTION_KCAL.roundToInt()}."
        fun g(label: String, v: Double?) { if (v != null && (v < 0 || v > MAX_PORTION_MACRO_G)) errors += "$label na porcję: od 0 do ${MAX_PORTION_MACRO_G.roundToInt()} g." }
        g("Białko", n.proteinG); g("Tłuszcz", n.fatG); g("Węglowodany", n.carbsG); g("Błonnik", n.fiberG)
        if (errors.isEmpty()) Estimates.macroMismatch(n.kcal.roundToInt(), n.proteinG.roundToInt(), n.fatG.roundToInt(), n.carbsG.roundToInt())?.let { warnings += it }
        return ProductCheck(errors, warnings)
    }

    fun check(name: String, n: Nutrients100): ProductCheck {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()
        if (name.trim().length < 2) errors += "Podaj nazwę produktu (min. 2 znaki)."
        if (n.kcal < 0 || n.kcal > MAX_KCAL_100G) errors += "Kalorie na 100 g: od 0 do ${MAX_KCAL_100G.roundToInt()}."
        fun g(label: String, v: Double?) { if (v != null && (v < 0 || v > 100)) errors += "$label na 100 g: od 0 do 100 g." }
        g("Białko", n.proteinG); g("Tłuszcz", n.fatG); g("Węglowodany", n.carbsG); g("Błonnik", n.fiberG)
        if (errors.isNotEmpty()) return ProductCheck(errors, warnings)
        // 100 g produktu nie może mieć więcej makro niż 100 g (z drobną tolerancją na zaokrąglenia etykiet)
        if (n.proteinG + n.fatG + n.carbsG > 102.0) errors += "Białko + tłuszcz + węglowodany przekraczają 100 g na 100 g produktu — sprawdź liczby."
        if (errors.isEmpty()) {
            Estimates.macroMismatch(n.kcal.roundToInt(), n.proteinG.roundToInt(), n.fatG.roundToInt(), n.carbsG.roundToInt())?.let { warnings += it }
        }
        return ProductCheck(errors, warnings)
    }
}
