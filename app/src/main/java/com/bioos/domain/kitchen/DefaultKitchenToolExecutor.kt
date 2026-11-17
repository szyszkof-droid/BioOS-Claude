package com.bioos.domain.kitchen

import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishSimulator
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.MealType
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductValidation
import java.util.Locale
import kotlin.math.abs

/**
 * Wykonawca narzędzi „Kuchni Live” dla jednej rozmowy. Wszystkie liczby (gramy ze sztuk, sumy, różnice, wartości porcji) liczy kod z bazy
 * produktów; wykluczenia z Profilu są sprawdzane przy każdej zmianie szkicu i jeszcze raz przy zapisie.
 */
class DefaultKitchenToolExecutor(
    private val catalog: ProductCatalog,
    private val drafts: DraftStore,
    private val writer: DishWriter,
    private val diary: DiaryReader,
    private val exclusions: () -> List<FoodExclusion>
) : KitchenToolExecutor {

    private var pending: PendingAction? = null
    private var lastCommitted: SavedMealInfo? = null

    override fun pending(): PendingAction? = pending
    override fun cancelPending() { pending = null }

    companion object {
        const val MAX_GRAMS = 10_000.0
        const val MAX_PORTIONS = 50
        private val PL: Locale = Locale.forLanguageTag("pl-PL")
        private const val LINE_MATCH = 0.6

        fun fmt(v: Double): String = if (abs(v - Math.round(v)) < 0.05) Math.round(v).toString() else String.format(PL, "%.1f", v)
        fun signed(v: Double): String = (if (v >= 0) "+" else "−") + fmt(abs(v))
    }

    override suspend fun execute(call: ToolCall): ToolResult {
        // każda zmiana szkicu odwołuje wcześniejszą prośbę o potwierdzenie; same prośby ustawiają ją na nowo
        if (call !is ToolCall.SaveDish && call !is ToolCall.SaveMeal && call !is ToolCall.SearchProduct && call !is ToolCall.ShowDaySums) pending = null
        return when (call) {
            is ToolCall.SearchProduct -> search(call)
            is ToolCall.AddIngredient -> add(call)
            is ToolCall.RemoveIngredient -> remove(call)
            is ToolCall.ChangeAmount -> change(call)
            is ToolCall.ReplaceIngredient -> replace(call)
            is ToolCall.SetPieceWeight -> setPieceWeight(call)
            is ToolCall.SetDraft -> setDraft(call)
            is ToolCall.SaveDish -> requestSaveDish(call)
            is ToolCall.SaveMeal -> requestSaveMeal(call)
            ToolCall.ShowDaySums -> daySums()
            is ToolCall.AssignProduct -> assign(call)
        }
    }

    // ---------- pomocnicze ----------

    private suspend fun products(): List<ProductData> = catalog.all()

    /** Produkt wskazany przez UI (id) albo szukany po nazwie; w obu przypadkach z filtrem wykluczeń. */
    private fun resolveWith(query: String, id: Long?, all: List<ProductData>): Resolution {
        if (id == null) return ProductResolver.resolve(query, all, exclusions())
        val p = all.firstOrNull { it.id == id } ?: return Resolution.Unknown
        ExclusionFilter.matchProduct(p, exclusions())?.let { return Resolution.Excluded(p.displayName, it) }
        return Resolution.Resolved(p)
    }

    private fun disp(p: ProductData) = p.displayName

    /** Grams z ilości: gramy wprost albo sztuki × waga sztuki z produktu. Zwraca gramy albo gotowy wynik (brak wagi sztuki / błąd). */
    private fun gramsOf(q: Quantity, product: ProductData?, label: String): Pair<Double?, ToolResult?> {
        val g: Double? = when {
            q.grams != null -> q.grams
            q.pieces != null -> {
                if (!q.pieces.isFinite() || q.pieces <= 0.0) return null to ToolResult.Rejected("Liczba sztuk dla „$label” musi być większa od 0.")
                val pw = product?.pieceWeightG
                    ?: return null to (if (product != null) ToolResult.NeedPieceWeight(
                        "Nie znam wagi jednej sztuki produktu „${product.name}”. Ile gramów waży jedna sztuka? Zapiszę to przy produkcie i nie zapytam drugi raz.", product
                    ) else ToolResult.Rejected("Dla nieznanego produktu „$label” podaj ilość w gramach."))
                q.pieces * pw
            }
            else -> return null to ToolResult.Rejected("Podaj ilość dla „$label” (gramy albo sztuki).")
        }
        if (g == null || !g.isFinite() || g <= 0.0) return null to ToolResult.Rejected("Ilość dla „$label” musi być większa od 0 g.")
        if (g > MAX_GRAMS) return null to ToolResult.Rejected("Ilość dla „$label” (${fmt(g)} g) wygląda na pomyłkę — podaj ją jeszcze raz.")
        return g to null
    }

    private sealed class LineMatch {
        data class One(val index: Int) : LineMatch()
        data class Many(val names: List<String>) : LineMatch()
        object None : LineMatch()
    }

    private fun findLine(target: String, lines: List<DraftLine>): LineMatch {
        val t = target.trim()
        if (t.isNotEmpty() && t.all { it.isDigit() }) {
            val n = t.toInt()
            return if (n in 1..lines.size) LineMatch.One(n - 1) else LineMatch.None
        }
        val q = PolishText.tokens(t)
        if (q.isEmpty()) return LineMatch.None
        val scored = lines.mapIndexedNotNull { i, l ->
            val lt = (PolishText.tokens(l.name) + l.product?.brand?.let { PolishText.tokens(it) }.orEmpty()).distinct()
            val per = q.map { qt -> lt.maxOfOrNull { ProductSearch.tokenScore(qt, it) } ?: 0.0 }
            if (per.all { it >= LINE_MATCH }) i to per.average() else null
        }.sortedByDescending { it.second }
        return when {
            scored.isEmpty() -> LineMatch.None
            scored.size == 1 || scored[0].second - scored[1].second >= ProductResolver.CLEAR_WIN_MARGIN -> LineMatch.One(scored[0].first)
            else -> LineMatch.Many(scored.map { lines[it.first].name })
        }
    }

    private fun lineProblem(m: LineMatch, target: String): ToolResult.Rejected? = when (m) {
        is LineMatch.None -> ToolResult.Rejected("Nie ma w szkicu składnika „$target”.")
        is LineMatch.Many -> ToolResult.Rejected("„$target” pasuje do kilku składników: ${m.names.joinToString()}. Który z nich?")
        is LineMatch.One -> null
    }

    private suspend fun evalNow(draft: KitchenDraft, all: List<ProductData>) = DraftEvaluator.evaluate(draft, all.associateBy { it.id }, exclusions())

    // ---------- narzędzia ----------

    private suspend fun search(call: ToolCall.SearchProduct): ToolResult =
        when (val r = ProductResolver.resolve(call.query, products(), exclusions())) {
            is Resolution.Resolved -> ToolResult.Found("Znaleziono w bazie: ${disp(r.product)}.", r.product)
            is Resolution.Ambiguous -> ToolResult.Ambiguous("Pasuje kilka produktów: ${r.candidates.joinToString { disp(it) }}. Który masz na myśli?", r.candidates)
            is Resolution.Excluded -> ToolResult.Excluded(ExclusionFilter.message(r.name, r.exclusion), r.exclusion)
            Resolution.Unknown -> ToolResult.UnknownProduct(unknownText(call.query), call.query, addedAsUnknown = false)
        }

    private fun unknownText(name: String) =
        "Nie mam produktu „$name” w bazie. Zeskanuj kod kreskowy albo dodaj go z etykiety (ekran Produkty) — nie zgaduję wartości."

    private suspend fun add(call: ToolCall.AddIngredient): ToolResult {
        webNote = ""
        val all = products()
        val draft = drafts.load()
        when (val r = resolveWith(call.product, call.productId, all)) {
            is Resolution.Excluded -> return ToolResult.Excluded(ExclusionFilter.message(r.name, r.exclusion), r.exclusion)
            is Resolution.Ambiguous -> return ToolResult.Ambiguous("„${call.product}”: pasuje kilka produktów — ${r.candidates.joinToString { disp(it) }}. Który dodać? Nic jeszcze nie zostało dodane.", r.candidates)
            Resolution.Unknown -> {
                // drabina: własne → baza startowa → zapisane z internetu (to już sprawdził resolver) → internet po nazwie (jeśli włączony) → ręcznie
                when (val on = catalog.searchOnline(call.product)) {
                    is OnlineLookup.Hits -> {
                        val usable = on.products.filter { ExclusionFilter.matchProduct(it, exclusions()) == null && ExclusionFilter.matchName(it.name, exclusions()) == null }
                        if (usable.size == 1) {
                            val adopted = catalog.adopt(usable.first())
                            if (adopted != null) return addResolved(adopted, call, draft, fromWeb = true)
                        } else if (usable.size > 1) {
                            return ToolResult.AmbiguousOnline(
                                "„${call.product}”: nie mam tego u Ciebie, a w internecie pasuje kilka produktów. Wybierz właściwy — zapiszę go jako DO POTWIERDZENIA. Nic jeszcze nie zostało dodane.",
                                usable.take(ProductResolver.MAX_CANDIDATES), on.attribution
                            )
                        }
                    }
                    is OnlineLookup.RateLimited -> webNote = " (limit zapytań do internetu — spróbuj za ${on.retryAfterSec} s)"
                    is OnlineLookup.Failed -> webNote = " (${on.message})"
                    else -> Unit
                }
                // nieznany produkt: tylko gramy; trafia do szkicu jako NIEZNANY (bez wartości), żeby nie zgubić ilości
                val q = call.quantity
                val (g, problem) = gramsOf(q.copy(pieces = null), null, call.product)
                if (q.grams == null) return ToolResult.UnknownProduct(unknownText(call.product) + " Podaj też gramaturę, a dodam go do szkicu jako nieznany.", call.product, addedAsUnknown = false)
                if (problem != null) return problem
                drafts.save(draft.copy(ingredients = draft.ingredients + IngredientRef(null, call.product.trim(), g!!)))
                return ToolResult.UnknownProduct(
                    "„${call.product.trim()}” ${fmt(g)} g — brak w bazie, dodany do szkicu jako NIEZNANY (bez wartości odżywczych).${webNote}",
                    call.product, addedAsUnknown = true
                )
            }
            is Resolution.Resolved -> return addResolved(r.product, call, draft, fromWeb = false)
        }
    }

    private var webNote = ""

    /** Dodanie ZNANEGO produktu do szkicu (z bazy użytkownika albo świeżo zapisanego z internetu jako „do potwierdzenia”). */
    private suspend fun addResolved(p: ProductData, call: ToolCall.AddIngredient, draft: KitchenDraft, fromWeb: Boolean): ToolResult {
        // nieznany składnik czekający w szkicu pod tą samą nazwą zostaje uzupełniony produktem (bez duplikatu)
        val waiting = draft.ingredients.indexOfFirst { it.productId == null && matchesName(it.name, call.product) }
        val q = call.quantity
        val (g, problem) = if (waiting >= 0 && !q.isGiven) draft.ingredients[waiting].grams to null else gramsOf(q, p, p.name)
        if (problem != null) return problem
        val grams = g!!
        val list = draft.ingredients.toMutableList()
        val existing = list.indexOfFirst { it.productId == p.id }
        val msg: String
        if (waiting >= 0) {
            list[waiting] = IngredientRef(p.id, p.name, grams)
            msg = "Produkt „${disp(p)}” przypisany do składnika ${fmt(grams)} g, który czekał w szkicu."
        } else if (existing >= 0) {
            list[existing] = list[existing].copy(grams = list[existing].grams + grams)
            msg = "Dodano jeszcze ${fmt(grams)} g: ${disp(p)} (razem ${fmt(list[existing].grams)} g)."
        } else {
            list += IngredientRef(p.id, p.name, grams)
            msg = "Dodano do szkicu: ${disp(p)} ${fmt(grams)} g."
        }
        drafts.save(draft.copy(ingredients = list))
        val web = if (fromWeb) " Znaleziono w internecie (Open Food Facts) — DO POTWIERDZENIA z opakowaniem." else ""
        return ToolResult.Ok(msg + web + extraWarn(p), draftChanged = true)
    }

    /** Przycisk w UI: przypisuje wybrany produkt do nieznanego składnika (gramatura zostaje). Wykluczenia są sprawdzane jak przy każdej zmianie. */
    private suspend fun assign(call: ToolCall.AssignProduct): ToolResult {
        val all = products(); val draft = drafts.load()
        val idx = call.lineIndex - 1
        val ref = draft.ingredients.getOrNull(idx) ?: return ToolResult.Rejected("Nie ma w szkicu składnika numer ${call.lineIndex}.")
        if (ref.productId != null) return ToolResult.Rejected("Składnik „${ref.name}” ma już produkt — nie nadpisuję.")
        if (call.name.isNotEmpty() && !ref.name.equals(call.name, ignoreCase = true)) return ToolResult.Rejected("Szkic zmienił się w międzyczasie (składnik ${call.lineIndex} to już nie „${call.name}”) — spróbuj jeszcze raz.")
        val p = all.firstOrNull { it.id == call.productId } ?: return ToolResult.Rejected("Nie ma już takiego produktu w bazie.")
        ExclusionFilter.matchProduct(p, exclusions())?.let { return ToolResult.Excluded(ExclusionFilter.message(p.displayName, it), it) }
        drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(p.id, p.name, r.grams) else r }))
        return ToolResult.Ok("Przypisano „${disp(p)}” do składnika „${ref.name}” (${fmt(ref.grams)} g)." + extraWarn(p), draftChanged = true)
    }

    private fun extraWarn(p: ProductData) = if (!p.confirmed) " (dane tego produktu nie są jeszcze potwierdzone)" else ""

    private fun matchesName(a: String, b: String): Boolean {
        val qa = PolishText.tokens(a); val qb = PolishText.tokens(b)
        return qa.isNotEmpty() && qb.isNotEmpty() && qb.all { t -> qa.any { ProductSearch.tokenScore(t, it) >= 0.8 } }
    }

    private suspend fun remove(call: ToolCall.RemoveIngredient): ToolResult {
        val all = products(); val draft = drafts.load()
        val ev = evalNow(draft, all)
        val m = findLine(call.target, ev.lines)
        lineProblem(m, call.target)?.let { return it }
        val idx = (m as LineMatch.One).index
        val removed = draft.ingredients[idx]
        drafts.save(draft.copy(ingredients = draft.ingredients.filterIndexed { i, _ -> i != idx }))
        return ToolResult.Ok("Usunięto ze szkicu: ${ev.lines[idx].name} ${fmt(removed.grams)} g.", draftChanged = true)
    }

    private suspend fun change(call: ToolCall.ChangeAmount): ToolResult {
        val all = products(); val draft = drafts.load()
        val ev = evalNow(draft, all)
        val m = findLine(call.target, ev.lines)
        lineProblem(m, call.target)?.let { return it }
        val idx = (m as LineMatch.One).index
        val line = ev.lines[idx]
        val (g, problem) = gramsOf(call.quantity, line.product, line.name)
        if (problem != null) return problem
        val old = draft.ingredients[idx].grams
        drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) r.copy(grams = g!!) else r }))
        return ToolResult.Ok("Zmieniono ilość: ${line.name} z ${fmt(old)} g na ${fmt(g!!)} g.", draftChanged = true)
    }

    private suspend fun replace(call: ToolCall.ReplaceIngredient): ToolResult {
        val all = products(); val draft = drafts.load()
        val ev = evalNow(draft, all)
        val m = findLine(call.target, ev.lines)
        lineProblem(m, call.target)?.let { return it }
        val idx = (m as LineMatch.One).index
        val line = ev.lines[idx]
        if (!line.known) return ToolResult.Rejected("Składnik „${line.name}” jest nieznany (bez wartości odżywczych) — nie policzę różnicy. Najpierw dodaj go do bazy produktów.")

        val newP = when (val r = resolveWith(call.newProduct, call.newProductId, all)) {
            is Resolution.Resolved -> r.product
            is Resolution.Excluded -> return ToolResult.Excluded(ExclusionFilter.message(r.name, r.exclusion), r.exclusion)
            is Resolution.Ambiguous -> return ToolResult.Ambiguous("„${call.newProduct}”: pasuje kilka produktów — ${r.candidates.joinToString { disp(it) }}. Który?", r.candidates)
            Resolution.Unknown -> return ToolResult.UnknownProduct(unknownText(call.newProduct), call.newProduct, addedAsUnknown = false)
        }
        val (g, problem) = if (call.quantity.isGiven) gramsOf(call.quantity, newP, newP.name) else line.grams to null
        if (problem != null) return problem
        val calc = ev.calculation ?: return ToolResult.Rejected("Szkic nie ma jeszcze składników z wartościami — nie ma czego porównać.")
        val knownIdx = ev.lines.take(idx).count { it.known }
        val sim = DishSimulator.replace(calc, knownIdx, Ingredient(newP.id, newP.name, g!!, newP.nutrients, newP.confirmed))
        val diff = sim.diff ?: return ToolResult.Rejected((sim.modified as? DishCalculation.Invalid)?.messages?.joinToString(" ") ?: "Nie da się policzyć tej zamiany.")
        val after = (sim.modified as DishCalculation.Ok).totals.macros
        val partialNote = if (ev.partial) " (bez nieznanych składników: ${ev.unknownNames.joinToString()})" else ""
        val text = "Zamiana: ${line.name} ${fmt(line.grams)} g → ${disp(newP)} ${fmt(g)} g: ${signed(diff.total.kcal)} kcal, białko ${signed(diff.total.proteinG)} g, " +
            "tłuszcz ${signed(diff.total.fatG)} g, węglowodany ${signed(diff.total.carbsG)} g. Razem po zamianie: ${fmt(after.kcal)} kcal$partialNote."
        if (!call.apply) return ToolResult.Simulated("$text To tylko symulacja — szkic bez zmian.", sim, applied = false)
        drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(newP.id, newP.name, g) else r }))
        pending = null
        return ToolResult.Simulated("$text Zamiana zastosowana w szkicu.", sim, applied = true)
    }

    private suspend fun setPieceWeight(call: ToolCall.SetPieceWeight): ToolResult {
        ProductValidation.pieceWeightError(call.grams)?.let { return ToolResult.Rejected(it) }
        if (!call.grams.isFinite() || call.grams <= 0.0) return ToolResult.Rejected("Waga sztuki musi być większa od 0 g.")
        return when (val r = resolveWith(call.product, call.productId, products())) {
            is Resolution.Resolved -> catalog.setPieceWeight(r.product.id, call.grams).fold(
                onSuccess = { ToolResult.Ok("Zapisano przy produkcie ${disp(it)}: 1 sztuka = ${fmt(call.grams)} g.") },
                onFailure = { ToolResult.Rejected(it.message ?: "Nie udało się zapisać wagi sztuki.") }
            )
            is Resolution.Ambiguous -> ToolResult.Ambiguous("Któremu produktowi zapisać wagę sztuki: ${r.candidates.joinToString { disp(it) }}?", r.candidates)
            is Resolution.Excluded -> ToolResult.Excluded(ExclusionFilter.message(r.name, r.exclusion), r.exclusion)
            Resolution.Unknown -> ToolResult.UnknownProduct(unknownText(call.product), call.product, addedAsUnknown = false)
        }
    }

    private suspend fun setDraft(call: ToolCall.SetDraft): ToolResult {
        val draft = drafts.load()
        call.cookedWeightG?.let { if (!it.isFinite() || it <= 0.0 || it > MAX_GRAMS) return ToolResult.Rejected("Waga gotowego dania musi być większa od 0 g.") }
        call.portions?.let { if (it < 1 || it > MAX_PORTIONS) return ToolResult.Rejected("Liczba porcji: od 1 do $MAX_PORTIONS.") }
        drafts.save(draft.copy(name = call.name?.trim()?.ifEmpty { null } ?: draft.name, cookedWeightG = call.cookedWeightG ?: draft.cookedWeightG, portions = call.portions ?: draft.portions))
        return ToolResult.Ok("Szkic zaktualizowany.", draftChanged = true)
    }

    // ---------- zapis: tylko prośba o potwierdzenie ----------

    private fun savingProblem(ev: DraftEvaluation): String? = when {
        ev.lines.isEmpty() -> "Szkic jest pusty — nie ma czego zapisać."
        ev.excluded.isNotEmpty() -> "W szkicu jest produkt z Twojej listy wykluczeń (${ev.excluded.joinToString { it.name + ": " + it.excludedBy!!.kind + " " + it.excludedBy.term }}) — usuń go przed zapisem."
        ev.partial -> "Nie zapiszę, dopóki są nieznane produkty: ${ev.unknownNames.joinToString()}. Zeskanuj kod albo dodaj je z etykiety (ekran Produkty)."
        ev.errors.isNotEmpty() -> ev.errors.joinToString(" ")
        ev.calculation == null -> "Nie da się policzyć szkicu."
        else -> null
    }

    private fun notes(calc: DishCalculation.Ok, ev: DraftEvaluation): String = buildList {
        if (ev.microIncomplete) add("mikro niekompletne")
        if (calc.weightApproximate) add("waga przybliżona")
        if (!calc.allProductsConfirmed) add("są produkty z Open Food Facts do potwierdzenia")
    }.let { if (it.isEmpty()) "" else " (${it.joinToString("; ")})" }

    private suspend fun requestSaveDish(call: ToolCall.SaveDish): ToolResult {
        val draft = drafts.load()
        val ev = evalNow(draft, products())
        savingProblem(ev)?.let { return ToolResult.Rejected(it) }
        val name = call.name?.trim()?.ifEmpty { null } ?: draft.name.trim()
        if (name.length < 2) return ToolResult.Rejected("Podaj nazwę dania (min. 2 znaki).")
        val calc = ev.calculation!!
        val m = calc.totals.macros
        val desc = "Zapisać danie „$name” (${fmt(calc.weightG)} g): ${fmt(m.kcal)} kcal, B ${fmt(m.proteinG)} g, T ${fmt(m.fatG)} g, W ${fmt(m.carbsG)} g${notes(calc, ev)}?"
        val p = PendingAction.SaveDish(name, desc, draft.hashCode())
        pending = p
        return ToolResult.NeedsConfirmation("$desc Potwierdź przyciskiem w aplikacji — nic jeszcze nie zostało zapisane.", p)
    }

    private suspend fun requestSaveMeal(call: ToolCall.SaveMeal): ToolResult {
        val draft = drafts.load()
        val ev = evalNow(draft, products())
        savingProblem(ev)?.let { return ToolResult.Rejected(it) }
        lastCommitted?.let {
            if (it.fingerprint == draft.hashCode()) return ToolResult.Rejected("Ten posiłek jest już zapisany jako ${it.mealType.label} ✓ — zmień szkic albo cofnij zapis.")
        }
        val calc = ev.calculation!!
        val stored = PortionCalc.storedFrom(calc, draft.name.ifBlank { "Posiłek" })
        val grams = when {
            call.eatenGrams != null -> call.eatenGrams
            call.eatenPortions != null -> {
                val n = draft.portions ?: return ToolResult.Rejected("Szkic nie ma podziału na porcje — podaj, ile gramów zjedzono.")
                if (!call.eatenPortions.isFinite() || call.eatenPortions <= 0.0 || call.eatenPortions > n) return ToolResult.Rejected("Liczba porcji: od 0 do $n.")
                calc.weightG * call.eatenPortions / n
            }
            else -> stored.weightG.toDouble()
        }
        val entry = when (val r = PortionCalc.byGrams(stored, grams, call.mealType)) {
            is PortionResult.Error -> return ToolResult.Rejected(r.message)
            is PortionResult.Ok -> r.entry
        }
        val desc = "Zapisać do dziennika (${call.mealType.label}): ${entry.description} — ${entry.kcal} kcal, B ${entry.proteinG} g, T ${entry.fatG} g, W ${entry.carbsG} g${notes(calc, ev)}?"
        val p = PendingAction.SaveMeal(call.mealType, grams, desc, draft.hashCode())
        pending = p
        return ToolResult.NeedsConfirmation("$desc Potwierdź przyciskiem w aplikacji — dziennik jest bez zmian.", p)
    }

    // ---------- potwierdzenie (jedyna droga zapisu) ----------

    override suspend fun confirm(pending: PendingAction): ToolResult {
        val current = this.pending ?: return ToolResult.Rejected("Nie ma niczego do potwierdzenia.")
        if (pending != current) return ToolResult.Rejected("To potwierdzenie jest nieaktualne — poproś o zapis jeszcze raz.")
        val draft = drafts.load()
        if (draft.hashCode() != current.fingerprint) { this.pending = null; return ToolResult.Rejected("Szkic zmienił się po prośbie o zapis — poproś o zapis jeszcze raz.") }
        val ev = evalNow(draft, products())
        savingProblem(ev)?.let { this.pending = null; return ToolResult.Rejected(it) }

        val outcome = when (current) {
            is PendingAction.SaveDish -> writer.saveDish(current.name, draft.ingredients, draft.cookedWeightG, draft.portions)
            is PendingAction.SaveMeal -> writer.logMeal(draft.name.ifBlank { "Posiłek" }, draft.ingredients, draft.cookedWeightG, draft.portions, current.mealType, current.eatenGrams)
        }
        if (!outcome.ok) return ToolResult.Rejected(outcome.message) // prośba zostaje — można spróbować jeszcze raz
        this.pending = null
        // szkic ZOSTAJE (można zapisać go jako danie albo cofnąć zapis); podwójnemu zapisowi zapobiega odcisk szkicu
        if (current is PendingAction.SaveMeal) lastCommitted = SavedMealInfo(current.mealType, outcome.id, draft.hashCode())
        return ToolResult.Committed(outcome.message, outcome.id)
    }

    override suspend fun savedMealState(): SavedMealState? {
        val info = lastCommitted ?: return null
        return SavedMealState(info, info.fingerprint == drafts.load().hashCode())
    }

    override suspend fun undoLastMeal(): ToolResult {
        val info = lastCommitted ?: return ToolResult.Rejected("Nie ma zapisu do cofnięcia.")
        val id = info.logId ?: return ToolResult.Rejected("Nie znam wpisu w dzienniku — nie cofam.")
        val outcome = writer.undoMeal(id)
        if (!outcome.ok) return ToolResult.Rejected(outcome.message)
        lastCommitted = null
        return ToolResult.Ok(outcome.message)
    }

    override suspend fun newDraft(): ToolResult {
        pending = null
        drafts.save(KitchenDraft())
        return ToolResult.Ok("Nowy, pusty szkic.", draftChanged = true)
    }

    private suspend fun daySums(): ToolResult {
        val s = diary.today()
        val micro = if (s.mealsWithIncompleteMicro > 0) " W ${s.mealsWithIncompleteMicro} posiłkach mikro jest niekompletne." else ""
        return ToolResult.DaySumsResult(
            if (s.meals == 0) "Dziś nic jeszcze nie ma w dzienniku." else
                "Dziś w dzienniku (${s.meals} wpisów): ${s.kcal} kcal, B ${s.proteinG} g, T ${s.fatG} g, W ${s.carbsG} g, błonnik ${s.fiberG} g.$micro", s
        )
    }
}
