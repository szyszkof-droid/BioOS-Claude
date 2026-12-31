package com.bioos.data.products

import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.first

/** Pamięć znacznika „odświeżono bazę startową w wersji N” (SharedPreferences w aplikacji, atrapa w testach). */
interface RefreshFlag {
    fun done(version: Int): Boolean
    fun markDone(version: Int)
}

sealed class RefreshResult {
    /** Nie było wcześniej zaimportowanej bazy startowej albo odświeżenie już wykonano. */
    object NotNeeded : RefreshResult()
    data class Refreshed(val updated: Int, val added: Int) : RefreshResult()
    /** Brak sieci / zły plik: znacznik NIE jest ustawiany, więc ponowimy przy następnym starcie. */
    data class Failed(val message: String) : RefreshResult()
}

/**
 * Po aktualizacji aplikacji (nowe mikro w bazie startowej): jeśli baza startowa USDA była już zaimportowana, importujemy ją ponownie,
 * żeby produkty dostały nowe mikro. Idempotentne: import aktualizuje produkty USDA po nazwie (bez dublowania), a znacznik wersji zapobiega powtórkom.
 */
class StarterRefresh(private val store: ProductStore, private val importer: StarterImportService, private val flag: RefreshFlag, private val version: Int = CURRENT) {
    companion object { const val CURRENT = 3 }   // 3: sezam i proszek do pieczenia; 2: foliany z USDA w DFE (nutrient 1190) zamiast sumy (1177)

    suspend fun refreshIfNeeded(): RefreshResult {
        if (flag.done(version)) return RefreshResult.NotNeeded
        if (store.observeAll().first().none { it.source == ProductSource.USDA || it.source == ProductSource.USDA_EDITED }) { flag.markDone(version); return RefreshResult.NotNeeded }
        return when (val r = importer.import()) {
            is ImportResult.Done -> { flag.markDone(version); RefreshResult.Refreshed(r.outcome.updated, r.outcome.added) }
            is ImportResult.Failed -> RefreshResult.Failed(r.message)
        }
    }
}

class PrefsRefreshFlag(context: android.content.Context, name: String = "starter_refresh") : RefreshFlag {
    private val prefs = context.applicationContext.getSharedPreferences(name, android.content.Context.MODE_PRIVATE)
    override fun done(version: Int) = prefs.getBoolean("v$version", false)
    override fun markDone(version: Int) { prefs.edit().putBoolean("v$version", true).apply() }
}
