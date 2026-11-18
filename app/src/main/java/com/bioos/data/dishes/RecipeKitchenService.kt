package com.bioos.data.dishes

import com.bioos.data.kitchen.KitchenRepository
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.Macros4
import com.bioos.domain.dishes.RecipeDiff
import com.bioos.domain.dishes.RecipeDiffer
import com.bioos.domain.dishes.RecipeMeta
import com.bioos.domain.dishes.RecipeMetaCodec
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.dishes.RecipeVariants
import com.bioos.domain.kitchen.Conversation
import com.bioos.domain.kitchen.KitchenDraft
import kotlinx.coroutines.flow.first

/**
 * Praca nad przepisem w Kuchni. Rozmowa jest POWIĄZANA z przepisem ([Conversation.recipeId]); szkic rozmowy to roboczy wariant (składniki, porcje, kroki).
 * Zmiany z rozmowy są tylko propozycjami pokazanymi jako różnica względem oryginału ([diff]); ORYGINAŁ zmienia wyłącznie [saveChanges] (po potwierdzeniu użytkownika),
 * a [saveVariant] tworzy nowy przepis, nie ruszając oryginału. Liczby (kcal/makro) liczy kod z produktów ([DishCalc]) — model ich nie podaje.
 */
class RecipeKitchenService(
    private val kitchen: KitchenRepository,
    private val library: DishLibraryStore,
    private val dishService: DishService,
    private val libraryService: DishLibraryService,
    private val clock: () -> Long = System::currentTimeMillis
) {
    /** Przepis jako migawka; null, gdy nie ma go w bazie albo nie ma składników z bazy produktów (starsze dania z szacunków AI). */
    suspend fun snapshot(recipeId: Long): RecipeSnapshot? {
        val e = library.get(recipeId) ?: return null
        val refs = IngredientsJson.decode(e.ingredientsJson) ?: return null
        return RecipeSnapshot(e.dishName, e.portions, refs, RecipeMetaCodec.decodeSteps(e.steps), e.cookedWeightGrams?.toDouble())
    }

    suspend fun conversationsFor(recipeId: Long): List<Conversation> = kitchen.conversationsForRecipe(recipeId)

    /** „Otwórz w Kuchni”: wznawia ostatnią rozmowę o tym przepisie albo zakłada nową ([forceNew]) i ładuje do szkicu składniki, gramatury, porcje i kroki. null = przepisu nie da się otworzyć. */
    suspend fun open(recipeId: Long, forceNew: Boolean = false): Long? {
        val snap = snapshot(recipeId) ?: return null
        libraryService.markOpened(recipeId, clock())
        if (!forceNew) kitchen.conversationsForRecipe(recipeId).firstOrNull()?.let { return it.id }
        val id = kitchen.newRecipeConversation(recipeId, snap.name)
        kitchen.saveDraft(id, KitchenDraft(snap.name, snap.ingredients, snap.cookedWeightG, snap.portions, snap.steps))
        return id
    }

    private suspend fun macros(refs: List<com.bioos.domain.dishes.IngredientRef>, cooked: Double?, portions: Int?): Macros4? {
        if (refs.isEmpty()) return null
        val c = DishCalc.compute(DishDraft("p", dishService.resolve(refs), cooked, portions = portions)) as? DishCalculation.Ok ?: return null
        return Macros4(c.totals.macros.kcal, c.totals.macros.proteinG, c.totals.macros.fatG, c.totals.macros.carbsG)
    }

    private suspend fun currentSnapshot(conversationId: Long): RecipeSnapshot {
        val d = kitchen.draft(conversationId)
        return RecipeSnapshot(d.name, d.portions, d.ingredients, d.steps, d.cookedWeightG)
    }

    /** Różnica bieżącego szkicu względem oryginału; null = rozmowa nie jest powiązana z przepisem (albo przepis zniknął). */
    suspend fun diff(conversationId: Long): RecipeDiff? {
        val recipeId = kitchen.conversation(conversationId)?.recipeId ?: return null
        val original = snapshot(recipeId) ?: return null
        val cur = currentSnapshot(conversationId)
        return RecipeDiffer.diff(original, cur, macros(original.ingredients, original.cookedWeightG, original.portions), macros(cur.ingredients, cur.cookedWeightG, cur.portions))
    }

    private suspend fun originalMeta(recipeId: Long, steps: List<String>): RecipeMeta {
        val e = library.get(recipeId)
        return RecipeMeta(steps, e?.prepMinutes, e?.notes.orEmpty(), RecipeMetaCodec.decodeTags(e?.tags.orEmpty()), e?.origin ?: com.bioos.domain.dishes.DishOrigin.MANUAL)
    }

    /** „Zapisz zmiany”: NADPISUJE oryginał wersją ze szkicu (tylko po potwierdzeniu w UI). Zachowuje tagi, notatki, czas, ulubione i „ostatnio użyte”. */
    suspend fun saveChanges(conversationId: Long): SaveDishResult {
        val recipeId = kitchen.conversation(conversationId)?.recipeId ?: return SaveDishResult.Rejected(listOf("Ta rozmowa nie jest powiązana z przepisem."))
        val original = snapshot(recipeId) ?: return SaveDishResult.Rejected(listOf("Przepis został usunięty albo nie ma składników z bazy."))
        val d = kitchen.draft(conversationId)
        if (d.steps.isEmpty()) return SaveDishResult.Rejected(listOf("Przepis musi mieć co najmniej jeden krok."))
        val spec = DishSpec(d.name.ifBlank { original.name }, d.ingredients, d.cookedWeightG, d.portions, originalMeta(recipeId, d.steps))
        return dishService.saveDish(spec, existingId = recipeId)
    }

    /** „Zapisz jako nowy przepis (wariant)”: tworzy nowy przepis z szkicu; oryginał zostaje nietknięty, a rozmowa przechodzi na wariant. */
    suspend fun saveVariant(conversationId: Long, name: String? = null): SaveDishResult {
        val conv = kitchen.conversation(conversationId) ?: return SaveDishResult.Rejected(listOf("Nie ma takiej rozmowy."))
        val recipeId = conv.recipeId ?: return SaveDishResult.Rejected(listOf("Ta rozmowa nie jest powiązana z przepisem."))
        val original = snapshot(recipeId) ?: return SaveDishResult.Rejected(listOf("Przepis został usunięty albo nie ma składników z bazy."))
        val d = kitchen.draft(conversationId)
        if (d.steps.isEmpty()) return SaveDishResult.Rejected(listOf("Przepis musi mieć co najmniej jeden krok."))
        val existingNames = library.observeAll().first().map { it.dishName }
        val variantName = name?.trim()?.takeIf { it.length >= 2 } ?: RecipeVariants.name(original.name, existingNames)
        val result = dishService.saveDish(DishSpec(variantName, d.ingredients, d.cookedWeightG, d.portions, originalMeta(recipeId, d.steps)))
        if (result is SaveDishResult.Saved) {
            // oryginał bez zmian; rozmowa i szkic dotyczą teraz wariantu (różnica względem wariantu = pusta)
            kitchen.saveDraft(conversationId, d.copy(name = variantName))
            kitchen.updateConversation(conv.copy(recipeId = result.id, title = "Przepis: ${variantName.take(60)}"))
        }
        return result
    }

    /** „Odrzuć”: szkic wraca do oryginału (oryginał nie był zmieniany). */
    suspend fun discard(conversationId: Long): Boolean {
        val recipeId = kitchen.conversation(conversationId)?.recipeId ?: return false
        val snap = snapshot(recipeId) ?: return false
        kitchen.saveDraft(conversationId, KitchenDraft(snap.name, snap.ingredients, snap.cookedWeightG, snap.portions, snap.steps))
        return true
    }
}
