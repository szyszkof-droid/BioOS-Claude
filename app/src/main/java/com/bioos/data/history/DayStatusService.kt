package com.bioos.data.history

import com.bioos.core.log.BioLog
import com.bioos.data.db.BioDao
import com.bioos.data.db.DayKcalRow
import com.bioos.data.db.DayStatusEntity
import com.bioos.data.db.WeightEntryEntity
import com.bioos.domain.history.DayStatus
import com.bioos.domain.nutrition.DayKeys
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch

/** Źródło danych statusu dnia (Room w aplikacji, atrapa w testach). */
interface DayStatusStore {
    suspend fun kcalSince(fromDayKey: String): List<DayKcalRow>
    suspend fun weights(): List<WeightEntryEntity>
    suspend fun get(dayKey: String): DayStatusEntity?
    suspend fun put(e: DayStatusEntity)
    suspend fun delete(dayKey: String)
    suspend fun since(fromDayKey: String): List<DayStatusEntity>
}

class RoomDayStatusStore(private val dao: BioDao) : DayStatusStore {
    override suspend fun kcalSince(fromDayKey: String) = dao.getDailyKcalSince(fromDayKey)
    override suspend fun weights() = dao.getWeights()
    override suspend fun get(dayKey: String) = dao.dayStatus(dayKey)
    override suspend fun put(e: DayStatusEntity) = dao.putDayStatus(e)
    override suspend fun delete(dayKey: String) = dao.deleteDayStatus(dayKey)
    override suspend fun since(fromDayKey: String) = dao.dayStatusSince(fromDayKey)
}

/**
 * Wylicza i zapisuje dzienne statusy zapisów z dziennika i serii wagi (jedno źródło prawdy to te tabele; `day_status` to ich zapis w czasie, odporny na późniejszą edycję).
 * Zapisuje tylko zmiany, usuwa wiersz dnia, który stracił wszystkie wpisy (brak wiersza = brak danych, nigdy 0).
 */
class DayStatusService(private val store: DayStatusStore, private val nowMs: () -> Long = System::currentTimeMillis) {
    /** Przelicza dni od [fromDayKey] do dziś (włącznie) i zapisuje różnice; zwraca liczbę zmienionych wierszy. */
    suspend fun recomputeSince(fromDayKey: String): Int {
        val kcal = store.kcalSince(fromDayKey).associate { it.dayKey to it.kcal }
        val weightCount = store.weights().filter { it.dayKey >= fromDayKey }.groupingBy { it.dayKey }.eachCount()
        val days = (kcal.keys + weightCount.keys).toSortedSet()
        var changed = 0
        for (d in days) {
            val k = kcal[d]; val w = weightCount[d] ?: 0
            if (!DayStatus.hasAnyData(w, if (k != null) 1 else 0)) continue
            val r = DayStatus.compute(w, k ?: 0)
            val old = store.get(d)
            if (old == null || old.weightLogged != r.weightLogged || old.entriesComplete != r.entriesComplete || old.loggedKcal != r.loggedKcal) {
                store.put(DayStatusEntity(d, r.weightLogged, r.entriesComplete, r.loggedKcal, nowMs())); changed++
            }
        }
        // dzień, który miał wiersz, a stracił wszystkie wpisy (np. usunięty cały dziennik z dnia) — wiersz znika
        for (old in store.since(fromDayKey)) if (old.dayKey !in days) { store.delete(old.dayKey); changed++ }
        return changed
    }

    suspend fun recomputeRecent(daysBack: Int = 60): Int = recomputeSince(DayKeys.of(nowMs() - daysBack * 86_400_000L))
}

/** Utrzymuje `day_status` tanio: JEDEN raz przy starcie (60 dni wstecz), potem tylko po zmianie dziennika albo wagi (strumień zmian), bez cyklicznego odpytywania. */
class DayStatusRecorder(
    private val scope: CoroutineScope,
    private val service: DayStatusService,
    private val changes: Flow<Any?>
) {
    private val jobs = mutableListOf<Job>()
    fun stop() { jobs.forEach { it.cancel() }; jobs.clear() }
    fun start() {
        jobs += scope.launch { runCatching { service.recomputeRecent() }.onFailure { BioLog.e("Status dnia: start nieudany", it) } }
        // pierwsza emisja strumienia to bieżący stan (start już policzony wyżej) — pomijamy ją, żeby nie liczyć dwa razy
        jobs += scope.launch { changes.drop(1).collect { runCatching { service.recomputeRecent(7) }.onFailure { e -> BioLog.e("Status dnia: zapis nieudany", e) } } }
    }
}
