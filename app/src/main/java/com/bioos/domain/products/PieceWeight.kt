package com.bioos.domain.products

import org.json.JSONObject

/**
 * Szacunek AI wagi JEDNEJ sztuki produktu (np. kasztan jadalny) — osobne, strukturalne zapytanie z walidacją zakresu. Kolejność w asystencie:
 * Twoja ręczna waga → domyślna z USDA → szacunek AI (zapis przy produkcie, znacznik „!”) → dopiero wtedy pytanie. Wynik jest orientacyjny (możliwy błąd).
 */
object PieceWeightPrompts {
    const val SYSTEM = "Jesteś asystentem żywieniowym. Podajesz WYŁĄCZNIE typową wagę JEDNEJ sztuki wskazanego produktu spożywczego w gramach, jako JSON: " +
        "{\"gramy_na_sztuke\":liczba,\"pewnosc\":\"niska\"|\"srednia\"|\"wysoka\"}. Jeśli produkt nie jest jedzony na sztuki albo go nie znasz, zwróć {\"nieznany\":true}. " +
        "Nie dodawaj żadnego innego tekstu."

    fun user(name: String, brand: String?): String =
        "Produkt: ${name.trim()}" + (brand?.trim()?.takeIf { it.isNotEmpty() }?.let { ", marka: $it" } ?: "") + ". Ile gramów waży jedna sztuka?"
}

sealed class PieceWeightParse {
    data class Ok(val grams: Double) : PieceWeightParse()
    data class Bad(val reason: String) : PieceWeightParse()
}

object PieceWeightParser {
    const val MIN_G = 0.5

    fun parse(raw: String): PieceWeightParse {
        val start = raw.indexOf('{'); val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return PieceWeightParse.Bad("odpowiedź nie jest JSON-em")
        val o = runCatching { JSONObject(raw.substring(start, end + 1)) }.getOrNull() ?: return PieceWeightParse.Bad("odpowiedź nie jest poprawnym JSON-em")
        if (o.optBoolean("nieznany", false)) return PieceWeightParse.Bad("AI nie zna wagi sztuki tego produktu")
        val g = if (o.has("gramy_na_sztuke") && !o.isNull("gramy_na_sztuke")) o.optDouble("gramy_na_sztuke", Double.NaN) else Double.NaN
        if (!g.isFinite()) return PieceWeightParse.Bad("brak liczby gramów")
        if (g < MIN_G || ProductValidation.pieceWeightError(g) != null) return PieceWeightParse.Bad("waga poza rozsądnym zakresem ($g g)")
        return PieceWeightParse.Ok(Math.round(g * 10.0) / 10.0)
    }
}
