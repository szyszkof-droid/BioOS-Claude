package com.bioos.data.kitchen

import com.bioos.data.db.BioDao
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.MealConfirmation
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.DraftOptionsJson
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.SavedMealInfo
import org.json.JSONObject

/**
 * Attach a receipt to this persisted draft only. A draft replacement writes its own
 * options without the receipt. Identical ingredients in another conversation are independent.
 */
class DraftReceipts(private val dao: BioDao, private val conversationId: Long) {
    private val store = RoomKitchenStore(dao)

    suspend fun read(draft: KitchenDraft): SavedMealInfo? {
        val encoded = dao.getKitchenDraft(conversationId)?.optionsJson?.takeIf { it.isNotBlank() } ?: return null
        val receipt = runCatching { JSONObject(encoded).optJSONObject(DraftOptionsJson.RECEIPT) }.getOrNull() ?: return null
        if (store.draft(conversationId) != draft) return null
        if (dao.getNutritionLog(receipt.optLong("id", -1)) == null) return null
        val type = MealType.fromId(receipt.optString("type")) ?: return null
        // Reopening never grants undo rights to a possibly edited journal row.
        return SavedMealInfo(type, null, draft.hashCode())
    }

    fun confirmation(expected: KitchenDraft, mealType: MealType): MealConfirmation = object : MealConfirmation {
        override suspend fun rejection(): String? = when {
            store.draft(conversationId) != expected -> "Szkic zmienił się. Sprawdź go ponownie przed zapisem."
            read(expected)?.mealType == mealType -> "Ten szkic został już zapisany. Sprawdź dziennik."
            else -> null
        }

        override suspend fun record(row: NutritionLogEntity) {
            val current = checkNotNull(dao.getKitchenDraft(conversationId))
            val options = if (current.optionsJson.isBlank()) JSONObject() else JSONObject(current.optionsJson)
            val receipt = JSONObject().put("id", row.id).put("type", row.mealType)
            options.put(DraftOptionsJson.RECEIPT, receipt)
            dao.upsertKitchenDraft(current.copy(optionsJson = options.toString()))
        }
    }
}
