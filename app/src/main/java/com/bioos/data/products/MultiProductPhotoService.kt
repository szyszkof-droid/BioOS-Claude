package com.bioos.data.products

import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiPhotoDraftItem
import com.bioos.domain.products.MultiPhotoMatchStatus
import com.bioos.domain.products.ProductData

/**
 * Serwis dopasowujący produkty odczytane ze zbiorczego zdjęcia (AI Vision) do lokalnej bazy produktów
 * przez wspólny rozstrzygacz [SharedResolver] ([com.bioos.data.dishes.StrictIngredientMatcher]).
 *
 * Przepływ:
 * 1. Model Vision zwraca listę odczytanych nazw (lub części nazw), marek i gramatur z opakowań.
 * 2. Dla każdej pozycji szukamy dopasowania po pełnej frazie (`nazwa + marka`), a gdy brak trafienia — po samej nazwie
 *    z jawną adnotacją „dopasowano bez marki X” (D4).
 * 3. Pole ilości pozostaje puste (D1, decyzja 41) — waga z opakowania jest pokazywana wyłącznie jako opcjonalny chip-podpowiedź.
 * 4. Pozycje wieloznaczne (DO WYBORU) pokazują chipy kandydatów z bazy.
 * 5. Pozycje nierozpoznane w 100% (NIEZNANE) pozwalają użytkownikowi ręcznie poprawić odczytaną nazwę i kliknąć „Dopasuj”
 *    albo wskazać produkt z wyszukiwarki.
 */
class MultiProductPhotoService(
    private val resolver: SharedResolver,
    private val adoptCandidate: suspend (ProductData) -> ProductData? = { it },
    /** Opcjonalny fallback wyszukiwania w katalogu (lokalne + referencyjne + OFF PL + OFF online) zwracany jako AMBIGUOUS zamiast UNKNOWN (Ważne 1). */
    private val searchFallback: (suspend (String) -> List<ProductData>)? = null
) {
    private data class FallbackResolution(
        val resolution: SharedResolution,
        val droppedBrandNote: String? = null
    )

    suspend fun resolveDetectedItems(detected: List<DetectedPhotoItem>): List<MultiPhotoDraftItem> =
        detected.mapIndexed { index, item ->
            val initialPhrase = item.queryPhrase
            val res = resolveWithBrandFallback(item)
            toDraftItem(
                id = index + 1,
                detected = item,
                editedPhrase = initialPhrase,
                gramsText = "", // D1 (decyzja 41): brak domyślnych 100 g ani automatycznego wpisywania wagi opakowania
                resolution = res.resolution,
                extraNote = res.droppedBrandNote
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
                note = "Wpisz nazwę produktu i kliknij „Dopasuj po nazwie”."
            )
        }
        val res = resolvePhraseWithFallbacks(clean, brand = null)
        // D3: po ręcznej edycji frazy nie pokazujemy już komunikatu o częściowym odczycie z opakowania
        val updatedDetected = if (clean != item.detected.queryPhrase) item.detected.copy(partialRead = false) else item.detected
        return toDraftItem(
            id = item.id,
            detected = updatedDetected,
            editedPhrase = clean,
            gramsText = item.gramsText,
            resolution = res.resolution,
            extraNote = res.droppedBrandNote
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

    private suspend fun resolveWithBrandFallback(item: DetectedPhotoItem): FallbackResolution =
        resolvePhraseWithFallbacks(item.queryPhrase, brand = item.brand?.trim()?.takeIf { it.isNotEmpty() }, rawNameOnly = item.rawName.trim())

    private suspend fun resolvePhraseWithFallbacks(
        fullPhrase: String,
        brand: String?,
        rawNameOnly: String? = null
    ): FallbackResolution {
        val primary = resolver.resolve(fullPhrase)
        if (primary !is SharedResolution.Unknown) return FallbackResolution(primary, null)

        // 1. Oczyszczenie z dopisków z etykiety („do zupy”, „w plastrach”, „krojony”…) — najpierw z marką
        val cleanedFull = stripPackagingNoise(fullPhrase)
        if (cleanedFull.isNotEmpty() && !cleanedFull.equals(fullPhrase, ignoreCase = true)) {
            val cleanedRes = resolver.resolve(cleanedFull)
            if (cleanedRes !is SharedResolution.Unknown) {
                return FallbackResolution(cleanedRes, "dopasowano po uproszczeniu „$cleanedFull”")
            }
        }

        // 2. Sama nazwa bez marki (oryginalna, a następnie oczyszczona z dopisków)
        val rawOnly = rawNameOnly?.trim()?.takeIf { it.isNotEmpty() }
        if (rawOnly != null && !rawOnly.equals(fullPhrase, ignoreCase = true)) {
            val fallback = resolver.resolve(rawOnly)
            if (fallback !is SharedResolution.Unknown) {
                val brandNote = brand?.let { "dopasowano bez marki $it" }
                return FallbackResolution(fallback, brandNote)
            }
            val cleanedRaw = stripPackagingNoise(rawOnly)
            if (cleanedRaw.isNotEmpty() && !cleanedRaw.equals(rawOnly, ignoreCase = true)) {
                val cleanedRawRes = resolver.resolve(cleanedRaw)
                if (cleanedRawRes !is SharedResolution.Unknown) {
                    val note = listOfNotNull(
                        brand?.let { "dopasowano bez marki $it" },
                        "uproszczono „$cleanedRaw”"
                    ).joinToString(" • ")
                    return FallbackResolution(cleanedRawRes, note)
                }
            }
        }

        // 3. Fallback wyszukiwarki katalogu (w tym OFF online, gdy włączony) → kandydaci AMBIGUOUS zamiast pustego UNKNOWN (Ważne 1)
        val fallbackSearch = searchFallback ?: return FallbackResolution(primary, null)
        val queries = linkedSetOf<String>()
        if (cleanedFull.length >= 2) queries += cleanedFull
        if (fullPhrase.length >= 2) queries += fullPhrase
        rawOnly?.let { r ->
            val cr = stripPackagingNoise(r)
            if (cr.length >= 2) queries += cr
            if (r.length >= 2) queries += r
        }
        for (q in queries) {
            val hits = runCatching { fallbackSearch(q) }.getOrDefault(emptyList())
            if (hits.isNotEmpty()) {
                val deduped = ArrayList<ProductData>(5)
                val seenSigs = HashSet<String>()
                for (h in hits.sortedBy { it.qualityNote != null }) {
                    if (seenSigs.add(ProductPickerController.dedupSignature(h))) {
                        deduped += h
                        if (deduped.size >= 5) break
                    }
                }
                if (deduped.isNotEmpty()) {
                    return FallbackResolution(
                        SharedResolution.Choose(deduped, "Znaleziono pasujące pozycje w katalogu — wybierz właściwą."),
                        null
                    )
                }
            }
        }
        return FallbackResolution(primary, null)
    }

    companion object {
        private val PACKAGING_PHRASES = listOf(
            "do zupy", "do zup", "do sosów", "do sosow", "do sosu", "do kawy",
            "do smażenia", "do smazenia", "do pieczenia", "do gotowania",
            "do sałatek", "do salatek", "do kanapek", "do deserów", "do deserow", "do ubijania",
            "w plastrach", "w plasterkach", "w kawałkach", "w kawalkach",
            "w kostce", "w kostkach", "w słoiku", "w sloiku", "w kubku", "w butelce", "w puszce", "w kartonie",
            "na kanapki", "na patelnię", "na patelnie"
        )
        private val PACKAGING_WORDS = setOf(
            "krojony", "krojona", "krojone", "tarty", "tarta", "tarte", "starty", "starta", "starte",
            "plastry", "plasterki", "plastrów", "plastrow"
        )

        /** Usuwa typowe dopiski z etykiety (np. „do zupy”, „w plastrach”, „krojony”), nie ruszając nazwy produktu ani procentów tłuszczu. */
        fun stripPackagingNoise(raw: String): String {
            var s = raw.trim().replace(Regex("\\s+"), " ")
            for (phrase in PACKAGING_PHRASES) {
                s = s.replace(Regex("(?i)(?:^|\\s)" + Regex.escape(phrase) + "(?=\\s|$)"), " ")
            }
            val words = s.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
            val kept = words.filterNot { it.lowercase().trim(',', '.', ';') in PACKAGING_WORDS }
            return (if (kept.isNotEmpty()) kept else words).joinToString(" ").trim()
        }
    }

    private suspend fun toDraftItem(
        id: Int,
        detected: DetectedPhotoItem,
        editedPhrase: String,
        gramsText: String,
        resolution: SharedResolution,
        extraNote: String?
    ): MultiPhotoDraftItem = when (resolution) {
        is SharedResolution.Sure -> {
            val product = if (resolution.product.id == 0L) adoptCandidate(resolution.product) ?: resolution.product else resolution.product
            val notes = buildList {
                if (detected.partialRead) add("częściowy odczyt z opakowania — sprawdź nazwę")
                extraNote?.takeIf { it.isNotBlank() }?.let { add(it) }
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
            val combinedNote = listOfNotNull(extraNote, baseNote).joinToString(" • ")
            MultiPhotoDraftItem(
                id = id,
                detected = detected,
                editedPhrase = editedPhrase,
                gramsText = gramsText,
                status = MultiPhotoMatchStatus.AMBIGUOUS,
                selectedProduct = null,
                candidates = resolution.options,
                note = combinedNote,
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
                "Częściowo widoczna nazwa — popraw ją ręcznie poniżej i kliknij „Dopasuj po nazwie” albo wybierz z katalogu."
            } else {
                "Brak jednoznacznego odpowiednika w bazie — popraw nazwę i kliknij „Dopasuj po nazwie” albo wybierz z katalogu."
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
