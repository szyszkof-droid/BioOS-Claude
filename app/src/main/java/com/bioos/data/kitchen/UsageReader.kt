package com.bioos.data.kitchen

import com.bioos.data.db.BioDao
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.products.CandidateOrder
import com.bioos.domain.products.UsageStat

/** Użycie produktów z lokalnych danych: wpisy dziennika ze składnikami (ostatnie 500) i poprawki wyboru z ostatnich 12 miesięcy. Dane nie opuszczają telefonu. */
object UsageReader {
    suspend fun read(dao: BioDao, nowMs: Long = System.currentTimeMillis()): Map<Long, UsageStat> {
        val events = ArrayList<Pair<Long, Long>>()
        for (log in dao.logsWithIngredients()) IngredientsJson.decode(log.ingredientsJson)?.forEach { r -> r.productId?.let { events += it to log.timestampMs } }
        for (c in dao.correctionsSince(nowMs - 365L * 86_400_000L)) if (c.chosenKind == "PRODUCT") c.chosenProductId?.let { events += it to c.timestampMs }
        return CandidateOrder.stats(events)
    }
}
