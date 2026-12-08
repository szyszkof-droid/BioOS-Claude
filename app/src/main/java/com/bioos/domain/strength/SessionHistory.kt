package com.bioos.domain.strength

/**
 * Oznaczanie pustych i bardzo krótkich sesji w historii Siły (czysta funkcja). Nic nie jest usuwane automatycznie — usunięcie tylko na polecenie użytkownika.
 * Sesja zakończona bez serii = „pusta”; zakończona w < [SHORT_MS], z najwyżej 1 serią i bez pomiaru tętna = „bardzo krótka, możliwa sesja testowa”.
 */
object SessionHistory {
    const val SHORT_MS = 120_000L

    fun note(startedAtMs: Long, endedAtMs: Long?, sets: Int, hrSets: Int): String? {
        if (endedAtMs == null) return null                                   // w toku
        if (sets == 0) return "Pusta sesja (bez zapisanych serii)."
        val duration = endedAtMs - startedAtMs
        if (duration in 0 until SHORT_MS && sets <= 1 && hrSets == 0) return "Bardzo krótka sesja (${duration / 1000} s, $sets seria, bez tętna) — możliwa sesja testowa."
        return null
    }
}
