package com.bioos.data.dishes

import com.bioos.data.db.BioDao
import com.bioos.data.db.RecipeEntity
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.RecipeCard
import com.bioos.domain.dishes.RecipeIngredient
import com.bioos.domain.dishes.RecipeIngredientsJson
import com.bioos.domain.dishes.RecipeMeta
import com.bioos.domain.dishes.RecipeMetaCodec
import com.bioos.domain.dishes.RecipeSnapshot
import com.bioos.domain.dishes.RecipeStatus
import com.bioos.domain.dishes.RecipeWrite
import com.bioos.domain.dishes.RecipeYield
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Magazyn przepisów (Room w aplikacji, atrapa w testach). Tabela `recipes` jest OSOBNA od `saved_dishes`. */
interface RecipeStore {
    fun observeAll(): Flow<List<RecipeEntity>>
    suspend fun get(id: Long): RecipeEntity?
    suspend fun insert(e: RecipeEntity): Long
    suspend fun update(e: RecipeEntity)
    suspend fun delete(id: Long)
    suspend fun markOpened(id: Long, ms: Long)
    suspend fun markUsed(id: Long, ms: Long)
}

class RoomRecipeStore(private val dao: BioDao) : RecipeStore {
    override fun observeAll() = dao.observeRecipes()
    override suspend fun get(id: Long) = dao.getRecipe(id)
    override suspend fun insert(e: RecipeEntity) = dao.insertRecipe(e)
    override suspend fun update(e: RecipeEntity) = dao.updateRecipe(e)
    override suspend fun delete(id: Long) = dao.deleteRecipe(id)
    override suspend fun markOpened(id: Long, ms: Long) = dao.markRecipeOpened(id, ms)
    override suspend fun markUsed(id: Long, ms: Long) = dao.markRecipeUsed(id, ms)
}

object RecipeMapper {
    fun toCard(e: RecipeEntity) = RecipeCard(
        id = e.id, name = e.name, ingredients = RecipeIngredientsJson.decode(e.ingredientsJson), steps = RecipeMetaCodec.decodeSteps(e.steps),
        prepMinutes = e.prepMinutes, tempC = e.tempC, portions = e.portions, pieces = e.pieces, sourceUrl = e.sourceUrl, notes = e.notes,
        tags = RecipeMetaCodec.decodeTags(e.tags), origin = e.origin, favorite = e.favorite, lastUsedAtMs = e.lastUsedAtMs, lastOpenedAtMs = e.lastOpenedAtMs,
        isDraft = e.status == RecipeStatus.DRAFT, updatedAtMs = e.updatedAtMs
    )
}

sealed class RecipeSaveResult {
    data class Saved(val id: Long) : RecipeSaveResult()
    data class Rejected(val message: String) : RecipeSaveResult()
}

/**
 * Przepisy: zapis, lista, ulubione, duplikowanie, szkice importu, migawka do gotowania i Kuchni oraz „Zrobiłem” (tworzy DANIE z gramami/ml/porcjami przez [DishService]).
 * Przepis nigdy nie ma sum odżywczych „na stałe” — liczy je kod z produktów po utworzeniu dania.
 */
class RecipeService(private val store: RecipeStore, private val dishService: DishService, private val clock: () -> Long = System::currentTimeMillis) {
    fun cards(): Flow<List<RecipeCard>> = store.observeAll().map { l -> l.map(RecipeMapper::toCard) }

    suspend fun card(id: Long): RecipeCard? = store.get(id)?.let(RecipeMapper::toCard)

    /** Zapis (nowy albo istniejący). Szkic importu ([RecipeStatus.DRAFT]) nie wymaga kroków; gotowy przepis wymaga nazwy, składników i co najmniej jednego kroku. */
    suspend fun save(w: RecipeWrite, existingId: Long? = null): RecipeSaveResult {
        val name = w.name.trim().ifEmpty { if (w.status == RecipeStatus.DRAFT) "Szkic importu" else "" }
        if (w.status == RecipeStatus.READY) {
            if (name.length < 2) return RecipeSaveResult.Rejected("Podaj nazwę przepisu (min. 2 znaki).")
            if (w.ingredients.isEmpty()) return RecipeSaveResult.Rejected("Dodaj co najmniej jeden składnik.")
            if (w.steps.isEmpty()) return RecipeSaveResult.Rejected("Przepis musi mieć co najmniej jeden krok.")
        }
        if (w.portions != null && w.portions !in 1..50) return RecipeSaveResult.Rejected("Porcje: liczba od 1 do 50.")
        if (w.pieces != null && w.pieces !in 1..200) return RecipeSaveResult.Rejected("Liczba sztuk: od 1 do 200.")
        val now = clock()
        val existing = existingId?.let { store.get(it) ?: return RecipeSaveResult.Rejected("Nie ma już takiego przepisu (został usunięty).") }
        val e = RecipeEntity(
            id = existing?.id ?: 0L, name = name, ingredientsJson = RecipeIngredientsJson.encode(w.ingredients), steps = RecipeMetaCodec.encodeSteps(w.steps),
            prepMinutes = w.prepMinutes, tempC = w.tempC, portions = w.portions, pieces = w.pieces, sourceUrl = w.sourceUrl?.takeIf { it.isNotBlank() }, notes = w.notes.trim(),
            tags = RecipeMetaCodec.encodeTags(w.tags), origin = w.origin, favorite = existing?.favorite ?: false, lastUsedAtMs = existing?.lastUsedAtMs,
            lastOpenedAtMs = existing?.lastOpenedAtMs, status = w.status, createdAtMs = existing?.createdAtMs ?: now, updatedAtMs = now, legacyDishId = existing?.legacyDishId
        )
        val id = if (existing == null) store.insert(e) else { store.update(e); existing.id }
        return RecipeSaveResult.Saved(id)
    }

    suspend fun toggleFavorite(id: Long): Boolean {
        val e = store.get(id) ?: return false
        store.update(e.copy(favorite = !e.favorite)); return true
    }

    suspend fun delete(id: Long): Boolean { if (store.get(id) == null) return false; store.delete(id); return true }

    suspend fun markOpened(id: Long) = store.markOpened(id, clock())

    /** Kopia ze wszystkim; nazwa „… (kopia)”; bez ulubionych i „ostatnio użyte”. */
    suspend fun duplicate(id: Long, existingNames: Collection<String>): RecipeSaveResult {
        val e = store.get(id) ?: return RecipeSaveResult.Rejected("Nie ma już takiego przepisu (został usunięty).")
        val name = com.bioos.domain.dishes.DishLibrary.copyName(e.name, existingNames)
        val now = clock()
        return RecipeSaveResult.Saved(store.insert(e.copy(id = 0L, name = name, favorite = false, lastUsedAtMs = null, lastOpenedAtMs = null, status = RecipeStatus.READY, createdAtMs = now, updatedAtMs = now, legacyDishId = null)))
    }

    /** Migawka do trybu gotowania i Kuchni: składniki z gramaturą (bez wyłączonych opcjonalnych), kroki, porcje. null = brak przepisu albo brak składników. */
    suspend fun snapshot(id: Long): RecipeSnapshot? {
        val c = card(id) ?: return null
        val refs = c.ingredients.filter { it.active }.map { it.ref() }
        if (refs.isEmpty()) return null
        return RecipeSnapshot(c.name, c.portions ?: c.pieces, refs, c.steps)
    }

    /** „Zrobiłem”: z przepisu powstaje DANIE (gramy/ml/porcje), z odwołaniem do przepisu. Składniki bez produktu albo bez gramatury blokują (nic nie zgadujemy). */
    suspend fun madeDish(id: Long, yield: RecipeYield, dishName: String? = null): SaveDishResult {
        val c = card(id) ?: return SaveDishResult.Rejected(listOf("Nie ma już takiego przepisu (został usunięty)."))
        yield.validate()?.let { return SaveDishResult.Rejected(listOf(it)) }
        val active = c.ingredients.filter { it.active }
        val missing = active.filter { it.productId == null || it.grams <= 0.0 }
        if (missing.isNotEmpty()) return SaveDishResult.Rejected(listOf("Uzupełnij produkt i gramaturę dla: ${missing.joinToString { it.name }}."))
        val name = dishName?.trim()?.takeIf { it.length >= 2 } ?: c.name
        val note = if (yield.volumeApproximate) "Waga gotowego dania podana w ml (przyjęto 1 g/ml)." else ""
        val spec = DishSpec(name, active.map { it.ref() }, yield.cookedWeightG, yield.count ?: c.portions?.takeIf { yield.cookedWeightG == null }, RecipeMeta(emptyList(), c.prepMinutes, note, c.tags, DishOrigin.RECIPE), sourceRecipeId = id)
        val r = dishService.saveDish(spec)
        if (r is SaveDishResult.Saved) store.markUsed(id, clock())
        return r
    }

    /** Pozycje z formularza → składniki przepisu (zachowuje miarę, jeśli gramatura się nie zmieniła). */
    companion object {
        fun refsFrom(list: List<RecipeIngredient>): List<IngredientRef> = list.filter { it.active }.map { it.ref() }
    }
}
