package com.bioos.domain.nutrition

import com.bioos.domain.micro.Micro
import com.bioos.domain.profile.Sex

/** Rodzaj normy w źródle: RDA = zalecane spożycie, AI = wystarczające spożycie (gdy brak danych na RDA). */
enum class NormKind(val label: String) { RDA("zalecane spożycie, RDA"), AI("wystarczające spożycie, AI") }

/** Wydanie źródła, z którego pochodzi wartość normy. */
enum class NormEdition(val label: String) { E2024("wydanie 2024"), E2020("wydanie 2020") }

/**
 * Jedna norma dla dorosłych: [amount] w jednostce aplikacji ([Micro.unit]) dla płci [sex] w wieku [ageFrom]..[ageTo] lat (włącznie).
 * [ref] = tabela i strona w źródle (np. „tab. 27, s. 453”; numeracja stron książki), [edition] = z którego wydania pochodzi wartość, [note] = uwaga o przeliczeniu jednostki.
 */
data class MicroNorm(
    val micro: Micro, val sex: Sex, val ageFrom: Int, val ageTo: Int, val amount: Double, val kind: NormKind = NormKind.RDA,
    val ref: String = "", val note: String? = null, val edition: NormEdition = NormEdition.E2024
) {
    /** Pełne cytowanie wpisu: wydanie, tabela, strona (do UI i README). */
    val citation: String
        get() = when (edition) {
            NormEdition.E2024 -> "${PolishNorms.CITE_2024}, tabele zbiorcze, $ref"
            NormEdition.E2020 -> "${PolishNorms.CITE_2020}, $ref"
        }
}

/**
 * Tabela norm ze JAWNYM źródłem przy każdym wpisie. Liczby pochodzą wyłącznie z plików źródłowych (patrz [PolishNorms]) — brak normy = brak procentu (null), nigdy zgadywanie.
 *
 * Normy są osobne dla kobiet i mężczyzn. Bez wyboru płci (profil do uzupełnienia) normy nie są podawane — procent pojawia się po wyborze ([sexNote]).
 */
class MicroNormTable(val source: String, val norms: List<MicroNorm>) {
    val isEmpty: Boolean get() = norms.isEmpty()

    fun entryFor(micro: Micro, sex: Sex?, ageYears: Int): MicroNorm? {
        if (sex == null) return null
        return norms.firstOrNull { it.micro == micro && it.sex == sex && ageYears in it.ageFrom..it.ageTo }
    }

    fun normFor(micro: Micro, sex: Sex?, ageYears: Int): Double? = entryFor(micro, sex, ageYears)?.amount

    /** % normy albo null, gdy normy nie ma w tabeli (albo spożycie nieznane — brak danych ≠ 0). */
    fun percent(micro: Micro, intake: Double?, sex: Sex?, ageYears: Int): Double? {
        if (intake == null || intake < 0) return null
        val norm = normFor(micro, sex, ageYears) ?: return null
        return intake / norm * 100.0
    }

    /** Informacja, gdy brak wyboru płci (null przy wybranej płci). */
    fun sexNote(sex: Sex?): String? = if (sex == null) "Wybierz płeć w profilu, żeby zobaczyć % normy." else null

    companion object {
        /**
         * Warstwowanie wydań: wartość z [primary] (2024) ma pierwszeństwo; dla grupy (składnik × płeć × wiek), której [primary] nie ma, bierzemy wpis z [fallback] (2020).
         * Wpis z [fallback] zachowuje swoje wydanie i cytowanie.
         */
        fun layered(source: String, primary: List<MicroNorm>, fallback: List<MicroNorm>): MicroNormTable {
            fun covered(n: MicroNorm) = primary.any { it.micro == n.micro && it.sex == n.sex && it.ageFrom <= n.ageTo && n.ageFrom <= it.ageTo }
            return MicroNormTable(source, primary + fallback.filterNot(::covered))
        }
    }
}

/**
 * Normy żywienia dla populacji Polski — dorośli (19+ lat). Główne źródło: wydanie 2024 (tabele zbiorcze), awaryjne: wydanie 2020 — tylko tam, gdzie 2024 nie ma wartości.
 * Wartości przepisane z tabel źródeł (numery stron wg numeracji książki; oba wydania sprawdzone na obrazach stron); w ciąży i przy karmieniu piersią norm NIE zawieramy.
 * W obu wydaniach wartości dla tych 15 składników są identyczne, więc obecnie wszystko pochodzi z 2024, a 2020 jest zabezpieczeniem.
 * Brak normy w źródle: omega-3 (źródło podaje EPA+DHA 250 mg/dobę oraz ALA 0,5% energii — to nie jest norma na sumę omega-3 w mg), więc nie podajemy % normy.
 */
object PolishNorms {
    const val CITE_2024 = "Normy żywienia dla populacji Polski, NIZP PZH-PIB, wydanie 2024 (wg opisu na stronie PZH; plik bez strony tytułowej)"
    const val CITE_2020 = "Normy żywienia dla populacji Polski i ich zastosowanie, red. M. Jarosz, E. Rychlik, K. Stoś, J. Charzewska, NIZP-PZH, Warszawa 2020 (Jarosz i in.)"
    const val SOURCE = "$CITE_2024; awaryjnie: $CITE_2020"
    const val SOURCE_SHORT = "Normy żywienia dla populacji Polski (NIZP PZH-PIB, wyd. 2024; awaryjnie wyd. 2020)"

    /** Przedziały wieku dorosłych w tabelach źródła: 19–30, 31–50, 51–65, 66–75, >75 lat. */
    val ADULT_BANDS: List<IntRange> = listOf(19..30, 31..50, 51..65, 66..75, 76..130)

    private class Builder(val edition: NormEdition) {
        val out = ArrayList<MicroNorm>()
        fun add(micro: Micro, sex: Sex, kind: NormKind, ref: String, values: List<Double>, note: String? = null) {
            require(values.size == ADULT_BANDS.size)
            ADULT_BANDS.forEachIndexed { i, band -> out += MicroNorm(micro, sex, band.first, band.last, values[i], kind, ref, note, edition) }
        }
        fun both(micro: Micro, kind: NormKind, ref: String, values: List<Double>, note: String? = null) {
            add(micro, Sex.MALE, kind, ref, values, note); add(micro, Sex.FEMALE, kind, ref, values, note)
        }
    }

    private fun same(v: Double) = List(5) { v }

    /** Wydanie 2024 — tabele zbiorcze (strony wg numeracji książki: 447–455). Sprawdzone na obrazach stron. */
    val NORMS_2024: List<MicroNorm> by lazy {
        val b = Builder(NormEdition.E2024)
        b.both(Micro.FIBER, NormKind.AI, "tab. 21, s. 447", listOf(25.0, 25.0, 25.0, 20.0, 20.0), "66+ lat: 20 g (przypis 1 w tabeli) z zastrzeżeniem w źródle (poziom zależny od wskazań lekarskich i dietetycznych)")
        b.both(Micro.SODIUM, NormKind.AI, "tab. 29, s. 455", same(1500.0), "AI = wystarczające spożycie, nie limit")
        b.both(Micro.POTASSIUM, NormKind.AI, "tab. 29, s. 455", same(3500.0))
        b.add(Micro.MAGNESIUM, Sex.MALE, NormKind.RDA, "tab. 27, s. 453", listOf(400.0, 420.0, 420.0, 420.0, 420.0))
        b.add(Micro.MAGNESIUM, Sex.FEMALE, NormKind.RDA, "tab. 27, s. 453", listOf(310.0, 320.0, 320.0, 320.0, 320.0))
        b.add(Micro.ZINC, Sex.MALE, NormKind.RDA, "tab. 28, s. 454", same(11.0))
        b.add(Micro.ZINC, Sex.FEMALE, NormKind.RDA, "tab. 28, s. 454", same(8.0))
        b.both(Micro.SELENIUM, NormKind.RDA, "tab. 28, s. 454", same(55.0))
        b.both(Micro.VITAMIN_D, NormKind.AI, "tab. 23, s. 449", same(15.0 * IU_PER_UG), "źródło: 15 µg; przeliczenie 1 µg = 40 IU")
        b.add(Micro.IRON, Sex.MALE, NormKind.RDA, "tab. 27, s. 453", same(10.0))
        b.add(Micro.IRON, Sex.FEMALE, NormKind.RDA, "tab. 27, s. 453", listOf(18.0, 18.0, 10.0, 10.0, 10.0))
        b.add(Micro.CALCIUM, Sex.MALE, NormKind.RDA, "tab. 27, s. 453", listOf(1000.0, 1000.0, 1000.0, 1200.0, 1200.0))
        b.add(Micro.CALCIUM, Sex.FEMALE, NormKind.RDA, "tab. 27, s. 453", listOf(1000.0, 1000.0, 1200.0, 1200.0, 1200.0))
        b.both(Micro.PHOSPHORUS, NormKind.RDA, "tab. 27, s. 453", same(700.0))
        b.both(Micro.VITAMIN_B12, NormKind.RDA, "tab. 26, s. 452", same(2.4))
        b.add(Micro.VITAMIN_C, Sex.MALE, NormKind.RDA, "tab. 24, s. 450", same(90.0))
        b.add(Micro.VITAMIN_C, Sex.FEMALE, NormKind.RDA, "tab. 24, s. 450", same(75.0))
        b.add(Micro.VITAMIN_E, Sex.MALE, NormKind.AI, "tab. 23, s. 449", same(10.0), "mg równoważnika α-tokoferolu")
        b.add(Micro.VITAMIN_E, Sex.FEMALE, NormKind.AI, "tab. 23, s. 449", same(8.0), "mg równoważnika α-tokoferolu")
        b.both(Micro.FOLATE, NormKind.RDA, "tab. 26, s. 452", same(400.0), "µg równoważnika folianów (DFE)")
        b.out.toList()
    }

    /** Wydanie 2020 — zabezpieczenie na wypadek braku wartości w 2024 (tabele i strony książki z 2020). */
    val NORMS_2020: List<MicroNorm> by lazy {
        val b = Builder(NormEdition.E2020)
        b.both(Micro.FIBER, NormKind.AI, "tab. 5, s. 164", listOf(25.0, 25.0, 25.0, 20.0, 20.0), "66+ lat: 20 g (przypis 1 w tabeli)")
        b.both(Micro.SODIUM, NormKind.AI, "tab. 1, s. 338", same(1500.0), "AI = wystarczające spożycie, nie limit")
        b.both(Micro.POTASSIUM, NormKind.AI, "tab. 1, s. 338", same(3500.0))
        b.add(Micro.MAGNESIUM, Sex.MALE, NormKind.RDA, "tab. 1, s. 277", listOf(400.0, 420.0, 420.0, 420.0, 420.0))
        b.add(Micro.MAGNESIUM, Sex.FEMALE, NormKind.RDA, "tab. 1, s. 277", listOf(310.0, 320.0, 320.0, 320.0, 320.0))
        b.add(Micro.ZINC, Sex.MALE, NormKind.RDA, "tab. 2, s. 289", same(11.0))
        b.add(Micro.ZINC, Sex.FEMALE, NormKind.RDA, "tab. 2, s. 289", same(8.0))
        b.both(Micro.SELENIUM, NormKind.RDA, "tab. 2, s. 289", same(55.0))
        b.both(Micro.VITAMIN_D, NormKind.AI, "tab. 2, s. 180", same(15.0 * IU_PER_UG), "źródło: 15 µg; przeliczenie 1 µg = 40 IU")
        b.add(Micro.IRON, Sex.MALE, NormKind.RDA, "tab. 1, s. 277", same(10.0))
        b.add(Micro.IRON, Sex.FEMALE, NormKind.RDA, "tab. 1, s. 277", listOf(18.0, 18.0, 10.0, 10.0, 10.0))
        b.add(Micro.CALCIUM, Sex.MALE, NormKind.RDA, "tab. 1, s. 277", listOf(1000.0, 1000.0, 1000.0, 1200.0, 1200.0))
        b.add(Micro.CALCIUM, Sex.FEMALE, NormKind.RDA, "tab. 1, s. 277", listOf(1000.0, 1000.0, 1200.0, 1200.0, 1200.0))
        b.both(Micro.PHOSPHORUS, NormKind.RDA, "tab. 1, s. 277", same(700.0))
        b.both(Micro.VITAMIN_B12, NormKind.RDA, "tab. 13, s. 235", same(2.4))
        b.add(Micro.VITAMIN_C, Sex.MALE, NormKind.RDA, "tab. 5, s. 196", same(90.0))
        b.add(Micro.VITAMIN_C, Sex.FEMALE, NormKind.RDA, "tab. 5, s. 196", same(75.0))
        b.add(Micro.VITAMIN_E, Sex.MALE, NormKind.AI, "tab. 3, s. 184", same(10.0), "mg równoważnika α-tokoferolu")
        b.add(Micro.VITAMIN_E, Sex.FEMALE, NormKind.AI, "tab. 3, s. 184", same(8.0), "mg równoważnika α-tokoferolu")
        b.both(Micro.FOLATE, NormKind.RDA, "tab. 12, s. 229", same(400.0), "µg równoważnika folianów (DFE)")
        b.out.toList()
    }

    val TABLE: MicroNormTable by lazy { MicroNormTable.layered(SOURCE, NORMS_2024, NORMS_2020) }

    /** 1 µg witaminy D = 40 IU (stały współczynnik przeliczenia jednostek, nie norma). */
    const val IU_PER_UG = 40.0

    /**
     * Czy norma jest CELEM, do którego dąży się przy spożyciu („w normie” = ≥ 100%, % normy, flaga „nisko od 3 dni”).
     * Sód: źródło podaje AI jako wystarczające spożycie dla dorosłych (1500 mg), nie limit i nie cel, a nadmiar sodu jest szkodliwy — 100% AI nie jest „dobre”,
     * więc sód jest tylko informacją („X mg (AI 1500 mg)”), bez procentu, bez „w normie” i bez flagi „nisko”.
     */
    fun isTarget(micro: Micro): Boolean = micro != Micro.SODIUM
}

object MicroNorms {
    val DEFAULT: MicroNormTable get() = PolishNorms.TABLE
}
