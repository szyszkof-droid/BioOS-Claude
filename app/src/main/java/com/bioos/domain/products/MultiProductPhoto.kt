package com.bioos.domain.products

import com.bioos.domain.format.PolishNumbers
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pojedynczy produkt odczytany przez AI Vision (Gemini / dostawca z Ustawień) ze zbiorczego zdjęcia produktów.
 * Zasada BioOS: model NIE wymyśla kalorii ani makro z głowy — odczytuje wyłącznie widoczne nazwy (lub części nazw),
 * marki oraz wydrukowaną na opakowaniu gramaturę (jeśli jest widoczna). Dopasowanie do zweryfikowanych produktów robi kod.
 */
data class DetectedPhotoItem(
    val rawName: String,
    val brand: String? = null,
    val suggestedGrams: Double? = null,
    val partialRead: Boolean = false
) {
    /** Fraza do pierwszego zapytania w [com.bioos.domain.kitchen.SharedResolver]: nazwa + marka (jeśli jeszcze nie ma jej w nazwie). */
    val queryPhrase: String
        get() {
            val cleanName = rawName.trim()
            val cleanBrand = brand?.trim()?.takeIf { it.isNotEmpty() } ?: return cleanName
            return if (cleanName.contains(cleanBrand, ignoreCase = true)) cleanName else "$cleanName $cleanBrand"
        }
}

enum class MultiPhotoMatchStatus {
    /** Jednoznacznie dopasowany produkt z bazy (PEWNE) albo ręcznie wybrany przez użytkownika z kandydatów / wyszukiwarki. */
    MATCHED,
    /** Wieloznaczny odczyt lub kilka pasujących wariantów w bazie (DO WYBORU — bez narzucania domyślnego). */
    AMBIGUOUS,
    /** Produkt wykluczony w profilu żywieniowym użytkownika. */
    EXCLUDED,
    /** Nierozpoznana lub częściowa nazwa z opakowania — użytkownik może poprawić frazę ręcznie i kliknąć „Dopasuj” albo wskazać produkt z bazy. */
    UNKNOWN
}

data class MultiPhotoDraftItem(
    val id: Int,
    val detected: DetectedPhotoItem,
    val editedPhrase: String,
    val gramsText: String,
    val status: MultiPhotoMatchStatus,
    val selectedProduct: ProductData? = null,
    val candidates: List<ProductData> = emptyList(),
    val note: String? = null,
    val included: Boolean = true
) {
    /** Gramatura z pola tekstowego (obsługuje przecinek/kropkę oraz przelicznik jednostek z [ScannerRules.amount], gdy produkt jest wybrany). */
    fun parsedGrams(): Double? {
        val raw = gramsText.trim()
        if (raw.isEmpty()) return null
        val direct = raw.replace(',', '.').removeSuffix("g").trim().toDoubleOrNull()
        if (direct != null && direct in 0.1..5000.0) return direct
        val p = selectedProduct ?: return null
        val res = ScannerRules.amount(p, raw) as? com.bioos.domain.kitchen.AmountResult.Ok ?: return null
        return res.grams.takeIf { it in 0.1..5000.0 }
    }

    /** Czy pozycja jest gotowa do zbiorczego zapisu w dzienniku (zaznaczona, ma wybrany produkt i poprawną gramaturę). */
    val isReadyToAdd: Boolean
        get() {
            if (!included) return false
            val p = selectedProduct ?: return false
            val g = parsedGrams() ?: return false
            if (g <= 0.0) return false
            val blockedByDeviation = !p.confirmed && ScannerRules.deviationNote(p) != null
            return !blockedByDeviation
        }
}

object MultiProductPhotoParser {
    const val MAX_ITEMS = 20
    const val DEFAULT_GRAMS = 100.0

    fun formatInitialGrams(grams: Double?): String {
        val g = grams?.takeIf { it in 1.0..5000.0 } ?: DEFAULT_GRAMS
        return PolishNumbers.trimmed(g)
    }

    /**
     * Parsuje odpowiedź JSON z modelu Vision do listy [DetectedPhotoItem].
     * Akceptuje zarówno obiekt `{"items": [...]}` / `{"products": [...]}`, jak i tablicę `[...]` (również wewnątrz bloków ```json).
     */
    fun parseVisionJson(raw: String): List<DetectedPhotoItem> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()

        val array: JSONArray? = extractJsonArray(trimmed)
        if (array == null || array.length() == 0) return emptyList()

        val out = ArrayList<DetectedPhotoItem>()
        val seenKeys = HashSet<String>()

        for (i in 0 until array.length()) {
            if (out.size >= MAX_ITEMS) break
            val obj = array.optJSONObject(i) ?: continue
            val name = optCleanString(obj, "name", "rawName", "product", "nazwa", "produkt") ?: continue
            if (name.length < 2) continue
            val brand = optCleanString(obj, "brand", "marka")
            val grams = optPositiveGrams(obj, "grams", "suggestedGrams", "weightG", "packageG", "gramy")
            val partial = obj.optBoolean("partial", false) ||
                obj.optBoolean("partialRead", false) ||
                obj.optBoolean("czesciowe", false)

            val dedupKey = "${name.lowercase()}|${brand?.lowercase().orEmpty()}"
            if (!seenKeys.add(dedupKey)) continue

            out += DetectedPhotoItem(
                rawName = name,
                brand = brand,
                suggestedGrams = grams,
                partialRead = partial
            )
        }
        return out
    }

    /** Zwraca listę par `(ProductData, Double)` gotowych do zapisu w dzienniku lub wysłania do Kuchni. */
    fun readyToSave(items: List<MultiPhotoDraftItem>): List<Pair<ProductData, Double>> =
        items.mapNotNull { item ->
            if (!item.isReadyToAdd) null
            else {
                val p = item.selectedProduct ?: return@mapNotNull null
                val g = item.parsedGrams() ?: return@mapNotNull null
                p to g
            }
        }

    private fun extractJsonArray(text: String): JSONArray? {
        val objStart = text.indexOf('{')
        val objEnd = text.lastIndexOf('}')
        val arrStart = text.indexOf('[')
        val arrEnd = text.lastIndexOf(']')

        if (objStart >= 0 && objEnd > objStart && (arrStart < 0 || objStart < arrStart)) {
            val obj = runCatching { JSONObject(text.substring(objStart, objEnd + 1)) }.getOrNull()
            if (obj != null) {
                obj.optJSONArray("items")?.let { return it }
                obj.optJSONArray("products")?.let { return it }
                obj.optJSONArray("produkty")?.let { return it }
            }
        }
        if (arrStart >= 0 && arrEnd > arrStart) {
            runCatching { JSONArray(text.substring(arrStart, arrEnd + 1)) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun optCleanString(obj: JSONObject, vararg keys: String): String? {
        for (k in keys) {
            if (obj.has(k) && !obj.isNull(k)) {
                val v = obj.optString(k).trim()
                if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
            }
        }
        return null
    }

    private fun optPositiveGrams(obj: JSONObject, vararg keys: String): Double? {
        for (k in keys) {
            val num = AiNumber.read(obj, k)
            if (num != null && num in 1.0..5000.0) return num
        }
        return null
    }
}
