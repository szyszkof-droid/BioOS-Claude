package com.bioos.domain.products

/**
 * Drabina wyszukiwania brakujących produktów (kolejność = priorytet). Pierwszy poziom, który zwraca trafienie, KOŃCZY szukanie.
 * Wartości odżywcze pochodzą zawsze z danych (baza użytkownika, USDA, Open Food Facts) — nigdy z pamięci modelu.
 */
enum class SearchTier(val label: String) {
    OWN("własne produkty"),
    STARTER("baza startowa (USDA)"),
    CACHED("zapisane wcześniej z internetu"),
    /** Niepotwierdzony szacunek AI: ostatnia deska ratunku, zawsze za potwierdzonymi, USDA i danymi z internetu o tej samej nazwie. */
    ESTIMATE("szacunek AI (niepotwierdzony)"),
    ONLINE("internet (Open Food Facts)"),
    MANUAL("ręczne dodanie");

    companion object {
        fun of(p: ProductData): SearchTier = when {
            p.source == ProductSource.AI_ESTIMATE && !p.confirmed -> ESTIMATE
            ProductSource.isReference(p.source) -> STARTER
            p.source == ProductSource.OFF -> CACHED
            else -> OWN // OWN, LABEL i nieznane źródła traktujemy jak dane użytkownika
        }
    }
}

data class LadderHits(val tier: SearchTier, val hits: List<ProductHit>)

object ProductLadder {
    /** Poziomy lokalne w kolejności: własne → baza startowa → zapisane z internetu. */
    val localTiers = listOf(SearchTier.OWN, SearchTier.STARTER, SearchTier.CACHED, SearchTier.ESTIMATE)

    /** Trafienia z PIERWSZEGO poziomu lokalnego, który coś zwraca; null = nic lokalnie (dalej: internet, potem ręcznie). */
    fun searchLocal(query: String, products: List<ProductData>, limit: Int = 8, qualified: Boolean = true, forAutoPick: Boolean = false): LadderHits? {
        val byTier = products.groupBy { SearchTier.of(it) }
        // kwalifikatory z zapytania (stan: ugotowane/smażone…, tłuszcz %): poziom bez pasującego wariantu NIE kończy szukania — drabina idzie do następnego poziomu
        val q = if (qualified) Qualifiers.parse(query) else Qualifiers.Query(null, emptySet())
        for (tier in localTiers) {
            val pool = byTier[tier].orEmpty()
            val eligible = ProductSearch.search(query, pool, if (forAutoPick) pool.size else limit).filter {
                (q.isEmpty || Qualifiers.satisfies(q, it.product)) && (!forAutoPick || ProductSearch.identifies(query, it.product))
            }
            var hits = eligible.take(limit)
            hits = Qualifiers.typical(query, hits) { it.product }
            if (hits.isNotEmpty()) return LadderHits(tier, hits)
        }
        return null
    }
}

/** Wynik zapytania do zewnętrznego źródła produktów. */
sealed interface SourceOutcome {
    /** [products] mają kompletne wartości (źródło nie zgaduje braków); pusta lista = źródło nic nie ma. */
    data class Hits(val products: List<ProductData>) : SourceOutcome
    data class RateLimited(val retryAfterSec: Int) : SourceOutcome
    data class Unavailable(val message: String) : SourceOutcome
}

/**
 * Zewnętrzne źródło produktów po nazwie (dziś: Open Food Facts). Interfejs pod przyszłe źródła (np. wyszukiwanie przez AI z internetem —
 * jego wyniki też MUSIAŁYBY mieć wartości z danych źródłowych, nie z pamięci modelu, i trafiać jako „do potwierdzenia”).
 */
interface ProductLookupSource {
    val id: String
    /** Tekst atrybucji pokazywany w UI przy wynikach. */
    val attribution: String
    suspend fun search(query: String, limit: Int): SourceOutcome
}

/** Limiter zapytań (okno przesuwne). [tryAcquire] zwraca 0, gdy wolno wysłać zapytanie, albo liczbę ms do odczekania. Zegar wstrzykiwany (testy). */
class RateLimiter(private val maxPerWindow: Int, private val windowMs: Long, private val clock: () -> Long) {
    private val stamps = ArrayDeque<Long>()

    @Synchronized
    fun tryAcquire(): Long {
        val now = clock()
        while (stamps.isNotEmpty() && now - stamps.first() >= windowMs) stamps.removeFirst()
        if (stamps.size >= maxPerWindow) return windowMs - (now - stamps.first())
        stamps.addLast(now)
        return 0L
    }
}
