package com.bioos.domain.micro

import com.bioos.domain.nutrition.MicroNorm
import com.bioos.domain.nutrition.MicroNormTable
import com.bioos.domain.nutrition.PolishNorms
import com.bioos.domain.profile.Sex

/** Parametry flagi „nisko od N dni”: poniżej [lowBelowPercent] % normy w każdym z [days] ostatnich pełnych dni. */
data class LowIntakeParams(val days: Int = 3, val lowBelowPercent: Double = 70.0)

/** Wiersz listy mikro: wartość dnia, % normy (null = brak normy w źródle albo norma tylko informacyjna — sód), oznaczenia i flaga niskiego spożycia. */
data class MicroRow(
    val micro: Micro,
    val value: Double,
    val percent: Double?,
    val norm: MicroNorm?,
    /** Któryś produkt w dzisiejszych wpisach nie miał tej wartości — suma i procent są dolną granicą. */
    val incomplete: Boolean,
    /** W sumie są szacunki AI (albo katalogu offline) — „!”. */
    val ai: Boolean,
    val low: LowFlag? = null
)

/** Niskie spożycie przez kilka dni z rzędu: [averagePercent] z ostatnich dni; [uncertain] = w któryś z dni dane były niekompletne (prawdziwa wartość może być wyższa). */
data class LowFlag(val days: Int, val averagePercent: Double, val uncertain: Boolean, val ai: Boolean)

object MicroReport {
    /** Lista dzisiejszych mikro z % normy. [percent] liczymy z sumy dnia także przy niekompletnych danych (z adnotacją), ale nigdy bez wpisów (brak danych ≠ 0). */
    fun today(todayEntries: List<LoggedMicros>, norms: MicroNormTable, sex: Sex?, ageYears: Int, low: Map<Micro, LowFlag> = emptyMap()): List<MicroRow> {
        val totals = DayMicros.total(todayEntries)
        return totals.map { t ->
            val norm = norms.entryFor(t.micro, sex, ageYears)
            // sód: tylko informacja (AI to wystarczające spożycie, nie cel) — norma jest pokazana, ale bez procentu
            val pct = if (todayEntries.isEmpty() || norm == null || !PolishNorms.isTarget(t.micro)) null else t.value / norm.amount * 100.0
            MicroRow(t.micro, t.value, pct, norm, t.incomplete, t.ai, low[t.micro])
        }
    }

    /**
     * Flaga „nisko od N dni”: [lastDays] = wpisy z ostatnich N PEŁNYCH dni (bez dzisiejszego), najnowszy pierwszy. Brak wpisów w którymkolwiek z dni = brak flagi
     * (nie wiemy, czy spożycie było niskie). Flaga, gdy średni % normy < próg ORAZ każdy dzień osobno poniżej progu.
     */
    fun lowFlags(lastDays: List<List<LoggedMicros>>, norms: MicroNormTable, sex: Sex?, ageYears: Int, params: LowIntakeParams = LowIntakeParams()): Map<Micro, LowFlag> {
        if (lastDays.size < params.days || lastDays.take(params.days).any { it.isEmpty() }) return emptyMap()
        val days = lastDays.take(params.days).map { DayMicros.total(it) }
        val out = LinkedHashMap<Micro, LowFlag>()
        for (m in Micro.ALL) {
            if (!PolishNorms.isTarget(m)) continue   // sód: bez flagi „nisko” (AI to nie cel, a niskie spożycie rzadko oznacza niedobór)
            val norm = norms.normFor(m, sex, ageYears) ?: continue
            val perDay = days.map { d -> d.first { it.micro == m } }
            val pct = perDay.map { it.value / norm * 100.0 }
            if (pct.all { it < params.lowBelowPercent } && pct.average() < params.lowBelowPercent) {
                out[m] = LowFlag(params.days, pct.average(), uncertain = perDay.any { it.incomplete }, ai = perDay.any { it.ai })
            }
        }
        return out
    }
}
