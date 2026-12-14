package com.bioos.domain.format

import java.util.Locale

/**
 * Liczby dziesiętne w nowym interfejsie z PRZECINKIEM („78,0 kg”, „0,6 mg”), nigdy z kropką. Czysty Kotlin; jedno miejsce formatowania dla ekranów Dziś, Dieta, Produkty i Edycja wpisu.
 */
object PolishNumbers {
    private val PL = Locale.forLanguageTag("pl-PL")

    /** Jedna cyfra po przecinku, zawsze: 78 → „78,0”, 77,55 → „77,6” (wagi, czasy). */
    fun dec1(v: Double): String = String.format(PL, "%.1f", v)

    /** Całkowite bez miejsc po przecinku, inaczej jedna cyfra po przecinku: 100 → „100”, 12,5 → „12,5” (gramy, ilości). */
    fun trimmed(v: Double): String = if (v == Math.floor(v) && Math.abs(v) < 1e15) v.toLong().toString() else dec1(v)

    /** Waga: „78,0 kg”. */
    fun kg(v: Float): String = dec1(v.toDouble()) + " kg"

    private val DOT_DECIMAL = Regex("""(?<![\d.])(\d+)\.(\d+)(?![\d.])""")

    /** Zamienia kropkę dziesiętną na przecinek w gotowym tekście („Zn:0.6mg” → „Zn:0,6mg”). Daty „14.11.2026” i numery typu „1.2.3” zostają bez zmian (kropka sąsiaduje z kolejną kropką). */
    fun commaDecimals(text: String): String = DOT_DECIMAL.replace(text) { "${it.groupValues[1]},${it.groupValues[2]}" }

    /** Odmiana liczebnika po polsku: 1 → [one], 2..4 (bez 12..14) → [few], pozostałe → [many]. */
    fun plural(n: Int, one: String, few: String, many: String): String {
        val a = kotlin.math.abs(n)
        return when {
            a == 1 -> one
            a % 10 in 2..4 && a % 100 !in 12..14 -> few
            else -> many
        }
    }

    fun portions(n: Int): String = "$n ${plural(n, "porcja", "porcje", "porcji")}"
    fun steps(n: Int): String = "$n ${plural(n, "krok", "kroki", "kroków")}"
    fun ingredients(n: Int): String = "$n ${plural(n, "składnik", "składniki", "składników")}"
}
