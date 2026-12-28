package com.bioos.data.products

import com.bioos.domain.products.matchesScanSelection
import com.bioos.domain.products.Ean
import com.bioos.domain.kitchen.SharedResolution
import com.bioos.domain.kitchen.SharedResolver
import com.bioos.domain.products.DataQuality
import com.bioos.domain.products.DetectedPhotoItem
import com.bioos.domain.products.MultiPhotoDraftItem
import com.bioos.domain.products.MultiPhotoMatchStatus
import com.bioos.domain.products.PolishText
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
    private val catalog = resolver as? com.bioos.domain.kitchen.CatalogResolver

    private suspend fun inspect(phrase: String) = catalog?.preview(phrase) ?: resolver.resolve(phrase)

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
                editedPhrase = "", previousQuantity = null,
                gramsText = "",
                status = MultiPhotoMatchStatus.UNKNOWN,
                selectedProduct = null,
                candidates = emptyList(),
                note = "Wpisz nazwę produktu i kliknij „Dopasuj po nazwie”."
            )
        }
        val res = resolvePhraseWithFallbacks(clean, brand = null)
        // D3: po ręcznej edycji frazy nie pokazujemy już komunikatu o częściowym odczycie z opakowania
        val updatedDetected = if (clean != item.detected.queryPhrase) item.detected.copy(partialRead = false) else item.detected
        val updated = toDraftItem(
            id = item.id,
            detected = updatedDetected,
            editedPhrase = clean,
            gramsText = item.gramsText,
            resolution = res.resolution,
            extraNote = res.droppedBrandNote
        )
        return updated.copy(
            gramsText = item.quantityFor(updated.selectedProduct),
            previousQuantity = if (updated.selectedProduct == null) item.rememberQuantity() else null
        )
    }

    private suspend fun validated(candidate: ProductData): ProductData? {
        if (catalog?.conflict(candidate) != null) return null
        if (candidate.id != 0L) return candidate
        // Referencja słownikowa nie ma jeszcze klucza Room. Zapis wykona ScannerLogger.
        if (catalog != null && (com.bioos.domain.products.ProductSource.isReference(candidate.source) ||
                candidate.source == com.bioos.domain.products.ProductSource.OFF_TYPICAL)) return candidate
        return adoptCandidate(candidate)?.takeIf(candidate::matchesScanSelection)
    }

    private fun MultiPhotoDraftItem.conflict() = copy(
        status = MultiPhotoMatchStatus.AMBIGUOUS,
        gramsText = "", previousQuantity = null,
        selectedProduct = null,
        note = "Nie można potwierdzić wariantu lub wartości produktu. Sprawdź kod i wybierz produkt ponownie."
    )

    /** Także wybór z wyszukiwarki sprawdzamy ponownie po zmianie profilu. */
    suspend fun selectCandidate(item: MultiPhotoDraftItem, candidate: ProductData): MultiPhotoDraftItem {
        catalog?.conflict(candidate)?.let {
            return item.copy(status = MultiPhotoMatchStatus.EXCLUDED, selectedProduct = null, included = false,
                candidates = emptyList(), gramsText = "", previousQuantity = null,
                note = "Sprawdź wykluczenie (${it.kind} · ${it.term}).")
        }
        val resolved = validated(candidate) ?: return item.conflict()
        return item.copy(
            gramsText = item.quantityFor(resolved), previousQuantity = null,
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
        val primary = inspect(fullPhrase)
        if (primary !is SharedResolution.Unknown) return FallbackResolution(primary, null)

        // 1. Oczyszczenie z dopisków z etykiety („do zupy”, „w plastrach”, „krojony”…) — najpierw z marką
        val cleanedFull = stripPackagingNoise(fullPhrase)
        if (cleanedFull.isNotEmpty() && !cleanedFull.equals(fullPhrase, ignoreCase = true)) {
            val cleanedRes = inspect(cleanedFull)
            if (cleanedRes !is SharedResolution.Unknown) {
                return FallbackResolution(cleanedRes, "dopasowano po uproszczeniu „$cleanedFull”")
            }
        }

        // 2. Sama nazwa bez marki (oryginalna, a następnie oczyszczona z dopisków)
        val rawOnly = rawNameOnly?.trim()?.takeIf { it.isNotEmpty() }
        if (rawOnly != null && !rawOnly.equals(fullPhrase, ignoreCase = true)) {
            val fallback = inspect(rawOnly)
            if (fallback !is SharedResolution.Unknown) {
                val brandNote = brand?.let { "dopasowano bez marki $it" }
                return FallbackResolution(fallback, brandNote)
            }
            val cleanedRaw = stripPackagingNoise(rawOnly)
            if (cleanedRaw.isNotEmpty() && !cleanedRaw.equals(rawOnly, ignoreCase = true)) {
                val cleanedRawRes = inspect(cleanedRaw)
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
                val relevant = hits.filter { isRelevantFallbackCandidate(q, brand, it) }
                val deduped = ArrayList<ProductData>(5)
                val seenSigs = HashSet<String>()
                val ranked = relevant.sortedWith(
                    compareBy<ProductData> { DataQuality.effectiveQualityNote(it) != null }
                        .thenByDescending { ProductPickerController.hitTrustRank(it) }
                )
                for (h in ranked) {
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

        private val STOP_WORDS = setOf("do", "z", "ze", "na", "w", "we", "i", "oraz", "lub", "albo", "po", "bez", "dla", "od", "u", "o", "a")

        /**
         * Rzeczowniki kategorii produktów, których NIE wolno mylić z innym produktem przez 1-znakową literówkę
         * lub sam przymiotnik (np. „Kawa Nescafe Crema” nie może trafiać na „Kakao Creme” ani „Krem orzechowy”).
         */
        private val STRICT_HEAD_SYNONYMS: Map<String, Set<String>> = mapOf(
            "kawa" to setOf("kawa", "kawy", "kawe", "coffee", "espresso", "nescafe", "jacobs", "tchibo", "lavazza", "mk", "prima", "woseba", "dallmayr"),
            "herbata" to setOf("herbata", "herbaty", "tea", "lipton", "dilmah", "saga"),
            "kakao" to setOf("kakao", "cocoa", "cacao"),
            "mleko" to setOf("mleko", "mleka", "milk"),
            "jogurt" to setOf("jogurt", "jogurtu", "yogurt", "yoghurt", "skyr"),
            "skyr" to setOf("skyr", "jogurt"),
            "kefir" to setOf("kefir", "kefiru"),
            "maslanka" to setOf("maslanka", "maslanki"),
            "smietana" to setOf("smietana", "smietany", "smietanka", "smietanki"),
            "smietanka" to setOf("smietanka", "smietanki", "smietana", "smietany"),
            "twarog" to setOf("twarog", "twarogu", "twarozek"),
            "maslo" to setOf("maslo", "masla", "butter"),
            "majonez" to setOf("majonez", "majonezu", "mayonnaise"),
            "ketchup" to setOf("ketchup", "keczup"),
            "musztarda" to setOf("musztarda", "musztardy"),
            "chleb" to setOf("chleb", "chleba", "pieczywo"),
            "makaron" to setOf("makaron", "makaronu", "pasta", "spaghetti", "penne", "fusilli"),
            "ryz" to setOf("ryz", "ryzu", "rice"),
            "kasza" to setOf("kasza", "kaszy"),
            "sok" to setOf("sok", "soku", "juice"),
            "woda" to setOf("woda", "wody", "water")
        )

        private val GENERIC_QUALIFIERS = setOf(
            "crema", "creme", "classic", "klasyczny", "klasyczna", "naturalny", "naturalna", "naturalne",
            "lekki", "lekka", "lekkie", "light", "extra", "gold", "original", "oryginalny", "tradycyjny",
            "delikatny", "delikatna", "domowy", "domowa", "wiejski", "wiejska", "polski", "polska",
            "bio", "eko", "fit", "zero", "premium", "special", "specjalny"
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

        private fun strictTokenMatch(q: String, c: String): Boolean {
            val qc = PolishText.canon(q)
            val cc = PolishText.canon(c)
            if (qc.isEmpty() || cc.isEmpty()) return false
            if (qc == cc) return true
            val minLen = minOf(qc.length, cc.length)
            val diff = kotlin.math.abs(qc.length - cc.length)
            if (minLen >= 5 && diff <= 2 && (cc.startsWith(qc) || qc.startsWith(cc))) return true
            if (minLen >= 4 && diff <= 1 && (cc.startsWith(qc) || qc.startsWith(cc))) return true
            return false
        }

        /**
         * Odsiewa szumowe trafienia w fallbacku wyszukiwarki (P2-2):
         * - blokuje niezgodność głównej kategorii (np. „Kawa Nescafe Crema” → nie przepuszcza „Kakao Creme” ani kremów orzechowych),
         * - wymaga ścisłego dopasowania rdzenia (nie samej 1-znakowej literówki na krótkim słowie jak „kawa” ↔ „kakao”)
         *   oraz dopasowania konkretnego słowa produktu lub marki, a nie wyłącznie przymiotnika („Crema” / „Classic”).
         */
        fun isRelevantFallbackCandidate(query: String, brand: String?, candidate: ProductData): Boolean {
            val cleaned = stripPackagingNoise(query)
            val qTokens = PolishText.tokens(cleaned).filter { it.length >= 3 && it !in STOP_WORDS }
            if (qTokens.isEmpty()) return false

            val nameTokens = (
                PolishText.tokens(candidate.name) +
                    candidate.polishLabel?.let { PolishText.tokens(it) }.orEmpty() +
                    candidate.aliases.flatMap { PolishText.tokens(it) }
                ).distinct()
            val brandTokens = PolishText.tokens(candidate.brand.orEmpty())
            val allCandTokens = (nameTokens + brandTokens).distinct()
            if (allCandTokens.isEmpty()) return false

            val queryBrandTokens = PolishText.tokens(brand.orEmpty()).filter { it.length >= 3 }
            val brandMatches = queryBrandTokens.isNotEmpty() && queryBrandTokens.any { qb ->
                allCandTokens.any { c -> strictTokenMatch(qb, c) }
            }

            // 1. Ochrona głównej kategorii: jeśli zapytanie zaczyna się od konkretnej kategorii (np. „kawa”),
            // kandydat musi zawierać tę kategorię (lub jej synonim/markę kawy), a nie zupełnie inny produkt („kakao”, „krem”).
            val firstWord = PolishText.fold(qTokens.first())
            val requiredCategoryTokens = STRICT_HEAD_SYNONYMS[firstWord]
            if (requiredCategoryTokens != null) {
                val candMatchesCategory = allCandTokens.any { c ->
                    val cf = PolishText.fold(c)
                    requiredCategoryTokens.any { req -> strictTokenMatch(req, cf) }
                }
                if (!candMatchesCategory && !brandMatches) return false
            }

            // 2. Wymagamy przynajmniej jednego ścisłego dopasowania w nazwie/aliasach (nie tylko w samej marce)
            val matchedInName = qTokens.filter { q -> nameTokens.any { c -> strictTokenMatch(q, c) } }
            if (matchedInName.isEmpty()) return false

            // 3. Jeśli zapytanie ma ≥ 2 słowa, samo dopasowanie ogólnego przymiotnika (np. „crema” ↔ „creme”) nie wystarcza
            val matchedAny = qTokens.filter { q -> allCandTokens.any { c -> strictTokenMatch(q, c) } }
            if (qTokens.size >= 2) {
                val hasConcreteMatch = matchedAny.any { PolishText.fold(it) !in GENERIC_QUALIFIERS }
                if (!hasConcreteMatch) return false
            }
            return true
        }

        /**
         * Jeśli wszystkie opcje w `Choose` to niemal identyczne warianty tego samego produktu (różnica kcal ≤ max(2 kcal, 2%)
         * oraz B/T/W ≤ 1 g, ten sam tryb porcji i spójna nazwa/marka), wybiera najbardziej wiarygodny wariant do auto-dopasowania (P2-1),
         * zachowując pozostałe warianty poniżej do ewentualnego przełączenia jednym stuknięciem.
         */
        fun pickNearIdenticalVariant(options: List<ProductData>): List<ProductData>? {
            if (options.size < 2) return null
            val sorted = options.sortedWith(
                compareBy<ProductData> { DataQuality.effectiveQualityNote(it) != null }
                    .thenByDescending { ProductPickerController.hitTrustRank(it) }
                    .thenByDescending { it.confirmed }
            )
            val base = sorted.first()
            if (sorted.any { it.portionBased != base.portionBased }) return null
            // Similar energy does not resolve a collision of two variants with the same code.
            for ((_, group) in sorted.groupBy { Ean.clean(it.barcode.orEmpty()) }.filterKeys { it.isNotBlank() }) {
                if (group.any { !group.first().copy(id = 0L).matchesScanSelection(it) }) return null
            }

            val kcals = sorted.map { it.nutrients.kcal }
            val maxKcal = kcals.maxOrNull() ?: return null
            val minKcal = kcals.minOrNull() ?: return null
            if (maxKcal - minKcal > maxOf(2.0, 0.02 * maxKcal)) return null

            val pSpan = (sorted.maxOf { it.nutrients.proteinG } - sorted.minOf { it.nutrients.proteinG })
            val fSpan = (sorted.maxOf { it.nutrients.fatG } - sorted.minOf { it.nutrients.fatG })
            val cSpan = (sorted.maxOf { it.nutrients.carbsG } - sorted.minOf { it.nutrients.carbsG })
            if (pSpan > 1.0 || fSpan > 1.0 || cSpan > 1.0) return null

            // Marki muszą być zgodne (jeśli podane) i nazwy muszą dzielić wspólny rdzeń
            val brands = sorted.mapNotNull { it.brand?.trim()?.takeIf { b -> b.isNotEmpty() }?.let(PolishText::fold) }.distinct()
            if (brands.size > 1) return null
            val baseTokens = PolishText.tokens(base.displayName).map(PolishText::canon).filter { it.length >= 3 }.toSet()
            if (baseTokens.isEmpty()) return null
            val allShareCore = sorted.drop(1).all { opt ->
                val optTokens = PolishText.tokens(opt.displayName).map(PolishText::canon).filter { it.length >= 3 }.toSet()
                baseTokens.intersect(optTokens).isNotEmpty()
            }
            if (!allShareCore) return null
            return sorted
        }
    }

    private suspend fun toDraftItem(
        id: Int,
        detected: DetectedPhotoItem,
        editedPhrase: String,
        gramsText: String,
        resolution: SharedResolution,
        extraNote: String?
    ): MultiPhotoDraftItem {
        val draft = when (resolution) {
            is SharedResolution.Sure -> {
                val product = validated(resolution.product)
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
                val nearIdentical = pickNearIdenticalVariant(resolution.options)
                if (nearIdentical != null) {
                    val chosenRaw = nearIdentical.first()
                    val adopted = validated(chosenRaw)
                    val orderedCandidates = listOf(adopted ?: chosenRaw) + nearIdentical.drop(1)
                    val notes = buildList {
                        if (detected.partialRead) add("częściowy odczyt z opakowania — sprawdź nazwę")
                        extraNote?.takeIf { it.isNotBlank() }?.let { add(it) }
                        add("dopasowano (inny zbliżony wariant poniżej)")
                    }.joinToString(" • ")
                    MultiPhotoDraftItem(
                        id = id,
                        detected = detected,
                        editedPhrase = editedPhrase,
                        gramsText = gramsText,
                        status = MultiPhotoMatchStatus.MATCHED,
                        selectedProduct = adopted,
                        candidates = orderedCandidates,
                        note = notes,
                        included = true
                    )
                } else {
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
        return if (draft.status == MultiPhotoMatchStatus.MATCHED && draft.selectedProduct == null) draft.conflict() else draft
    }
}
