package com.bioos.domain.products

/** Użycie produktu: ile razy i kiedy ostatnio (dziennik posiłków, poprawki wyboru). */
data class UsageStat(val count: Int, val lastMs: Long)

/**
 * Kolejność opcji w wyborze produktu (decyzja użytkownika 2026-11-25): „Moje domyślne” na górze, potem ostatnio użyte, potem najczęstsze z historii; reszta w kolejności źródła.
 * Wpływa WYŁĄCZNIE na kolejność: nic nie jest zaznaczone ani dodane samo, liczba opcji się nie zmienia.
 */
object CandidateOrder {
    fun order(candidates: List<ProductData>, usage: Map<Long, UsageStat>, defaultRef: String?, refOf: (ProductData) -> String): List<ProductData> {
        if (candidates.size < 2) return candidates
        return candidates.withIndex().sortedWith(
            compareBy<IndexedValue<ProductData>> { if (defaultRef != null && refOf(it.value) == defaultRef) 0 else 1 }
                .thenByDescending { usage[it.value.id]?.lastMs ?: 0L }
                .thenByDescending { usage[it.value.id]?.count ?: 0 }
                .thenBy { it.index }
        ).map { it.value }
    }

    /** Statystyki użycia z par (id produktu, czas) — jedno użycie = jedno zdarzenie. */
    fun stats(events: List<Pair<Long, Long>>): Map<Long, UsageStat> =
        events.groupBy({ it.first }, { it.second }).mapValues { (_, ts) -> UsageStat(ts.size, ts.max()) }
}
