package com.bioos.domain.nutrition

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** Skąd pochodzą liczby (kcal/makro) we wpisie. Model językowy NIE jest źródłem prawdy — jego wynik to szacunek do potwierdzenia. */
object EstimateSource {
    const val AI = "AI"
    const val OFFLINE = "OFFLINE"
    const val USER = "USER"
    /** Wartości z bazy produktów (silnik dań). Potwierdzone, o ile żaden składnik nie pochodzi z niesprawdzonego wpisu Open Food Facts. */
    const val DATABASE = "DATABASE"
    /** Wpisy sprzed wprowadzenia oznaczeń — źródło nieznane (bez znacznika). */
    const val UNKNOWN = "UNKNOWN"
}

data class EstimateLabel(val text: String, val pending: Boolean)

/** Wartości po ręcznej korekcie użytkownika. [warning] = sprawdzenie kodu (kcal vs makro), nie blokuje zapisu. */
data class CorrectedMacros(val kcal: Int, val proteinG: Int, val fatG: Int, val carbsG: Int, val warning: String?)

object Estimates {
    const val MAX_KCAL = 5000
    const val MAX_MACRO_G = 500
    private val PL = Locale.forLanguageTag("pl-PL")

    fun needsConfirmation(source: String, confirmed: Boolean): Boolean =
        !confirmed && (source == EstimateSource.AI || source == EstimateSource.OFFLINE || source == EstimateSource.DATABASE)

    /** Etykieta do pokazania przy wpisie; null = brak znacznika (wpis sprzed oznaczeń). */
    fun label(source: String, confirmed: Boolean): EstimateLabel? = when (source) {
        EstimateSource.AI -> if (confirmed) EstimateLabel("szacunek AI — potwierdzony", false) else EstimateLabel("szacunek AI — do potwierdzenia", true)
        EstimateSource.OFFLINE -> if (confirmed) EstimateLabel("szacunek z katalogu offline — potwierdzony", false) else EstimateLabel("szacunek z katalogu offline — do potwierdzenia", true)
        EstimateSource.DATABASE -> if (confirmed) EstimateLabel("z bazy produktów", false) else EstimateLabel("z bazy produktów — dane (Open Food Facts) do potwierdzenia", true)
        EstimateSource.USER -> EstimateLabel("wpisane przez Ciebie", false)
        else -> null
    }

    /** Energia z makroskładników (białko 4, węglowodany 4, tłuszcz 9 kcal/g) — liczy KOD, nie model. */
    fun energyFromMacros(proteinG: Int, fatG: Int, carbsG: Int): Int = 4 * proteinG + 4 * carbsG + 9 * fatG

    /**
     * Kontrola spójności liczb od modelu: kcal vs energia z makro. Zwraca komunikat po polsku, gdy rozbieżność > [tolerance]
     * (np. model podał 300 kcal, a makro dają 700). Dla wpisów poniżej [minKcal] nie ma sensu porównywać (woda, kawa).
     */
    fun macroMismatch(kcal: Int, proteinG: Int, fatG: Int, carbsG: Int, tolerance: Double = 0.25, minKcal: Int = 50): String? {
        val fromMacros = energyFromMacros(proteinG, fatG, carbsG)
        val reference = maxOf(kcal, fromMacros)
        if (reference < minKcal) return null
        val diff = abs(kcal - fromMacros).toDouble() / reference
        if (diff <= tolerance) return null
        return String.format(PL, "Liczby się nie zgadzają: %d kcal, ale makro (B/W/T) dają ok. %d kcal (różnica %d%%) — sprawdź.", kcal, fromMacros, (diff * 100).roundToInt())
    }

    /** Walidacja ręcznej korekty (teksty z pól). Błędy po polsku; zwraca pierwszy napotkany. */
    fun validateCorrection(kcal: String, proteinG: String, fatG: String, carbsG: String): Result<CorrectedMacros> {
        fun parse(label: String, raw: String, max: Int): Int? {
            val v = raw.trim().replace(',', '.').toDoubleOrNull() ?: return null
            if (v < 0 || v > max) return null
            return v.roundToInt()
        }
        val k = parse("kcal", kcal, MAX_KCAL) ?: return Result.failure(IllegalArgumentException("Kalorie: podaj liczbę od 0 do $MAX_KCAL."))
        val p = parse("białko", proteinG, MAX_MACRO_G) ?: return Result.failure(IllegalArgumentException("Białko: podaj liczbę gramów od 0 do $MAX_MACRO_G."))
        val f = parse("tłuszcz", fatG, MAX_MACRO_G) ?: return Result.failure(IllegalArgumentException("Tłuszcze: podaj liczbę gramów od 0 do $MAX_MACRO_G."))
        val c = parse("węgle", carbsG, MAX_MACRO_G) ?: return Result.failure(IllegalArgumentException("Węglowodany: podaj liczbę gramów od 0 do $MAX_MACRO_G."))
        return Result.success(CorrectedMacros(k, p, f, c, macroMismatch(k, p, f, c)))
    }
}
