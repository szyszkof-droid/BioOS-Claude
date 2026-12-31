package com.bioos.data.kitchen

import com.bioos.data.db.BioDao
import com.bioos.data.db.KitchenDraftEntity
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.RecipeMetaCodec
import org.json.JSONArray
import java.security.MessageDigest
import com.bioos.data.db.NutritionLogEntity
import com.bioos.data.dishes.MealConfirmation
import com.bioos.domain.dishes.MealType
import com.bioos.domain.kitchen.DraftOptionsJson
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.SavedMealInfo
import org.json.JSONObject

internal fun KitchenDraftEntity.toDraft() = KitchenDraft(
    name, IngredientsJson.decode(ingredientsJson).orEmpty(), cookedWeightG, portions, RecipeMetaCodec.decodeSteps(steps),
    DraftOptionsJson.decode(optionsJson), DraftOptionsJson.decodePending(optionsJson)
)

internal fun KitchenDraft.entity(id: Long, now: Long) = KitchenDraftEntity(
    id, name, IngredientsJson.encode(ingredients), cookedWeightG, portions, now,
    RecipeMetaCodec.encodeSteps(steps), DraftOptionsJson.encode(options, pendingQuantities)
)

private fun KitchenDraft.identity(): String {
    val content = JSONArray().put(name).put(IngredientsJson.encode(ingredients))
        .put(cookedWeightG ?: JSONObject.NULL).put(portions ?: JSONObject.NULL)
        .put(RecipeMetaCodec.encodeSteps(steps))
        .put(DraftOptionsJson.encode(options.toSortedMap(), pendingQuantities.toSortedMap()))
    return android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(content.toString().toByteArray()), android.util.Base64.NO_WRAP)
}

private fun NutritionLogEntity.identity(): String {
    val row = JSONArray().put(id).put(dayKey).put(timestampMs).put(mealType).put(mealDescription)
        .put(calories).put(proteinG).put(fatG).put(carbsG).put(fiberG).put(potassiumMg).put(magnesiumMg)
        .put(sodiumMg).put(zincMg.toDouble()).put(seleniumMcg).put(vitaminDIu).put(omega3Mg)
        .put(estimateSource).put(estimateConfirmed).put(microIncomplete).put(microExtra)
        .put(microMissing).put(microAi).put(ingredientsJson)
    return android.util.Base64.encodeToString(
        MessageDigest.getInstance("SHA-256").digest(row.toString().toByteArray()), android.util.Base64.NO_WRAP)
}

private fun KitchenDraftEntity.receipt(): JSONObject? =
    optionsJson.takeIf { it.isNotBlank() }?.let { JSONObject(it).optJSONObject(DraftOptionsJson.RECEIPT) }

/** Preserve the last confirmed draft through edits and undo, never the permission to delete its log. */
internal fun carryMealReceipt(previous: KitchenDraftEntity?, options: String): String {
    val receipt = previous?.receipt() ?: return options
    // v37 receipts were originally attached only to the current draft. Bind before replacing it.
    if (!receipt.has("draft")) receipt.put("draft", previous.toDraft().identity())
    return (if (options.isBlank()) JSONObject() else JSONObject(options))
        .put(DraftOptionsJson.RECEIPT, receipt).toString()
}

/** Each conversation has an independent receipt. */
class DraftReceipts(private val dao: BioDao, private val conversationId: Long) {
    private val store = RoomKitchenStore(dao)

    suspend fun present(id: Long) = dao.getNutritionLog(id) != null

    suspend fun read(draft: KitchenDraft): SavedMealInfo? {
        val current = dao.getKitchenDraft(conversationId) ?: return null
        val receipt = runCatching { current.receipt() }.getOrNull() ?: return null
        if (current.toDraft() != draft || (receipt.has("draft") && receipt.optString("draft") != draft.identity())) return null
        val row = dao.getNutritionLog(receipt.optLong("id", -1)) ?: return null
        val type = MealType.fromId(receipt.optString("type")) ?: return null
        // Reopening never grants undo rights to a possibly edited journal row.
        val edited = row.mealType != type.id || (receipt.has("row") && receipt.optString("row") != row.identity())
        return SavedMealInfo(type, null, draft.hashCode(), entryId = row.id, changedInDiary = edited)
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
            check(current.toDraft() == expected)
            val receipt = JSONObject().put("id", row.id).put("type", row.mealType).put("draft", expected.identity())
            .put("row", row.identity())
            options.put(DraftOptionsJson.RECEIPT, receipt)
            dao.upsertKitchenDraft(current.copy(optionsJson = options.toString()))
        }
    }
}
