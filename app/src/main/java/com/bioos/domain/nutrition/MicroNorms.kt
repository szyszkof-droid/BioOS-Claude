package com.bioos.domain.nutrition

import com.bioos.domain.micro.Micro
import com.bioos.domain.profile.Sex

/** Rodzaj normy w źródle: RDA = zalecane spożycie, AI = wystarczające spożycie (gdy brak danych na RDA). */
enum class NormKind(val label: String) { RDA("zalecane spożycie, RDA"), AI("wystarczające spożycie, AI") }

/**
 * Jedna norma dla dorosłych: [amount] w jednostce aplikacji ([Micro.unit]) dla płci [sex] w wieku [ageFrom]..[ageTo] lat (włącznie).
 * [ref] = tabela i strona w źródle (numer strony według numeracji książki), [note] = uwaga o przeliczeniu jednostki.
 */
data class MicroNorm(val micro: Micro, val sex: Sex, val ageFrom: Int, val ageTo: Int, val amount: Double, val kind: NormKind = NormKind.RDA, val ref: String = "", val note: String? = null)

/**
 * Tabela norm ze JAWNYM źródłem ([source]). Liczby pochodzą wyłącznie z pliku źródłowego (patrz [PolishNorms]) — brak normy = brak procentu (null), nigdy zgadywanie.
 *
 * Dla „Nie podaję” (i braku wyboru) używamy NIŻSZEJ z norm dla obu płci (procent wychodzi wyższy — informacja o niskim spożyciu pojawia się tylko, gdy jest niskie
 * nawet względem niższej normy); UI opisuje to wprost ([sexNote]).
 */
class MicroNormTable(val source: String, val norms: List<MicroNorm>) {
    val isEmpty: Boolean get() = norms.isEmpty()

    fun entryFor(micro: Micro, sex: Sex?, ageYears: Int): MicroNorm? {
        val matching = norms.filter { it.micro == micro && ageYears in it.ageFrom..it.ageTo }
        return when (sex) {
            Sex.MALE, Sex.FEMALE -> matching.firstOrNull { it.sex == sex }
            Sex.UNDISCLOSED, null -> matching.minByOrNull { it.amount }
        }
    }

    fun normFor(micro: Micro, sex: Sex?, ageYears: Int): Double? = entryFor(micro, sex, ageYears)?.amount

    /** % normy albo null, gdy normy nie ma w tabeli (albo spożycie nieznane — brak danych ≠ 0). */
    fun percent(micro: Micro, intake: Double?, sex: Sex?, ageYears: Int): Double? {
        if (intake == null || intake < 0) return null
        val norm = normFor(micro, sex, ageYears) ?: return null
        return intake / norm * 100.0
    }

    /** Opis wyboru normy przy braku płci — do pokazania w UI. */
    fun sexNote(sex: Sex?): String? =
        if (sex == null || sex == Sex.UNDISCLOSED) "Płeć „nie podaję”: przyjęto NIŻSZĄ z norm dla kobiet i mężczyzn (jeśli się różnią)." else null
}

/**
 * Normy żywienia dla populacji Polski — dorośli (19+ lat). Źródło: książka [SOURCE] (lokalny plik docs/normy-zywienia.pdf, nie jest w repozytorium).
 * Wartości przepisane z tabel źródła (numery stron wg numeracji książki); w ciąży i przy karmieniu piersią norm NIE zawieramy (aplikacja do nich nie służy).
 * Brak normy w źródle: omega-3 (źródło podaje DHA+EPA 250 mg/dobę oraz ALA 0,5% energii — to nie jest norma na sumę omega-3 w mg), więc nie podajemy % normy.
 */
object PolishNorms {
    const val SOURCE = "Normy żywienia dla populacji Polski i ich zastosowanie, red. M. Jarosz, E. Rychlik, K. Stoś, J. Charzewska, NIZP-PZH, Warszawa 2020"
    const val SOURCE_SHORT = "Normy żywienia dla populacji Polski (NIZP-PZH, 2020)"

    /** Przedziały wieku dorosłych w tabelach źródła: 19–30, 31–50, 51–65, 66–75, >75 lat. */
    val ADULT_BANDS: List<IntRange> = listOf(19..30, 31..50, 51..65, 66..75, 76..130)

    private val out = ArrayList<MicroNorm>()
    private fun add(micro: Micro, sex: Sex, kind: NormKind, ref: String, values: List<Double>, note: String? = null) {
        require(values.size == ADULT_BANDS.size)
        ADULT_BANDS.forEachIndexed { i, band -> out += MicroNorm(micro, sex, band.first, band.last, values[i], kind, ref, note) }
    }
    private fun both(micro: Micro, kind: NormKind, ref: String, values: List<Double>, note: String? = null) { add(micro, Sex.MALE, kind, ref, values, note); add(micro, Sex.FEMALE, kind, ref, values, note) }
    private fun same(v: Double) = List(5) { v }

    val TABLE: MicroNormTable by lazy {
        out.clear()
        both(Micro.FIBER, NormKind.AI, "Tabela 5, s. 164", listOf(25.0, 25.0, 25.0, 20.0, 20.0), "66+ lat: 20 g (przypis 1 w tabeli; zweryfikowane na obrazie strony 164) z zastrzeżeniem w źródle (poziom zależny od wskazań lekarskich i dietetycznych)")
        both(Micro.SODIUM, NormKind.AI, "Tabela 1, s. 338", same(1500.0))
        both(Micro.POTASSIUM, NormKind.AI, "Tabela 1, s. 338", same(3500.0))
        add(Micro.MAGNESIUM, Sex.MALE, NormKind.RDA, "Tabela 1, s. 277", listOf(400.0, 420.0, 420.0, 420.0, 420.0))
        add(Micro.MAGNESIUM, Sex.FEMALE, NormKind.RDA, "Tabela 1, s. 277", listOf(310.0, 320.0, 320.0, 320.0, 320.0))
        add(Micro.ZINC, Sex.MALE, NormKind.RDA, "Tabela 2, s. 289", same(11.0))
        add(Micro.ZINC, Sex.FEMALE, NormKind.RDA, "Tabela 2, s. 289", same(8.0))
        both(Micro.SELENIUM, NormKind.RDA, "Tabela 2, s. 289", same(55.0))
        both(Micro.VITAMIN_D, NormKind.AI, "Tabela 2, s. 180", same(15.0 * IU_PER_UG), "źródło: 15 µg; przeliczenie 1 µg = 40 IU")
        add(Micro.IRON, Sex.MALE, NormKind.RDA, "Tabela 1, s. 277", same(10.0))
        add(Micro.IRON, Sex.FEMALE, NormKind.RDA, "Tabela 1, s. 277", listOf(18.0, 18.0, 10.0, 10.0, 10.0))
        add(Micro.CALCIUM, Sex.MALE, NormKind.RDA, "Tabela 1, s. 277", listOf(1000.0, 1000.0, 1000.0, 1200.0, 1200.0))
        add(Micro.CALCIUM, Sex.FEMALE, NormKind.RDA, "Tabela 1, s. 277", listOf(1000.0, 1000.0, 1200.0, 1200.0, 1200.0))
        both(Micro.PHOSPHORUS, NormKind.RDA, "Tabela 1, s. 277", same(700.0))
        both(Micro.VITAMIN_B12, NormKind.RDA, "Tabela 13, s. 235", same(2.4))
        add(Micro.VITAMIN_C, Sex.MALE, NormKind.RDA, "Tabela 5, s. 196", same(90.0))
        add(Micro.VITAMIN_C, Sex.FEMALE, NormKind.RDA, "Tabela 5, s. 196", same(75.0))
        add(Micro.VITAMIN_E, Sex.MALE, NormKind.AI, "Tabela 3, s. 184", same(10.0), "mg równoważnika α-tokoferolu")
        add(Micro.VITAMIN_E, Sex.FEMALE, NormKind.AI, "Tabela 3, s. 184", same(8.0), "mg równoważnika α-tokoferolu")
        both(Micro.FOLATE, NormKind.RDA, "Tabela 12, s. 229", same(400.0), "µg równoważnika folianów")
        MicroNormTable(SOURCE, out.toList())
    }

    /** 1 µg witaminy D = 40 IU (stały współczynnik przeliczenia jednostek, nie norma). */
    const val IU_PER_UG = 40.0
}

object MicroNorms {
    val DEFAULT: MicroNormTable get() = PolishNorms.TABLE
}
