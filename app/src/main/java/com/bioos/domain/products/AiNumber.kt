package com.bioos.domain.products

import org.json.JSONObject

/**
 * Liczba z odpowiedzi AI przy odczycie etykiety: liczba JSON ALBO tekst z separatorem dziesiętnym dokładnie jak na zdjęciu („76,3”, „76.3”, „1 234,5”). Prompt prosi o tekst z separatorem,
 * żeby model nie gubił przecinków (76,3 → 763); parser rozumie oba zapisy. Nic nie jest poprawiane „na oko” — nieczytelny tekst = null.
 */
object AiNumber {
    private val PLAIN = Regex("""[-+]?\d+(?:[.,]\d+)?""")

    fun parseText(raw: String): Double? {
        var t = raw.trim().replace('\u00A0', ' ').replace(" ", "")
        t = t.trimEnd { !it.isDigit() }                        // jednostka na końcu („76,3g”)
        if (t.isEmpty()) return null
        val lastComma = t.lastIndexOf(','); val lastDot = t.lastIndexOf('.')
        if (lastComma >= 0 && lastDot >= 0) {                  // „1,234.5” albo „1.234,5”: ostatni separator jest dziesiętny, pozostałe to tysiące
            val dec = maxOf(lastComma, lastDot)
            t = t.substring(0, dec).replace(",", "").replace(".", "") + "." + t.substring(dec + 1)
        } else t = t.replace(',', '.')
        return if (PLAIN.matches(t)) t.toDoubleOrNull()?.takeIf { it.isFinite() } else null
    }

    fun read(j: JSONObject, key: String): Double? {
        if (!j.has(key) || j.isNull(key)) return null
        return when (val v = j.get(key)) {
            is Number -> v.toDouble().takeIf { it.isFinite() }
            is String -> parseText(v)
            else -> null
        }
    }
}
