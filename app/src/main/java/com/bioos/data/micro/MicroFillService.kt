package com.bioos.data.micro

import com.bioos.data.products.ProductStore
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroAiParse
import com.bioos.domain.micro.MicroAiParser
import com.bioos.domain.micro.MicroAiPrompts
import com.bioos.domain.micro.MicroAiValidator
import com.bioos.domain.micro.MicroCandidate
import com.bioos.domain.micro.MicroFillParams
import com.bioos.domain.micro.MicroMerge
import com.bioos.domain.micro.MicroProfile
import com.bioos.domain.micro.OffMicros
import com.bioos.domain.micro.UsdaCategory
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Wpis „już próbowano” dla produktu (klucz = znormalizowana nazwa + marka): cache, żeby nie powtarzać zapytań dla tego samego produktu. */
data class MicroFillLogEntry(val key: String, val attemptedAtMs: Long, val aiAsked: Boolean)

interface MicroLogStore {
    suspend fun get(key: String): MicroFillLogEntry?
    suspend fun put(entry: MicroFillLogEntry)
    /** Liczba zapytań AI od [sinceMs] (limit dzienny). */
    suspend fun aiQueriesSince(sinceMs: Long): Int
}

/** Pobranie JSON-u produktu z Open Food Facts po kodzie kreskowym (do serwisu idzie tylko kod). */
fun interface OffJsonSource { suspend fun fetch(barcode: String): Result<String> }

/** Jedno zapytanie AI (system, prompt) → surowa odpowiedź. Błąd konfiguracji (brak klucza/modelu) = [Result.failure]. */
fun interface MicroLlm { suspend fun complete(system: String, prompt: String): Result<String> }

sealed class FillOutcome {
    /** Nic do zrobienia: komplet danych albo produkt już był próbowany (cache). */
    data class Skipped(val reason: String) : FillOutcome()
    /** [filled] = ile mikro uzupełniono; [byAi] = ile z nich to szacunki AI; [stillMissing] = ile zostało NULL. */
    data class Done(val filled: Int, val byAi: Int, val stillMissing: Int) : FillOutcome()
    object LimitReached : FillOutcome()
    data class Failed(val message: String) : FillOutcome()
}

data class BatchEstimate(val products: Int, val aiQueries: Int, val approxTokens: Int, val remainingToday: Int, val dailyLimit: Int)

/**
 * Uzupełnianie mikroelementów produktu na stałe. Drabina dla każdego brakującego składnika: (1) Open Food Facts (gdy jest kod kreskowy i internet dozwolony),
 * (2) USDA z najbliższej kategorii (oznaczone „z kategorii”), (3) szacunek AI — jedno zapytanie na produkt, tylko nazwa i marka, z walidacją w kodzie,
 * (4) NULL. Wartości wyższej jakości nie są nadpisywane ([MicroMerge]). Każdy produkt jest próbowany raz (cache w [MicroLogStore]).
 */
class MicroFillService(
    private val store: ProductStore,
    private val log: MicroLogStore,
    private val off: OffJsonSource? = null,
    private val llm: MicroLlm? = null,
    private val onlineAllowed: () -> Boolean = { false },
    private val params: MicroFillParams = MicroFillParams(),
    private val clock: () -> Long = System::currentTimeMillis,
    private val dayStart: (Long) -> Long = { now -> now - now % 86_400_000L }
) {
    private val mutex = Mutex()

    companion object {
        fun cacheKey(p: ProductData): String = PolishText.fold(p.name + "|" + p.brand.orEmpty()).replace(Regex("\\s+"), " ").trim()
    }

    suspend fun remainingAiToday(): Int = (params.dailyAiLimit - log.aiQueriesSince(dayStart(clock()))).coerceAtLeast(0)

    /** Produkty z brakami mikro, których jeszcze nie próbowano (to przetworzy [fillAll]). */
    suspend fun pending(): List<ProductData> =
        store.observeAll().first().filter { !it.portionBased && MicroProfile.missing(it).isNotEmpty() && log.get(cacheKey(it)) == null }

    suspend fun estimateBatch(): BatchEstimate {
        val list = pending()
        val remaining = remainingAiToday()
        val queries = if (llm == null) 0 else list.size.coerceAtMost(remaining)
        return BatchEstimate(list.size, queries, queries * params.approxTokensPerQuery, remaining, params.dailyAiLimit)
    }

    /** Uzupełnia jeden produkt. Serializowane (jedno zapytanie naraz), bez powtórzeń dla tego samego produktu. */
    suspend fun fill(productId: Long): FillOutcome = mutex.withLock {
        val product = store.get(productId) ?: return FillOutcome.Skipped("produkt usunięty")
        val missing = MicroProfile.missing(product)
        if (missing.isEmpty()) return FillOutcome.Skipped("komplet danych")
        val key = cacheKey(product)
        if (log.get(key) != null) return FillOutcome.Skipped("już próbowano")

        val candidates = LinkedHashMap<Micro, MicroCandidate>()
        fun still() = missing.filter { it !in candidates }

        // (1) Open Food Facts — tylko przy kodzie kreskowym i zgodzie na internet
        val code = product.barcode?.takeIf { it.isNotBlank() }
        if (off != null && code != null && onlineAllowed()) {
            off.fetch(code).getOrNull()?.let { json -> OffMicros.parse(json).forEach { (m, c) -> if (m in missing) candidates[m] = c } }
        }
        // (2) USDA po najbliższej kategorii (sam produkt USDA nie szuka kategorii — jego dane są już „USDA”)
        val category = if (product.source == ProductSource.USDA) null else UsdaCategory.nearest(product, store.observeAll().first(), params)
        category?.values?.forEach { (m, c) -> if (m in still()) candidates[m] = c }
        // (3) szacunek AI dla reszty — jedno zapytanie, tylko nazwa i marka
        var aiAsked = false; var aiFailed = false; var aiSkipped = false
        val rest = still()
        if (rest.isNotEmpty() && llm != null) {
            if (remainingAiToday() <= 0) {
                aiSkipped = true // limit dzienny: zapisujemy to, co dały OFF/USDA, ale produkt NIE jest oznaczany jako „próbowano” — wróci następnego dnia
                if (candidates.isEmpty()) return FillOutcome.LimitReached
            } else {
                aiAsked = true
                val raw = llm.complete(MicroAiPrompts.SYSTEM, MicroAiPrompts.user(product.name, product.brand, rest)).getOrNull()
                if (raw == null) aiFailed = true
                else {
                    val parsed = MicroAiParser.parse(raw, rest)
                    if (parsed is MicroAiParse.Ok) MicroAiValidator.validate(parsed, category?.values, params).forEach { (m, c) -> if (m in rest) candidates[m] = c }
                }
            }
        }
        val now = clock()
        // No DB lock across a remote call. Only fill slots which are still missing on the same card.
        val current = store.get(product.id) ?: return FillOutcome.Skipped("produkt usunięty")
        if (current.barcode != product.barcode || current.name != product.name || current.brand != product.brand ||
            current.source != product.source || current.portionBased != product.portionBased) {
            return FillOutcome.Skipped("zmieniła się tożsamość produktu")
        }
        val remaining = candidates.filterKeys { MicroProfile.slot(current, it).value == null }
        val updated = MicroMerge.apply(current, remaining, now)
        val filled = Micro.ALL.count { MicroProfile.slot(current, it).value == null && MicroProfile.slot(updated, it).value != null }
        if (updated != current && !store.compareAndUpdate(current, updated, now)) {
            return FillOutcome.Skipped("karta zmieniła się podczas zapisu")
        }
        // błąd połączenia z AI albo limit dzienny nie zamykają produktu na stałe: „próbowano” zapisujemy tylko, gdy zapytanie doszło do skutku albo AI nie było potrzebne
        if (!aiFailed && !aiSkipped) log.put(MicroFillLogEntry(key, now, aiAsked))
        val byAi = remaining.count { (m, c) -> c.source == com.bioos.domain.micro.MicroSource.AI_ESTIMATE && MicroProfile.slot(product, m).value == null && MicroProfile.slot(updated, m).value != null }
        if (aiFailed && filled == 0) return FillOutcome.Failed("Nie udało się połączyć z AI — spróbuję ponownie później.")
        return FillOutcome.Done(filled, byAi, MicroProfile.missing(updated).size)
    }

    /** Wszystkie produkty z brakami (po kolei). [shouldContinue] = anulowanie przez użytkownika; po osiągnięciu limitu dziennego pętla kończy się. */
    suspend fun fillAll(onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }, shouldContinue: () -> Boolean = { true }): BatchResult {
        val list = pending()
        var done = 0; var filled = 0; var byAi = 0; var limit = false
        for (p in list) {
            if (!shouldContinue()) break
            when (val r = fill(p.id)) {
                is FillOutcome.Done -> { filled += r.filled; byAi += r.byAi }
                FillOutcome.LimitReached -> { limit = true }
                else -> {}
            }
            done++; onProgress(done, list.size)
            if (limit) break
        }
        return BatchResult(list.size, done, filled, byAi, limit, cancelled = done < list.size && !limit)
    }
}

data class BatchResult(val total: Int, val processed: Int, val filled: Int, val byAi: Int, val limitReached: Boolean, val cancelled: Boolean)
