package com.bioos.modules.nutrition

import androidx.room.withTransaction
import com.bioos.data.db.BioDatabase
import com.bioos.data.db.NutritionLogEntity
import com.bioos.domain.nutrition.DiaryEnergy
import com.bioos.domain.nutrition.ProductLogTitle

suspend fun changeDiaryEnergy(db: BioDatabase, displayed: NutritionLogEntity): Boolean = db.withTransaction {
    val dao = db.bioDao()
    val stored = dao.getNutritionLog(displayed.id) ?: return@withTransaction false
    if (ProductLogTitle.forDisplay(stored) != displayed) return@withTransaction false
    val original = DiaryEnergy.original(stored)
    val updated = if (original != null) DiaryEnergy.fromLabel(stored, original) else {
        val id = DiaryEnergy.productId(stored) ?: return@withTransaction false
        if (DiaryEnergy.mismatch(stored) == null || !DiaryEnergy.isLabel(dao.getProduct(id)?.source)) return@withTransaction false
        DiaryEnergy.fromMacros(stored)
    }
    dao.updateNutritionLog(updated)
    true
}
