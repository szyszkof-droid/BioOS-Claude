package com.bioos.data.profile

import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.FoodExclusionEntity
import com.bioos.data.db.UserProfileEntity
import com.bioos.data.db.WeightEntryEntity

/**
 * Wąskie źródło danych profilu. Dzięki temu [ProfileRepository] da się przetestować na JVM
 * (w pamięci), a w aplikacji stoi za nim Room ([RoomProfileDataSource]).
 */
interface ProfileDataSource {
    /** Wszystkie wywołania w [block] wykonują się w jednej transakcji (albo wszystkie, albo żadne). */
    suspend fun <T> inTransaction(block: suspend ProfileDataSource.() -> T): T

    suspend fun getProfile(): UserProfileEntity?
    suspend fun getFoodExclusions(): List<FoodExclusionEntity>
    suspend fun upsertProfile(profile: UserProfileEntity)
    suspend fun clearFoodExclusions()
    suspend fun insertFoodExclusions(items: List<FoodExclusionEntity>)
    suspend fun updateProfileWeight(weightKg: Float, nowMs: Long)
    suspend fun upsertWeight(entry: WeightEntryEntity)
    suspend fun getWeights(): List<WeightEntryEntity>
    suspend fun deleteWeight(dayKey: String)
}

class RoomProfileDataSource(private val db: BioDatabase) : ProfileDataSource {
    private val dao = db.bioDao()

    override suspend fun <T> inTransaction(block: suspend ProfileDataSource.() -> T): T =
        db.withTransaction { this@RoomProfileDataSource.block() }

    override suspend fun getProfile() = dao.getProfile()
    override suspend fun getFoodExclusions() = dao.getFoodExclusions()
    override suspend fun upsertProfile(profile: UserProfileEntity) = dao.upsertProfile(profile)
    override suspend fun clearFoodExclusions() = dao.clearFoodExclusions()
    override suspend fun insertFoodExclusions(items: List<FoodExclusionEntity>) = dao.insertFoodExclusions(items)
    override suspend fun updateProfileWeight(weightKg: Float, nowMs: Long) = dao.updateProfileWeight(weightKg, nowMs)
    override suspend fun upsertWeight(entry: WeightEntryEntity) = dao.upsertWeight(entry)
    override suspend fun getWeights() = dao.getWeights()
    override suspend fun deleteWeight(dayKey: String) = dao.deleteWeightForDay(dayKey)
}
