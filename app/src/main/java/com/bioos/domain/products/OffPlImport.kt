package com.bioos.domain.products

/**
 * Polska baza społeczności z oficjalnego eksportu Open Food Facts (CSV rozdzielany tabulatorami, `en.openfoodfacts.org.products.csv`).
 * Zostają tylko produkty sprzedawane w Polsce ([COUNTRY_TAG] w `countries_tags`) i tylko potrzebne pola; produkty bez kompletnych wartości (kcal, białko,
 * tłuszcz, węglowodany) są pomijane — niczego nie zgadujemy. Wartości na 100 g.
 *
 * Dane: Open Food Facts (openfoodfacts.org), licencja ODbL (baza) — atrybucja w UI i README.
 */
data class CommunityProduct(
    val code: String,
    val name: String,
    val brand: String?,
    val kcal: Double, val proteinG: Double, val fatG: Double, val carbsG: Double,
    val fiberG: Double?, val sugarsG: Double?, val saltG: Double?, val sodiumMg: Double?,
    /** Tagi kategorii OFF (`categories_tags`, po przecinku, np. „en:colas,en:carbonated-drinks”); pusty = brak (stary plik). Kategoria produktu idzie po tych tagach, nie po tekście nazwy. */
    val categories: String = "",
    /** Jakość rekordu z pliku v3: [QUALITY_OK], [QUALITY_DQ] (flaga błędu jakości w OFF) albo [QUALITY_INCONSISTENT] (nasza walidacja). Stary plik bez kolumny = ok. */
    val quality: String = QUALITY_OK,
    /** Liczba unikalnych skanów w OFF (rozstrzygacz rankingu; popularność NIGDY nie czyni dopasowania „pewnym”). */
    val scans: Int = 0
) {
    val flagged: Boolean get() = quality != QUALITY_OK

    /** Postać domenowa do drabiny wyszukiwania: źródło OFF, „do potwierdzenia” (dane społeczności). Rekord oznaczony jako niespójny dostaje ostrzeżenie [DataQuality.NOTE_OFF_FLAGGED]. */
    fun toProductData() = ProductData(
        name = name, brand = brand, barcode = code, nutrients = Nutrients100(kcal, proteinG, fatG, carbsG, fiberG = fiberG, sodiumMg = sodiumMg),
        source = ProductSource.OFF, confirmed = false,
        categories = categories.split(',').map { it.trim() }.filter { it.isNotEmpty() },
        qualityNote = if (flagged) DataQuality.NOTE_OFF_FLAGGED else null
    )

    companion object {
        const val QUALITY_OK = "ok"
        const val QUALITY_DQ = "dq"
        const val QUALITY_INCONSISTENT = "inconsistent"
    }

    /** Tekst do indeksu pełnotekstowego: odmiany sprowadzone do rdzeni ([PolishText.tokens]) — nazwa + marka. */
    fun indexTerms(): String = PolishText.tokens("$name ${brand.orEmpty()}").map { PolishText.canon(it) }.distinct().joinToString(" ")
}

/** [meta] = pary z wiersza metadanych pliku v3 (`#bioos-off-pl<TAB>klucz=wartość…`: data zrzutu, commit, liczby); [flagged] = zachowane rekordy z ostrzeżeniem (dq/niespójne). */
data class OffPlStats(
    val rowsRead: Long, val kept: Int, val skippedIncomplete: Int, val skippedOtherCountry: Long, val skippedInconsistent: Int = 0,
    val meta: Map<String, String> = emptyMap(), val flagged: Int = 0
)

object OffPlParser {
    const val COUNTRY_TAG = "en:poland"
    private val REQUIRED = listOf("code", "product_name", "countries_tags", "energy-kcal_100g", "proteins_100g", "fat_100g", "carbohydrates_100g")

    /**
     * Czyta linie eksportu (pierwsza = nagłówek; kolumny po NAZWACH, więc zmiana kolejności w eksporcie nie psuje importu) i dla każdego poprawnego
     * polskiego produktu woła [onProduct]. [onProgress] co [PROGRESS_EVERY] wierszy (do paska postępu).
     */
    fun parse(lines: Sequence<String>, onProduct: (CommunityProduct) -> Unit, onProgress: (rows: Long) -> Unit = {}): OffPlStats {
        var header: Map<String, Int>? = null
        var rows = 0L; var kept = 0; var incomplete = 0; var other = 0L; var inconsistent = 0; var flagged = 0
        val meta = LinkedHashMap<String, String>()
        for (line in lines) {
            if (line.isEmpty()) continue
            if (line.startsWith("#")) {                                   // wiersz metadanych pliku v3 (przed nagłówkiem): „#bioos-off-pl\tformat=3\tsnapshot_date=…”
                line.split('\t').drop(1).forEach { kv -> kv.indexOf('=').takeIf { it > 0 }?.let { i -> meta[kv.substring(0, i)] = kv.substring(i + 1) } }
                continue
            }
            val f = line.split('\t')
            val h = header
            if (h == null) {
                header = f.withIndex().associate { it.value to it.index }
                val missing = REQUIRED.filter { it !in header }
                require(missing.isEmpty()) { "To nie jest eksport Open Food Facts (brak kolumn: ${missing.joinToString()})." }
                continue
            }
            rows++
            if (rows % PROGRESS_EVERY == 0L) onProgress(rows)
            fun col(n: String) = h[n]?.let { f.getOrNull(it) }?.trim().orEmpty()
            if (!col("countries_tags").split(',').any { it.trim() == COUNTRY_TAG }) { other++; continue }
            fun num(n: String) = FastNumber.double(col(n).replace(',', '.'))
            val code = col("code"); val name = col("product_name")
            val kcal = num("energy-kcal_100g"); val p = num("proteins_100g"); val fat = num("fat_100g"); val c = num("carbohydrates_100g")
            if (Ean.error(code) != null || name.length < 2 || kcal == null || p == null || fat == null || c == null) { incomplete++; continue }
            // Fiber is optional but, when supplied, belongs to the validated nutrition card.
            // Dropping a bad value here would admit previously rejected starter products.
            val fiber = num("fiber_100g")
            val n = Nutrients100(kcal, p, fat, c, fiberG = fiber)
            if ((fiber == null && col("fiber_100g").isNotEmpty()) || !ProductValidation.check(name, n).ok) {
                incomplete++
                continue
            }
            // Additional fields are grams per 100 g. Preserve missingness and never
            // propagate an impossible value (including into the conversion to mg).
            var invalidOptional = false
            fun optionalGrams(key: String): Double? {
                val raw = col(key)
                if (raw.isEmpty()) return null
                val grams = FastNumber.double(raw.replace(',', '.'))
                if (grams != null && grams in 0.0..100.0) return grams
                invalidOptional = true
                return null
            }
            val sugars = optionalGrams("sugars_100g")
            val salt = optionalGrams("salt_100g")
            val sodium = optionalGrams("sodium_100g")
            if (invalidOptional && "quality" !in h) { incomplete++; continue }
            // Plik v3 (kolumna `quality`): jakość rozstrzygnął skrypt budujący (kJ, zakresy kategorii, kontrola energii 20%) — rekordy dq/niespójne ZOSTAJĄ z ostrzeżeniem
            // i nigdy nie są „pewne”. Stary plik (bez kolumny): jak dotąd, energia niezgodna z makro (4·B + 4·W + 9·T, QualityParams) = odrzucenie.
            val quality = if ("quality" in h) {
                val declared = col("quality").ifEmpty { CommunityProduct.QUALITY_OK }
                if (invalidOptional && declared == CommunityProduct.QUALITY_OK) CommunityProduct.QUALITY_INCONSISTENT
                else declared
            } else {
                if (!DataQuality.atwaterConsistent(n)) { inconsistent++; continue }
                CommunityProduct.QUALITY_OK
            }
            kept++
            if (quality != CommunityProduct.QUALITY_OK) flagged++
            onProduct(
                CommunityProduct(
                    Ean.clean(code), name, col("brands").split(',').firstOrNull()?.trim()?.takeIf { it.isNotEmpty() },
                    kcal, p, fat, c, fiber, sugars, salt, sodium?.let { it * 1000 },
                    categories = col("categories_tags"), quality = quality, scans = col("unique_scans_n").toIntOrNull() ?: 0
                )
            )
        }
        return OffPlStats(rows, kept, incomplete, other, inconsistent, meta, flagged)
    }

    const val PROGRESS_EVERY = 20_000L
}

/** Lokalna baza społeczności (SQLite z indeksem pełnotekstowym w aplikacji, atrapa w testach). */
interface CommunityStore {
    suspend fun count(): Int
    suspend fun importedAtMs(): Long?
    /** Kandydaci z indeksu dla zapytania (odmiany, początki słów); ostateczne dopasowanie robi [CommunitySearch]. */
    suspend fun candidates(queryTerms: List<String>, limit: Int): List<CommunityProduct>
    /** Produkt z polskiej bazy po kodzie kreskowym (null = brak albo baza niezaimportowana). */
    suspend fun byCode(code: String): CommunityProduct? = null
    /** Najczęstsze marki w polskiej bazie (do podpowiedzi słownikowej i dopasowania fonetycznego przy głosie); pusta lista = baza niezaimportowana. */
    suspend fun topBrands(limit: Int): List<String> = emptyList()
    /** Wszystkie produkty (do pomiaru indeksu rozpoznawania w trybie debug; zwykłe wyszukiwanie używa [candidates]). */
    suspend fun all(): List<CommunityProduct> = emptyList()
    /** Odciski treści produktów (kod → odcisk) — do bilansu „nowych / zmienionych / bez zmian” przy aktualizacji; pusta mapa = brak danych. */
    suspend fun fingerprints(): Map<String, Int> = emptyMap()
    /** Trwałe metadane importu (źródło, odcisk pliku, ostatni wynik); null = brak. */
    suspend fun meta(key: String): String? = null
    suspend fun setMeta(key: String, value: String) {}
    suspend fun replaceAll(products: Sequence<CommunityProduct>, nowMs: Long, onProgress: (Int) -> Unit = {})
}

/** Bilans aktualizacji bazy: [added] nowych kodów, [changed] ze zmienioną treścią, [unchanged] bez zmian, [removed] kodów, których nowy plik już nie ma. */
data class ImportDelta(val added: Int, val changed: Int, val unchanged: Int, val removed: Int) {
    val total: Int get() = added + changed + unchanged
    fun text(): String = "nowych $added, zmienionych $changed, bez zmian $unchanged" + (if (removed > 0) ", usuniętych $removed" else "")

    companion object {
        /** Odcisk treści produktu (zmiana jakiejkolwiek wartości zmienia odcisk). */
        fun fingerprint(p: CommunityProduct): Int = p.hashCode()

        fun between(old: Map<String, Int>, new: Map<String, Int>): ImportDelta {
            var added = 0; var changed = 0; var same = 0
            for ((code, fp) in new) { val o = old[code]; if (o == null) added++ else if (o != fp) changed++ else same++ }
            return ImportDelta(added, changed, same, old.keys.count { it !in new })
        }
    }
}

object CommunitySearch {
    const val CANDIDATE_LIMIT = 300
    const val RESULT_LIMIT = 8

    /** Początki rdzeni (min. 3 znaki) użyte do wybrania kandydatów z indeksu — odporne na końcówki i literówki w dalszej części słowa. */
    fun queryTerms(query: String): List<String> = PolishText.tokens(query).map { PolishText.canon(it) }.filter { it.length >= 2 }.map { it.take(4) }.distinct()

    suspend fun search(store: CommunityStore, query: String, limit: Int = RESULT_LIMIT): List<ProductData> {
        val terms = queryTerms(query)
        if (terms.isEmpty()) return emptyList()
        val cands = store.candidates(terms, CANDIDATE_LIMIT)
        val data = cands.map { it.toProductData() }
        // ranking: ten sam silnik co reszta wyszukiwania (odmiany, literówki, marka); produkty bez ocen odpadają.
        // Adnotacja jakości liczona na WSZYSTKICH trafieniach (mediana kcal dla nazwy wspólnej, np. „Mleko”), potem oznaczone idą na koniec i dopiero wtedy ucinamy do limitu
        val ranked = ProductSearch.search(query, data, limit = maxOf(limit, data.size)).map { it.product }
        return DataQuality.annotate(ranked).take(limit)
    }
}
