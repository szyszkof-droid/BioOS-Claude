package com.bioos.domain.micro

/** Zapis dodatkowych mikro w jednej kolumnie tekstowej: wartości („zelazo=1.2;wapn=30”) i zbiory kluczy („zelazo,wapn”). NULL ≠ 0: brak klucza = brak danych. */
object MicroCodec {
    /** Wszystkie nowe mikro bez danych — wartość domyślna kolumny `microMissing` (wpisy sprzed v26 nie mają tych sum). */
    val DEFAULT_MISSING: String = Micro.ALL.filter { !it.legacy }.joinToString(",") { it.key }

    fun encodeValues(values: Map<Micro, Double>): String =
        values.entries.filter { !it.key.legacy && it.value.isFinite() }.joinToString(";") { "${it.key.key}=${it.value}" }

    fun decodeValues(text: String): Map<Micro, Double> = buildMap {
        for (part in text.split(';')) {
            val i = part.indexOf('='); if (i <= 0) continue
            val m = Micro.byKey(part.substring(0, i)) ?: continue
            val v = part.substring(i + 1).toDoubleOrNull()?.takeIf { it.isFinite() } ?: continue
            put(m, v)
        }
    }

    fun encodeSet(keys: Set<Micro>): String = Micro.ALL.filter { it in keys }.joinToString(",") { it.key }
    fun decodeSet(text: String): Set<Micro> = text.split(',').mapNotNull { Micro.byKey(it.trim()) }.toSet()
}
