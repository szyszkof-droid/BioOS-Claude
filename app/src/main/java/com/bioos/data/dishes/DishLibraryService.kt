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
import com.bioos.domain.dishes.RecipeText
import com.bioos.domain.dishes.GenericVariants
import com.bioos.core.log.BioLog
import com.bioos.domain.dishes.RecipeCompleteness
import com.bioos.domain.dishes.SourceCoverage
import com.bioos.domain.dishes.RecipeLang
import com.bioos.domain.dishes.RecipeLanguage
import com.bioos.domain.products.AutoPick
import com.bioos.domain.products.Pick
import com.bioos.domain.dishes.QuantityResolver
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
        origin = e.origin, favorite = e.favorite, lastUsedAtMs = e.lastUsedAtMs, hasIngredients = e.ingredientsJson != null, estimateConfirmed = e.estimateConfirmed, lastOpenedAtMs = e.lastOpenedAtMs,
        weightApproximate = e.ingredientsJson != null && e.cookedWeightGrams == null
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
    MATCHED("z bazy"), AI_ESTIMATE("szacunek AI !"), UNCONFIRMED("do potwierdzenia !"), UNKNOWN("nie znaleziono"), AMBIGUOUS("kilka pasujących"), EXCLUDED("wykluczony w profilu"), NO_AMOUNT("brak ilości"), APPROX("przybliżone !")
}

/** Składnik po dopasowaniu do bazy produktów. [grams] = null → użytkownik musi uzupełnić; [candidates] = do wyboru przy niejednoznaczności. */
data class MatchedLine(
    val parsedName: String,
    val grams: Double?,
    val product: ProductData?,
    val status: LineStatus,
    val note: String? = null,
    val candidates: List<ProductData> = emptyList(),
    /** „opcjonalnie” w przepisie: domyślnie poza sumami (przełącznik w formularzu). */
    val optional: Boolean = false,
    /** Alternatywy z nazwy („olej lub roztopione masło”): osobne dopasowane produkty (z tą samą gramaturą), do zamiany jednym stuknięciem; domyślna jest pierwsza. */
    val alternatives: List<MatchedLine> = emptyList(),
    /** Fragment tekstu źródłowego, z którego pochodzi składnik (widoczny przy składniku w podglądzie). */
    val source: String? = null,
    /** Rola dodatkowej pozycji z tej samej linii („do podsypania”). */
    val role: String? = null,
    /** Miara z przepisu („2 łyżki słonecznika”) — pokazywana z gramaturą w nawiasie. */
    val measure: String? = null,
    /** Inne warianty tego samego produktu (np. ten sam twaróg innych marek), gdy wybrano środkowy: do zamiany jednym stuknięciem (mogą nie być jeszcze zapisane w bazie, id = 0). */
    val variants: List<ProductData> = emptyList(),
    /** Fraza składnika dopasowywana do bazy (klucz pamięci wyborów) i ilość odczytana z linii (do przeliczenia gramów po wyborze produktu). */
    val phrase: String? = null,
    val qty: com.bioos.domain.dishes.LineQuantity? = null,
    /** true = produkt przypisano z pamięci wyborów użytkownika (widoczne oznaczenie, zmiana jednym stuknięciem). */
    val remembered: Boolean = false,
    /** true = pozycja z alternatywą „A lub B”: ilość jest WSPÓLNA dla opcji (przepis nie podaje osobnych), użytkownik musi ją potwierdzić przed zapisem. */
    val altGroup: Boolean = false
) {
    /** Linia gotowa do zapisu: ma produkt z bazy i gramy. */
    val ready: Boolean get() = product != null && grams != null && grams > 0.0 && status != LineStatus.EXCLUDED
    fun ref(): IngredientRef? = if (ready) IngredientRef(product!!.id, product.displayName, grams!!) else null
}

/** Szkic importu do poprawki przez użytkownika; nic nie jest zapisane. */
data class RecipeDraft(
    val recipe: ParsedRecipe, val lines: List<MatchedLine>, val via: String = "",
    /** Składniki zwrócone przez model, których nie ma w tekście źródłowym — odrzucone, pokazane użytkownikowi („odrzucono: nie ma w tekście: X”). */
    val rejected: List<SourceCoverage.Rejected> = emptyList()
) {
    val problems: List<String> get() = lines.filter { !it.ready && !it.optional }.map { "${it.parsedName}: ${it.status.label}${it.note?.let { n -> " — $n" } ?: ""}" }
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
class ExecutorIngredientMatcher(
    private val newExecutor: () -> Pair<KitchenToolExecutor, DraftStore>,
    private val products: suspend () -> List<ProductData>,
    /** Zapis produktu z bazy społeczności/internetu jako „do potwierdzenia” (null = bez automatycznego wyboru wariantu generycznego). */
    private val adopt: (suspend (ProductData) -> ProductData?)? = null,
    /** Inne warianty tej samej nazwy z bazy społeczności (do listy „Inny wariant”, gdy automatycznie wybrano środkowy). */
    private val siblings: (suspend (String) -> List<ProductData>)? = null
) : IngredientMatcher {
    override suspend fun match(p: ParsedIngredient): MatchedLine {
        val primary = withMeta(matchOne(p), p)
        if (p.alternatives.isEmpty()) return primary
        // każda alternatywa osobno (ta sama ilość z tekstu), nigdy w jeden produkt; alternatywa BEZ produktu NIE znika — zostaje jako „nie znaleziono” z możliwością wyboru produktu
        val alts = p.alternatives.map { alt -> withMeta(matchOne(p.copy(name = alt, alternatives = emptyList(), originalName = null)), p) }
        return primary.copy(alternatives = alts)
    }

    private fun withMeta(m: MatchedLine, p: ParsedIngredient): MatchedLine =
        m.copy(source = p.sourceFragment, role = p.role, measure = p.text?.trim()?.takeIf { it.isNotEmpty() }?.let { if (it.length > RecipeImportService.MAX_MEASURE) it.take(RecipeImportService.MAX_MEASURE).trimEnd() + "…" else it }, parsedName = if (p.role != null) "${m.parsedName} (${p.role})" else m.parsedName)

    private suspend fun matchOne(p: ParsedIngredient): MatchedLine {
        val (executor, drafts) = newExecutor()
        val q = p.qty
        val hasMeasure = p.grams == null && p.pieces == null && q.needsProduct
        val noAmount = p.grams == null && p.pieces == null && !hasMeasure
        // brak ilości albo miara domowa/ml: produkt rozpoznajemy tak samo (placeholder 100 g służy tylko do dopasowania; gramy liczy kod z danych produktu)
        val qty = if (noAmount || hasMeasure) Quantity(grams = 100.0) else Quantity(grams = p.grams, pieces = p.pieces)
        // angielska nazwa z oryginału: najpierw wprost do nazw USDA (jednoznaczne trafienie), dopiero potem polska nazwa tą samą drabiną co zawsze
        val direct = p.originalName?.let { en -> (AutoPick.best(en, products().filter { it.source == ProductSource.USDA }) as? Pick.One)?.product }
        val r = executor.execute(ToolCall.AddIngredient(direct?.name ?: p.name, qty, direct?.id))
        val line = drafts.load().ingredients.firstOrNull { it.productId != null }
        var product = line?.productId?.let { id -> products().firstOrNull { it.id == id } }
        // ten sam produkt generyczny u wielu marek: wariant ze środkową kalorycznością, reszta do zamiany (nie pytamy o markę)
        var variants = emptyList<ProductData>(); var pickNote: String? = null
        if (product == null && adopt != null) {
            val cands = when (r) { is ToolResult.Ambiguous -> r.candidates; is ToolResult.AmbiguousOnline -> r.candidates; else -> emptyList() }
            if (GenericVariants.sameProduct(cands)) {
                val mid = GenericVariants.middle(cands)
                adopt.invoke(mid)?.let { product = it; variants = cands.filter { c -> c !== mid }; pickNote = GenericVariants.note(cands) }
            }
        }
        // automatycznie wybrany wariant z bazy społeczności: pokaż pozostałe warianty tej nazwy do zamiany jednym stuknięciem
        product?.let { chosen ->
            if (variants.isEmpty() && siblings != null && chosen.source == ProductSource.OFF && !chosen.confirmed) {
                val sibs = siblings.invoke(p.name).filter { it.source == ProductSource.OFF }
                if (sibs.size >= 2 && GenericVariants.sameProduct(sibs)) {
                    val others = sibs.filter { s -> !(s.barcode != null && s.barcode == chosen.barcode) }
                    if (others.size < sibs.size) { variants = others; pickNote = GenericVariants.note(sibs) }
                }
            }
        }
        val resolved = if (hasMeasure && product != null) QuantityResolver.grams(q, product!!, p.text ?: p.sourceFragment ?: p.name) else null
        val grams = when { noAmount -> null; hasMeasure -> resolved?.grams; else -> line?.grams ?: p.grams }
        val opt = p.optional
        val prod = product
        return when {
            prod != null -> {
                val st = when { prod.source == ProductSource.AI_ESTIMATE -> LineStatus.AI_ESTIMATE; !prod.confirmed -> LineStatus.UNCONFIRMED; else -> LineStatus.MATCHED }
                when {
                    noAmount -> MatchedLine(p.name, null, prod, LineStatus.NO_AMOUNT, "brak ilości w tekście — uzupełnij gramy (produkt: ${prod.displayName})", optional = opt, variants = variants)
                    resolved != null && resolved.warn -> MatchedLine(p.name, grams, prod, if (st == LineStatus.MATCHED) LineStatus.APPROX else st, listOfNotNull(pickNote, resolved.note).joinToString("; "), optional = opt, variants = variants)
                    resolved != null -> MatchedLine(p.name, grams, prod, st, listOfNotNull(pickNote, resolved.note).joinToString("; ").ifEmpty { null }, optional = opt, variants = variants)
                    else -> MatchedLine(p.name, grams, prod, st, pickNote, optional = opt, variants = variants)
                }
            }
            r is ToolResult.NeedPieceWeight -> MatchedLine(p.name, null, r.product, LineStatus.NO_AMOUNT, "podano sztuki, a nie znam wagi sztuki — wpisz gramy", optional = opt)
            r is ToolResult.Ambiguous -> MatchedLine(p.name, p.grams, null, LineStatus.AMBIGUOUS, null, r.candidates, opt)
            r is ToolResult.AmbiguousOnline -> MatchedLine(p.name, p.grams, null, LineStatus.AMBIGUOUS, "z internetu, do potwierdzenia", r.candidates, opt)
            r is ToolResult.Excluded -> MatchedLine(p.name, p.grams, null, LineStatus.EXCLUDED, "wykluczenie: ${r.exclusion.term}", optional = opt)
            else -> MatchedLine(p.name, p.grams, null, LineStatus.UNKNOWN, null, optional = opt)
        }
    }
}

/**
 * Wklejony tekst → AI porządkuje w strukturę ([RecipePrompts]) → składniki dopasowuje kod ([IngredientMatcher]) → szkic do poprawki.
 * AI nie podaje żadnych wartości odżywczych; niczego nie zapisujemy bez potwierdzenia użytkownika (zapis robi [DishService.saveDish] po kliknięciu).
 */
class RecipeImportService(private val llm: KitchenLlm?, private val matcher: IngredientMatcher) {
    /** Składniki ze strukturalnego źródła (np. JSON-LD) przez to samo dopasowanie do bazy co wklejony tekst; nic nie jest zapisywane. */
    suspend fun alternativeProducts(options: List<String>): List<ProductData> {
        val strict = matcher as? StrictIngredientMatcher ?: return emptyList()
        if (options.size < 2) return emptyList()
        return strict.match(ParsedIngredient(options.first(), null, null, alternatives = options.drop(1))).candidates
    }

    suspend fun draftFrom(recipe: ParsedRecipe, via: String): RecipeDraft = RecipeDraft(recipe, recipe.ingredients.map { matcher.match(it) }, via)

    suspend fun structureLocally(text: String): RecipeImportResult {
        val recipe = com.bioos.domain.dishes.LocalRecipe.parse(text) ?: return RecipeImportResult.Failed(
            "Wklej polski przepis z nagłówkami „Składniki” i „Przygotowanie”. Każdy składnik wpisz w osobnej linii."
        )
        return RecipeImportResult.Draft(RecipeDraft(recipe, recipe.ingredients.map { matcher.match(it) }, "Import lokalny"))
    }

    suspend fun structure(text: String, sourceUrl: String? = null, via: String = ""): RecipeImportResult {
        if (text.trim().length < 20) return RecipeImportResult.Failed("Wklej cały tekst przepisu (składniki i kroki).")
        val model = llm ?: return RecipeImportResult.Failed("Brak skonfigurowanego AI — ustaw dostawcę i model w Ustawieniach.")
        // przypisy i linki markdown wycięte (model dostaje czysty tekst); pierwszy URL = źródło; „na ok. 8-10 sztuk” → porcje = dolna wartość (liczy kod)
        val cleaned = RecipeText.clean(text)
        val truncated = cleaned.text.trim().length > RecipePrompts.MAX_TEXT
        if (truncated) BioLog.i("Import przepisu: tekst ${cleaned.text.trim().length} znakow > limit ${RecipePrompts.MAX_TEXT} — obcieto")
        val lang = RecipeLanguage.detect(cleaned.text)
        val foreign = lang != RecipeLang.PL
        val system = if (foreign) RecipePrompts.SYSTEM_FOREIGN else RecipePrompts.SYSTEM
        var reason = "nieznany błąd"
        var large = false
        var best: Pair<ParsedRecipe, SourceCoverage.Result>? = null
        var bestReport: RecipeCompleteness.Report? = null
        // do 3 prób: zwykła, potem (po ucięciu / niepełnej odpowiedzi) z większym limitem i wyłączonym „myśleniem”; niepełnej odpowiedzi nie przyjmujemy po cichu
        for (attempt in 1..MAX_ATTEMPTS) {
            val res = model.completeFor(com.bioos.data.kitchen.LlmTask.RECIPE, system, RecipePrompts.user(cleaned.text), RecipePrompts.SCHEMA, large)
            val failure = res.exceptionOrNull()
            if (failure is com.bioos.core.ai.AiTruncatedException) {
                reason = "odpowiedź modelu została ucięta (${failure.reason})"; large = true
                BioLog.i("Import przepisu: proba $attempt ucieta (${failure.reason}, ${failure.partial.length} znakow) - ponawiam z wiekszym limitem")
                continue
            }
            val raw = res.getOrElse {
                return RecipeImportResult.Failed("Połączenie z AI nie powiodło się (${it.message ?: "błąd"}). Spróbuj ponownie.")
            }
            when (val p = RecipeParser.parse(raw, foreign, cleaned.text)) {
                is RecipeParse.Ok -> {
                    // pokrycie w tekście (kod, niezależnie od modelu): składnik bez fragmentu w źródle jest odrzucany i pokazany użytkownikowi
                    val cov = SourceCoverage.check(cleaned.text, p.recipe.ingredients, checkNames = !foreign)
                    val report = RecipeCompleteness.check(cleaned.text, cov.kept.count { !it.additionalPortion }, p.recipe.steps.size)
                    BioLog.i(
                        "Import przepisu: proba $attempt: model zwrocil ${p.recipe.ingredients.size} skladnikow, zaakceptowano ${cov.kept.size}, odrzucono ${cov.rejected.size} " +
                            "[${cov.rejected.joinToString("; ") { it.reason }}]; krokow ${p.recipe.steps.size}; w tekscie widac ok. ${report.ingredientsExpected} skladnikow i ${report.stepsExpected} krokow; niepelna=${report.incomplete}"
                    )
                    if (cov.kept.isEmpty()) { reason = "żaden składnik zwrócony przez model nie występuje w tekście"; large = true; continue }
                    // porcje: z tekstu (kod); liczba od modelu liczy się tylko gdy > 1 — pojedyncza „1” bywa cichym domyślnym. Brak = ostrzeżenie i puste pole, nie „1”
                    val textPortions = RecipeText.portionsFrom(cleaned.text)
                    val portions = textPortions ?: p.recipe.portions?.takeIf { it > 1 }
                    val portionWarning = if (portions == null) listOf("Liczby porcji nie ma w tekście przepisu — podaj ją w polu „Porcje” (bez niej nie liczę wartości na porcję).") else emptyList()
                    val recipe = p.recipe.copy(
                        ingredients = cov.kept, portions = portions, source = sourceUrl ?: cleaned.sourceUrl,
                        language = lang, originalText = if (foreign) cleaned.text else null, warnings = p.recipe.warnings + portionWarning
                    )
                    // Kompletna odpowiedź kończy próby. Wcześniejsza, dłuższa lista kroków
                    // nie może przesłonić odzyskanych w kolejnej próbie składników.
                    val score = report.ingredientsGot + recipe.steps.size
                    if (!report.incomplete || bestReport == null || score > bestReport.ingredientsGot + bestReport.stepsGot) {
                        best = recipe to cov
                        bestReport = report
                    }
                    if (!report.incomplete) break
                    reason = "odpowiedź niepełna"; large = true
                }
                is RecipeParse.Bad -> { reason = p.reason; large = true }
            }
        }
        val chosen = best ?: return RecipeImportResult.Failed("Nie udało się uporządkować tekstu ($reason). Spróbuj ponownie, wybierz inny „Model do przepisów” albo wklej tylko składniki i kroki.")
        val (recipe, cov) = chosen
        val truncWarning = if (truncated) listOf("Tekst miał ${cleaned.text.trim().length} znaków — do AI poszło tylko pierwsze ${RecipePrompts.MAX_TEXT}; składniki lub kroki z końca mogły nie wejść. Skróć tekst (np. bez komentarzy) i spróbuj ponownie.") else emptyList()
        val warnings = (bestReport?.warnings().orEmpty() + recipe.warnings + truncWarning).distinct()
        val finalRecipe = recipe.copy(warnings = warnings)
        return RecipeImportResult.Draft(RecipeDraft(finalRecipe, finalRecipe.ingredients.map { matcher.match(it) }, via, cov.rejected))
    }

    companion object {
        const val MAX_ATTEMPTS = 3
        const val MAX_MEASURE = 100

        /** Spec do zapisu ze szkicu po poprawkach użytkownika: tylko gotowe składniki; reszta blokuje zapis (komunikat z listy [RecipeDraft.problems]). */
        fun specOf(name: String, portions: Int?, meta: RecipeMeta, lines: List<MatchedLine>): DishSpec =
            DishSpec(name.trim(), lines.filter { !it.optional }.mapNotNull { it.ref() }, null, portions, meta.copy(origin = DishOrigin.PASTE))
    }
}
