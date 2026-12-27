package com.bioos.domain.products

import org.json.JSONArray
import org.json.JSONObject

/**
 * Pojedynczy produkt odczytany przez AI Vision ze zbiorczego zdjęcia produktów.
 * Zasada BioOS: model NIE wymyśla kalorii ani makro z głowy — odczytuje wyłącznie widoczne nazwy (lub części nazw),
 * marki oraz wydrukowaną na opakowaniu gramaturę (jeśli jest widoczna).
 * Zgodnie z decyzją 41 waga z opakowania służy wyłącznie jako opcjonalna podpowiedź (chip), a nie automatyczna ilość w dzienniku.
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

/** Gotowy do zapisu w dzienniku wpis ze zdjęcia wielu produktów (D7: zachowuje [itemId], żeby odznaczać tylko faktycznie zapisane pozycje). */
data class ReadyMultiPhotoEntry(
    val itemId: Int,
    val product: ProductData,
    val decision: DiaryDecision.Ready
)

data class MultiPhotoDraftItem(
    val id: Int,
    val detected: DetectedPhotoItem,
    val editedPhrase: String,
    /** Pole ilości (gramy dla zwykłego produktu, liczba porcji dla [ProductData.portionBased]); domyślnie puste (D1, decyzja 41). */
    val gramsText: String = "",
    val status: MultiPhotoMatchStatus,
    val selectedProduct: ProductData? = null,
    val candidates: List<ProductData> = emptyList(),
    val note: String? = null,
    val included: Boolean = true,
    // Snapshot while the candidate picker is open. It is never a selected product.
    internal val previousQuantity: Pair<ProductData, String>? = null
) {
    /**
     * Dla produktu liczonego w porcjach ([ProductData.portionBased], D2 / decyzje 46 i 51):
     * parsuje liczbę porcji (0,01..20) bez żadnego przeliczania przez wymyślone 100 g.
     */
    fun parsedPortions(): Double? {
        val p = selectedProduct ?: return null
        if (!p.portionBased) return null
        val n = ScannerDiary.parsePortions(gramsText) ?: return null
        return n.takeIf { it > 0.0 && it <= ScannerDiary.MAX_PORTIONS }
    }

    /**
     * Dla zwykłego produktu (na 100 g): parsuje gramaturę z pola tekstowego (obsługuje przecinek/kropkę oraz przelicznik jednostek z [ScannerRules.amount]).
     * Dla produktów porcjowych ([ProductData.portionBased]) zwraca `null` (D2).
     */
    fun parsedGrams(): Double? {
        val p = selectedProduct
        if (p?.portionBased == true) return null
        val raw = gramsText.trim()
        if (raw.isEmpty()) return null
        val direct = raw.replace(',', '.').removeSuffix("g").trim().toDoubleOrNull()
        if (direct != null && direct in 0.1..5000.0) return direct
        if (p == null) return null
        val res = ScannerRules.amount(p, raw) as? com.bioos.domain.kitchen.AmountResult.Ok ?: return null
        return res.grams.takeIf { it in 0.1..5000.0 }
    }

    /** Czy pozycja ma dopasowany i dopuszczony produkt (niezależnie od tego, czy wpisano już ilość do dziennika). */
    val isProductMatched: Boolean
        get() {
            if (!included) return false
            val p = selectedProduct ?: return false
            val blockedByDeviation = !p.confirmed && ScannerRules.deviationNote(p) != null
            return !blockedByDeviation
        }

    /** Decyzja zapisu do dziennika: wymaga dopasowanego produktu ORAZ jawnie podanej ilości (gramów lub porcji — D1 i D2). */
    fun toDiaryDecision(): DiaryDecision.Ready? {
        if (!isProductMatched) return null
        val p = selectedProduct ?: return null
        return if (p.portionBased) {
            val portions = parsedPortions() ?: return null
            DiaryDecision.Ready(grams = null, portions = portions)
        } else {
            val grams = parsedGrams() ?: return null
            DiaryDecision.Ready(grams, null, com.bioos.domain.kitchen.AmountInput.conversionInput(gramsText))
        }
    }

    internal fun rememberQuantity(): Pair<ProductData, String>? =
        selectedProduct?.let { it to gramsText } ?: previousQuantity

    internal fun quantityFor(next: ProductData?): String {
        if (next == null) return ""
        val (previous, amount) = rememberQuantity() ?: return if (next.portionBased) "" else gramsText
        if (previous.id == 0L || previous.id != next.id || previous.portionBased != next.portionBased ||
            previous.portionLabel != next.portionLabel || previous.pieceWeightG != next.pieceWeightG ||
            previous.densityGPerMl != next.densityGPerMl) return ""
        return amount
    }

    fun editPhrase(text: String): MultiPhotoDraftItem {
        if (editedPhrase.trim() == text.trim()) return copy(editedPhrase = text)
        return copy(editedPhrase = text, status = MultiPhotoMatchStatus.UNKNOWN, selectedProduct = null,
            candidates = emptyList(), previousQuantity = if (text.isBlank()) null else rememberQuantity(),
            gramsText = if (text.isBlank() || selectedProduct != null || previousQuantity != null) "" else gramsText,
            note = "Nazwa zmieniona. Dopasuj produkt ponownie.")
    }

    /** Czy pozycja jest gotowa do zbiorczego zapisu w dzienniku (zaznaczona, ma wybrany produkt i jawnie wpisaną ilość). */
    val isReadyToAdd: Boolean
        get() = toDiaryDecision() != null
}

object MultiProductPhotoParser {
    const val MAX_ITEMS = 20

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
            val gramsConfidence = optCleanString(obj, "grams_confidence", "gramsConfidence", "pewnosc_gramatury")?.lowercase()
            val rawGrams = optPositiveGrams(obj, "grams", "suggestedGrams", "weightG", "packageG", "gramy")
            val grams = if (gramsConfidence == "low" || gramsConfidence == "niska") null else rawGrams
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

    /** Zwraca wpisy gotowe do zapisu w dzienniku wraz z identyfikatorem pozycji ([ReadyMultiPhotoEntry], D1/D2/D7). */
    fun readyEntries(items: List<MultiPhotoDraftItem>): List<ReadyMultiPhotoEntry> =
        items.mapNotNull { item ->
            val p = item.selectedProduct ?: return@mapNotNull null
            val dec = item.toDiaryDecision() ?: return@mapNotNull null
            ReadyMultiPhotoEntry(itemId = item.id, product = p, decision = dec)
        }

    /** Zwraca listę par `(ProductData, Double)` dla pozycji wagowych z jawnie podaną gramaturą (D1: pozycje bez ilości są pomijane). */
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
