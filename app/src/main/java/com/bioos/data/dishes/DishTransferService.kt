package com.bioos.data.dishes

import com.bioos.data.micro.DishTransfer
import com.bioos.data.micro.MicroFillService
import com.bioos.data.products.ProductStore
import com.bioos.domain.dishes.DishExport
import com.bioos.domain.dishes.ExportIngredient
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.IngredientsJson
import com.bioos.domain.dishes.RecipeMetaCodec
import com.bioos.domain.products.PolishText
import kotlinx.coroutines.flow.first

/**
 * Dania i przepisy w pliku „Baza produktów”: eksport tylko dań ze składnikami z bazy produktów (starsze dania z samych szacunków AI nie mają składników).
 * Import: danie o tej samej nazwie już istnieje → pomijamy (nie nadpisujemy); składnik bez produktu w bazie → pomijamy całe danie; sumy liczy [DishService] ([com.bioos.domain.dishes.DishCalc]).
 */
class DishTransferService(private val library: DishLibraryStore, private val service: DishService, private val products: ProductStore) : DishTransfer {
    override suspend fun export(): List<DishExport> {
        val all = library.observeAll().first()
        return all.mapNotNull { e ->
            val refs = IngredientsJson.decode(e.ingredientsJson) ?: return@mapNotNull null
            val ings = refs.map { r ->
                val p = r.productId?.let { products.get(it) } ?: return@mapNotNull null
                ExportIngredient(p.name, p.brand, p.barcode, r.grams)
            }
            DishExport(
                e.dishName, ings, e.cookedWeightGrams?.toDouble(), e.portions,
                com.bioos.domain.dishes.RecipeMeta(RecipeMetaCodec.decodeSteps(e.steps), e.prepMinutes, e.notes, RecipeMetaCodec.decodeTags(e.tags), e.origin), e.favorite
            )
        }
    }

    override suspend fun import(dishes: List<DishExport>): Pair<Int, Int> {
        val existingNames = library.observeAll().first().map { PolishText.fold(it.dishName) }.toMutableSet()
        val prods = products.observeAll().first()
        var added = 0; var skipped = 0
        for (d in dishes) {
            if (PolishText.fold(d.name) in existingNames) { skipped++; continue }
            val refs = d.ingredients.map { i ->
                val p = i.barcode?.let { c -> prods.firstOrNull { it.barcode == c } }
                    ?: prods.firstOrNull { MicroFillService.cacheKey(it) == PolishText.fold(i.name + "|" + i.brand.orEmpty()).replace(Regex("\\s+"), " ").trim() }
                p?.let { IngredientRef(it.id, it.displayName, i.grams) }
            }
            if (refs.any { it == null }) { skipped++; continue }
            when (val r = service.saveDish(DishSpec(d.name, refs.filterNotNull(), d.cookedWeightG, d.portions, d.meta))) {
                is SaveDishResult.Saved -> {
                    added++; existingNames += PolishText.fold(d.name)
                    if (d.favorite) library.get(r.id)?.let { library.update(it.copy(favorite = true)) }
                }
                else -> skipped++
            }
        }
        return added to skipped
    }
}
