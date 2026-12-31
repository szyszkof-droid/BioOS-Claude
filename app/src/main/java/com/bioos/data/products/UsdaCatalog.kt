package com.bioos.data.products

import android.content.Context
import com.bioos.data.db.BioDao
import com.bioos.data.db.UsdaFoodEntity
import com.bioos.domain.products.UsdaAsset
import com.bioos.domain.products.UsdaFood
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.yield
import java.io.InputStream

/** Wiersz tabeli referencyjnej `usda_food` (niezależny od Room — testy bez bazy). */
data class UsdaRow(val fdcId: Long, val categoryId: Int, val category: String, val hidden: Boolean, val description: String, val row: String)

interface UsdaStore {
    suspend fun count(): Int
    suspend fun clear()
    suspend fun insert(batch: List<UsdaRow>)
    suspend fun rows(includeHidden: Boolean): List<UsdaRow>
    suspend fun replace(rows: List<UsdaRow>, batchSize: Int) {
        require(rows.isNotEmpty() && batchSize > 0)
        clear()
        for (chunk in rows.chunked(batchSize)) {
            insert(chunk)
            yield()
        }
    }
}

class RoomUsdaStore(private val dao: BioDao) : UsdaStore {
    override suspend fun count() = dao.usdaFoodCount()
    override suspend fun clear() = dao.clearUsdaFoods()
    private fun UsdaRow.entity() = UsdaFoodEntity(fdcId, categoryId, category, hidden, description, row)
    override suspend fun insert(batch: List<UsdaRow>) = dao.insertUsdaFoods(batch.map { it.entity() })
    override suspend fun replace(rows: List<UsdaRow>, batchSize: Int) =
        dao.replaceUsdaFoods(rows.map { it.entity() }, batchSize)
    override suspend fun rows(includeHidden: Boolean) = dao.usdaFoods(includeHidden).map { UsdaRow(it.fdcId, it.categoryId, it.category, it.hidden, it.description, it.row) }
}

/** Ustawienie „pokaż też” kategorie nieogólne USDA (fast food, dania restauracyjne, żywność dla niemowląt…). Domyślnie wyłączone. */
interface UsdaPrefs {
    val showNonGeneric: StateFlow<Boolean>
    fun setShowNonGeneric(value: Boolean)
}

class SharedUsdaPrefs(context: Context) : UsdaPrefs {
    private val prefs = context.applicationContext.getSharedPreferences("usda_catalog_prefs", Context.MODE_PRIVATE)
    private val _show = MutableStateFlow(runCatching { prefs.getBoolean("showNonGeneric", false) }.getOrDefault(false))
    override val showNonGeneric: StateFlow<Boolean> = _show.asStateFlow()
    override fun setShowNonGeneric(value: Boolean) { runCatching { prefs.edit().putBoolean("showNonGeneric", value).apply() }; _show.value = value }
}

data class UsdaImportStats(val rows: Int, val millis: Long, val skipped: Boolean, val heapDeltaKb: Long = 0)

/**
 * Import zwartego assetu USDA do tabeli `usda_food` przy pierwszym uruchomieniu (i po zmianie wersji assetu), w tle, wsadowo ([batchSize] wierszy na partię w jednej transakcji Room —
 * nie blokuje ekranu). Idempotentny: znacznik wersji + liczba wierszy; przerwany import zostanie powtórzony przy następnym starcie (znacznik ustawiany dopiero na końcu).
 * Zmierzone wartości (czas, przyrost sterty) zwraca w [UsdaImportStats] — aplikacja loguje je do logcat (tag BioOS) pod pomiar na telefonie.
 */
class UsdaCatalogImporter(
    private val store: UsdaStore, private val openAsset: () -> InputStream, private val flag: RefreshFlag,
    private val version: Int = CURRENT, private val batchSize: Int = 500,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val heapKb: () -> Long = { Runtime.getRuntime().let { (it.totalMemory() - it.freeMemory()) / 1024 } }
) {
    companion object { const val CURRENT = 1 }

    suspend fun importIfNeeded(): UsdaImportStats {
        val t0 = nowMs()
        if (flag.done(version) && store.count() > 0) return UsdaImportStats(store.count(), 0, true)
        val h0 = heapKb()
        val parsed = openAsset().bufferedReader(Charsets.UTF_8).use { r -> UsdaAsset.parseWithRows(r.lineSequence()) }
        require(parsed.isNotEmpty()) { "Asset USDA jest pusty albo uszkodzony." }
        store.replace(parsed.map { (f, row) ->
            UsdaRow(f.fdcId, f.categoryId, f.category, hidden = !f.generic, description = f.description, row = row)
        }, batchSize)
        flag.markDone(version)
        return UsdaImportStats(parsed.size, nowMs() - t0, false, heapKb() - h0)
    }
}

/** Odczyt katalogu dla rozpoznawania składników: pozycje ogólne, a kategorie nieogólne tylko gdy użytkownik włączył „pokaż też”. */
class UsdaCatalog(private val store: UsdaStore, private val prefs: UsdaPrefs) {
    suspend fun foods(includeHidden: Boolean = prefs.showNonGeneric.value): List<UsdaFood> {
        val rows = store.rows(includeHidden)
        val cats = rows.associate { it.categoryId to it.category }
        return rows.mapNotNull { UsdaAsset.parseRow(it.row, cats) }
    }
}
