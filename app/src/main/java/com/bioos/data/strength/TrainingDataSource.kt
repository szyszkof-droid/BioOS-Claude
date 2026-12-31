package com.bioos.data.strength

import androidx.room.withTransaction
import com.bioos.data.db.BioDao
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.PlanDayEntity
import com.bioos.data.db.PlanItemEntity
import com.bioos.data.db.TrainingBlockEntity
import com.bioos.data.db.TrainingPlanEntity
import com.bioos.data.db.VolumeAdjustmentEntity
import com.bioos.domain.strength.VolumeAdjustment
import com.bioos.domain.strength.ExerciseRef
import com.bioos.domain.strength.MuscleGroup
import com.bioos.domain.strength.PlanDay
import com.bioos.domain.strength.PlanItem
import com.bioos.domain.strength.SetRecord
import com.bioos.domain.strength.SplitType
import com.bioos.domain.strength.TrainingBlock
import com.bioos.domain.strength.TrainingPlan

/** Plan wczytany z bazy: struktura + stan rotacji + podpis ustawień, z których powstał. */
data class StoredPlan(val plan: TrainingPlan, val nextDayIndex: Int, val createdAtMs: Long, val signature: String)

/** Dane treningu (plan, blok, historia serii). Room w aplikacji, pamięć w testach. */
data class MovementHistory(
    val rows: List<SetRecord>,
    val context: com.bioos.domain.strength.TrainingContext = com.bioos.domain.strength.TrainingContext()
)

interface TrainingDataSource {
    suspend fun movement(ref: ExerciseRef): MovementHistory = MovementHistory(setRecordsFor(ref))

    suspend fun <T> inTransaction(block: suspend TrainingDataSource.() -> T): T

    suspend fun loadPlan(): StoredPlan?
    /** Zastępuje cały plan (dni i pozycje) — rotacja startuje od dnia 0. */
    suspend fun replacePlan(plan: TrainingPlan, createdAtMs: Long, signature: String)
    suspend fun updateItemExercise(dayIndex: Int, position: Int, exerciseId: String)
    suspend fun setNextDayIndex(index: Int)

    suspend fun getBlock(): TrainingBlock?
    suspend fun saveBlock(block: TrainingBlock)

    /** Serie od podanej chwili (do wykrywania przemęczenia). */
    suspend fun setRecordsSince(sinceMs: Long): List<SetRecord>
    suspend fun trendRecordsSince(sinceMs: Long): List<SetRecord> = setRecordsSince(sinceMs)
    /** Historia jednego ćwiczenia (po ID z katalogu albo nazwie dla własnych), najnowsze pierwsze. */
    suspend fun setRecordsFor(ref: ExerciseRef): List<SetRecord>

    /** Dodatkowe serie z zaakceptowanych korekt tygodniowych (jeden wiersz na grupę). */
    suspend fun getVolumeAdjustments(): List<VolumeAdjustment>
    suspend fun saveVolumeAdjustment(adjustment: VolumeAdjustment, sinceDayKey: String)
    suspend fun deleteVolumeAdjustment(group: MuscleGroup)
}

internal suspend fun BioDao.readStoredPlan(): StoredPlan? {
    val p = getTrainingPlan() ?: return null
    val days = getPlanDays()
    val items = getPlanItems().groupBy { it.dayId }
    val split = SplitType.entries.firstOrNull { it.name == p.splitType } ?: return null
    val planDays = days.map { d ->
        PlanDay(
            d.name,
            items[d.id].orEmpty().sortedBy { it.position }.mapNotNull { i ->
                MuscleGroup.entries.firstOrNull { it.name == i.groupName }?.let { PlanItem(i.exerciseId, it) }
            }
        )
    }
    return StoredPlan(TrainingPlan(split, planDays), p.nextDayIndex, p.createdAtMs, p.signature)
}

class RoomTrainingDataSource(private val db: BioDatabase) : TrainingDataSource {
    private val dao = db.bioDao()

    override suspend fun <T> inTransaction(block: suspend TrainingDataSource.() -> T): T =
        db.withTransaction { this@RoomTrainingDataSource.block() }

    override suspend fun loadPlan(): StoredPlan? = dao.readStoredPlan()

    override suspend fun replacePlan(plan: TrainingPlan, createdAtMs: Long, signature: String) {
        dao.deleteTrainingPlan() // kaskadowo usuwa dni i pozycje
        dao.insertTrainingPlan(TrainingPlanEntity(1, createdAtMs, plan.split.name, 0, signature))
        plan.days.forEachIndexed { index, day ->
            val dayId = dao.insertPlanDay(PlanDayEntity(planId = 1, dayIndex = index, name = day.name))
            dao.insertPlanItems(day.items.mapIndexed { pos, item -> PlanItemEntity(dayId = dayId, position = pos, exerciseId = item.exerciseId, groupName = item.group.name) })
        }
    }

    override suspend fun updateItemExercise(dayIndex: Int, position: Int, exerciseId: String) =
        dao.updatePlanItemExercise(dayIndex, position, exerciseId)

    override suspend fun setNextDayIndex(index: Int) = dao.updateNextPlanDay(index)

    override suspend fun getBlock(): TrainingBlock? =
        dao.getTrainingBlock()?.let { TrainingBlock(it.startDayKey, it.accumulationWeeks, it.deloadStartDayKey) }

    override suspend fun saveBlock(block: TrainingBlock) =
        dao.upsertTrainingBlock(TrainingBlockEntity(1, block.startDayKey, block.accumulationWeeks, block.deloadStartDayKey))

    override suspend fun setRecordsSince(sinceMs: Long): List<SetRecord> =
        dao.getSetsSince(sinceMs).map {
            it.toRecord()
        }

    override suspend fun trendRecordsSince(sinceMs: Long): List<SetRecord> = db.withTransaction {
        val records = setRecordsSince(sinceMs)
        val stations = records.map { it.exerciseKey }.distinct().associateWith { key ->
            StationSettings.from(dao.strengthPreference(key)).current?.identity
        }
        // Null is a separate history for the movement without equipment.
        records.filter { it.loadIdentity == stations[it.exerciseKey] }
    }

    override suspend fun movement(ref: ExerciseRef): MovementHistory = db.withTransaction {
        val context = dao.trainingContext(ref)
        val rows = dao.setsOnStation(ref.id, ref.name, context.equipment?.identity)
        MovementHistory(rows.map { it.toRecord() }, context)
    }

    override suspend fun setRecordsFor(ref: ExerciseRef): List<SetRecord> = movement(ref).rows

    override suspend fun getVolumeAdjustments(): List<VolumeAdjustment> =
        dao.getVolumeAdjustments().mapNotNull { e ->
            MuscleGroup.entries.firstOrNull { it.name == e.groupName }?.let { VolumeAdjustment(it, e.extraSets, e.moveFirst) }
        }

    override suspend fun saveVolumeAdjustment(adjustment: VolumeAdjustment, sinceDayKey: String) =
        dao.upsertVolumeAdjustment(VolumeAdjustmentEntity(adjustment.group.name, adjustment.extraSets, adjustment.moveFirst, sinceDayKey))

    override suspend fun deleteVolumeAdjustment(group: MuscleGroup) = dao.deleteVolumeAdjustment(group.name)
}
