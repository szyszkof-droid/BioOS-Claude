package com.bioos.domain.products

/** Kody kreskowe: EAN-8, UPC-A (12), EAN-13 z sumą kontrolną. */
object Ean {
    /** Zostawia same cyfry (spacje, myślniki). */
    fun clean(raw: String): String = raw.filter { it.isDigit() }

    fun isValid(raw: String): Boolean {
        val code = clean(raw)
        if (code.length !in setOf(8, 12, 13) || code.length != raw.trim().filter { !it.isWhitespace() && it != '-' }.length) return false
        val digits = code.map { it - '0' }
        val check = digits.last()
        var sum = 0
        // od prawej (bez cyfry kontrolnej): wagi 3,1,3,1...
        digits.dropLast(1).reversed().forEachIndexed { i, d -> sum += if (i % 2 == 0) d * 3 else d }
        return (10 - sum % 10) % 10 == check
    }

    /** Komunikat błędu po polsku albo null, gdy kod jest poprawny. */
    fun error(raw: String): String? = when {
        clean(raw).isEmpty() -> "Wpisz kod kreskowy (8, 12 lub 13 cyfr)."
        !isValid(raw) -> "Kod kreskowy jest niepoprawny (zła długość albo suma kontrolna) — sprawdź cyfry."
        else -> null
    }
}
