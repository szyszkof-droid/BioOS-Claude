package com.bioos.domain.micro

import com.bioos.domain.nutrition.EstimateSource

/** Mikro jednego wpisu dziennika w postaci niezależnej od Room: 8 dawnych wartości, 7 dodatkowych, zbiory „brak danych” i „szacunek AI”. */
data class LoggedMicros(
    val legacy: Map<Micro, Double>,
    val extra: Map<Micro, Double>,
    val missing: Set<Micro>,
    val ai: Set<Micro>,
    /** Dawna flaga: część dawnych 8 mikro to brak danych (wpisy sprzed v26 nie mają listy `missing` dla nich). */
    val legacyIncomplete: Boolean,
    val estimateSource: String
) {
    /** Wartość tego mikro w tym wpisie to BRAK DANYCH (zapisane 0 nie jest wartością). Jedna reguła dla sum, list i UI. */
    fun isMissing(m: Micro): Boolean = m in missing || (m.legacy && legacyIncomplete)
}

/** Suma dzienna jednego mikro: [incomplete] = któryś wpis nie miał pełnych danych, [ai] = w sumie są szacunki AI (albo katalogu offline). */
data class MicroTotal(val micro: Micro, val value: Double, val incomplete: Boolean, val ai: Boolean)

/** Jedno źródło prawdy dla sum dnia: wpisy dziennika → 15 sum z oznaczeniami. Bez norm — same wartości. */
object DayMicros {
    fun total(entries: List<LoggedMicros>): List<MicroTotal> = Micro.ALL.map { m ->
        var value = 0.0; var incomplete = false; var ai = false
        for (e in entries) {
            val v = if (m.legacy) e.legacy[m] ?: 0.0 else e.extra[m] ?: 0.0
            value += v
            if (e.isMissing(m)) incomplete = true
            // wpis z szacunku AI / katalogu offline: liczby (poza brakującymi) pochodzą z szacunku, nie z bazy produktów
            val estimated = e.estimateSource == EstimateSource.AI || e.estimateSource == EstimateSource.OFFLINE
            if (m in e.ai || (estimated && v > 0.0)) ai = true
        }
        MicroTotal(m, value, incomplete, ai)
    }
}
