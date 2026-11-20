package com.bioos.data.dishes

import com.bioos.data.kitchen.KitchenRepository
import com.bioos.domain.dishes.DishCalc
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishDraft
import com.bioos.domain.dishes.Macros4
import com.bioos.domain.dishes.RecipeDiff
import com.bioos.domain.dishes.RecipeDiffer
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.dishes.RecipeVariants
import com.bioos.domain.dishes.RecipeWrite
import com.bioos.domain.kitchen.Conversation
import com.bioos.domain.kitchen.KitchenDraft
import kotlinx.coroutines.flow.first

/**
 * Praca nad PRZEPISEM w Kuchni (tabela `recipes`). Rozmowa jest POWIĄZANA z przepisem ([Conversation.recipeId] = `recipes.id`); szkic rozmowy to roboczy wariant (składniki, porcje, kroki).
 * Zmiany z rozmowy są tylko propozycjami pokazanymi jako różnica względem oryginału ([diff]); ORYGINAŁ zmienia wyłącznie [saveChanges] (po potwierdzeniu użytkownika),
 * a [saveVariant] tworzy nowy przepis, nie ruszając oryginału. Liczby (kcal/makro) liczy kod z produktów ([DishCalc]) — model ich nie podaje.
 */
class RecipeKitchenService(
    private val kitchen: KitchenRepository,
    private val recipes: RecipeService,
    private val dishService: DishService
) {
    /** Przepis jako migawka; null, gdy nie ma go w bazie albo nie ma składników. */
    suspend fun snapshot(recipeId: Long): RecipeSnapshot? = recipes.snapshot(recipeId)

    suspend fun conversationsFor(recipeId: Long): List<Conversation> = kitchen.conversationsForRecipe(recipeId)

    /** „Otwórz w Kuchni”: wznawia ostatnią rozmowę o tym przepisie albo zakłada nową ([forceNew]) i ładuje do szkicu składniki, gramatury, porcje i kroki. null = przepisu nie da się otworzyć. */
    suspend fun open(recipeId: Long, forceNew: Boolean = false): Long? {
        val snap = snapshot(recipeId) ?: return null
        recipes.markOpened(recipeId)
        if (!forceNew) kitchen.conversationsForRecipe(recipeId).firstOrNull()?.let { return it.id }
        val id = kitchen.newRecipeConversation(recipeId, snap.name)
        kitchen.saveDraft(id, KitchenDraft(snap.name, snap.ingredients, snap.cookedWeightG, snap.portions, snap.steps))
        return id
    }

    /** „Zjadłem … → szkic w Kuchni”: nowa rozmowa z gotowym szkicem (składniki w proporcji do zjedzonej części); do dziennika dopiero po potwierdzeniu. */
    suspend fun openPortionDraft(title: String, ingredients: List<com.bioos.domain.dishes.IngredientRef>): Long {
        val id = kitchen.newConversation()
        kitchen.saveDraft(id, KitchenDraft(title, ingredients, null, null, emptyList()))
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

    /** Składniki szkicu → składniki przepisu; miara z oryginału zostaje tylko tam, gdzie produkt i gramatura się nie zmieniły (inaczej pokazujemy „nazwa N g”). */
    private fun merge(original: List<RecipeIngredient>, draft: List<com.bioos.domain.dishes.IngredientRef>): List<RecipeIngredient> =
        draft.map { r ->
            val same = original.firstOrNull { it.productId == r.productId && it.name == r.name && kotlin.math.abs(it.grams - r.grams) < 0.05 }
            same ?: RecipeIngredient(r.productId, r.name, r.grams)
        }

    private fun write(c: com.bioos.domain.dishes.RecipeCard, name: String, d: KitchenDraft) = RecipeWrite(
        name = name, ingredients = merge(c.ingredients, d.ingredients), steps = d.steps, prepMinutes = c.prepMinutes, tempC = c.tempC,
        portions = d.portions, pieces = c.pieces, sourceUrl = c.sourceUrl, notes = c.notes, tags = c.tags, origin = c.origin
    )

    /** „Zapisz zmiany”: NADPISUJE oryginał wersją ze szkicu (tylko po potwierdzeniu w UI). Zachowuje tagi, notatki, czas, źródło, ulubione i „ostatnio użyte”. */
    suspend fun saveChanges(conversationId: Long): RecipeSaveResult {
        val recipeId = kitchen.conversation(conversationId)?.recipeId ?: return RecipeSaveResult.Rejected("Ta rozmowa nie jest powiązana z przepisem.")
        val original = recipes.card(recipeId) ?: return RecipeSaveResult.Rejected("Przepis został usunięty.")
        val d = kitchen.draft(conversationId)
        if (d.steps.isEmpty()) return RecipeSaveResult.Rejected("Przepis musi mieć co najmniej jeden krok.")
        return recipes.save(write(original, d.name.ifBlank { original.name }, d), existingId = recipeId)
    }

    /** „Zapisz jako nowy przepis (wariant)”: tworzy nowy przepis z szkicu; oryginał zostaje nietknięty, a rozmowa przechodzi na wariant. */
    suspend fun saveVariant(conversationId: Long, name: String? = null): RecipeSaveResult {
        val conv = kitchen.conversation(conversationId) ?: return RecipeSaveResult.Rejected("Nie ma takiej rozmowy.")
        val recipeId = conv.recipeId ?: return RecipeSaveResult.Rejected("Ta rozmowa nie jest powiązana z przepisem.")
        val original = recipes.card(recipeId) ?: return RecipeSaveResult.Rejected("Przepis został usunięty.")
        val d = kitchen.draft(conversationId)
        if (d.steps.isEmpty()) return RecipeSaveResult.Rejected("Przepis musi mieć co najmniej jeden krok.")
        val existingNames = recipes.cards().first().map { it.name }
        val variantName = name?.trim()?.takeIf { it.length >= 2 } ?: RecipeVariants.name(original.name, existingNames)
        val result = recipes.save(write(original, variantName, d))
        if (result is RecipeSaveResult.Saved) {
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
