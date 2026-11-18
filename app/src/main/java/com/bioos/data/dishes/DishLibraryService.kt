package com.bioos.data.dishes

import com.bioos.data.db.BioDao
import com.bioos.data.db.SavedDishEntity
import com.bioos.data.kitchen.KitchenLlm
import com.bioos.domain.dishes.DishCard
import com.bioos.domain.dishes.DishLibrary
import com.bioos.domain.dishes.DishOrigin
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.ParsedIngredient
import com.bioos.domain.dishes.ParsedRecipe
import com.bioos.domain.dishes.RecipeMeta
import com.bioos.domain.dishes.RecipeMetaCodec
import com.bioos.domain.dishes.RecipeParse
import com.bioos.domain.dishes.RecipeParser
import com.bioos.domain.dishes.RecipePrompts
import com.bioos.domain.kitchen.DraftStore
import com.bioos.domain.kitchen.KitchenDraft
import com.bioos.domain.kitchen.KitchenToolExecutor
import com.bioos.domain.kitchen.Quantity
import com.bioos.domain.kitchen.ToolCall
import com.bioos.domain.kitchen.ToolResult
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Magazyn dań dla listy „Moje dania / Moje przepisy” (Room w aplikacji, atrapa w testach). TA SAMA tabela `saved_dishes` co reszta aplikacji. */
interface DishLibraryStore {
    fun observeAll(): Flow<List<SavedDishEntity>>
    suspend fun get(id: Long): SavedDishEntity?
    suspend fun insert(e: SavedDishEntity): Long
    suspend fun update(e: SavedDishEntity)
    suspend fun delete(id: Long)
}

class RoomDishLibraryStore(private val dao: BioDao) : DishLibraryStore {
    override fun observeAll() = dao.observeSavedDishes()
    override suspend fun get(id: Long) = dao.getSavedDish(id)
    override suspend fun insert(e: SavedDishEntity) = dao.insertSavedDish(e)
    override suspend fun update(e: SavedDishEntity) = dao.updateSavedDish(e)
    override suspend fun delete(id: Long) = dao.deleteSavedDish(id)
}

object DishCards {
    fun of(e: SavedDishEntity) = DishCard(
        id = e.id, name = e.dishName, ingredientsSummary = e.ingredientsSummary, weightG = e.totalWeightGrams, kcal = e.totalCalories, proteinG = e.totalProteinG,
        portions = e.portions, prepMinutes = e.prepMinutes, steps = RecipeMetaCodec.decodeSteps(e.steps), notes = e.notes, tags = RecipeMetaCodec.decodeTags(e.tags),
        origin = e.origin, favorite = e.favorite, lastUsedAtMs = e.lastUsedAtMs, hasIngredients = e.ingredientsJson != null, estimateConfirmed = e.estimateConfirmed, lastOpenedAtMs = e.lastOpenedAtMs
    )
}

sealed class LibraryResult {
    data class Ok(val message: String, val id: Long? = null) : LibraryResult()
    data class Rejected(val message: String) : LibraryResult()
}

/** Operacje na liście dań i przepisów: ulubione, duplikowanie, usuwanie, edycja opisu. Sumy zawsze liczy [DishService] ([com.bioos.domain.dishes.DishCalc]) — tu ich nie ruszamy. */
class DishLibraryService(private val store: DishLibraryStore) {
    fun cards(): Flow<List<DishCard>> = store.observeAll().map { list -> list.map(DishCards::of) }

    suspend fun toggleFavorite(id: Long): LibraryResult {
        val e = store.get(id) ?: return LibraryResult.Rejected("Nie ma już takiego dania (zostało usunięte).")
        store.update(e.copy(favorite = !e.favorite))
        return LibraryResult.Ok(if (!e.favorite) "Dodano do ulubionych." else "Usunięto z ulubionych.", id)
    }

    /** Kopia dania ze wszystkim (składniki, sumy, kroki), z nową nazwą „… (kopia)”; bez ulubionych i „ostatnio użyte”. */
    suspend fun duplicate(id: Long, existingNames: Collection<String>): LibraryResult {
        val e = store.get(id) ?: return LibraryResult.Rejected("Nie ma już takiego dania (zostało usunięte).")
        val name = DishLibrary.copyName(e.dishName, existingNames)
        val newId = store.insert(e.copy(id = 0L, dishName = name, favorite = false, lastUsedAtMs = null))
        return LibraryResult.Ok("Utworzono kopię: $name.", newId)
    }

    suspend fun markOpened(id: Long, nowMs: Long) { store.get(id)?.let { store.update(it.copy(lastOpenedAtMs = nowMs)) } }

    suspend fun delete(id: Long): LibraryResult {
        if (store.get(id) == null) return LibraryResult.Rejected("Nie ma już takiego dania.")
        store.delete(id)
        return LibraryResult.Ok("Usunięto. Wpisy w dzienniku zostają bez zmian.")
    }

    /** Dane do edycji składników: odwołania do produktów i zważona waga gotowego dania; null, gdy danie nie ma składników z bazy (starsze szacunki AI). */
    suspend fun editData(id: Long): Pair<List<IngredientRef>, Double?>? {
        val e = store.get(id) ?: return null
        val refs = com.bioos.domain.dishes.IngredientsJson.decode(e.ingredientsJson) ?: return null
        return refs to e.cookedWeightGrams?.toDouble()
    }

    /** Edycja opisu (nazwa, porcje, czas, kroki, notatki, tagi) bez zmiany składników — dla dań bez składników z bazy (starsze szacunki AI). */
    suspend fun updateDescription(id: Long, name: String, portions: Int?, meta: RecipeMeta): LibraryResult {
        if (name.trim().length < 2) return LibraryResult.Rejected("Podaj nazwę (min. 2 znaki).")
        if (portions != null && portions <= 0) return LibraryResult.Rejected("Liczba porcji musi być większa od 0.")
        val e = store.get(id) ?: return LibraryResult.Rejected("Nie ma już takiego dania (zostało usunięte).")
        store.update(
            e.copy(
                dishName = name.trim(), portions = portions, steps = RecipeMetaCodec.encodeSteps(meta.steps), prepMinutes = meta.prepMinutes,
                notes = meta.notes.trim(), tags = RecipeMetaCodec.encodeTags(meta.tags)
            )
        )
        return LibraryResult.Ok("Zapisano.", id)
    }
}

// ---------------- wklejony tekst przepisu ----------------

enum class LineStatus(val label: String) {
    MATCHED("z bazy"), AI_ESTIMATE("szacunek AI !"), UNCONFIRMED("do potwierdzenia !"), UNKNOWN("nie znaleziono"), AMBIGUOUS("kilka pasujących"), EXCLUDED("wykluczony w profilu"), NO_AMOUNT("brak ilości")
}

/** Składnik po dopasowaniu do bazy produktów. [grams] = null → użytkownik musi uzupełnić; [candidates] = do wyboru przy niejednoznaczności. */
data class MatchedLine(
    val parsedName: String,
    val grams: Double?,
    val product: ProductData?,
    val status: LineStatus,
    val note: String? = null,
    val candidates: List<ProductData> = emptyList()
) {
    /** Linia gotowa do zapisu: ma produkt z bazy i gramy. */
    val ready: Boolean get() = product != null && grams != null && grams > 0.0 && status != LineStatus.EXCLUDED
    fun ref(): IngredientRef? = if (ready) IngredientRef(product!!.id, product.name, grams!!) else null
}

/** Szkic importu do poprawki przez użytkownika; nic nie jest zapisane. */
data class RecipeDraft(val recipe: ParsedRecipe, val lines: List<MatchedLine>) {
    val problems: List<String> get() = lines.filter { !it.ready }.map { "${it.parsedName}: ${it.status.label}${it.note?.let { n -> " — $n" } ?: ""}" }
}

sealed class RecipeImportResult {
    data class Draft(val draft: RecipeDraft) : RecipeImportResult()
    data class Failed(val message: String) : RecipeImportResult()
}

fun interface IngredientMatcher { suspend fun match(p: ParsedIngredient): MatchedLine }

/** Pamięciowy szkic do jednorazowego dopasowania (bez zapisu do bazy rozmów). */
class MemoryDraftStore : DraftStore {
    private var d = KitchenDraft()
    override suspend fun load() = d
    override suspend fun save(draft: KitchenDraft) { d = draft }
}

/**
 * Dopasowanie składnika do bazy TĄ SAMĄ drabiną co czat Kuchni ([KitchenToolExecutor]: własne → baza startowa → baza PL → internet → szacunek AI z „!”).
 * Wynik niczego nie zapisuje poza tym, co robi sama drabina (produkty z internetu/AI trafiają do bazy jako „do potwierdzenia”, jak w czacie).
 */
class ExecutorIngredientMatcher(private val newExecutor: () -> Pair<KitchenToolExecutor, DraftStore>, private val products: suspend () -> List<ProductData>) : IngredientMatcher {
    override suspend fun match(p: ParsedIngredient): MatchedLine {
        val (executor, drafts) = newExecutor()
        val noAmount = p.grams == null && p.pieces == null
        // brak ilości: produkt rozpoznajemy tak samo (placeholder 100 g służy tylko do dopasowania, ilość zostaje pusta do uzupełnienia)
        val qty = if (noAmount) Quantity(grams = 100.0) else Quantity(grams = p.grams, pieces = p.pieces)
        val r = executor.execute(ToolCall.AddIngredient(p.name, qty))
        val line = drafts.load().ingredients.firstOrNull { it.productId != null }
        val product = line?.productId?.let { id -> products().firstOrNull { it.id == id } }
        val grams = if (noAmount) null else line?.grams
        return when {
            product != null -> {
                val st = when { product.source == ProductSource.AI_ESTIMATE -> LineStatus.AI_ESTIMATE; !product.confirmed -> LineStatus.UNCONFIRMED; else -> LineStatus.MATCHED }
                MatchedLine(p.name, grams, product, if (noAmount) LineStatus.NO_AMOUNT else st, if (noAmount) "brak ilości w tekście — uzupełnij gramy (produkt: ${product.displayName})" else null)
            }
            r is ToolResult.NeedPieceWeight -> MatchedLine(p.name, null, r.product, LineStatus.NO_AMOUNT, "podano sztuki, a nie znam wagi sztuki — wpisz gramy")
            r is ToolResult.Ambiguous -> MatchedLine(p.name, p.grams, null, LineStatus.AMBIGUOUS, null, r.candidates)
            r is ToolResult.AmbiguousOnline -> MatchedLine(p.name, p.grams, null, LineStatus.AMBIGUOUS, "z internetu, do potwierdzenia", r.candidates)
            r is ToolResult.Excluded -> MatchedLine(p.name, p.grams, null, LineStatus.EXCLUDED, "wykluczenie: ${r.exclusion.term}")
            else -> MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN, null)
        }
    }
}

/**
 * Wklejony tekst → AI porządkuje w strukturę ([RecipePrompts]) → składniki dopasowuje kod ([IngredientMatcher]) → szkic do poprawki.
 * AI nie podaje żadnych wartości odżywczych; niczego nie zapisujemy bez potwierdzenia użytkownika (zapis robi [DishService.saveDish] po kliknięciu).
 */
class RecipeImportService(private val llm: KitchenLlm?, private val matcher: IngredientMatcher) {
    suspend fun structure(text: String): RecipeImportResult {
        if (text.trim().length < 20) return RecipeImportResult.Failed("Wklej cały tekst przepisu (składniki i kroki).")
        val model = llm ?: return RecipeImportResult.Failed("Brak skonfigurowanego AI — ustaw dostawcę i model w Ustawieniach.")
        var reason = "nieznany błąd"
        repeat(2) { attempt ->
            val raw = model.complete(RecipePrompts.SYSTEM, RecipePrompts.user(text)).getOrElse {
                return RecipeImportResult.Failed("Połączenie z AI nie powiodło się (${it.message ?: "błąd"}). Spróbuj ponownie.")
            }
            when (val p = RecipeParser.parse(raw)) {
                is RecipeParse.Ok -> return RecipeImportResult.Draft(RecipeDraft(p.recipe, p.recipe.ingredients.map { matcher.match(it) }))
                is RecipeParse.Bad -> reason = p.reason
            }
        }
        return RecipeImportResult.Failed("Nie udało się uporządkować tekstu ($reason). Spróbuj wkleić tylko składniki i kroki.")
    }

    companion object {
        /** Spec do zapisu ze szkicu po poprawkach użytkownika: tylko gotowe składniki; reszta blokuje zapis (komunikat z listy [RecipeDraft.problems]). */
        fun specOf(name: String, portions: Int?, meta: RecipeMeta, lines: List<MatchedLine>): DishSpec =
            DishSpec(name.trim(), lines.mapNotNull { it.ref() }, null, portions, meta.copy(origin = DishOrigin.PASTE))
    }
}
