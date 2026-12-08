package com.bioos.data.quality

import com.bioos.data.db.BioDao
import com.bioos.data.db.CorrectionCounterEntity
import com.bioos.data.db.CorrectionEventEntity
import com.bioos.domain.quality.ChosenKind
import com.bioos.domain.quality.CorrectionContext
import com.bioos.domain.quality.CorrectionEvent
import com.bioos.domain.quality.CorrectionStore
import com.bioos.domain.quality.OriginalStatus
import com.bioos.domain.quality.RiskCategory

/** Magazyn dziennika poprawek w Room (v36). Wartości nieznane (np. po zmianie wersji) wracają jako bezpieczne domyślne, nie jako błąd. */
class RoomCorrectionStore(private val dao: BioDao) : CorrectionStore {
    private fun CorrectionEvent.toEntity() = CorrectionEventEntity(0, timestampMs, context.name, phraseKey, phrase, originalProductId, originalSource, originalStatus.name, chosenKind.name, chosenProductId, chosenSource, chosenRef, chosenName, risk.name)
    private fun CorrectionEventEntity.toDomain() = CorrectionEvent(
        timestampMs, runCatching { CorrectionContext.valueOf(context) }.getOrDefault(CorrectionContext.CHAT), phraseKey, phrase, originalProductId, originalSource,
        runCatching { OriginalStatus.valueOf(originalStatus) }.getOrDefault(OriginalStatus.UNKNOWN), runCatching { ChosenKind.valueOf(chosenKind) }.getOrDefault(ChosenKind.PRODUCT),
        chosenProductId, chosenSource, chosenRef, chosenName, runCatching { RiskCategory.valueOf(risk) }.getOrDefault(RiskCategory.OTHER)
    )

    override suspend fun add(e: CorrectionEvent) { dao.insertCorrection(e.toEntity()) }
    override suspend fun all(): List<CorrectionEvent> = dao.allCorrections().map { it.toDomain() }
    override suspend fun purgeBefore(ms: Long): Int = dao.purgeCorrectionsBefore(ms)
    override suspend fun clearAll() { dao.clearCorrections(); dao.clearCorrectionCounters() }
    override suspend fun addConfirmed(dayKey: String, n: Int) { dao.putCorrectionCounter(CorrectionCounterEntity(dayKey, (dao.correctionCounter(dayKey)?.confirmedUnchanged ?: 0) + n)) }
    override suspend fun confirmedSince(dayKey: String): Int = dao.correctionCountersSince(dayKey).sumOf { it.confirmedUnchanged }
    override suspend fun purgeCountersBefore(dayKey: String) { dao.purgeCorrectionCounters(dayKey) }
}
