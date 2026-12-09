package com.bioos.data.products

import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiPhotoDraftItem
import com.bioos.domain.products.MultiPhotoMatchStatus
import com.bioos.domain.products.MultiProductPhotoParser
import com.bioos.domain.products.ProductData

/**
 * Serwis dopasowujący produkty odczytane ze zbiorczego zdjęcia (Gemini / AI Vision) do lokalnej bazy produktów
 * przez wspólny rozstrzygacz [SharedResolver] ([com.bioos.data.dishes.StrictIngredientMatcher]).
 *
 * Przepływ:
 * 1. Model Vision zwraca listę odczytanych nazw (lub części nazw), marek i gramatur z opakowań.
 * 2. Dla każdej pozycji szukamy dopasowania po pełnej frazie (`nazwa + marka`), a gdy brak trafienia — po samej nazwie.
 * 3. Pozycje PEWNE są od razu zaznaczone i gotowe do dodania jednym przyciskiem.
 * 4. Pozycje wieloznaczne (DO WYBORU) pokazują chipy kandydatów z bazy.
 * 5. Pozycje nierozpoznane w 100% (NIEZNANE) pozwalają użytkownikowi ręcznie poprawić odczytaną nazwę i kliknąć „Dopasuj”
 *    albo wskazać produkt z wyszukiwarki.
 */
class MultiProductPhotoService(
    private val resolver: SharedResolver,
    private val adoptCandidate: suspend (ProductData) -> ProductData? = { it }
) {
    suspend fun resolveDetectedItems(detected: List<DetectedPhotoItem>): List<MultiPhotoDraftItem> =
        detected.mapIndexed { index, item ->
            val initialPhrase = item.queryPhrase
            val resolution = resolveWithBrandFallback(item)
            toDraftItem(
                id = index + 1,
                detected = item,
                editedPhrase = initialPhrase,
                gramsText = MultiProductPhotoParser.formatInitialGrams(item.suggestedGrams),
                resolution = resolution
            )
        }

    /** Ponowne dopasowanie pozycji po ręcznym poprawieniu nazwy przez użytkownika. */
    suspend fun rematchItem(item: MultiPhotoDraftItem, newPhrase: String): MultiPhotoDraftItem {
        val clean = newPhrase.trim()
        if (clean.isEmpty()) {
            return item.copy(
                editedPhrase = "",
                status = MultiPhotoMatchStatus.UNKNOWN,
                selectedProduct = null,
                candidates = emptyList(),
                note = "Wpisz nazwę produktu i kliknij „Dopasuj”."
            )
        }
        val resolution = resolver.resolve(clean)
        return toDraftItem(
            id = item.id,
            detected = item.detected,
            editedPhrase = clean,
            gramsText = item.gramsText,
            resolution = resolution
        )
    }

    /** Wybór jednego z kandydatów (lub produktu z wyszukiwarki); jeśli kandydat ma `id == 0L`, adoptuje go do bazy produktów. */
    suspend fun selectCandidate(item: MultiPhotoDraftItem, candidate: ProductData): MultiPhotoDraftItem {
        val resolved = if (candidate.id == 0L) adoptCandidate(candidate) ?: candidate else candidate
        return item.copy(
            status = MultiPhotoMatchStatus.MATCHED,
            selectedProduct = resolved,
            note = "Wybrano: ${resolved.displayName}",
            included = true
        )
    }

    private suspend fun resolveWithBrandFallback(item: DetectedPhotoItem): SharedResolution {
        val primary = resolver.resolve(item.queryPhrase)
        if (primary !is SharedResolution.Unknown) return primary
        val rawOnly = item.rawName.trim()
        if (rawOnly.isNotEmpty() && !rawOnly.equals(item.queryPhrase, ignoreCase = true)) {
            return resolver.resolve(rawOnly)
        }
        return primary
    }

    private suspend fun toDraftItem(
        id: Int,
        detected: DetectedPhotoItem,
        editedPhrase: String,
        gramsText: String,
        resolution: SharedResolution
    ): MultiPhotoDraftItem = when (resolution) {
        is SharedResolution.Sure -> {
            val product = if (resolution.product.id == 0L) adoptCandidate(resolution.product) ?: resolution.product else resolution.product
            val notes = buildList {
                if (detected.partialRead) add("częściowy odczyt z opakowania — sprawdź nazwę")
                resolution.note?.takeIf { it.isNotBlank() }?.let { add(it) }
            }.joinToString(" • ").ifBlank { null }
            MultiPhotoDraftItem(
                id = id,
                detected = detected,
                editedPhrase = editedPhrase,
                gramsText = gramsText,
                status = MultiPhotoMatchStatus.MATCHED,
                selectedProduct = product,
                candidates = emptyList(),
                note = notes,
                included = true
            )
        }
        is SharedResolution.Choose -> {
            val baseNote = resolution.note?.takeIf { it.isNotBlank() }
                ?: "Kilka pasujących produktów w bazie — wybierz właściwy jednym stuknięciem."
            MultiPhotoDraftItem(
                id = id,
                detected = detected,
                editedPhrase = editedPhrase,
                gramsText = gramsText,
                status = MultiPhotoMatchStatus.AMBIGUOUS,
                selectedProduct = null,
                candidates = resolution.options,
                note = baseNote,
                included = true
            )
        }
        is SharedResolution.Excluded -> {
            MultiPhotoDraftItem(
                id = id,
                detected = detected,
                editedPhrase = editedPhrase,
                gramsText = gramsText,
                status = MultiPhotoMatchStatus.EXCLUDED,
                selectedProduct = null,
                candidates = emptyList(),
                note = "Pominięto (${resolution.reason}). Możesz zmienić frazę lub odznaczyć.",
                included = false
            )
        }
        SharedResolution.Unknown -> {
            val hint = if (detected.partialRead) {
                "Częściowo widoczna nazwa — popraw ją ręcznie poniżej i kliknij „Dopasuj” albo wybierz z bazy."
            } else {
                "Brak jednoznacznego odpowiednika w bazie — popraw nazwę i kliknij „Dopasuj” albo wybierz z bazy."
            }
            MultiPhotoDraftItem(
                id = id,
                detected = detected,
                editedPhrase = editedPhrase,
                gramsText = gramsText,
                status = MultiPhotoMatchStatus.UNKNOWN,
                selectedProduct = null,
                candidates = emptyList(),
                note = hint,
                included = true
            )
        }
    }
}
