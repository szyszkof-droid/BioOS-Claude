package com.bioos.domain.products

/**
 * Filtr odczytów ze skanera: kod przechodzi dopiero, gdy jest POPRAWNY (suma kontrolna EAN) i zobaczony [requiredHits] razy z rzędu
 * w oknie [windowMs] — pojedyncza błędnie odczytana klatka nie wywoła wyszukiwania. Czysta logika, zegar wstrzykiwany.
 */
class BarcodeStabilizer(private val requiredHits: Int = 2, private val windowMs: Long = 1_500L) {
    private var last: String? = null
    private var hits = 0
    private var firstSeenMs = 0L

    /** Zwraca kod (same cyfry), gdy jest już pewny; w przeciwnym razie null. */
    fun offer(raw: String, nowMs: Long): String? {
        if (!Ean.isValid(raw)) return null
        val code = Ean.clean(raw)
        if (code == last && nowMs - firstSeenMs <= windowMs) hits++ else { last = code; hits = 1; firstSeenMs = nowMs }
        if (hits < requiredHits) return null
        last = null; hits = 0
        return code
    }
}
