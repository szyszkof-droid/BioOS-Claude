package com.bioos.data.products

import com.bioos.domain.products.Ean
import com.bioos.domain.products.checkedDietRecord
import com.bioos.domain.products.OffParser
import com.bioos.domain.products.OffResult
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import com.bioos.domain.products.ProductValidation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** Magazyn produktów (Room w aplikacji, atrapa w testach). */
interface ProductStore {
    fun observeAll(): Flow<List<ProductData>>
    suspend fun byBarcode(code: String): ProductData?
    suspend fun get(id: Long): ProductData?
    suspend fun insert(product: ProductData, nowMs: Long): Long
    suspend fun update(product: ProductData, nowMs: Long)
    suspend fun compareAndUpdate(expected: ProductData, product: ProductData, nowMs: Long): Boolean {
        require(expected.id == product.id)
        if (get(product.id) != expected) return false
        update(product, nowMs)
        return true
    }
    suspend fun rename(id: Long, name: String, nowMs: Long): Boolean {
        val product = get(id) ?: return false
        update(product.copy(name = name), nowMs)
        return true
    }
    suspend fun delete(id: Long)
    /** Produkt o danej nazwie i źródle (np. pozycja USDA już zapisana po wcześniejszym użyciu); null = nie ma. Domyślnie przez pełną listę — Room ma własne zapytanie. */
    suspend fun findByNameSource(name: String, source: String): ProductData? = observeAll().first().firstOrNull { it.source == source && it.name == name }
}

/** Źródło danych Open Food Facts: surowy JSON albo błąd sieci. */
fun interface OffSource {
    suspend fun fetch(barcode: String): Result<String>
}

sealed class SaveResult {
    data class Saved(val id: Long, val warnings: List<String>) : SaveResult()
    data class Rejected(val messages: List<String>) : SaveResult()
}

sealed class LookupResult {
    /** Był już w bazie (własny albo wcześniej zbuforowany z OFF) — działa offline. */
    data class Local(val product: ProductData) : LookupResult()
    /** Pobrany z Open Food Facts i zapisany w buforze (niepotwierdzony). */
    data class Fetched(val product: ProductData) : LookupResult()
    /** Brak w bazie OFF. */
    data class NotFound(val barcode: String) : LookupResult()
    /** Jest w OFF, ale bez kompletnych liczb — trzeba je wpisać z etykiety. */
    data class Incomplete(val name: String, val barcode: String) : LookupResult()
    data class Failed(val message: String) : LookupResult()
}

sealed class AdoptResult {
    /** Zapisany jako NIEPOTWIERDZONY produkt z internetu. */
    data class Added(val product: ProductData) : AdoptResult()
    /** Produkt z tym kodem kreskowym już jest w bazie (własny albo zbuforowany) — zostaje bez zmian, używamy istniejącego. */
    data class Existing(val product: ProductData) : AdoptResult()
    data class Rejected(val message: String) : AdoptResult()
}

/**
 * Jedyne miejsce zapisu produktów. Wymusza potwierdzenie liczb przez użytkownika i walidację (nie tylko UI).
 * Dziennika żywienia (`nutrition_logs`) nie dotyka.
 */
class ProductRepository(
    private val store: ProductStore,
    private val off: OffSource,
    /** Polska baza społeczności (po imporcie): kolejność przy kodzie kreskowym = własna baza → baza PL → Open Food Facts. */
    private val community: com.bioos.domain.products.CommunityStore? = null,
    private val barcodeNetworkAllowed: () -> Boolean = { true },
    private val clock: () -> Long = System::currentTimeMillis
) {
    fun observeAll(): Flow<List<ProductData>> = store.observeAll()

    /** Odczyt odpowiednika dla Diety bez zmian nazwy i miar istniejącego produktu. */
    suspend fun localByCode(raw: String): ProductData? =
        if (Ean.isValid(raw)) store.byBarcode(Ean.clean(raw)) else null

    suspend fun existingForDiet(found: ProductData): ProductData? {
        val current = when {
            found.id > 0 -> store.get(found.id)
                ?: throw com.bioos.domain.products.DietProductConflict("Produkt jest niedostępny. Wybierz go ponownie.")
            found.source == ProductSource.OFF_TYPICAL -> store.findByNameSource(found.name, found.source)
            ProductSource.isReference(found.source) -> {
                val name = com.bioos.domain.products.PolishProductDisplay.resolvePolishName(found) ?: found.name
                store.findByNameSource(name, found.source)
                    ?: if (name != found.name) store.findByNameSource(found.name, found.source) else null
            }
            else -> found.barcode?.takeIf { it.isNotBlank() }?.let { store.byBarcode(Ean.clean(it)) }
        }
        return found.checkedDietRecord(current)
    }

    /**
     * Zapis nowego (id = 0) lub zmiana istniejącego produktu. [userConfirmed] = użytkownik zaznaczył, że liczby zgadzają się z opakowaniem;
     * bez tego nic nie jest zapisywane. Zmiana liczb produktu z OFF zmienia jego źródło na „własny” (dane już nie są z OFF).
     */
    suspend fun save(draft: ProductData, userConfirmed: Boolean): SaveResult {
        if (!userConfirmed) return SaveResult.Rejected(listOf(
            if (draft.portionBased) "Potwierdź, że wartości na porcję są zgodne z opakowaniem — bez tego produkt nie zostanie zapisany."
            else "Potwierdź, że liczby są zgodne z opakowaniem — bez tego produkt nie zostanie zapisany."
        ))
        // produkt liczony w porcjach: wartości NA PORCJĘ (bez limitów „na 100 g”), etykieta porcji wymagana
        val check = if (draft.portionBased) ProductValidation.checkPortion(draft.name, draft.portionLabel, draft.nutrients) else ProductValidation.check(draft.name, draft.nutrients)
        val errors = check.errors.toMutableList()
        ProductValidation.pieceWeightError(draft.pieceWeightG)?.let { errors += it }
        draft.pieceWeightG?.takeIf { !draft.portionBased }?.let { pw ->
            com.bioos.domain.kitchen.AssumedCulinaryMeasures.implausiblePieceWeightError(draft, pw)?.let { errors += it }
        }
        if (com.bioos.domain.dishes.Alternatives.isComposite(draft.name)) errors += "Nazwa „${draft.name.trim()}” zawiera alternatywę (lub / albo / „/”) — to dwa różne produkty. Dodaj każdy osobno."

        val barcode = draft.barcode?.takeIf { it.isNotBlank() }?.let { Ean.clean(it) }
        if (barcode != null) {
            val codeError = Ean.error(draft.barcode)
            if (codeError != null) errors += codeError
            else store.byBarcode(barcode)?.let { if (it.id != draft.id) errors += "Ten kod kreskowy ma już produkt: ${it.displayName}." }
        }
        if (errors.isNotEmpty()) return SaveResult.Rejected(errors)

        val existing = if (draft.id != 0L) store.get(draft.id) else null
        if (draft.id != 0L && existing == null) return SaveResult.Rejected(listOf("Nie ma już takiego produktu (został usunięty)."))
        val source = when {
            existing?.source == ProductSource.USDA && draft.source == ProductSource.USDA &&
                existing.nutrients != draft.nutrients -> ProductSource.USDA_EDITED
            existing != null && (existing.source == ProductSource.OFF || existing.source == ProductSource.AI_ESTIMATE) && existing.nutrients != draft.nutrients -> ProductSource.OWN
            else -> draft.source
        }
        val clean = draft.copy(
            name = draft.name.trim(),
            brand = draft.brand?.trim()?.takeIf { it.isNotEmpty() },
            barcode = barcode,
            aliases = draft.aliases.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            source = source,
            confirmed = true
        )
        val now = clock()
        val withMicro = com.bioos.domain.micro.MicroMerge.afterManualEdit(existing, clean, now)
        val id = if (existing == null) store.insert(withMicro, now) else {
            if (!store.compareAndUpdate(existing, withMicro, now)) {
                return SaveResult.Rejected(listOf("Karta produktu zmieniła się. Otwórz ją ponownie przed zapisem."))
            }
            existing.id
        }
        return SaveResult.Saved(id, check.warnings)
    }

    /** Do przepisów i szkiców w gramach. Sama zgodność kodu nie oznacza zgodnej karty. */
    suspend fun adoptForGrams(found: ProductData): ProductData? {
        com.bioos.domain.voice.checkVoiceTurn()
        // W indeksie referencyjnym ID pochodzi z FDC, Matvare lub CIQUAL. Room nadaje własny klucz.
        val candidate = if (ProductSource.isReference(found.source)) found.copy(id = 0L) else found
        existingForDiet(candidate)?.let { return it }
        com.bioos.domain.voice.checkVoiceTurn()
        val saved = when (val r = adoptOnline(candidate)) {
            is AdoptResult.Added -> r.product
            is AdoptResult.Existing -> r.product
            is AdoptResult.Rejected -> return null
        }
        return candidate.checkedDietRecord(saved)
    }

    /**
     * Produkt znaleziony w internecie po nazwie trafia do bazy ze źródłem OFF i jako „do potwierdzenia” (niepotwierdzony; sumy w szkicu to zaznaczają).
     * NIGDY nie nadpisuje istniejących produktów: gdy kod kreskowy już jest w bazie, zwracamy istniejący wiersz bez zmian.
     */
    suspend fun adoptOnline(found: ProductData): AdoptResult {
        if (found.source == ProductSource.OFF_TYPICAL) return adoptTypical(found)
        if (ProductSource.isReference(found.source)) return adoptCatalog(found)
        val check = ProductValidation.check(found.name, found.nutrients)
        if (com.bioos.domain.dishes.Alternatives.isComposite(found.name)) return AdoptResult.Rejected("Nazwa „${found.name}” zawiera alternatywę (lub / albo / „/”) — to dwa różne produkty. Dodaj każdy osobno.")
        if (!check.ok) return AdoptResult.Rejected("Dane „${found.name}” z internetu są niespójne — nie zapisuję: ${check.errors.joinToString(" ")}")
        found.barcode?.takeIf { it.isNotBlank() }?.let { code -> store.byBarcode(Ean.clean(code))?.let { return AdoptResult.Existing(it) } }
        val clean = found.copy(id = 0L, source = ProductSource.OFF, confirmed = false, pieceWeightG = null)
        val id = store.insert(clean, clock())
        return AdoptResult.Added(clean.copy(id = id))
    }

    /**
     * „Typowy produkt z OFF” (mediana z ≥ 15 produktów, [com.bioos.domain.ingredients.TypicalSet]) użyty w przepisie: zapis jako produkt ze źródłem OFF_TYPICAL, ZAWSZE „do potwierdzenia”
     * (oznaczenie „!” w nazwie). Ta sama nazwa nie jest dublowana.
     */
    suspend fun adoptTypical(found: ProductData): AdoptResult {
        val check = ProductValidation.check(found.name, found.nutrients)
        if (!check.ok) return AdoptResult.Rejected("Typowa wartość „${found.name}” jest niespójna — nie zapisuję: ${check.errors.joinToString(" ")}")
        store.findByNameSource(found.name, ProductSource.OFF_TYPICAL)?.let { return AdoptResult.Existing(it) }
        val clean = found.copy(id = 0L, confirmed = false, pieceWeightG = null)
        return AdoptResult.Added(clean.copy(id = store.insert(clean, clock())))
    }

    /**
     * Pozycja z katalogu USDA (SR Legacy, pełne dane z pliku: makro, mikro, miary, waga sztuki) użyta w przepisie: zapis do bazy produktów jako USDA (potwierdzone — to dane referencyjne, nie szacunek).
     * Ta sama nazwa nie jest dublowana (zwracamy istniejący wiersz, bez zmian — waga sztuki ustawiona przez użytkownika zostaje).
     */
    suspend fun adoptCatalog(found: ProductData): AdoptResult {
        val check = ProductValidation.check(found.name, found.nutrients)
        if (!check.ok) return AdoptResult.Rejected("Dane „${found.name}” ze źródła referencyjnego są niespójne — nie zapisuję: ${check.errors.joinToString(" ")}")
        val polishName = com.bioos.domain.products.PolishProductDisplay.resolvePolishName(found) ?: found.name
        store.findByNameSource(polishName, found.source)?.let {
            return AdoptResult.Existing(refreshReferenceMeasures(it, found))
        }
        if (polishName != found.name) {
            store.findByNameSource(found.name, found.source)?.let { existing ->
                val renamed = if (store.rename(existing.id, polishName, clock())) existing.copy(name = polishName) else existing
                return AdoptResult.Existing(refreshReferenceMeasures(renamed, found))
            }
        }
        val mergedAliases = if (polishName != found.name) {
            (found.aliases + found.name).filter { !it.equals(polishName, ignoreCase = true) }.distinct()
        } else found.aliases
        val clean = found.copy(id = 0L, name = polishName, aliases = mergedAliases, confirmed = true)
        val id = store.insert(clean, clock())
        return AdoptResult.Added(clean.copy(id = id))
    }

    /**
     * Uzupełnia brakującą lub fizycznie niemożliwą (np. 2 g dla banana) wagę sztuki oraz brakujące miary domowe
     * w istniejącym rekordzie referencyjnym (USDA/Matvaretabellen/CIQUAL), zachowując poprawne ręczne wagi użytkownika.
     */
    private suspend fun refreshReferenceMeasures(existing: ProductData, found: ProductData): ProductData {
        val fixPiece = found.pieceWeightG != null && (
            existing.pieceWeightG == null ||
                com.bioos.domain.kitchen.AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(existing)
            )
        val newPiece = if (fixPiece) found.pieceWeightG else existing.pieceWeightG
        val newPieceDefault = if (fixPiece) found.pieceWeightDefault else existing.pieceWeightDefault
        val newPieceAi = if (fixPiece) false else existing.pieceWeightAi
        val newCup = existing.cupG ?: found.cupG
        val newTbsp = existing.tbspG ?: found.tbspG
        val newTsp = existing.tspG ?: found.tspG
        val newDensity = existing.densityGPerMl ?: found.densityGPerMl
        if (newPiece == existing.pieceWeightG && newPieceDefault == existing.pieceWeightDefault && newPieceAi == existing.pieceWeightAi &&
            newCup == existing.cupG && newTbsp == existing.tbspG && newTsp == existing.tspG && newDensity == existing.densityGPerMl
        ) return existing
        val updated = existing.copy(
            pieceWeightG = newPiece,
            pieceWeightDefault = newPieceDefault,
            pieceWeightAi = newPieceAi,
            cupG = newCup,
            tbspG = newTbsp,
            tspG = newTsp,
            densityGPerMl = newDensity
        )
        store.update(updated, clock())
        return updated
    }

    /**
     * Zapis szacunku AI (po walidacji kodem: [com.bioos.domain.products.AiEstimateValidator]) jako produkt ze źródłem AI_ESTIMATE, „do potwierdzenia”.
     * Ten sam produkt (nazwa + marka) nie jest dublowany — zwracamy istniejący wpis.
     */
    suspend fun addAiEstimate(e: com.bioos.domain.products.AiEstimate): AdoptResult {
        val check = ProductValidation.check(e.name, e.nutrients)
        if (com.bioos.domain.dishes.Alternatives.isComposite(e.name)) return AdoptResult.Rejected("Nazwa „${e.name}” zawiera alternatywę (lub / albo / „/”) — to dwa różne produkty. Dodaj każdy osobno.")
        if (!check.ok) return AdoptResult.Rejected("Szacunek AI dla „${e.name}” jest niespójny — nie zapisuję.")
        val key = com.bioos.domain.products.PolishText.tokens(e.name + " " + e.brand.orEmpty())
        store.observeAll().first().firstOrNull {
            it.source == ProductSource.AI_ESTIMATE && com.bioos.domain.products.PolishText.tokens(it.name + " " + it.brand.orEmpty()) == key
        }?.let { return AdoptResult.Existing(it) }
        val p = ProductData(0L, e.name.trim(), e.brand, null, emptyList(), e.nutrients, ProductSource.AI_ESTIMATE, confirmed = false)
        return AdoptResult.Added(p.copy(id = store.insert(p, clock())))
    }

    /** Użytkownik sprawdził produkt z bufora OFF z opakowaniem. */
    /**
     * Produkt liczony w porcjach → zwykły produkt na 100 g, ale TYLKO z podaną wagą porcji (bez niej przeliczenie nie istnieje). Wartości (także mikro z tabeli) są skalowane ×100/waga,
     * produkt dostaje wagę sztuki = waga porcji i traci etykietę porcji. @return wynik zapisu albo odrzucenie z komunikatem.
     */
    suspend fun convertPortionTo100g(id: Long, portionWeightG: Double?): SaveResult {
        val p = store.get(id) ?: return SaveResult.Rejected(listOf("Nie ma już takiego produktu."))
        val converted = com.bioos.domain.products.PortionConversion.toPer100(p, portionWeightG)
            ?: return SaveResult.Rejected(listOf(
                if (!p.portionBased) "Ten produkt jest już liczony na 100 g." else "Podaj wagę jednej porcji w gramach (liczba większa od 0) — bez niej nie da się przeliczyć na 100 g."
            ))
        return save(converted, userConfirmed = true)
    }

    suspend fun confirmOff(id: Long): Boolean {
        val p = store.get(id) ?: return false
        store.update(p.copy(confirmed = true), clock())
        return true
    }

    suspend fun rename(id: Long, name: String): SaveResult {
        val trimmed = name.trim()
        if (trimmed.length < 2) return SaveResult.Rejected(listOf("Podaj nazwę produktu (min. 2 znaki)."))
        if (com.bioos.domain.dishes.Alternatives.isComposite(trimmed)) return SaveResult.Rejected(listOf("Podaj nazwę jednego produktu."))
        return if (store.rename(id, trimmed, clock())) SaveResult.Saved(id, emptyList())
        else SaveResult.Rejected(listOf("Nie znaleziono produktu."))
    }

    suspend fun delete(id: Long) = store.delete(id)

    suspend fun get(id: Long): ProductData? = store.get(id)

    /** Zapamiętuje wagę jednej sztuki przy produkcie (np. po odpowiedzi „jedno jajko to 55 g”). Liczby odżywcze i źródło bez zmian. */
    suspend fun setPieceWeight(id: Long, grams: Double, ai: Boolean = false): Result<ProductData> {
        ProductValidation.pieceWeightError(grams)?.let { return Result.failure(IllegalArgumentException(it)) }
        if (!grams.isFinite() || grams <= 0.0) return Result.failure(IllegalArgumentException("Waga sztuki musi być większa od 0 g."))
        val p = store.get(id) ?: return Result.failure(IllegalStateException("Nie ma już takiego produktu."))
        com.bioos.domain.kitchen.AssumedCulinaryMeasures.implausiblePieceWeightError(p, grams)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        val updated = p.copy(pieceWeightG = grams, pieceWeightDefault = false, pieceWeightAi = ai)
        if (!store.compareAndUpdate(p, updated, clock())) return Result.failure(
            IllegalStateException("Zmieniono kartę produktu. Sprawdź aktualną wagę sztuki."))
        return Result.success(updated)
    }

    private suspend fun cacheBarcode(code: String, product: ProductData): LookupResult {
        store.byBarcode(code)?.let { return LookupResult.Local(it) }
        return try {
            LookupResult.Fetched(product.copy(id = store.insert(product, clock())))
        } catch (e: android.database.sqlite.SQLiteConstraintException) {
            store.byBarcode(code)?.let { LookupResult.Local(it) }
                ?: LookupResult.Failed("Nie udało się potwierdzić zgodności kodu produktu.")
        }
    }

    /** Kod kreskowy: najpierw lokalnie (offline), potem Open Food Facts; udane pobranie trafia do bufora. */
    suspend fun lookupBarcode(raw: String): LookupResult {
        Ean.error(raw)?.let { return LookupResult.Failed(it) }
        val code = Ean.clean(raw)
        store.byBarcode(code)?.let { return LookupResult.Local(it) }
        runCatching { community?.byCode(code) }.getOrNull()?.let { cp ->
            val p = cp.toProductData()
            if (ProductValidation.check(p.name, p.nutrients).ok) {
                return cacheBarcode(code, p)
            }
        }

        if (!barcodeNetworkAllowed()) return LookupResult.Failed(
            "Brak kodu w lokalnej bazie. Aby sprawdzić Open Food Facts, włącz wyszukiwanie online.")
        val body = off.fetch(code).getOrElse {
            if (it is OffRateLimitException) return LookupResult.Failed(it.message ?: "Limit zapytań do Open Food Facts.")
            return LookupResult.Failed("Brak połączenia z Open Food Facts (${it.message ?: "błąd sieci"}). Tego kodu nie ma jeszcze w pamięci telefonu — spróbuj z internetem albo wpisz produkt z etykiety.")
        }
        store.byBarcode(code)?.let { return LookupResult.Local(it) }
        if (!barcodeNetworkAllowed()) return LookupResult.Failed("Wyłączono wyszukiwanie online.")
        return when (val r = OffParser.parse(code, body)) {
            is OffResult.Found -> cacheBarcode(code, r.product)
            is OffResult.NotFound -> LookupResult.NotFound(code)
            is OffResult.Incomplete -> LookupResult.Incomplete(r.name, r.barcode)
            is OffResult.Invalid -> LookupResult.Failed(r.message)
        }
    }
}
