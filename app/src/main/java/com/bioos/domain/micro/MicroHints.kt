package com.bioos.domain.micro

import com.bioos.domain.kitchen.ExclusionFilter
import com.bioos.domain.kitchen.FoodExclusion

/** Jedna miękka podpowiedź: składnik „nisko od 3 dni” + 1–2 zwykłe produkty. Nie zmienia kalorii, makro ani reszty posiłku. */
data class MicroHint(val micro: Micro, val foods: List<String>) {
    val text: String get() = "Podpowiedź (nieobowiązkowa): ${micro.label} bywa nisko od 3 dni — np. ${foods.joinToString(" albo ")}. Nic nie zmienia w kaloriach ani makro."
}

/**
 * Mikro jako DODATEK, nigdy ograniczenie (hierarchia: kalorie > białko > tłuszcz i węglowodany > wykluczenia, preferencje, prostota > błonnik i woda > mikro).
 * Podpowiedź powstaje w KODZIE (model jej nie widzi i nie układa posiłków pod mikro): tylko dla składnika z flagą „nisko od 3 dni”, z krótkiej listy ZWYKŁYCH
 * produktów z polskich sklepów, bez produktów z wykluczeń użytkownika, bez suplementów, podrobów i egzotyki.
 */
object MicroHints {
    /** Zwykłe produkty (kolejność = pierwszeństwo). Celowo bez wątróbki, podrobów, egzotyki i suplementów; sód, błonnik i omega-3 nie mają podpowiedzi. */
    val FOODS: Map<Micro, List<String>> = mapOf(
        Micro.POTASSIUM to listOf("ziemniaki", "banan", "pomidory"),
        Micro.MAGNESIUM to listOf("kasza gryczana", "płatki owsiane", "orzechy"),
        Micro.ZINC to listOf("jajka", "ser żółty", "chude mięso"),
        Micro.SELENIUM to listOf("jajka", "tuńczyk w puszce", "chleb razowy"),
        Micro.IRON to listOf("soczewica", "chude mięso", "kasza gryczana"),
        Micro.CALCIUM to listOf("mleko", "jogurt naturalny", "twaróg"),
        Micro.VITAMIN_B12 to listOf("jajka", "mleko", "jogurt naturalny"),
        Micro.VITAMIN_C to listOf("papryka", "pomarańcza", "kapusta kiszona"),
        Micro.VITAMIN_E to listOf("olej rzepakowy", "migdały", "słonecznik"),
        Micro.FOLATE to listOf("brokuły", "soczewica", "szpinak"),
        Micro.VITAMIN_D to listOf("łosoś", "jajka", "śledź")
    )

    /** Najniższy % normy wygrywa. Flagi „niepewne” (niekompletne dane) pomijamy — podpowiedź nie powinna opierać się na zaniżonej sumie. */
    fun pick(low: Map<Micro, LowFlag>, exclusions: List<FoodExclusion>): MicroHint? {
        for ((micro, _) in low.entries.filter { !it.value.uncertain }.sortedBy { it.value.averagePercent }) {
            val allowed = FOODS[micro].orEmpty().filter { ExclusionFilter.matchName(it, exclusions) == null }.take(2)
            if (allowed.isNotEmpty()) return MicroHint(micro, allowed)
        }
        return null
    }
}
