package com.bioos.data.profile

import com.bioos.data.db.FoodExclusionEntity
import com.bioos.data.db.UserProfileEntity
import com.bioos.data.db.WeightEntryEntity
import kotlinx.coroutines.delay

/**
 * Źródło danych w pamięci o semantyce Room, która ma znaczenie dla błędów zapisu:
 * transakcja jest atomowa (wyjątek ALBO anulowanie korutyny cofa wszystkie zmiany z tej transakcji),
 * a unikalny indeks (kind, term) ignoruje duplikaty.
 */
class InMemoryProfileDataSource : ProfileDataSource {
    var profile: UserProfileEntity? = null
    var exclusions: MutableList<FoodExclusionEntity> = mutableListOf()
    var weights: MutableMap<String, WeightEntryEntity> = mutableMapOf()

    /** Symulacja wolnego zapisu na telefonie (czas, w którym użytkownik może wyjść z ekranu). */
    var writeDelayMs: Long = 0
    var failOnUpsert: Exception? = null

    private var nextId = 1L

    override suspend fun <T> inTransaction(block: suspend ProfileDataSource.() -> T): T {
        val profileBefore = profile
        val exclusionsBefore = exclusions.toMutableList()
        val weightsBefore = weights.toMutableMap()
        try {
            return block()
        } catch (t: Throwable) { // także CancellationException — Room cofa transakcję przy anulowaniu
            profile = profileBefore
            exclusions = exclusionsBefore
            weights = weightsBefore
            throw t
        }
    }

    override suspend fun getProfile() = profile
    override suspend fun getFoodExclusions() = exclusions.toList()

    override suspend fun upsertProfile(profile: UserProfileEntity) {
        if (writeDelayMs > 0) delay(writeDelayMs)
        failOnUpsert?.let { throw it }
        this.profile = profile
    }

    override suspend fun clearFoodExclusions() { exclusions.clear() }

    override suspend fun insertFoodExclusions(items: List<FoodExclusionEntity>) {
        items.forEach { item ->
            if (exclusions.none { it.kind == item.kind && it.term == item.term }) exclusions.add(item.copy(id = nextId++))
        }
    }

    override suspend fun updateProfileWeight(weightKg: Float, nowMs: Long) {
        if (writeDelayMs > 0) delay(writeDelayMs)
        profile = profile?.copy(weightKg = weightKg, updatedAtMs = nowMs)
    }

    override suspend fun upsertWeight(entry: WeightEntryEntity) { weights[entry.dayKey] = entry }

    override suspend fun getWeights() = weights.values.sortedBy { it.dayKey }
    override suspend fun deleteWeight(dayKey: String) { weights.remove(dayKey) }
}
