package com.bioos.domain.nutrition

import com.bioos.domain.profile.Sex

/** Mikroelementy, dla których norma może zależeć od płci i wieku. */
enum class Micro(val label: String, val unit: String) {
    IRON("Żelazo", "mg"), CALCIUM("Wapń", "mg"), FOLATE("Foliany", "µg"), MAGNESIUM("Magnez", "mg"),
    ZINC("Cynk", "mg"), POTASSIUM("Potas", "mg"), SELENIUM("Selen", "µg"), VITAMIN_D("Witamina D", "µg")
}

/** Jedna norma: [amount] w [Micro.unit] dla płci [sex] w wieku [ageFrom]..[ageTo] lat (włącznie). */
data class MicroNorm(val micro: Micro, val sex: Sex, val ageFrom: Int, val ageTo: Int, val amount: Double)

/**
 * Tabela norm (% zalecanego spożycia) z JAWNYM źródłem. Aplikacja NIE zawiera wpisanych z pamięci liczb: tabelę trzeba załadować ze źródła
 * ([source] opisuje skąd: instytucja, dokument, rok) — brak normy = brak procentu (null), nigdy zgadywanie.
 *
 * Dla „Nie podaję” (i braku wyboru) bierzemy WYŻSZĄ z norm dla obu płci (ostrożnie: procent wychodzi niższy, więc niedobór nie zostaje przeoczony).
 */
class MicroNormTable(val source: String, val norms: List<MicroNorm>) {
    val isEmpty: Boolean get() = norms.isEmpty()

    fun normFor(micro: Micro, sex: Sex?, ageYears: Int): Double? {
        val matching = norms.filter { it.micro == micro && ageYears in it.ageFrom..it.ageTo }
        return when (sex) {
            Sex.MALE, Sex.FEMALE -> matching.firstOrNull { it.sex == sex }?.amount
            Sex.UNDISCLOSED, null -> matching.maxOfOrNull { it.amount }
        }
    }

    /** % normy albo null, gdy normy nie ma w tabeli (albo spożycie nieznane — brak danych ≠ 0). */
    fun percent(micro: Micro, intake: Double?, sex: Sex?, ageYears: Int): Double? {
        if (intake == null || intake < 0) return null
        val norm = normFor(micro, sex, ageYears) ?: return null
        return intake / norm * 100.0
    }
}

object MicroNorms {
    /** Pusta tabela: do czasu dostarczenia źródła (patrz README) aplikacja nie podaje procentów norm. */
    val DEFAULT = MicroNormTable("brak załadowanego źródła norm", emptyList())
}
