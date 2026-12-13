package com.bioos.data.products

import android.content.Context
import com.bioos.domain.products.OffParser
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductLookupSource
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.RateLimiter
import com.bioos.domain.products.SourceOutcome
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Przełącznik „Szukaj brakujących produktów w internecie”: null = jeszcze nie pytaliśmy (pytamy przy pierwszym użyciu), domyślnie nigdy „włączony”. */
interface OnlineSearchPrefs {
    val enabled: StateFlow<Boolean?>
    fun set(value: Boolean)
}

class MemoryOnlineSearchPrefs(initial: Boolean? = null) : OnlineSearchPrefs {
    private val _enabled = MutableStateFlow(initial)
    override val enabled: StateFlow<Boolean?> = _enabled.asStateFlow()
    override fun set(value: Boolean) { _enabled.value = value }
}

class SharedOnlineSearchPrefs(context: Context) : OnlineSearchPrefs {
    private val prefs = context.applicationContext.getSharedPreferences("online_product_search", Context.MODE_PRIVATE)
    private val _enabled = MutableStateFlow(
        runCatching { if (prefs.contains("enabled")) prefs.getBoolean("enabled", false) else null }.getOrNull()
    )
    override val enabled: StateFlow<Boolean?> = _enabled.asStateFlow()
    override fun set(value: Boolean) {
        runCatching { prefs.edit().putBoolean("enabled", value).apply() }
        _enabled.value = value
    }
}

/** Surowa odpowiedź wyszukiwania Open Food Facts po nazwie (JSON) albo błąd sieci. Do serwisu trafia WYŁĄCZNIE nazwa produktu. */
fun interface OffNameFetch {
    suspend fun fetch(query: String, pageSize: Int): Result<String>
}

/**
 * Open Food Facts po nazwie jako [ProductLookupSource]. Zasady API OFF: identyfikujący User-Agent (w [OffClient]), limit zapytań wyszukiwania
 * (OFF: ok. 10/min — limiter jest po naszej stronie, z zapasem), wyniki tylko z kompletnymi liczbami, atrybucja w UI.
 * Wyniki są sortowane: produkty z Polski najpierw, potem według dopasowania nazwy; odrzucamy te, które nazwą nie pasują do zapytania.
 */
class OffNameSource(private val fetch: OffNameFetch, private val limiter: RateLimiter) : ProductLookupSource {
    override val id = "off-name"
    override val attribution = "Dane: Open Food Facts (openfoodfacts.org), licencja ODbL — wkład społeczności, mogą być błędne."

    companion object {
        const val PAGE_SIZE = 24
        /** Okno limitera: z zapasem poniżej limitu OFF dla wyszukiwania (10/min). */
        const val MAX_PER_MINUTE = 8
    }

    override suspend fun search(query: String, limit: Int): SourceOutcome {
        val wait = limiter.tryAcquire()
        if (wait > 0) return SourceOutcome.RateLimited(((wait + 999) / 1000).toInt().coerceAtLeast(1))
        val body = fetch.fetch(query, PAGE_SIZE).getOrElse {
            return SourceOutcome.Unavailable("Brak połączenia z Open Food Facts (${it.message ?: "błąd sieci"}).")
        }
        val parsed = OffParser.parseSearch(body) ?: return SourceOutcome.Unavailable("Odpowiedź Open Food Facts jest nieczytelna.")
        val polishByCode = parsed.hits.associate { it.product.barcode to it.polish }
        val ranked = ProductSearch.search(query, parsed.hits.map { it.product }, limit = parsed.hits.size.coerceAtLeast(1))
        val ordered = ranked.sortedWith(
            compareBy<com.bioos.domain.products.ProductHit> { it.product.qualityNote != null }
                .thenByDescending { polishByCode[it.product.barcode] == true }
                .thenByDescending { it.score }
        )
        val distinct = ordered.map { it.product }
            .distinctBy { it.barcode }
            .distinctBy { ProductPickerController.dedupSignature(it) }
        return SourceOutcome.Hits(distinct.take(limit))
    }
}

sealed class OnlineResult {
    /** Przełącznik wyłączony przez użytkownika — nic nie wysyłamy. */
    object Disabled : OnlineResult()
    /** Użytkownik jeszcze nie zdecydował — UI pyta przy pierwszym użyciu. */
    object NotAsked : OnlineResult()
    data class Hits(val products: List<ProductData>, val attribution: String, val fromCache: Boolean) : OnlineResult()
    data class NoHits(val attribution: String) : OnlineResult()
    data class RateLimited(val retryAfterSec: Int) : OnlineResult()
    data class Failed(val message: String) : OnlineResult()
}

/**
 * Wyszukiwanie w internecie za przełącznikiem. Pyta źródła po kolei; pierwsze, które coś zwróci, kończy szukanie. Wyniki (także puste)
 * są buforowane w pamięci [ttlMs], żeby to samo słowo nie szło drugi raz do serwisu. Nic nie jest zapisywane w bazie produktów —
 * zapis dopiero przy wyborze użytkownika ([ProductRepository.adoptOnline]).
 */
class ProductSearchService(
    private val sources: List<ProductLookupSource>,
    private val prefs: OnlineSearchPrefs,
    private val clock: () -> Long = System::currentTimeMillis,
    private val ttlMs: Long = 24L * 60 * 60 * 1000,
    private val maxCandidates: Int = 5
) {
    private class Cached(val at: Long, val products: List<ProductData>, val attribution: String)
    private val cache = HashMap<String, Cached>()

    val enabled: StateFlow<Boolean?> get() = prefs.enabled
    fun setEnabled(v: Boolean) = prefs.set(v)

    suspend fun search(rawQuery: String): OnlineResult {
        when (prefs.enabled.value) {
            null -> return OnlineResult.NotAsked
            false -> return OnlineResult.Disabled
            true -> Unit
        }
        val query = rawQuery.trim().take(80)
        val key = PolishText.tokens(query).sorted().joinToString(" ")
        if (key.length < 2) return OnlineResult.Failed("Wpisz co najmniej 2 litery nazwy produktu.")
        synchronized(cache) { cache[key] }?.let { c ->
            if (clock() - c.at < ttlMs) return if (c.products.isEmpty()) OnlineResult.NoHits(c.attribution) else OnlineResult.Hits(c.products, c.attribution, true)
        }
        var failure: OnlineResult? = null
        for (src in sources) {
            when (val r = src.search(query, maxCandidates)) {
                is SourceOutcome.Hits -> if (r.products.isNotEmpty()) {
                    synchronized(cache) { cache[key] = Cached(clock(), r.products, src.attribution) }
                    return OnlineResult.Hits(r.products, src.attribution, false)
                } else if (failure == null) {
                    // źródło odpowiedziało, że nic nie ma — to poprawny wynik (pamiętamy go), ale sprawdzamy jeszcze kolejne źródła
                    synchronized(cache) { cache[key] = Cached(clock(), emptyList(), src.attribution) }
                }
                is SourceOutcome.RateLimited -> failure = OnlineResult.RateLimited(r.retryAfterSec)
                is SourceOutcome.Unavailable -> failure = OnlineResult.Failed(r.message)
            }
        }
        return failure ?: OnlineResult.NoHits(sources.firstOrNull()?.attribution.orEmpty())
    }
}
