package com.bioos.domain.micro

import com.bioos.domain.profile.Sex

/**
 * Wyróżnione mikroelementy (ekran Dieta → „Mikroelementy dziś”). To OGÓLNE zalecenia dla osób trenujących, a nie wynik norm — służą wyłącznie do tego, co pokazać na wierzchu.
 * NIE wpływają na obliczenia, plany ani posiłki (zasada: mikro tylko informacja). Lista domyślna jest w jednym miejscu (tutaj); użytkownik może ją zmienić w Ustawieniach.
 */
object HighlightedMicros {
    /** Domyślne wyróżnienia: kobieta — żelazo, wapń, foliany, witamina D; mężczyzna — cynk, magnez, potas, witamina D. */
    val DEFAULT_FEMALE: List<Micro> = listOf(Micro.IRON, Micro.CALCIUM, Micro.FOLATE, Micro.VITAMIN_D)
    val DEFAULT_MALE: List<Micro> = listOf(Micro.ZINC, Micro.MAGNESIUM, Micro.POTASSIUM, Micro.VITAMIN_D)

    const val DISCLAIMER = "Wyróżnione składniki to ogólne zalecenia dla osób trenujących, nie wynik norm ani diagnoza. Lista nie zmienia obliczeń ani planów posiłków."

    fun defaults(sex: Sex?): List<Micro> = when (sex) {
        Sex.FEMALE -> DEFAULT_FEMALE
        Sex.MALE -> DEFAULT_MALE
        null -> emptyList()
    }

    /** Lista faktycznie użyta: własna użytkownika (gdy zapisana) albo domyślna dla płci. */
    fun resolve(sex: Sex?, custom: Set<Micro>?): Set<Micro> = (custom ?: defaults(sex).toSet())
}

/** Pamięć własnej listy wyróżnionych (osobno dla każdej płci); null = domyślna. SharedPreferences w aplikacji, atrapa w testach. */
interface HighlightStore {
    fun get(sex: Sex): Set<Micro>?
    fun set(sex: Sex, micros: Set<Micro>?)
}

class MemoryHighlightStore : HighlightStore {
    private val m = mutableMapOf<Sex, Set<Micro>>()
    override fun get(sex: Sex) = m[sex]
    override fun set(sex: Sex, micros: Set<Micro>?) { if (micros == null) m.remove(sex) else m[sex] = micros }
}

/** Jedno wiersz podsumowania i chipy dla wyróżnionych. Bez wpływu na obliczenia. */
data class MicroChip(val micro: Micro, val percent: Double?, val incomplete: Boolean, val ai: Boolean)

data class MicroSummary(val inNorm: Int, val withNorm: Int, val aiCount: Int, val chips: List<MicroChip>) {
    /** „mikro: 9/14 w normie · ! 3 szacunki” (mianownik = składniki, które mają normę w źródle). */
    val text: String get() = "mikro: $inNorm/$withNorm w normie" + if (aiCount > 0) " · ! $aiCount ${plural(aiCount)}" else ""

    private fun plural(n: Int) = when {
        n == 1 -> "szacunek"
        n % 10 in 2..4 && n % 100 !in 12..14 -> "szacunki"
        else -> "szacunków"
    }

    companion object {
        /** „W normie” = % normy ≥ 100 (suma niekompletna to dolna granica — nie liczymy jej jako „w normie”, dopóki sama nie przekroczy normy). */
        fun build(rows: List<MicroRow>, highlighted: Set<Micro>): MicroSummary {
            val withNorm = rows.filter { it.percent != null }
            return MicroSummary(
                inNorm = withNorm.count { it.percent!! >= 100.0 }, withNorm = withNorm.size,
                aiCount = rows.count { it.ai },
                chips = rows.filter { it.micro in highlighted }.map { MicroChip(it.micro, it.percent, it.incomplete, it.ai) }
            )
        }
    }
}
