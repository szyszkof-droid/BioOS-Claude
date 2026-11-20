package com.bioos.domain.products

/**
 * Szybkie, tanie pamięciowo parsowanie liczb dziesiętnych dla gorących pętli (import/odczyt tysięcy wierszy).
 * `String.toDoubleOrNull()` z biblioteki Kotlin sprawdza tekst dużym wyrażeniem regularnym; na ART (vivo X100 Ultra, pomiar 2026-11-20) 7,8 tys. wywołań × 18 pól
 * alokowało przejściowo 180–280 MB pamięci NATYWNEJ (zwalnianej dopiero po GC). `Double.parseDouble` w try/catch: +0 MB, 8× szybciej.
 * Zwraca null dla pustego, nieliczbowego i nieskończonego/NaN (źródła danych nie zawierają takich wartości — brak wartości = brak danych).
 */
object FastNumber {
    fun double(s: String?): Double? {
        if (s.isNullOrEmpty()) return null
        val c = s[0]
        if (!(c in '0'..'9' || c == '-' || c == '+' || c == '.')) return null          // odrzuca „NaN”, „Infinity” i tekst, zanim dojdzie do parsera
        for (ch in s) if (!(ch in '0'..'9' || ch == '.' || ch == '-' || ch == '+' || ch == 'e' || ch == 'E')) return null   // odrzuca spacje, sufiksy f/d i liczby szesnastkowe (0x1p3), które Java akceptuje
        val v = try { java.lang.Double.parseDouble(s) } catch (e: NumberFormatException) { return null }
        return v.takeIf { it.isFinite() }
    }
}
