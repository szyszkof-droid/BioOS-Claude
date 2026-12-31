package com.bioos.data.micro

import com.bioos.data.products.ProductStore
import com.bioos.domain.micro.Micro
import com.bioos.domain.micro.MicroCandidate
import com.bioos.domain.micro.MicroMerge
import com.bioos.domain.micro.MicroProfile
import com.bioos.domain.micro.ProductsCrypto
import com.bioos.domain.micro.ProductsFile
import kotlinx.coroutines.flow.first

sealed class ImportReport {
    /** [added] nowe produkty, [merged] istniejące produkty, którym uzupełniono mikro, [unchanged] bez zmian (lepsze dane już były), [skipped] odrzucone jako niepoprawne. */
    data class Done(val added: Int, val merged: Int, val unchanged: Int, val skipped: Int, val microFilled: Int, val dishesAdded: Int = 0, val dishesSkipped: Int = 0) : ImportReport()
    object NeedsPassword : ImportReport()
    data class Failed(val message: String) : ImportReport()
}

/**
 * Eksport/import „Baza produktów” (odtworzenie na innym telefonie lub po reinstalacji). Import jest ADDYTYWNY: nowe produkty są dodawane;
 * w produktach istniejących (ten sam kod kreskowy albo ta sama nazwa i marka) uzupełniamy tylko brakujące mikro albo wartości o ściśle wyższej jakości źródła
 * ([MicroMerge]) — liczby odżywcze, nazwy i wagi sztuk istniejących produktów zostają bez zmian.
 */
/** Dania i przepisy w eksporcie/imporcie „Bazy produktów”. Import dań następuje PO produktach (składniki wskazują produkty kodem albo nazwą i marką). */
interface DishTransfer {
    suspend fun export(): List<com.bioos.domain.dishes.DishExport>
    /** @return (dodane, pominięte: istniejące o tej nazwie albo ze składnikiem, którego nie ma w bazie) */
    suspend fun import(dishes: List<com.bioos.domain.dishes.DishExport>): Pair<Int, Int>
}

class ProductsBackupService(private val store: ProductStore, private val dbVersion: Int, private val clock: () -> Long = System::currentTimeMillis, private val dishes: DishTransfer? = null) {

    suspend fun export(password: CharArray? = null): ByteArray {
        val json = ProductsFile.encode(store.observeAll().first(), dbVersion, clock(), dishes?.export().orEmpty())
        val bytes = json.toByteArray(Charsets.UTF_8)
        return if (password != null && password.isNotEmpty()) ProductsCrypto.encrypt(bytes, password) else bytes
    }

    suspend fun import(data: ByteArray, password: CharArray? = null): ImportReport {
        val plain = if (ProductsCrypto.isEncrypted(data)) {
            if (password == null || password.isEmpty()) return ImportReport.NeedsPassword
            ProductsCrypto.decrypt(data, password) ?: return ImportReport.Failed("Błędne hasło albo uszkodzony plik.")
        } else data
        val decoded = when (val d = ProductsFile.decode(String(plain, Charsets.UTF_8))) {
            is ProductsFile.Decoded.Error -> return ImportReport.Failed(d.message)
            is ProductsFile.Decoded.Ok -> d
        }
        val existing = store.observeAll().first().toMutableList()
        val now = clock()
        var added = 0; var merged = 0; var unchanged = 0; var microFilled = 0
        for (incoming in decoded.products) {
            val match = incoming.barcode?.let { code -> existing.firstOrNull { it.barcode == code } }
                ?: existing.firstOrNull { MicroFillService.cacheKey(it) == MicroFillService.cacheKey(incoming) }
            if (match == null) {
                val id = store.insert(incoming, now)
                existing += incoming.copy(id = id); added++
                continue
            }
            val candidates = LinkedHashMap<Micro, MicroCandidate>()
            for (s in MicroProfile.slots(incoming)) { if (s.value != null) candidates[s.micro] = MicroCandidate(s.value, s.source!!, s.confidence!!) }
            val updated = MicroMerge.apply(match, candidates, now)
            if (updated == match) { unchanged++; continue }
            if (!store.compareAndUpdate(match, updated, now)) { unchanged++; continue }
            existing[existing.indexOfFirst { it.id == match.id }] = updated
            microFilled += Micro.ALL.count { MicroProfile.slot(match, it) != MicroProfile.slot(updated, it) }
            merged++
        }
        val (dishesAdded, dishesSkipped) = dishes?.import(decoded.dishes) ?: (0 to decoded.dishes.size)
        return ImportReport.Done(added, merged, unchanged, decoded.skippedInvalid, microFilled, dishesAdded, dishesSkipped + decoded.skippedDishes)
    }
}
