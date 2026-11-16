package com.bioos.domain.strength

/**
 * Zamienia wolny tekst „kontuzje / ograniczenia” z profilu na stawy, których ćwiczenia plan ma unikać.
 * To tylko filtr doboru ćwiczeń — nie diagnoza. Nierozpoznany tekst nie blokuje niczego (UI pokazuje, co rozpoznano).
 */
object InjuryFlags {
    private val keywords: Map<Joint, List<String>> = mapOf(
        Joint.KNEE to listOf("kolan", "rzepk", "więzadł", "wiezadl"),
        Joint.SHOULDER to listOf("bark", "naramien", "rotator"),
        Joint.LOWER_BACK to listOf("plec", "plecó", "kręgosł", "kregosl", "lędźw", "ledzw", "dysk", "rwa "),
        Joint.ELBOW to listOf("łokci", "łokie", "lokci", "lokie"),
        Joint.WRIST to listOf("nadgarst")
    )

    fun parse(text: String): Set<Joint> {
        val t = NameNorm.of(text) + " "
        if (t.isBlank()) return emptySet()
        return keywords.filterValues { words -> words.any { it in t } }.keys
    }
}
