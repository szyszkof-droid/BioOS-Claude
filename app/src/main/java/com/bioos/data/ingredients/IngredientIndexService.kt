package com.bioos.data.ingredients

import com.bioos.domain.ingredients.IndexCacheFormat
import com.bioos.domain.ingredients.IngredientRecognizer
import com.bioos.domain.ingredients.PolishMorphology
import com.bioos.domain.products.ProductData
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

sealed class IndexState {
    object Idle : IndexState()
    /** Pierwsze budowanie albo przebudowa po zmianie baz/leksykonu; UI pokazuje „indeks w budowie” WYŁĄCZNIE przy próbie importu przepisu. */
    object Building : IndexState()
    object Ready : IndexState()
    data class Failed(val message: String) : IndexState()
}

/** Wejście indeksu: produkty, grupy „do wyboru”, jawne wpisy domyślne (przyprawy) i identyfikatory przypraw. */
data class IndexInputs(
    val products: List<ProductData>, val groups: Map<String, List<Long>>, val defaults: Map<String, Long> = emptyMap(), val spiceIds: Set<Long> = emptySet(),
    /** Rekordy „typowy produkt z OFF” (asset `typical_off.tsv`): osobna warstwa decyzji, poza indeksem nazw. */
    val typical: com.bioos.domain.ingredients.TypicalSet = com.bioos.domain.ingredients.TypicalSet.EMPTY
)

/** Wynik budowy: [fromCache] = indeks złożony z wstępnie policzonych norm (szybko); [loadMs] = czas wczytania cache, [buildMs] = czas pełnego budowania (0 przy trafieniu cache). */
data class IndexBuildStats(val products: Int, val fromCache: Boolean, val totalMs: Long, val loadMs: Long, val buildMs: Long, val cacheBytes: Long)

/**
 * Indeks rozpoznawania składników budowany RAZ po zakończeniu importu USDA, w tle i z niskim priorytetem, z cache na dysku (klucz wersji = leksykon + słownik + bazy + liczby produktów + wersja algorytmu).
 * Przy starcie wczytywany jest cache (bez lematyzacji 31 tys. nazw); niezgodny klucz = pełna przebudowa i nowy zapis (tmp + rename, więc przerwanie nie psuje pliku).
 * Nie jest FTS: wyszukiwanie kandydatów to indeks tokenów w pamięci. Przeznaczenie: import przepisu (część B).
 */
class IngredientIndexService(
    private val cacheFile: File,
    private val versionKey: suspend () -> String,
    private val loadMorphology: suspend () -> PolishMorphology,
    private val loadProducts: suspend () -> IndexInputs,
    private val nowNanos: () -> Long = System::nanoTime,
    private val log: (String) -> Unit = {}
) {
    private val _state = MutableStateFlow<IndexState>(IndexState.Idle)
    val state: StateFlow<IndexState> = _state.asStateFlow()
    private val ready = CompletableDeferred<IngredientRecognizer.Index>()
    @Volatile var lastStats: IndexBuildStats? = null; private set

    /** Czeka na indeks (suspend). Wywołujący pokazuje „indeks w budowie”, gdy [state] != Ready. */
    suspend fun await(): IngredientRecognizer.Index = ready.await()

    suspend fun ensureBuilt(): IndexBuildStats {
        lastStats?.let { return it }
        _state.value = IndexState.Building
        val t0 = nowNanos()
        try {
            fun ms(from: Long) = (nowNanos() - from) / 1_000_000
            var t = nowNanos()
            val version = versionKey(); log("indeks etap: klucz wersji ${ms(t)} ms"); t = nowNanos()
            val morph = loadMorphology(); log("indeks etap: leksykon ${ms(t)} ms"); t = nowNanos()
            val inputs = loadProducts(); val products = inputs.products; val groups = inputs.groups; log("indeks etap: wczytanie baz ${ms(t)} ms (${products.size})")
            val rec = IngredientRecognizer(morph)
            val tLoad0 = nowNanos()
            val tRead = nowNanos()
            val cached = if (cacheFile.exists()) runCatching { cacheFile.bufferedReader(Charsets.UTF_8).use { IndexCacheFormat.read(it, version) } }.getOrNull() else null
            log("indeks etap: cache ${if (cached != null) "odczytany (${cached.size})" else "MISS (brak/klucz/uszkodzony)"} ${ms(tRead)} ms; wersja=$version")
            val tIdx = nowNanos()
            val index = rec.index(products, groups, cached, inputs.defaults, inputs.spiceIds, inputs.typical)
            log("indeks etap: struktury ${ms(tIdx)} ms")
            val loadMs = (nowNanos() - tLoad0) / 1_000_000
            val hit = cached != null && products.all { IndexCacheFormat.key(it) in cached }
            var bytes = cacheFile.takeIf { it.exists() }?.length() ?: 0L
            if (!hit) {
                val tmp = File(cacheFile.parentFile, cacheFile.name + ".tmp")
                tmp.bufferedWriter(Charsets.UTF_8).use { IndexCacheFormat.write(it, version, index.exportNorms()) }
                if (!tmp.renameTo(cacheFile)) { cacheFile.delete(); tmp.renameTo(cacheFile) }
                bytes = cacheFile.length()
            }
            val total = (nowNanos() - t0) / 1_000_000
            val stats = IndexBuildStats(products.size, hit, total, if (hit) loadMs else 0, if (hit) 0 else loadMs, bytes)
            lastStats = stats; ready.complete(index); _state.value = IndexState.Ready
            log("indeks składników: ${if (hit) "z cache" else "zbudowany"} ${stats.products} produktów, razem ${stats.totalMs} ms (cache ${stats.cacheBytes / 1024} KB)")
            return stats
        } catch (e: Exception) {
            _state.value = IndexState.Failed(e.message ?: "błąd budowy indeksu")
            throw e
        }
    }
}
