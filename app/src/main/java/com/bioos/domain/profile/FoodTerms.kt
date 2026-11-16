package com.bioos.domain.profile

import java.util.Locale

/** Parsowanie i normalizacja list wykluczeń ("jajka, orzechy; ryby"). Czysty Kotlin. */
object FoodTerms {
    const val MAX_TERMS = 30
    const val MAX_TERM_LENGTH = 40

    private val POLISH = Locale("pl", "PL")

    fun normalize(raw: String): String =
        raw.trim().lowercase(POLISH).replace(Regex("\\s+"), " ")

    /** Dzieli po przecinku, średniku i nowej linii; usuwa puste i duplikaty, zachowuje kolejność. */
    fun parse(text: String): List<String> =
        text.split(',', ';', '\n', '\r')
            .map { normalize(it) }
            .filter { it.isNotEmpty() }
            .distinct()

    fun format(terms: List<String>): String = terms.joinToString(", ")
}
