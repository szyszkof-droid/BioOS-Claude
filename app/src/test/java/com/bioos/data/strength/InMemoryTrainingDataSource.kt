package com.bioos.data.strength

import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.SetRecord
import com.bioos.domain.strength.VolumeAdjustment
import com.bioos.domain.strength.TrainingBlock
import com.bioos.domain.strength.TrainingPlan
import kotlinx.coroutines.delay

/** Atrapa bazy treningu o semantyce transakcji Room (wyjątek lub anulowanie cofa zmiany z transakcji). */
class InMemoryTrainingDataSource : TrainingDataSource {
    var stored: StoredPlan? = null
    var block: TrainingBlock? = null
    var records: MutableList<SetRecord> = mutableListOf()
    var writeDelayMs = 0L
    var failOnReplace: Exception? = null
    var blockSaves = 0

    override suspend fun <T> inTransaction(block: suspend TrainingDataSource.() -> T): T {
        val before = stored
        try {
            return block()
        } catch (t: Throwable) {
            stored = before
            throw t
        }
    }

    override suspend fun loadPlan() = stored

    override suspend fun replacePlan(plan: TrainingPlan, createdAtMs: Long, signature: String) {
        if (writeDelayMs > 0) delay(writeDelayMs)
        failOnReplace?.let { throw it }
        stored = StoredPlan(plan, 0, createdAtMs, signature)
    }

    override suspend fun updateItemExercise(dayIndex: Int, position: Int, exerciseId: String) {
        val s = stored ?: return
        val day = s.plan.days[dayIndex]
        val items = day.items.toMutableList().also { it[position] = it[position].copy(exerciseId = exerciseId) }
        val days = s.plan.days.toMutableList().also { it[dayIndex] = day.copy(items = items) }
        stored = s.copy(plan = s.plan.copy(days = days))
    }

    override suspend fun setNextDayIndex(index: Int) { stored = stored?.copy(nextDayIndex = index) }

    override suspend fun getBlock() = block
    override suspend fun saveBlock(block: TrainingBlock) { this.block = block; blockSaves++ }

    val adjustments = linkedMapOf<MuscleGroup, VolumeAdjustment>()
    var failOnAdjustment: Exception? = null
    override suspend fun getVolumeAdjustments() = adjustments.values.toList()
    override suspend fun saveVolumeAdjustment(adjustment: VolumeAdjustment, sinceDayKey: String) {
        failOnAdjustment?.let { throw it }
        adjustments[adjustment.group] = adjustment
    }
    override suspend fun deleteVolumeAdjustment(group: MuscleGroup) { adjustments.remove(group) }

    override suspend fun setRecordsSince(sinceMs: Long) = records.filter { it.timestampMs >= sinceMs }
    override suspend fun setRecordsFor(ref: ExerciseRef) = records.filter { it.exerciseKey == ref.key }.sortedByDescending { it.timestampMs }
}
