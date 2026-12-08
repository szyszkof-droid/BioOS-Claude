package com.bioos.data.products

/**
 * Co pójdzie do AI po JEDNYM kliknięciu „Wyślij do AI” (czysta reguła, bez sieci). Przycisk jest dostępny ZAWSZE, gdy jest co najmniej 1 zdjęcie (i nie trwa odczyt):
 * gdy lokalnie nie złożono wierszy tabeli ([SessionState.aiAllSuggested]) — [AllInOne]; gdy są zdjęcia niekompletne ([SessionState.aiCandidates]) — [Incomplete] (osobne zapytanie na zdjęcie);
 * w pozostałych przypadkach (odczyt kompletny albo rozpoznano tylko kolumnę „na porcję”, więc nie ma „kandydatów”) — [All]: wszystkie zdjęcia w jednym zapytaniu.
 * Wysłanie wymaga zgody w oknie (dostawca widzi całe zdjęcie); nic nie idzie samo.
 */
sealed class AiSendPlan {
    abstract val ids: List<Int>
    object None : AiSendPlan() { override val ids: List<Int> = emptyList() }
    data class AllInOne(override val ids: List<Int>) : AiSendPlan()
    data class Incomplete(override val ids: List<Int>) : AiSendPlan()
    data class All(override val ids: List<Int>) : AiSendPlan()

    /** true = jedno zapytanie ze wszystkimi zdjęciami ([LabelSession.runAiAll]). */
    val oneRequest: Boolean get() = this is AllInOne || this is All

    /** „Do AI trafią: zdjęcie 1, 2 i 3 (jedno zapytanie)” — lista zdjęć, które faktycznie pójdą. */
    fun describe(): String = describe(null)

    /**
     * To samo, ale numery zdjęć wg POZYCJI na ekranie ([screenOrder] = id zdjęć w kolejności miniatur), a nie wg stałych id: po usunięciu środkowego zdjęcia
     * miniatury są 1, 2 i opis mówi „zdjęcie 1 i 2”. Brak listy = stare zachowanie (id).
     */
    fun describe(screenOrder: List<Int>?): String = when (this) {
        None -> ""
        is AllInOne, is All -> "Do AI trafią: ${photos(positions(ids, screenOrder))} (jedno zapytanie)"
        is Incomplete -> "Do AI trafią: ${photos(positions(ids, screenOrder))} (osobne zapytanie dla każdego zdjęcia)"
    }

    companion object {
        /** id zdjęć → numery wg pozycji na ekranie (1, 2, …); id spoza listy zostaje bez zmian. */
        fun positions(ids: List<Int>, screenOrder: List<Int>?): List<Int> =
            if (screenOrder == null) ids else ids.map { id -> screenOrder.indexOf(id).let { if (it < 0) id else it + 1 } }.sorted()

        fun photos(ids: List<Int>): String = "zdjęcie " + when (ids.size) { 0 -> ""; 1 -> "${ids[0]}"; else -> ids.dropLast(1).joinToString(", ") + " i " + ids.last() }

        fun of(s: SessionState): AiSendPlan {
            if (s.busy || s.photos.isEmpty()) return None
            val all = s.photos.filter { it.status != PhotoStatus.READING }.map { it.id }.sorted()
            if (all.isEmpty()) return None
            if (s.aiAllSuggested) return AllInOne(all)
            if (s.aiCandidates.isNotEmpty()) return Incomplete(s.aiCandidates.sorted())
            return All(all)
        }

        /** Odczyt niekompletny (brakuje pola wymaganego): przycisk jest wyróżniony; kompletny — zwykły. */
        fun highlighted(s: SessionState): Boolean = s.merged.missingRequired.isNotEmpty()
    }
}

/** Czy wysyłka do AI jest możliwa; [Blocked.reason] to jedna linia pod nieaktywnym przyciskiem. Brak zgody NIE blokuje: okno zgody pojawia się po kliknięciu. */
sealed class AiGate {
    object Ready : AiGate()
    data class Blocked(val reason: String) : AiGate()

    companion object {
        fun of(hasKey: Boolean, hasModel: Boolean, online: Boolean): AiGate = when {
            !hasKey -> Blocked("Dodaj klucz w Ustawieniach")
            !hasModel -> Blocked("Dodaj model AI w Ustawieniach")
            !online -> Blocked("Brak internetu")
            else -> Ready
        }
    }
}
