package com.bioos.data.products

import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.PhotoReceiptEntity
import com.bioos.domain.dishes.MealType
import com.bioos.domain.products.ReadyMultiPhotoEntry
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

sealed interface PhotoBatchResult {
    data class Saved(val ids: Set<Int>, val names: List<String>, val kcal: Int, val today: Int?) : PhotoBatchResult
    data class AlreadySaved(val ids: Set<Int>) : PhotoBatchResult
    data class Rejected(val message: String) : PhotoBatchResult
}

/** One confirmation, including catalogue adoption and receipts, is one Room transaction. */
class PhotoBatchWriter(private val db: BioDatabase, private val logger: ScannerLogger) {
    private class Invalid(val reason: String) : Exception()

    internal suspend fun completed(draft: String): Set<Int> = db.bioDao().photoItems(draft).toSet()

    suspend fun save(draft: String, entries: List<ReadyMultiPhotoEntry>, meal: MealType): PhotoBatchResult {
        val ids = entries.map { it.itemId }.toSet()
        if (draft.isBlank() || ids.isEmpty() || ids.size != entries.size)
            return PhotoBatchResult.Rejected("Sprawdź pozycje zdjęcia.")
        val dao = db.bioDao()
        val result = try {
            db.withTransaction {
                val prior = dao.photoItems(draft).intersect(ids)
                if (prior.isNotEmpty()) return@withTransaction PhotoBatchResult.AlreadySaved(prior)
                var total = 0.0
                val names = entries.map { row ->
                    val saved = when (val r = logger.addEntry(row.product, row.decision, meal)) {
                        is ScanLogResult.Added -> r
                        is ScanLogResult.Rejected -> throw Invalid(r.message)
                    }
                    dao.recordPhotoItem(PhotoReceiptEntity(draft, row.itemId, saved.logId))
                    total += row.product.nutrients.kcal *
                        (row.decision.portions ?: (requireNotNull(row.decision.grams) / 100.0))
                    saved.description
                }
                PhotoBatchResult.Saved(ids, names, total.roundToInt(), null)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Invalid) {
            return PhotoBatchResult.Rejected("Nie zapisano zestawu. ${e.reason}")
        } catch (_: Exception) {
            return PhotoBatchResult.Rejected("Nie potwierdzono zapisu zestawu. Sprawdź dziennik i ponów.")
        }
        // A follow-up read must not undo the batch or invite a second insert.
        return if (result is PhotoBatchResult.Saved) result.copy(today = logger.todayAfterSave()) else result
    }
}
