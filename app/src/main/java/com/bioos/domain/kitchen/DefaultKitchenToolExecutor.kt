package com.bioos.domain.kitchen

import com.bioos.domain.dishes.GenericVariants
import com.bioos.domain.dishes.DishCalculation
import com.bioos.domain.dishes.DishSimulator
import com.bioos.domain.dishes.Ingredient
import com.bioos.domain.dishes.IngredientRef
import com.bioos.domain.dishes.PortionCalc
import com.bioos.domain.dishes.PortionResult
import com.bioos.domain.products.AutoPick
import com.bioos.domain.products.BrandMatch
import com.bioos.domain.products.CompositeGuard
import com.bioos.domain.products.Pick
import com.bioos.domain.products.ProductLadder
import com.bioos.domain.products.PolishText
import com.bioos.domain.products.Qualifiers
import com.bioos.domain.products.CookState

import com.bioos.domain.products.ProductData
import com.bioos.domain.products.ProductSearch
import com.bioos.domain.products.ProductValidation
import java.util.Locale
import kotlin.math.abs

/**
 * Wykonawca narzędzi „Kuchni Live” dla jednej rozmowy. Wszystkie liczby (gramy ze sztuk, sumy, różnice, wartości porcji) liczy kod z bazy
 * produktów; wykluczenia z Profilu są sprawdzane przy każdej zmianie szkicu i jeszcze raz przy zapisie.
 */
private const val COMMON_WORD_MIN_PRODUCTS = 3

class DefaultKitchenToolExecutor(
    private val catalog: ProductCatalog,
    private val drafts: DraftStore,
    private val writer: DishWriter,
    private val diary: DiaryReader,
    /** Import przepisu: ten sam produkt generyczny u wielu marek → wariant ze środkową kalorycznością (czat: pierwszy z kolejności źródła). */
    private val medianOfSameName: Boolean = false,
    private val exclusions: () -> List<FoodExclusion>
) : KitchenToolExecutor {

    private var pendingDraft: KitchenDraft? = null
    private var pending: PendingAction? = null
        set(value) {
            if (value == null) pendingDraft = null
            field = value
        }
    private val queue = PendingState()
    override fun queueState(): PendingState = queue
    private var hydrated = false

    /** Po restarcie kolejka wraca z zapisanego szkicu: opcje pozycji „do wyboru” (id z bazy; usunięty produkt jest po prostu pomijany — pozycja zostaje „nieznana”). */
    override suspend fun hydrateQueue() {
        if (hydrated) return
        hydrated = true
        for ((k, refs) in drafts.load().options) if (k !in queue.options) queue.options[k] = refs.map { it.id }
    }
    private data class Commit(val info: SavedMealInfo, val draft: KitchenDraft)
    private var lastCommitted: Commit? = null

    override fun pending(): PendingAction? = pending
    override fun cancelPending() { pending = null }

    companion object {
        const val MAX_GRAMS = 10_000.0
        const val MAX_PORTIONS = 50
        private val PL: Locale = Locale.forLanguageTag("pl-PL")

        fun fmt(v: Double): String = if (abs(v - Math.round(v)) < 0.05) Math.round(v).toString() else String.format(PL, "%.1f", v)
        fun signed(v: Double): String = (if (v >= 0) "+" else "−") + fmt(abs(v))
    }

    override suspend fun execute(call: ToolCall, localOnly: Boolean): ToolResult {
        com.bioos.domain.voice.checkVoiceTurn()
        return try {
            executeChecked(call, localOnly || !com.bioos.domain.voice.voiceChatAllowed())
        } catch (conflict: com.bioos.domain.products.DietProductConflict) {
            val reason = conflict.message ?: "Sprawdź dane produktu na karcie."
            if (call !is ToolCall.AddIngredient) return ToolResult.Rejected(reason)
            parkUnresolved(drafts.load(), call)
            ToolResult.UnknownProduct(reason, call.product, addedAsUnknown = true, checked = listOf("kartę produktu"))
        }
    }

    private suspend fun executeChecked(call: ToolCall, localOnly: Boolean): ToolResult {
        // każda zmiana szkicu odwołuje wcześniejszą prośbę o potwierdzenie; same prośby ustawiają ją na nowo
        if (call !is ToolCall.SaveDish && call !is ToolCall.SaveMeal && call !is ToolCall.SearchProduct && call !is ToolCall.ShowDaySums) pending = null
        return when (call) {
            is ToolCall.SearchProduct -> search(call)
            is ToolCall.AddIngredient -> {
                val current = drafts.load()
                if (current.ingredients.isNotEmpty() && writer.savedMeal(current) != null) {
                    return ToolResult.Rejected("Ten szkic jest już w dzienniku. Dla kolejnego posiłku wybierz „Nowy szkic”. Zapisany posiłek edytuj w Diecie.")
                }
                add(if (localOnly) call.copy(localOnly = true) else call)
            }
            is ToolCall.RemoveIngredient -> remove(call)
            is ToolCall.ChangeAmount -> change(call, localOnly)
            is ToolCall.ReplaceIngredient -> replace(call, localOnly)
            is ToolCall.SetPieceWeight -> setPieceWeight(call)
            is ToolCall.SetDraft -> setDraft(call)
            is ToolCall.ScalePortions -> scalePortions(call)
            is ToolCall.EditStep -> editStep(call)
            is ToolCall.AddStep -> addStep(call)
            is ToolCall.RemoveStep -> removeStep(call)
            is ToolCall.SaveDish -> requestSaveDish(call)
            is ToolCall.SaveMeal -> requestSaveMeal(call)
            ToolCall.ShowDaySums -> daySums()
            is ToolCall.AssignProduct -> assign(call)
            is ToolCall.PendingSkip -> pendingSkip(call)
            is ToolCall.PendingResolve -> pendingResolve(call)
            ToolCall.PendingShow -> pendingShow()
            is ToolCall.SwapVariant -> swapVariant(call)
            is ToolCall.ResolveMissing -> resolveMissing(call, localOnly)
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
    /** Uwaga o wadze sztuki z szacunku AI („ok. 20 g/szt (szacunek AI) !”) — dopisywana do komunikatu o dodaniu. */
    private var pieceNote = ""

    private fun SharedResolution.Sure.supports(query: String, localOnly: Boolean): Boolean =
        if (verifiedByIndex) ProductSearch.compatibleWithIndex(query, product)
        else if (!localOnly && com.bioos.domain.products.ProductSource.isReference(product.source) && note == null && product.brand.isNullOrBlank()) {
            // Starsze implementacje słownika nie zwracają znacznika indeksu. Przy braku
            // wariantu marki zachowaj ogólny produkt wyłącznie dla zgodnej nazwy.
            ProductSearch.identifies(query, product) ||
                (PolishText.tokens(query).size >= 3 && ProductSearch.compatible(query, product) &&
                    query.substringAfterLast(' ').firstOrNull()?.isUpperCase() == true &&
                    product.aliases.any { it.equals(query.substringBeforeLast(' '), ignoreCase = true) })
        }
        else ProductSearch.identifies(query, product)

    private suspend fun gramsOf(q: Quantity, product: ProductData?, label: String, localOnly: Boolean): Pair<Double?, ToolResult?> {
        val g: Double? = when {
            q.grams != null -> q.grams
            q.measure != null && q.pieces == null && product != null -> when (val m = MeasureResolver.resolve(q.measure, product, label)) {
                is MeasureOutcome.Grams -> { pieceNote += " ${m.note}"; m.grams }
                is MeasureOutcome.Unresolved -> return null to ToolResult.Rejected(m.question)
            }
            q.pieces != null -> {
                if (!q.pieces.isFinite() || q.pieces <= 0.0) return null to ToolResult.Rejected("Liczba sztuk dla „$label” musi być większa od 0.")
                // jajko z rozmiarem (S/M/L/XL, small/large…): waga sztuki z danych USDA (przybliżenie klas), nie z produktu
                val eggPw = q.eggSize?.takeIf { product != null && (product.name.contains("egg", true) || product.name.contains("jaj", true)) }
                if (eggPw != null) { pieceNote = " Rozmiar jaja ${eggPw.label}: ok. ${fmt(eggPw.grams)} g/szt (dane USDA, klasy przybliżone) !"; return validatedGrams(q.pieces * eggPw.grams, label) }
                // kolejność: Twoja waga → domyślna z USDA (obie w produkcie) → szacunek AI (zapis ze znacznikiem „!”) → w trybie lokalnym założenie kulinarne → dopiero wtedy pytanie
                val storedPw = product?.pieceWeightG
                var pw: Double? = if (product != null && storedPw != null && AssumedCulinaryMeasures.isImplausibleStoredPieceWeight(product)) null else storedPw
                if (storedPw != null && pw == null && product != null) {
                    val hit = AssumedCulinaryMeasures.pieceWeight(product)
                    if (hit != null) {
                        pw = hit.grams
                        pieceNote = " Zapisana waga 1 szt. (${fmt(storedPw)} g) wyglądała na pomyłkę — przyjęto: ${hit.what} (${fmt(hit.grams)} g/szt.) !"
                    }
                }
                if (!localOnly && pw == null && product != null && com.bioos.domain.voice.voiceChatAllowed()) {
                    when (val est = catalog.estimatePieceWeight(product)) {
                        is PieceWeightOutcome.Estimated -> { pw = est.grams; pieceNote = " Waga sztuki: ok. ${fmt(est.grams)} g/szt (szacunek AI) !" }
                        else -> Unit
                    }
                }
                if ((localOnly || !com.bioos.domain.voice.voiceChatAllowed()) && pw == null && product != null) {
                    val hit = AssumedCulinaryMeasures.pieceWeight(product)
                    if (hit != null) {
                        pw = hit.grams
                        pieceNote = " Przyjęto: ${hit.what} (${fmt(hit.grams)} g/szt.) !"
                    }
                }
                pw ?: return null to (if (product != null) ToolResult.NeedPieceWeight(
                    "Nie znam wagi jednej sztuki produktu „${product.name}” i nie udało się jej oszacować. Ile gramów waży jedna sztuka? Zapiszę to przy produkcie i nie zapytam drugi raz.", product
                ) else ToolResult.Rejected("Dla nieznanego produktu „$label” podaj ilość w gramach."))
                q.pieces * pw
            }
            else -> return null to ToolResult.Rejected("Podaj ilość dla „$label” (gramy albo sztuki).")
        }
        return validatedGrams(g, label)
    }

    private fun validatedGrams(g: Double?, label: String): Pair<Double?, ToolResult?> {
        if (g == null || !g.isFinite() || g <= 0.0) return null to ToolResult.Rejected("Ilość dla „$label” musi być większa od 0 g.")
        if (g > MAX_GRAMS) return null to ToolResult.Rejected("Ilość dla „$label” (${fmt(g)} g) wygląda na pomyłkę — podaj ją jeszcze raz.")
        return g to null
    }

    private sealed class LineMatch {
        data class One(val index: Int) : LineMatch()
        data class Many(val names: List<String>) : LineMatch()
        object None : LineMatch()
    }

    private fun findLine(target: String, lines: List<DraftLine>, allowBrand: Boolean = false): LineMatch {
        val t = target.trim()
        if (t.isNotEmpty() && t.all { it.isDigit() }) {
            val n = t.toIntOrNull() ?: return LineMatch.None
            return if (n in 1..lines.size) LineMatch.One(n - 1) else LineMatch.None
        }
        // Ranking toleruje literówki przy szukaniu. Zmiana szkicu wymaga jednoznacznego celu.
        val matches = lines.indices.filter { i ->
            val line = lines[i]
            line.product?.let { p ->
                ProductSearch.identifies(t, p) || (allowBrand && !p.brand.isNullOrBlank() &&
                    PolishText.fold(t) == PolishText.fold(p.brand.trim()))
            }
                ?: (t.isNotBlank() && t.equals(line.name.trim(), ignoreCase = true))
        }
        return when (matches.size) {
            0 -> LineMatch.None
            1 -> LineMatch.One(matches.single())
            else -> LineMatch.Many(matches.map { index ->
                val line = lines[index]
                val amount = if (line.grams > 0) fmt(line.grams) + " g" else "brak ilości"
                "${line.index}. ${line.name} — $amount"
            })
        }
    }

    private fun lineProblem(m: LineMatch, target: String): ToolResult.Rejected? = when (m) {
        is LineMatch.None -> ToolResult.Rejected("Nie ma w szkicu składnika „$target”. Sprawdź nazwę i wariant lub podaj numer pozycji.")
        is LineMatch.Many -> ToolResult.Rejected("„$target” pasuje do kilku składników: ${m.names.joinToString("; ")}. Który z nich? Podaj numer pozycji (kolejność dodania).")
        is LineMatch.One -> null
    }

    private suspend fun evalNow(draft: KitchenDraft, all: List<ProductData>) = DraftEvaluator.evaluate(draft, all.associateBy { it.id }, exclusions())

    // ---------- narzędzia ----------

    private fun originOf(p: ProductData) = if (p.id == 0L) "baza PL" else com.bioos.domain.products.ProductSource.label(p.source)

    /**
     * Wyszukiwanie pokazuje UI deterministycznie: lista do 8 trafień (marka, nazwa, kcal/100 g, źródło, „Dodaj”); dla samej marki — wszystkie jej produkty
     * ze wszystkich źródeł (UI dzieli na strony). Model nie ma wpływu na treść listy.
     */
    private suspend fun search(call: ToolCall.SearchProduct): ToolResult {
        val q = call.query.trim()
        ExclusionFilter.matchName(q, exclusions())?.let { return ToolResult.Excluded(ExclusionFilter.message(q, it), it) }
        val all = products()
        val brandMode = q.isNotEmpty() && catalog.isKnownBrand(q)
        val raw: List<ProductData> = if (brandMode) {
            (all.filter { BrandMatch.inBrandFamily(q, it) } + catalog.searchCommunityAll(q, 300).filter { BrandMatch.inBrandFamily(q, it) })
        } else {
            ProductSearch.search(q, all + catalog.searchCommunityAll(q, 8), limit = 24).map { it.product }
        }
        fun key(p: ProductData) = p.barcode?.takeIf { it.isNotBlank() } ?: PolishText.fold(p.name + " " + p.brand.orEmpty()).replace(Regex("\\s+"), " ").trim()
        val deduped = raw.distinctBy { key(it) }
        val allowed = usable(deduped, q)
        if (allowed.isEmpty()) {
            if (deduped.isNotEmpty()) { val ex = ExclusionFilter.matchProduct(deduped.first(), exclusions())!!; return ToolResult.Excluded(ExclusionFilter.message(deduped.first().displayName, ex), ex) }
            return ToolResult.UnknownProduct(unknownText(q), q, addedAsUnknown = false, checked = listOf("Twoje produkty i bazę startową") + (if (catalog.communityCount() > 0) listOf("bazę PL") else emptyList()))
        }
        val items = (if (brandMode) allowed.sortedWith(compareBy({ if (it.id != 0L) 0 else 1 }, { it.name.lowercase() })) else allowed.take(8)).map { SearchItem(it, originOf(it)) }
        val brandName = if (brandMode) items.mapNotNull { it.product.brand }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: q else null
        val msg = if (brandMode) "Produkty marki $brandName: ${items.size} (lista poniżej)." else "Znaleziono ${items.size} dla „$q” (lista poniżej)."
        return ToolResult.SearchResults(msg, q, brandName, items)
    }

    private fun unknownText(name: String) = "Nie znaleziono produktu „$name” w bazach — nie zgaduję wartości."

    /** Z nazwy składnika znikają formy jednostek i liczby („łyżki pieprzu”, „jajka M 2 szt”); ilość i rozmiar jaja wędrują do [Quantity]. Nic nie jest zgadywane. */
    private fun normalizeAdd(call: ToolCall.AddIngredient): ToolCall.AddIngredient {
        if (call.productId != null) return call
        val s = ProductPhrase.split(call.product)
        if (s.name == call.product.trim() && s.measure == null && s.eggSize == null && s.unitOnly == null) return call
        var q = call.quantity
        if (q.grams == null && q.pieces == null && q.measure == null && s.measure != null) {
            val lq = com.bioos.domain.dishes.QuantityParser.parse(s.measure)
            q = when {
                lq.grams != null -> q.copy(grams = lq.grams)
                // gołe sztuki („2 szt”, „3 jajka”) → liczba sztuk; konkretna jednostka (ząbek, puszka, plaster, garść…) zostaje miarą dla MeasureResolver
                lq.pieces != null && lq.house == null && lq.ml == null &&
                    (lq.pieceUnit == null || lq.pieceUnit == com.bioos.domain.ingredients.PieceUnit.PIECE) -> q.copy(pieces = lq.pieces)
                else -> q.copy(measure = s.measure)
            }
        }
        return call.copy(product = s.name, quantity = q.copy(eggSize = q.eggSize ?: s.eggSize, unitOnly = q.unitOnly ?: s.unitOnly))
    }

    private suspend fun add(rawCall: ToolCall.AddIngredient): ToolResult {
        val call = normalizeAdd(rawCall)
        call.candidate?.let { candidate ->
            val selected = catalog.adoptForGrams(candidate) ?: return ToolResult.Rejected("Sprawdź dane wybranego produktu.")
            return addOne(call.copy(productId = selected.id, candidate = null))
        }
        // „X lub Y” to wybór między RÓŻNYMI produktami (nie jeden produkt z połączonej nazwy): ZAWSZE pytamy który (nic nie jest dodane po cichu)
        if (call.productId == null) {
            val rawParts = com.bioos.domain.dishes.Alternatives.split(call.product)
            if (rawParts.size >= 2) {
                // „lub” ZAWSZE pyta który (decyzja użytkownika 2026-11-25, bez wyjątków): nic nie jest dodane po cichu, także gdy w bazach jest tylko jedna alternatywa albo żadna;
                // linia czeka w szkicu pod pełną nazwą z tekstu jako „do wyboru”, a alternatywa spoza baz jest dostępna przez pole „Wpisz inny produkt / szukaj” na karcie wyboru
                val local = products().filter { !it.isUnconfirmedAiEstimate }
                fun candidatesOf(q: String) = when (val r = resolveWith(q, null, local)) { is Resolution.Resolved -> listOf(r.product); is Resolution.Ambiguous -> r.candidates.take(3); else -> emptyList() }
                // część bez trafienia („roztopione masło”): drugi raz po ostatnim słowie (rzeczownik główny: „masło”)
                val perPart = rawParts.map { part -> part to candidatesOf(part).ifEmpty { if (' ' in part.trim()) candidatesOf(part.trim().substringAfterLast(' ')) else emptyList() } }
                val withCandidates = perPart.filter { it.second.isNotEmpty() }
                val all = withCandidates.flatMap { it.second }.distinctBy { it.id }.filter { ExclusionFilter.matchProduct(it, exclusions()) == null }
                val parked = parkUnresolved(drafts.load(), call, all)
                val notFound = perPart.filter { it.second.isEmpty() }.map { it.first }
                val listing = withCandidates.joinToString(" — ") { (part, c) -> "$part: ${c.joinToString(" / ") { disp(it) }}" }
                val missing = if (notFound.isEmpty()) "" else " Nie znaleziono w bazach: ${notFound.joinToString(", ")} — wpisz inny produkt w polu szukania."
                val head = if (listing.isEmpty()) "„${call.product}”: wybierz produkt." else "„${call.product}”: wybierz produkt — $listing."
                return ToolResult.Ambiguous(head + missing + if (parked) " Składnik czeka w szkicu jako „do wyboru”." else " Nic jeszcze nie zostało dodane.", all)
            }
        }
        return addOne(call)
    }

    private suspend fun addOne(call: ToolCall.AddIngredient): ToolResult {
        webNote = ""; pieceNote = ""
        // sama marka (np. „piątnica”) to nie składnik: pytamy o produkt tej marki zamiast szukać marki w bazach
        if (call.productId == null && catalog.isKnownBrand(call.product) && !isCommonProductWord(call.product) && LiquidDensity.of(call.product) == null) {          // „cola”, „mleko”… to napoje, nie sama marka
            val brand = call.product.trim().replaceFirstChar { it.uppercase() }
            val suggestions = catalog.searchCommunity(call.product).map { it.name }.distinctBy { PolishText.fold(it) }.take(4)
            return ToolResult.NeedProductName("Który produkt marki $brand? Np. ${if (suggestions.isEmpty()) "serek wiejski, skyr, jogurt" else suggestions.joinToString(", ")}.", brand, call.quantity, suggestions)
        }
        val all = products()
        val draft = drafts.load()
        // niepotwierdzone szacunki AI zapisane wcześniej to ostatnia deska ratunku: wartości z bazy PL, USDA i internetu mają pierwszeństwo (drabina ponownie użyje szacunku, jeśli niczego nie ma)
        val preferred = all.filter { !(it.source == com.bioos.domain.products.ProductSource.AI_ESTIMATE && !it.confirmed) }
        // baza startowa (USDA, Matvaretabellen, CIQUAL) wyłącznie przez rozstrzygacz: produkty referencyjne NIE są szukane po własnych aliasach (alias „serek twarogowy” przy serku śmietankowym dawał „twaróg” → „Cheese, cream”)
        // wyjątek: zapytanie z MARKĄ (np. „serek wiejski Piątnica”) — ogólny produkt startowy jest kotwicą dla wariantu markowego z bazy PL (`brandedFromCommunity`)
        val brandQuery = call.productId == null && catalog.mentionsKnownBrand(call.product) && !isCommonProductWord(call.product)
        val searchPool = if (call.productId != null || brandQuery) preferred.let { if (call.productId != null) all else it } else preferred.filter { !com.bioos.domain.products.ProductSource.isReference(it.source) }
        val first = resolveWith(call.product, call.productId, searchPool)
        // JEDEN rozstrzygacz: produkt użytkownika (własne/z etykiety) i fraza z marką wygrywają; w pozostałych przypadkach decyduje ten sam rozstrzygacz co w imporcie przepisu (słownik nadrzędny)
        // produkt użytkownika wygrywa z rozstrzygaczem tylko przy DOKŁADNEJ nazwie (albo aliasie wpisanym przez niego) lub marce; rozmyte dopasowanie własnego produktu zostaje zapasem, gdy rozstrzygacz nic nie znajdzie
        val userOwned = first is Resolution.Resolved && (first.product.source == com.bioos.domain.products.ProductSource.OWN || first.product.source == com.bioos.domain.products.ProductSource.LABEL || first.product.source == com.bioos.domain.products.ProductSource.LABEL_PHOTO) &&
            (PolishText.fold(first.product.name) == PolishText.fold(call.product) || PolishText.fold(first.product.displayName) == PolishText.fold(call.product) || first.product.aliases.any { PolishText.fold(it) == PolishText.fold(call.product) })
        if (call.productId == null && first !is Resolution.Excluded && !userOwned && !brandQuery) {   // „twaróg”, „mleko” bywają „marką” w bazie PL — to zwykłe słowa produktu, więc decyduje rozstrzygacz
            when (val sh = catalog.resolveShared(call.product)) {
                is SharedResolution.Sure -> if (sh.supports(call.product, call.localOnly)) { if (sh.isDefault) pieceNote += " Domyślny wybór przyprawy: ${sh.product.name} !"; sh.note?.let { pieceNote += " $it" }; return addResolved(sh.product, call, draft, AddOrigin.LOCAL) }
                is SharedResolution.Choose -> {
                    val choice = sharedChoice(call.product, sh, first)
                    if (choice is Ladder.One) return addResolved(choice.product, call, draft, choice.origin)
                    if (choice is Ladder.Choose) {
                        val cands = choice.candidates
                        val parked = parkUnresolved(draft, call, cands)
                        val question = if (cands.size == 1) "Czy chodzi o „${disp(cands.single())}”?"
                            else "Pasuje kilka produktów (${cands.size} opcji) — ${cands.joinToString { disp(it) }}. Który dodać?"
                        return ToolResult.Ambiguous("„${call.product}” — $question${sh.note?.let { " $it" }.orEmpty()}" +
                            if (parked) " Składnik czeka w szkicu jako „do wyboru”." else " Nic jeszcze nie zostało dodane.", cands)
                    }
                }
                is SharedResolution.Excluded -> return ToolResult.Rejected("„${call.product}”: ${sh.reason}.")
                SharedResolution.Unknown -> Unit
            }
        }
        when (val r = first) {
            is Resolution.Excluded -> return ToolResult.Excluded(ExclusionFilter.message(r.name, r.exclusion), r.exclusion)
            is Resolution.Ambiguous -> {
                brandedFromCommunity(call, r.candidates)?.let { return addResolved(it, call, draft, AddOrigin.COMMUNITY) }
                val parked = parkUnresolved(draft, call, r.candidates)
                return ToolResult.Ambiguous("„${call.product}”: pasuje kilka produktów (${r.candidates.size} opcji) — ${r.candidates.joinToString { disp(it) }}. Który dodać?" + if (parked) " Składnik czeka w szkicu jako „do wyboru”." else " Nic jeszcze nie zostało dodane.", r.candidates)
            }
            Resolution.Unknown -> {
                // Pełna nazwa handlowa z bazy PL ma pierwszeństwo przed odrzuceniem słów jako szumu.
                val community = catalog.searchCommunity(call.product)
                if (!call.localOnly && !brandQuery && NoisePhrase.hasNoise(call.product) &&
                    usable(community, call.product).none { ProductSearch.identifies(call.product, it) }) {
                    rescueNoisy(call, draft)?.let { return it }
                }
                // drabina bez pytań: (własne, baza startowa, zapisane z internetu — sprawdził resolver) → baza społeczności PL → internet → szacunek AI → ręcznie
                when (val l = ladder(call.product, call.localOnly, community)) {
                    is Ladder.One -> return addResolved(l.product, call, draft, l.origin)
                    is Ladder.Choose -> {
                        val options = if (call.localOnly) l.candidates.take(3).mapNotNull { p ->
                            if (p.id != 0L) p else catalog.adoptForGrams(p)
                        } else emptyList()
                        val parked = parkUnresolved(draft, call, options)
                        if (options.isNotEmpty()) {
                            // Lokalna karta ma już identyfikatory opcji ze szkicu. Druga karta
                            // online pokazałaby ponownie te same kody z tymczasowym id = 0.
                            return ToolResult.Ambiguous("Wybierz produkt dla „${call.product}” w sekcji „Do potwierdzenia”.", options)
                        }
                        return ToolResult.AmbiguousOnline(
                            "„${call.product}”: pasuje kilka różnych produktów (${l.candidates.size} opcji). Wybierz właściwy — zapiszę go jako DO POTWIERDZENIA." + if (parked) " Składnik czeka w szkicu jako „do wyboru”." else " Nic jeszcze nie zostało dodane.", l.candidates, l.attribution
                        )
                    }
                    is Ladder.Nothing -> { webNote = l.note; checkedNote = l.checked }
                }
                // kwalifikator (stan: ugotowane/smażone…, tłuszcz %) niespełniony w KAŻDYM źródle: dopiero teraz pytamy o wersję zbliżoną (wartości przybliżone), nic nie jest dodane
                Qualifiers.parse(call.product).takeIf { !it.isEmpty }?.let { qual ->
                    val near = ProductLadder.searchLocal(call.product, usable(all, call.product), limit = 3, qualified = false)?.hits?.map { it.product }.orEmpty()
                    if (near.isNotEmpty()) {
                        // Dyktowanie tworzy niezależne, edytowalne pozycje. Podobny rekord
                        // nie rozstrzyga wariantu i nie może usuwać pozycji z wieloskładnikowej listy.
                        if (call.localOnly) {
                            parkUnresolved(draft, call, near)
                            return ToolResult.Ambiguous(
                                "„${call.product}” czeka w szkicu. Sprawdź stan i skład przed wyborem podobnego produktu.",
                                near
                            )
                        }
                        val what = when (qual.state) { CookState.COOKED -> "ugotowanej"; CookState.HARD_BOILED -> "na twardo"; CookState.FRIED -> "smażonej"; CookState.BAKED -> "pieczonej"; CookState.GRILLED -> "grillowanej"; CookState.RAW -> "surowej"; null -> "o takim składzie" }
                        val have = Qualifiers.stateOf(near.first())?.let { "surowej" } ?: "zbliżonej"
                        return ToolResult.Ambiguous("Nie mam wersji $what „${call.product}” (sprawdzono: ${checkedNote.joinToString()}). Użyć wersji $have — ${disp(near.first())} (wartości przybliżone)? Nic jeszcze nie zostało dodane.", near)
                    }
                }
                // fraza z szumem („Coca-cola test jajka być może tak”): z pasujących rzeczowników robimy „do wyboru” (NIGDY „pewne”) z pytaniem o ilość; reszta słów to szum
                rescueNoisy(call, draft)?.let { return it }
                // nic nie znaleziono (albo szacunek odrzucony): składnik zostaje „nieznany” — karta z akcjami pojawia się tylko w tym przypadku
                val q = call.quantity.let { qq -> if (qq.grams == null && qq.measure != null) MeasureResolver.gramsWithoutProduct(qq.measure, call.product)?.let { qq.copy(grams = it, measure = null) } ?: qq else qq }
                val (g, problem) = gramsOf(q.copy(pieces = null), null, call.product, call.localOnly)
                if (q.grams == null) {
                    // brak produktu I gramów: pozycja i tak trafia do szkicu jako „do uzupełnienia” (rozmowa się nie blokuje; rozstrzygnięcie później)
                    parkUnresolved(draft, call)
                    return ToolResult.UnknownProduct(unknownText(call.product) + " Sprawdzono: ${checkedNote.joinToString()}. Pozycja czeka w szkicu jako „do uzupełnienia” (brak produktu i gramów).", call.product, addedAsUnknown = true, checked = checkedNote)
                }
                if (problem != null) return problem
                drafts.save(draft.copy(ingredients = draft.ingredients + IngredientRef(null, call.product.trim(), g!!)))
                return ToolResult.UnknownProduct(
                    "„${call.product.trim()}” ${fmt(g)} g — nie znaleziono (sprawdzono: ${checkedNote.joinToString()}); dodany do szkicu jako NIEZNANY (bez wartości odżywczych).${webNote}",
                    call.product, addedAsUnknown = true, checked = checkedNote
                )
            }
            is Resolution.Resolved -> {
                brandedFromCommunity(call, listOf(r.product))?.let { return addResolved(it, call, draft, AddOrigin.COMMUNITY) }
                return addResolved(r.product, call, draft, AddOrigin.LOCAL)
            }
        }
    }

    /**
     * Nierozstrzygnięty składnik (kilka pasujących produktów) z podaną ilością w gramach czeka w szkicu jako nieznany z nazwą z wypowiedzi — widać go w szkicu jako „do wyboru”,
     * a wybór kandydata przypisuje produkt do tej linii (bez duplikatu). Bez ilości w gramach (np. sztuki) nic nie jest zapisywane, pytanie zostaje w czacie. @return czy linia została zapisana.
     */
    private suspend fun parkUnresolved(draft: KitchenDraft, call: ToolCall.AddIngredient, candidates: List<ProductData> = emptyList()): Boolean {
        // pozycja ZAWSZE trafia do szkicu jako „do uzupełnienia” (także bez gramów): rozmowa nie blokuje się na pytaniu, pytanie zostaje widoczne i można je pominąć
        val g = (call.quantity.grams ?: call.quantity.measure?.let { MeasureResolver.gramsWithoutProduct(it, call.product) })?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_GRAMS } ?: 0.0
        val key = PendingState.key(call.product)
        val refs = candidates.filter { it.id != 0L }.take(3)
        if (candidates.isNotEmpty()) queue.options[key] = refs.map { it.id }
        queue.current = key
        // ilość, której bez produktu nie da się przeliczyć („3 ząbki”, „2 plastry”, „1 puszka”): zapamiętana przy linii — po wyborze produktu kod policzy gramy
        val pendingQty = call.quantity.takeIf { g <= 0.0 && it.isGiven }
        // opcje zapisujemy RAZEM ze szkicem (przeżywają restart); stare klucze bez nieznanej linii są usuwane
        fun withOptions(d: KitchenDraft): KitchenDraft {
            val unknown = d.ingredients.filter { it.productId == null }.map { PendingState.key(it.name) }.toSet() + key
            val merged = (d.options + if (candidates.isNotEmpty()) mapOf(key to refs.map { OptionRef(it.id, it.displayName) }) else emptyMap()).filterKeys { it in unknown }
            val pending = (d.pendingQuantities - key) + (pendingQty?.let { mapOf(key to it) } ?: emptyMap())
            return d.copy(options = merged, pendingQuantities = pending)
        }
        // KAŻDA wypowiedź Z ILOŚCIĄ tworzy własną pozycję „do wyboru” (decyzja 98): wcześniej drugi „mleko 200 ml” był pomijany, a jego ilość ginęła.
        // Powtórka BEZ ilości nie niesie nic nowego (nic nie ginie), więc nie dubluje pustej pozycji o tej samej nazwie.
        if (g <= 0.0 && draft.ingredients.any { it.productId == null && matchesName(it.name, call.product) && matchesName(call.product, it.name) }) { if (candidates.isNotEmpty()) drafts.save(withOptions(draft)); return true }
        drafts.save(withOptions(draft.copy(ingredients = draft.ingredients + IngredientRef(null, call.product.trim(), g))))
        return true
    }

    // ---------- kolejka „do uzupełnienia” (stan liczy kod; model dostaje go w odpowiedziach narzędzi) ----------

    private suspend fun queueItems(): List<PendingItem> {
        hydrateQueue()
        val all = products().associateBy { it.id }
        return PendingQueue.items(evalNow(drafts.load(), products()), queue, all)
    }

    private suspend fun pendingShow(): ToolResult = ToolResult.Ok(PendingQueue.describe(queueItems()))

    private suspend fun pendingSkip(call: ToolCall.PendingSkip): ToolResult {
        val items = queueItems(); val item = items.firstOrNull { it.id == call.id } ?: return ToolResult.Rejected("Nie ma pozycji numer ${call.id} w szkicu.")
        if (!item.open) return ToolResult.Rejected("Pozycja ${call.id} (${item.name}) nie czeka na rozstrzygnięcie.")
        queue.skipped += PendingState.key(item.name)
        return ToolResult.Ok("Pominięto pozycję ${item.id}: ${item.name} (wróci na liście przeglądu na końcu rozmowy). " + PendingQueue.describe(queueItems()), draftChanged = false)
    }

    private suspend fun pendingResolve(call: ToolCall.PendingResolve): ToolResult {
        val items = queueItems(); val item = items.firstOrNull { it.id == call.id } ?: return ToolResult.Rejected("Nie ma pozycji numer ${call.id} w szkicu.")
        queue.skipped -= PendingState.key(item.name)
        call.choice?.let { n ->
            val p = item.options.getOrNull(n - 1) ?: return ToolResult.Rejected("Pozycja ${item.id} nie ma opcji numer $n.")
            val r = if (item.status == PendingStatus.NEEDS_AMOUNT) swapVariant(ToolCall.SwapVariant(item.id, p.id, item.name)) else assign(ToolCall.AssignProduct(item.id, p.id, item.name))
            return if (r is ToolResult.Ok) ToolResult.Ok(r.message + " " + PendingQueue.describe(queueItems()), draftChanged = true) else r
        }
        val g = call.grams ?: return ToolResult.Rejected("Podaj numer opcji albo gramy.")
        val r = change(ToolCall.ChangeAmount(item.id.toString(), Quantity(grams = g)), localOnly = true)
        return if (r is ToolResult.Ok) ToolResult.Ok(r.message + " " + PendingQueue.describe(queueItems()), draftChanged = true) else r
    }

    /**
     * Ratunek dla frazy ze słowami spoza produktu: kandydaci ([NoisePhrase.candidates]) idą do tego samego rozstrzygacza ([ProductCatalog.resolveShared]); znane rzeczowniki
     * (pewne albo do wyboru) wracają jako lista „do wyboru” z pytaniem o ilość. Brak trafienia = null (wtedy „nieznane”, jak dotąd). Nic nie jest dodawane bez wyboru użytkownika.
     */
    private suspend fun rescueNoisy(call: ToolCall.AddIngredient, draft: KitchenDraft): ToolResult? {
        if (call.productId != null || !NoisePhrase.worthRescuing(call.product)) return null
        val found = LinkedHashMap<String, Pair<String, ProductData>>()          // klucz = nazwa produktu; wartość = (słowo z frazy, produkt)
        for (term in NoisePhrase.candidates(call.product)) {
            val cands = when (val r = catalog.resolveShared(term)) { is SharedResolution.Sure -> listOf(r.product); is SharedResolution.Choose -> r.options.take(2); else -> emptyList() }
            for (c in cands) {
                if (ExclusionFilter.matchProduct(c, exclusions()) != null) continue
                if (Qualifiers.exclusionEvidence(call.product, c) == Qualifiers.Evidence.CONTRADICTED) continue
                found.putIfAbsent(c.name.lowercase(), term to c)
            }
        }
        if (found.isEmpty()) return null
        val saved = found.values.mapNotNull { (_, p) -> if (p.id != 0L) p else catalog.adoptForGrams(p) }.take(6)
        if (saved.isEmpty()) return null
        val words = found.values.map { it.first }.distinct().take(4).joinToString(", ")
        if (call.localOnly) {
            parkUnresolved(draft, call, saved)
            return ToolResult.Ambiguous("Częściowe dopasowanie do „${call.product}” po słowie: $words. Wybierz produkt w sekcji „Do potwierdzenia”.", saved)
        }
        return ToolResult.Ambiguous(
            "W „${call.product}” rozpoznano: $words — wybierz, co dodać (nic nie zostało dodane), i podaj ilość. Pozostałe słowa potraktowano jako szum.",
            saved
        )
    }

    private var webNote = ""
    private var checkedNote: List<String> = emptyList()

    /** Dodanie ZNANEGO produktu do szkicu (z bazy użytkownika albo świeżo zapisanego z internetu jako „do potwierdzenia”). */
    private suspend fun addResolved(p: ProductData, call: ToolCall.AddIngredient, draft: KitchenDraft, origin: AddOrigin): ToolResult {
        if (call.localOnly && call.productId == null && com.bioos.domain.products.VariantRank.isUnrequestedClarifiedButter(PolishText.tokens(call.product), p)) {
            parkUnresolved(draft, call, listOf(p))
            return ToolResult.Ambiguous("Znalazłem masło klarowane. Wybierz ten wariant lub wyszukaj inne masło w sekcji „Do potwierdzenia”.", listOf(p))
        }
        if (call.localOnly && call.productId == null && origin == AddOrigin.COMMUNITY) {
            val requested = NoisePhrase.words(call.product).flatMap(PolishText::tokens).map(PolishText::canon)
            val matched = PolishText.tokens(p.displayName).map(PolishText::canon).toSet()
            if (requested.size >= 3 && !matched.containsAll(requested)) {
                parkUnresolved(draft, call, listOf(p))
                return ToolResult.Ambiguous("Czy chodzi o „${disp(p)}”? Wybierz produkt w sekcji „Do potwierdzenia”.", listOf(p))
            }
        }
        // nieznany składnik czekający w szkicu pod tą samą nazwą zostaje uzupełniony produktem (bez duplikatu)
        val waiting = draft.ingredients.indexOfFirst { it.productId == null && matchesName(it.name, call.product) }
        var q = call.quantity
        var amountQuestion: String? = null
        if (q.grams == null && q.pieces == null && q.measure != null) {
            when (val r = MeasureResolver.resolve(q.measure, p, call.product)) {
                is MeasureOutcome.Grams -> { q = q.copy(grams = r.grams, measure = null); pieceNote += " Ilość: ${r.note}." }
                is MeasureOutcome.Unresolved -> { amountQuestion = r.question; q = q.copy(measure = null) }
            }
        }
        if (amountQuestion == null && q.unitOnly != null && !q.isGiven) amountQuestion = "Ile ${q.unitOnly} „${p.name}”? Podaj liczbę (albo gramy)."
        if (!q.isGiven && waiting < 0) {
            // brak ilości w wypowiedzi: składnik trafia do szkicu jako „brak ilości” (0 g); UI pokazuje kartę z polem na ilość
            val existingNoAmount = draft.ingredients.indexOfFirst { it.productId == p.id && it.grams <= 0.0 }
            val list0 = draft.ingredients.toMutableList()
            val idx = if (existingNoAmount >= 0) existingNoAmount else { list0 += IngredientRef(p.id, p.name, 0.0); list0.size - 1 }
            // miara bez wagi dla TEGO produktu („1 puszka” przy surowym pomidorze): zapamiętana — zamiana na inny wariant (konserwa) policzy gramy
            val pending = if (amountQuestion != null && call.quantity.measure != null) draft.pendingQuantities + (PendingState.key(p.name) to call.quantity) else draft.pendingQuantities
            drafts.save(draft.copy(ingredients = list0, pendingQuantities = pending))
            if (!call.localOnly && p.id != 0L && kotlinx.coroutines.currentCoroutineContext()[com.bioos.domain.voice.VoiceTurn] == null) catalog.requestMicroFill(p.id)
            return ToolResult.NeedAmount("„${disp(p)}” dodany do szkicu BEZ ILOŚCI. ${amountQuestion ?: "Podaj ilość (gramy albo sztuki)."}${originNote(origin)}", idx + 1, p.name, p)
        }
        // czekająca linia bez gramów, a w wypowiedzi była miara („3 ząbki”): ilość z [KitchenDraft.pendingQuantities] przeliczona dla tego produktu
        val waitingKey = if (waiting >= 0) PendingState.key(draft.ingredients[waiting].name) else null
        val waitingPending = waitingKey?.let { draft.pendingQuantities[it] }?.takeIf { !q.isGiven && draft.ingredients[waiting].grams <= 0.0 }
        val (g, problem) = when {
            waitingPending != null -> (gramsOf(waitingPending, p, p.name, localOnly = true).first?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_GRAMS } ?: 0.0) to null
            waiting >= 0 && !q.isGiven -> draft.ingredients[waiting].grams to null
            call.requireKnownPiece && q.pieces != null && p.pieceWeightG == null && q.eggSize == null ->
                return ToolResult.NeedPieceWeight("Ile gramów waży jedna sztuka produktu „${p.name}”?", p)
            else -> gramsOf(q, p, p.name, call.localOnly)
        }
        if (problem != null) return problem
        val grams = g!!
        val list = draft.ingredients.toMutableList()
        val msg: String
        // NOWA wypowiedź z tym samym produktem to NOWA pozycja (decyzja 98): scalanie po produkcie zamieniało „2 jajka” + „2 jajka XL” w jedną linię.
        // Zmiana ilości istniejącej pozycji idzie WYŁĄCZNIE jawną korektą (zmień/popraw/usuń) — osobne narzędzia, nie dodawanie.
        val label = p.name + (q.eggSize?.let { " (${it.eu})" } ?: "")
        if (waiting >= 0) {
            list[waiting] = IngredientRef(p.id, p.name, grams)
            msg = "Produkt „${disp(p)}” przypisany do składnika ${fmt(grams)} g, który czekał w szkicu."
        } else {
            list += IngredientRef(p.id, label, grams)
            msg = "Dodano do szkicu: ${disp(p)}${q.eggSize?.let { " (${it.eu})" } ?: ""} ${fmt(grams)} g."
        }
        drafts.save(draft.copy(ingredients = list, pendingQuantities = if (waitingKey != null && grams > 0.0) draft.pendingQuantities - waitingKey else draft.pendingQuantities))
        if (!call.localOnly && p.id != 0L && kotlinx.coroutines.currentCoroutineContext()[com.bioos.domain.voice.VoiceTurn] == null) catalog.requestMicroFill(p.id)
        return ToolResult.Ok(msg + originNote(origin) + pieceNote + extraWarn(p), draftChanged = true, origin = origin)
    }

    /**
     * Ocena dopasowania: MARKA > nazwa > źródło. Gdy zapytanie zawiera markę, a znalezione lokalnie produkty jej nie mają (np. ogólny „Serek wiejski 2% tłuszczu” z USDA),
     * szukamy w bazie społeczności PL produktu z tą marką; jeśli jest jednoznaczny, wygrywa z ogólnym. Bez marki w zapytaniu nic się nie zmienia.
     */
    private suspend fun brandedFromCommunity(call: ToolCall.AddIngredient, local: List<ProductData>): ProductData? {
        if (call.productId != null || local.any { BrandMatch.matches(call.product, it) }) return null
        val branded = usable(catalog.searchCommunity(call.product), call.product).filter { BrandMatch.matchesBeyond(call.product, it, local) }
        if (branded.isEmpty()) return null
        return (AutoPick.best(call.product, branded) as? Pick.One)?.let { catalog.adoptForGrams(it.product) }
    }

    /**
     * Słowo, które jest też zwykłą nazwą produktu („twaróg” bywa wpisany jako „marka” w bazie społeczności) NIE jest samą marką: inaczej „250 g twarogu”
     * kończyło się pytaniem „Który produkt marki Twaróg?” i składnik przepisu ginął. Prawdziwa marka („Piątnica”) nie występuje w nazwach wielu produktów.
     */
    private suspend fun isCommonProductWord(text: String): Boolean {
        val t = PolishText.tokens(text)
        if (t.isEmpty()) return false
        val pool = products() + catalog.searchCommunity(text)
        val named = pool.count { p ->
            val n = PolishText.tokens(p.name) + p.aliases.flatMap { PolishText.tokens(it) }
            t.all { w -> n.any { k -> k == w || ProductSearch.tokenScore(w, k) >= 0.9 } }
        }
        if (named >= COMMON_WORD_MIN_PRODUCTS) return true
        // A fuzzy brand hit can shadow a declined food name. Require independent index
        // evidence and a matching word in the actual name/alias before using the food path.
        val word = t.singleOrNull() ?: return false
        if (catalog.hasBrandToken(word)) return false
        val hit = catalog.previewShared(text) as? SharedResolution.Sure ?: return false
        if (!hit.verifiedByIndex || !ProductSearch.compatibleWithIndex(text, hit.product)) return false
        return (listOf(hit.product.name) + hit.product.aliases).any { name ->
            PolishText.tokens(name).any { ProductSearch.sameWord(word, it) }
        }
    }

    private fun originNote(o: AddOrigin) = when (o) {
        AddOrigin.LOCAL -> ""
        AddOrigin.COMMUNITY -> " Znaleziono w polskiej bazie społeczności (Open Food Facts) — DO POTWIERDZENIA z opakowaniem."
        AddOrigin.WEB -> " Znaleziono w internecie (Open Food Facts) — DO POTWIERDZENIA z opakowaniem."
        AddOrigin.AI_ESTIMATE -> " Szacunek AI ! (możliwy błąd) — potwierdź albo popraw."
    }

    // ---------- drabina wyszukiwania (bez pytań do użytkownika) ----------

    private sealed class Ladder {
        data class One(val product: ProductData, val origin: AddOrigin) : Ladder()
        data class Choose(val candidates: List<ProductData>, val attribution: String) : Ladder()
        data class Nothing(val note: String, val checked: List<String>) : Ladder()
    }

    // Wariant sprzeczny z opisem nie może trafić nawet na listę do wyboru.
    // Niewystarczające informacje o składzie pozostawiają możliwość ręcznej decyzji.
    private fun usable(list: List<ProductData>, query: String) = list.filter {
        ExclusionFilter.matchProduct(it, exclusions()) == null &&
            Qualifiers.exclusionEvidence(query, it) != Qualifiers.Evidence.CONTRADICTED
    }

    /** Jedyna pozostała opcja słownika wciąż wymaga wyboru. Przy słabej zgodności
     * sprawdzamy mocniejsze źródła przed zapisaniem opcji potrzebnych w szkicu Kuchni. */
    private suspend fun sharedChoice(name: String, choice: SharedResolution.Choose, local: Resolution): Ladder? {
        var options = usable(choice.options, name)
        val single = options.singleOrNull()
        if (single != null && choice.note == null && !ProductSearch.identifies(name, single)) {
            if (local !is Resolution.Unknown) return null
            when (val better = pickFrom(name, catalog.searchCommunity(name), AddOrigin.COMMUNITY, "")) {
                is Ladder.One -> return better
                is Ladder.Choose -> options = better.candidates
                else -> Unit
            }
        }
        val saved = options.mapNotNull { if (it.id != 0L) it else catalog.adoptForGrams(it) }
        return usable(saved, name).takeIf { it.isNotEmpty() }?.let { Ladder.Choose(it, "") }
    }

    /** Wynik wyboru: jeden produkt (zapisany w bazie jako „do potwierdzenia”), kilka niejednoznacznych albo nic. */
    private suspend fun pickFrom(name: String, list: List<ProductData>, origin: AddOrigin, attribution: String): Ladder? =
        when (val pick = AutoPick.best(name, usable(list, name), medianOfSameName, allowStateMatch = true)) {
            is Pick.One -> adoptOrNeighbour(pick.product, usable(list, name), origin)
            is Pick.Ambiguous -> Ladder.Choose(pick.candidates, attribution)
            Pick.None -> null
        }

    /** Zapis wybranego produktu; gdy dane są niespójne (walidacja odrzuca zapis), w imporcie przepisu bierzemy najbliższy kaloryczne wariant o tej samej nazwie zamiast gubić składnik. */
    private suspend fun adoptOrNeighbour(first: ProductData, pool: List<ProductData>, origin: AddOrigin): Ladder? {
        catalog.adoptForGrams(first)?.let { return Ladder.One(it, origin) }
        if (!medianOfSameName) return null
        val key = GenericVariants.key(first.name)
        for (p in pool.filter { it !== first && GenericVariants.key(it.name) == key }.sortedBy { kotlin.math.abs(it.nutrients.kcal - first.nutrients.kcal) }) {
            catalog.adoptForGrams(p)?.let { return Ladder.One(it, origin) }
        }
        return null
    }

    private suspend fun ladder(name: String, localOnly: Boolean, prefetched: List<ProductData>? = null, allowEstimate: Boolean = true): Ladder {
        var note = ""
        val checked = mutableListOf("Twoje produkty i bazę startową")
        // 1) polska baza społeczności (lokalna, offline)
        if (catalog.communityCount() > 0) checked += "bazę PL"
        val community = prefetched ?: catalog.searchCommunity(name)
        val attribution = "Dane: Open Food Facts (polska baza społeczności), licencja ODbL."
        pickFrom(name, community, AddOrigin.COMMUNITY, attribution)?.let { return it }
        if (localOnly || !com.bioos.domain.voice.voiceChatAllowed()) {
            // W trybie lokalnym nie będzie następnego źródła. Literówka może dać opcję
            // do potwierdzenia, również pojedynczą, nigdy automatyczne przypisanie.
            val qual = Qualifiers.parse(name)
            val candidates = CompositeGuard.filter(name, usable(community, name)).filter { Qualifiers.satisfies(qual, it) }
            val near = ProductSearch.search(name, candidates, limit = 3).map { it.product }
            return if (near.isEmpty()) Ladder.Nothing(note, checked) else Ladder.Choose(near, attribution)
        }
        // 2) Open Food Facts online po nazwie (tylko przy włączonym przełączniku)
        if (catalog.onlineEnabled() == true) checked += "internet"
        when (val on = catalog.searchOnline(name)) {
            is OnlineLookup.Hits -> pickFrom(name, on.products, AddOrigin.WEB, on.attribution)?.let { return it }
            is OnlineLookup.RateLimited -> note += " (limit zapytań do internetu — spróbuj za ${on.retryAfterSec} s)"
            is OnlineLookup.Failed -> note += " (${on.message})"
            else -> Unit
        }
        // 3) szacunek AI — osobne, walidowane zapytanie; wynik oznaczony „!”
        if (!allowEstimate || !com.bioos.domain.voice.voiceChatAllowed()) return Ladder.Nothing(note, checked)
        val ai = catalog.estimateAi(name)
        if (ai !is AiEstimateOutcome.Off) checked += "szacunek AI"
        when (ai) {
            is AiEstimateOutcome.Estimated -> if (usable(listOf(ai.product), name).isNotEmpty()) return Ladder.One(ai.product, AddOrigin.AI_ESTIMATE)
            is AiEstimateOutcome.Inconsistent -> note += " Szacunek AI odrzucony: ${ai.reason}."
            is AiEstimateOutcome.Failed -> note += " (szacunek AI: ${ai.message})"
            else -> Unit
        }
        return Ladder.Nothing(note, checked)
    }

    /** Przycisk „Inny wariant”: zamiana produktu składnika na inny wariant tego samego produktu (np. naturalny → lekki); gramatura zostaje. */
    private suspend fun swapVariant(call: ToolCall.SwapVariant): ToolResult {
        val all = products(); val draft = drafts.load()
        val idx = call.lineIndex - 1
        val ref = draft.ingredients.getOrNull(idx) ?: return ToolResult.Rejected("Nie ma w szkicu składnika numer ${call.lineIndex}.")
        val old = all.firstOrNull { it.id == ref.productId } ?: return ToolResult.Rejected("Składnik „${ref.name}” nie ma produktu — najpierw go znajdź.")
        if (!ref.name.equals(call.name, ignoreCase = true)) return ToolResult.Rejected("Szkic zmienił się w międzyczasie — spróbuj jeszcze raz.")
        val p = all.firstOrNull { it.id == call.productId } ?: return ToolResult.Rejected("Nie ma już takiego produktu w bazie.")
        ExclusionFilter.matchProduct(p, exclusions())?.let { return ToolResult.Excluded(ExclusionFilter.message(p.displayName, it), it) }
        val (grams, note, pending) = gramsAfterProduct(draft, ref, p)
        drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(p.id, p.name, grams) else r }, pendingQuantities = pending))
        return ToolResult.Ok("Zamieniono wariant: ${disp(old)} → ${disp(p)} (${fmt(grams)} g)." + note + extraWarn(p), draftChanged = true)
    }

    /** Przycisk w UI („Szukaj…”): drabina dla nieznanego składnika szkicu; gramatura zostaje. */
    private suspend fun resolveMissing(call: ToolCall.ResolveMissing, localOnly: Boolean): ToolResult {
        val draft = drafts.load()
        val idx = call.lineIndex - 1
        val ref = draft.ingredients.getOrNull(idx) ?: return ToolResult.Rejected("Nie ma w szkicu składnika numer ${call.lineIndex}.")
        if (ref.productId != null) return ToolResult.Rejected("Składnik „${ref.name}” ma już produkt.")
        if (!ref.name.equals(call.name, ignoreCase = true)) return ToolResult.Rejected("Szkic zmienił się w międzyczasie — spróbuj jeszcze raz.")
        return when (val l = ladder(ref.name, localOnly, allowEstimate = false)) {
            is Ladder.One -> {
                val (grams, note, pending) = gramsAfterProduct(draft, ref, l.product)
                drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(l.product.id, l.product.name, grams) else r }, pendingQuantities = pending))
                ToolResult.Ok("Przypisano „${disp(l.product)}” do składnika „${ref.name}” (${fmt(grams)} g)." + note + originNote(l.origin) + extraWarn(l.product), draftChanged = true, origin = l.origin)
            }
            is Ladder.Choose -> ToolResult.AmbiguousOnline("„${ref.name}”: pasuje kilka różnych produktów. Wybierz właściwy.", l.candidates, l.attribution)
            is Ladder.Nothing -> ToolResult.UnknownProduct("Nie znaleziono „${ref.name}” (sprawdzono: ${l.checked.joinToString()}).${l.note}", ref.name, addedAsUnknown = false, checked = l.checked)
        }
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
        val (grams, note, pending) = gramsAfterProduct(draft, ref, p)
        drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(p.id, p.name, grams) else r }, pendingQuantities = pending))
        return ToolResult.Ok("Przypisano „${disp(p)}” do składnika „${ref.name}” (${fmt(grams)} g)." + note + extraWarn(p), draftChanged = true)
    }

    /**
     * Gramatura linii, która dostaje produkt: zapisane gramy; a gdy linia czekała z 0 g — ilość z wypowiedzi zapamiętana w [KitchenDraft.pendingQuantities]
     * („3 ząbki czosnku”, „2 plastry sera”, „1 puszka”) przeliczona dla TEGO produktu ([gramsOf], tylko lokalnie). Zwraca gramy, dopisek do komunikatu
     * i nową mapę oczekujących ilości (wpis znika; gdy wagi nadal nie da się ustalić — zostaje pod nazwą produktu do następnej zamiany).
     */
    private suspend fun gramsAfterProduct(draft: KitchenDraft, ref: IngredientRef, p: ProductData): Triple<Double, String, Map<String, Quantity>> {
        val oldKey = PendingState.key(ref.name)
        val q = draft.pendingQuantities[oldKey]
        val rest = draft.pendingQuantities - oldKey
        if (ref.grams > 0.0 || q == null) return Triple(ref.grams, "", rest)
        pieceNote = ""
        val g = gramsOf(q, p, ref.name, localOnly = true).first?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_GRAMS }
        if (g != null) return Triple(g, " Ilość z wypowiedzi („${describe(q)}”) przeliczona dla tego produktu.${pieceNote}", rest)
        return Triple(0.0, " Nie znam wagi „${describe(q)}” dla „${disp(p)}” — podaj gramy.", rest + (PendingState.key(p.name) to q))
    }

    private fun describe(q: Quantity): String = q.measure ?: q.pieces?.let { "${fmt(it)} szt." } ?: q.unitOnly ?: "podana ilość"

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

    private suspend fun change(call: ToolCall.ChangeAmount, localOnly: Boolean): ToolResult {
        val all = products(); val draft = drafts.load()
        val ev = evalNow(draft, all)
        val m = findLine(call.target, ev.lines, allowBrand = true)
        lineProblem(m, call.target)?.let { return it }
        val idx = (m as LineMatch.One).index
        val line = ev.lines[idx]
        val (g, problem) = gramsOf(call.quantity, line.product, line.name, localOnly)
        if (problem != null) return problem
        val old = draft.ingredients[idx].grams
        drafts.save(draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) r.copy(grams = g!!) else r }))
        if (old <= 0.0) return ToolResult.Ok("Ustawiono ilość: ${line.name} ${fmt(g!!)} g.", draftChanged = true)
        return ToolResult.Ok("Zmieniono ilość: ${line.name} z ${fmt(old)} g na ${fmt(g!!)} g.", draftChanged = true)
    }

    private suspend fun replace(call: ToolCall.ReplaceIngredient, localOnly: Boolean): ToolResult {
        val all = products(); val draft = drafts.load()
        val ev = evalNow(draft, all)
        val m = findLine(call.target, ev.lines)
        lineProblem(m, call.target)?.let { return it }
        val idx = (m as LineMatch.One).index
        val line = ev.lines[idx]

        if (!call.apply) {
            if (!line.known) return ToolResult.Rejected("Składnik „${line.name}” jest nieznany (bez wartości odżywczych) — nie policzę różnicy. Najpierw dodaj go do bazy produktów.")
            val newP = when (val r = resolveWith(call.newProduct, call.newProductId, all)) {
                is Resolution.Resolved -> r.product
                is Resolution.Excluded -> return ToolResult.Excluded(ExclusionFilter.message(r.name, r.exclusion), r.exclusion)
                is Resolution.Ambiguous -> return ToolResult.Ambiguous("„${call.newProduct}”: pasuje kilka produktów — ${r.candidates.joinToString { disp(it) }}. Który?", r.candidates)
                Resolution.Unknown -> return ToolResult.UnknownProduct(unknownText(call.newProduct), call.newProduct, addedAsUnknown = false)
            }
            val (g, problem) = if (call.quantity.isGiven) gramsOf(call.quantity, newP, newP.name, localOnly) else line.grams to null
            if (problem != null) return problem
            val calc = ev.calculation ?: return ToolResult.Rejected("Szkic nie ma jeszcze składników z wartościami — nie ma czego porównać.")
            val knownIdx = ev.lines.take(idx).count { it.known }
            val sim = DishSimulator.replace(calc, knownIdx, Ingredient(newP.id, newP.name, g!!, newP.nutrients, newP.confirmed, newP.micro, newP.source))
            val diff = sim.diff ?: return ToolResult.Rejected((sim.modified as? DishCalculation.Invalid)?.messages?.joinToString(" ") ?: "Nie da się policzyć tej zamiany.")
            val after = (sim.modified as DishCalculation.Ok).totals.macros
            val partialNote = if (ev.partial) " (bez nieznanych składników: ${ev.unknownNames.joinToString()})" else ""
            val text = "Zamiana: ${line.name} ${fmt(line.grams)} g → ${disp(newP)} ${fmt(g)} g: ${signed(diff.total.kcal)} kcal, białko ${signed(diff.total.proteinG)} g, " +
                "tłuszcz ${signed(diff.total.fatG)} g, węglowodany ${signed(diff.total.carbsG)} g. Razem po zamianie: ${fmt(after.kcal)} kcal$partialNote."
            return ToolResult.Simulated("$text To tylko symulacja — szkic bez zmian.", sim, applied = false)
        }

        // Zastosowanie zamiany w szkicu: pełna drabina (lokalne + baza PL + internet), w tym zamiana nieznanego składnika lub pozycji bez gramatury
        pieceNote = ""
        fun pruneOptions(d: KitchenDraft, extra: Map<String, List<OptionRef>> = emptyMap()): KitchenDraft {
            val unknown = d.ingredients.filter { it.productId == null }.map { PendingState.key(it.name) }.toSet()
            return d.copy(options = (d.options + extra).filterKeys { it in unknown })
        }

        fun unresolved() = ToolResult.Rejected("Nie udało się jednoznacznie ustalić zamiennika. Podaj produkt i ilość. Szkic pozostał bez zmian.")

        suspend fun parkReplaced(candidates: List<ProductData>): Double {
            val g = if (call.quantity.isGiven) {
                (call.quantity.grams ?: call.quantity.measure?.let { MeasureResolver.gramsWithoutProduct(it, call.newProduct) })
                    ?.takeIf { it.isFinite() && it > 0.0 && it <= MAX_GRAMS } ?: 0.0
            } else line.grams
            val name = call.newProduct.trim()
            val key = PendingState.key(name)
            val refs = candidates.filter { it.id != 0L }.take(3)
            if (refs.isNotEmpty()) queue.options[key] = refs.map { it.id }
            queue.current = key
            val updated = draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(null, name, g) else r })
            drafts.save(pruneOptions(updated, if (refs.isNotEmpty()) mapOf(key to refs.map { OptionRef(it.id, it.displayName) }) else emptyMap()))
            pending = null
            return g
        }

        suspend fun commit(newP: ProductData, origin: AddOrigin): ToolResult {
            val (gVal, problem) = if (call.quantity.isGiven) gramsOf(call.quantity, newP, newP.name, localOnly) else line.grams to null
            if (problem != null) return problem
            val g = gVal!!
            if (call.requireResolved && (g <= 0.0 || drafts.load() != draft)) return unresolved()
            val updated = draft.copy(ingredients = draft.ingredients.mapIndexed { i, r -> if (i == idx) IngredientRef(newP.id, newP.name, g) else r })
            drafts.save(pruneOptions(updated))
            pending = null
            val calc = ev.calculation
            if (line.known && line.grams > 0.0 && g > 0.0 && calc != null) {
                val knownIdx = ev.lines.take(idx).count { it.known }
                val sim = DishSimulator.replace(calc, knownIdx, Ingredient(newP.id, newP.name, g, newP.nutrients, newP.confirmed, newP.micro, newP.source))
                val diff = sim.diff
                if (diff != null && sim.modified is DishCalculation.Ok) {
                    val after = sim.modified.totals.macros
                    val partialNote = if (ev.partial) " (bez nieznanych składników: ${ev.unknownNames.joinToString()})" else ""
                    val text = "Zamiana: ${line.name} ${fmt(line.grams)} g → ${disp(newP)} ${fmt(g)} g: ${signed(diff.total.kcal)} kcal, białko ${signed(diff.total.proteinG)} g, " +
                        "tłuszcz ${signed(diff.total.fatG)} g, węglowodany ${signed(diff.total.carbsG)} g. Razem po zamianie: ${fmt(after.kcal)} kcal$partialNote."
                    return ToolResult.Simulated("$text Zamiana zastosowana w szkicu." + originNote(origin) + pieceNote + extraWarn(newP), sim, applied = true)
                }
            }
            val gText = if (g > 0.0) " (${fmt(g)} g)" else " (brak ilości)"
            return ToolResult.Ok("Zamieniono: ${line.name} → ${disp(newP)}$gText." + originNote(origin) + pieceNote + extraWarn(newP), draftChanged = true, origin = origin)
        }

        val addLike = ToolCall.AddIngredient(call.newProduct, call.quantity, call.newProductId, localOnly)
        val first = resolveWith(call.newProduct, call.newProductId, all)
        val userOwned = first is Resolution.Resolved &&
            (first.product.source == com.bioos.domain.products.ProductSource.OWN || first.product.source == com.bioos.domain.products.ProductSource.LABEL || first.product.source == com.bioos.domain.products.ProductSource.LABEL_PHOTO) &&
            (PolishText.fold(first.product.name) == PolishText.fold(call.newProduct) || PolishText.fold(first.product.displayName) == PolishText.fold(call.newProduct) || first.product.aliases.any { PolishText.fold(it) == PolishText.fold(call.newProduct) })
        val brandQuery = call.newProductId == null && catalog.isKnownBrand(call.newProduct) && !isCommonProductWord(call.newProduct) && LiquidDensity.of(call.newProduct) == null
        if (call.newProductId == null && first !is Resolution.Excluded && !userOwned && !brandQuery) {
            when (val sh = catalog.resolveShared(call.newProduct)) {
                is SharedResolution.Sure -> if (sh.supports(call.newProduct, localOnly)) { if (sh.isDefault) pieceNote += " Domyślny wybór przyprawy: ${sh.product.name} !"; sh.note?.let { pieceNote += " $it" }; return commit(sh.product, AddOrigin.LOCAL) }
                is SharedResolution.Choose -> {
                    val choice = sharedChoice(call.newProduct, sh, first)
                    if (choice is Ladder.One) return commit(choice.product, choice.origin)
                    if (choice is Ladder.Choose) {
                        val cands = choice.candidates
                        if (call.requireResolved) return unresolved()
                        parkReplaced(cands)
                        val question = if (cands.size == 1) "Czy chodzi o „${disp(cands.single())}”?"
                            else "Pasuje kilka produktów (${cands.size} opcji) — ${cands.joinToString { disp(it) }}. Który wybrać?"
                        return ToolResult.Ambiguous("Zamiana „${line.name}” → „${call.newProduct}”. $question${sh.note?.let { " $it" }.orEmpty()} Pozycja czeka w szkicu jako „do wyboru”.", cands)
                    }
                }
                is SharedResolution.Excluded -> return ToolResult.Rejected("„${call.newProduct}”: ${sh.reason}.")
                SharedResolution.Unknown -> Unit
            }
        }
        return when (first) {
            is Resolution.Excluded -> ToolResult.Excluded(ExclusionFilter.message(first.name, first.exclusion), first.exclusion)
            is Resolution.Resolved -> {
                brandedFromCommunity(addLike, listOf(first.product))?.let { return commit(it, AddOrigin.COMMUNITY) }
                commit(first.product, AddOrigin.LOCAL)
            }
            is Resolution.Ambiguous -> {
                brandedFromCommunity(addLike, first.candidates)?.let { return commit(it, AddOrigin.COMMUNITY) }
                if (call.requireResolved) return unresolved()
                parkReplaced(first.candidates)
                ToolResult.Ambiguous("Zamiana „${line.name}” → „${call.newProduct}”: pasuje kilka produktów (${first.candidates.size} opcji) — ${first.candidates.joinToString { disp(it) }}. Który wybrać? Pozycja czeka w szkicu jako „do wyboru”.", first.candidates)
            }
            Resolution.Unknown -> when (val l = ladder(call.newProduct, localOnly)) {
                is Ladder.One -> commit(l.product, l.origin)
                is Ladder.Choose -> {
                    if (call.requireResolved) return unresolved()
                    val adopted = l.candidates.take(3).mapNotNull { p -> if (p.id != 0L) p else catalog.adoptForGrams(p) }
                    parkReplaced(adopted)
                    ToolResult.AmbiguousOnline("Zamiana „${line.name}” → „${call.newProduct}”: pasuje kilka różnych produktów (${l.candidates.size} opcji). Wybierz właściwy — pozycja czeka w szkicu jako „do wyboru”.", l.candidates, l.attribution)
                }
                is Ladder.Nothing -> {
                    if (call.requireResolved || localOnly) return unresolved()
                    val g = parkReplaced(emptyList())
                    val gText = if (g > 0.0) " ${fmt(g)} g" else " (brak ilości)"
                    ToolResult.UnknownProduct("Zamieniono „${line.name}” na „${call.newProduct.trim()}”$gText — nie znaleziono (sprawdzono: ${l.checked.joinToString()}); pozycja czeka w szkicu jako NIEZNANY.${l.note}", call.newProduct, addedAsUnknown = true, checked = l.checked)
                }
            }
        }
    }

    private suspend fun setPieceWeight(call: ToolCall.SetPieceWeight): ToolResult {
        ProductValidation.pieceWeightError(call.grams)?.let { return ToolResult.Rejected(it) }
        if (!call.grams.isFinite() || call.grams <= 0.0) return ToolResult.Rejected("Waga sztuki musi być większa od 0 g.")
        return when (val r = resolveWith(call.product, call.productId, products())) {
            is Resolution.Resolved -> {
                AssumedCulinaryMeasures.implausiblePieceWeightError(r.product, call.grams)?.let { return ToolResult.Rejected(it) }
                catalog.setPieceWeight(r.product.id, call.grams).fold(
                    onSuccess = { ToolResult.Ok("Zapisano przy produkcie ${disp(it)}: 1 sztuka = ${fmt(call.grams)} g.") },
                    onFailure = { ToolResult.Rejected(it.message ?: "Nie udało się zapisać wagi sztuki.") }
                )
            }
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
        val changes = listOfNotNull(
            call.name?.trim()?.ifEmpty { null }?.let { "nazwa szkicu: $it" },
            call.portions?.let { "porcje: $it" },
            call.cookedWeightG?.let { "waga gotowego dania: ${fmt(it)} g" }
        )
        return if (changes.isEmpty()) ToolResult.Ok("Bez zmian w szkicu.", draftChanged = false)
        else ToolResult.Ok("Ustawiono ${changes.joinToString(", ")}.", draftChanged = true)
    }

    // ---------- przepis w rozmowie: kroki i skalowanie porcji (propozycje względem oryginału) ----------

    private suspend fun scalePortions(call: ToolCall.ScalePortions): ToolResult {
        val draft = drafts.load()
        val scaled = com.bioos.domain.dishes.RecipeScaling.scale(com.bioos.domain.dishes.RecipeSnapshot(draft.name, draft.portions, draft.ingredients, draft.steps, draft.cookedWeightG), call.portions)
            ?: return ToolResult.Rejected(if (draft.portions == null) "Szkic nie ma liczby porcji — ustaw ją najpierw (ustaw_szkic), wtedy przeliczę gramatury." else "Liczba porcji: od 1 do ${com.bioos.domain.dishes.RecipeScaling.MAX_PORTIONS}.")
        drafts.save(draft.copy(portions = scaled.portions, ingredients = scaled.ingredients, cookedWeightG = scaled.cookedWeightG))
        return ToolResult.Ok("Porcje: ${draft.portions} → ${call.portions}; gramatury przeliczone proporcjonalnie (to propozycja — oryginał zmieni dopiero zapis).", draftChanged = true)
    }

    private fun stepProblem(draft: KitchenDraft, n: Int): String? =
        if (draft.steps.isEmpty()) "Szkic nie ma kroków." else if (n !in 1..draft.steps.size) "Nie ma kroku $n (jest ${draft.steps.size})." else null

    private suspend fun editStep(call: ToolCall.EditStep): ToolResult {
        val draft = drafts.load()
        stepProblem(draft, call.number)?.let { return ToolResult.Rejected(it) }
        val text = call.text.trim().replace('\n', ' ')
        if (text.isEmpty()) return ToolResult.Rejected("Treść kroku jest pusta.")
        drafts.save(draft.copy(steps = draft.steps.toMutableList().also { it[call.number - 1] = text }))
        return ToolResult.Ok("Krok ${call.number} zmieniony (propozycja).", draftChanged = true)
    }

    private suspend fun addStep(call: ToolCall.AddStep): ToolResult {
        val draft = drafts.load()
        val text = call.text.trim().replace('\n', ' ')
        if (text.isEmpty()) return ToolResult.Rejected("Treść kroku jest pusta.")
        if (draft.steps.size >= com.bioos.domain.dishes.RecipeMetaCodec.MAX_STEPS) return ToolResult.Rejected("Przepis ma już maksymalną liczbę kroków.")
        val at = call.afterNumber?.let { if (it !in 0..draft.steps.size) return ToolResult.Rejected("Nie ma kroku $it (jest ${draft.steps.size}).") else it } ?: draft.steps.size
        drafts.save(draft.copy(steps = draft.steps.toMutableList().also { it.add(at, text) }))
        return ToolResult.Ok("Dodano krok ${at + 1} (propozycja).", draftChanged = true)
    }

    private suspend fun removeStep(call: ToolCall.RemoveStep): ToolResult {
        val draft = drafts.load()
        stepProblem(draft, call.number)?.let { return ToolResult.Rejected(it) }
        drafts.save(draft.copy(steps = draft.steps.toMutableList().also { it.removeAt(call.number - 1) }))
        return ToolResult.Ok("Usunięto krok ${call.number} (propozycja).", draftChanged = true)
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
        if (ev.aiEstimateNames.isNotEmpty()) add("zawiera szacunki AI !")
        else if (!calc.allProductsConfirmed) add("są produkty z internetu do potwierdzenia")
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
        pendingDraft = draft
        pending = p
        return ToolResult.NeedsConfirmation("$desc Potwierdź przyciskiem w aplikacji — nic jeszcze nie zostało zapisane.", p)
    }

    private suspend fun requestSaveMeal(call: ToolCall.SaveMeal): ToolResult {
        val draft = drafts.load()
        val ev = evalNow(draft, products())
        savingProblem(ev)?.let { return ToolResult.Rejected(it) }
        savedState(draft)?.takeIf { it.matchesDraft }?.info?.let {
            // blokada podwójnego zapisu dotyczy TEGO SAMEGO typu posiłku; ten sam szkic jako inny posiłek (np. kolacja po obiedzie) to świadoma, druga pozycja
            if (it.changedInDiary) return ToolResult.Rejected("Wpis został zmieniony w Diecie. Sprawdź dziennik lub zacznij nowy szkic.")
            if (it.mealType == call.mealType) return ToolResult.Rejected("Ten posiłek jest już zapisany jako ${it.mealType.label} ✓ — zmień szkic albo cofnij zapis.")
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
        val p = PendingAction.SaveMeal(call.mealType, grams, desc, draft.hashCode(), ev.lines.mapNotNull { it.product }.associateBy { it.id })
        pendingDraft = draft
        pending = p
        return ToolResult.NeedsConfirmation("$desc Potwierdź przyciskiem w aplikacji — dziennik jest bez zmian.", p)
    }

    // ---------- potwierdzenie (jedyna droga zapisu) ----------

    override suspend fun confirm(pending: PendingAction): ToolResult {
        val current = this.pending ?: return ToolResult.Rejected("Nie ma niczego do potwierdzenia.")
        if (pending !== current) return ToolResult.Rejected("To potwierdzenie jest nieaktualne — poproś o zapis jeszcze raz.")
        val draft = drafts.load()
        if (draft != pendingDraft || draft.hashCode() != current.fingerprint) { this.pending = null; return ToolResult.Rejected("Szkic zmienił się po prośbie o zapis — poproś o zapis jeszcze raz.") }
        val ev = evalNow(draft, products())
        savingProblem(ev)?.let { this.pending = null; return ToolResult.Rejected(it) }

        if (current is PendingAction.SaveMeal && current.expectedProducts != ev.lines.mapNotNull { it.product }.associateBy { it.id }) {
            this.pending = null
            return ToolResult.Rejected("Karta produktu zmieniła się. Sprawdź ponownie składniki i wartości posiłku.")
        }
        val outcome = when (current) {
            is PendingAction.SaveDish -> writer.saveDish(current.name, draft.ingredients, draft.cookedWeightG, draft.portions, draft.steps)
            is PendingAction.SaveMeal -> writer.logReviewedMeal(draft, current.mealType, current.eatenGrams, current.expectedProducts)
        }
        if (!outcome.ok) return ToolResult.Rejected(outcome.message) // prośba zostaje — można spróbować jeszcze raz
        this.pending = null
        // szkic ZOSTAJE (można zapisać go jako danie albo cofnąć zapis); podwójnemu zapisowi zapobiega odcisk szkicu
        if (current is PendingAction.SaveMeal) lastCommitted = Commit(SavedMealInfo(current.mealType, outcome.id, draft.hashCode()), draft)
        return ToolResult.Committed(outcome.message, outcome.id)
    }

    override suspend fun savedMealState(): SavedMealState? = savedState(drafts.load())

    private suspend fun savedState(draft: KitchenDraft): SavedMealState? {
        val recent = lastCommitted
        val recorded = writer.savedMeal(draft)
        if (recorded != null) {
            val same = recent?.draft == draft && recent.info.logId == recorded.entryId
            if (same && recorded.changedInDiary && lastCommitted === recent) lastCommitted = null
            val undoId = if (same && !recorded.changedInDiary) recent?.info?.logId else null
            return SavedMealState(recorded.copy(logId = undoId), true)
        }
        val id = recent?.info?.logId
        if (id != null && !writer.mealPresent(id)) {
            if (lastCommitted === recent) lastCommitted = null
            return null
        }
        return recent?.let { SavedMealState(it.info, it.draft == draft) }
    }

    override suspend fun undoLastMeal(): ToolResult {
        val commit = lastCommitted ?: return ToolResult.Rejected("Nie ma zapisu do cofnięcia.")
        val info = commit.info
        val id = info.logId ?: return ToolResult.Rejected("Nie znam wpisu w dzienniku — nie cofam.")
        val outcome = writer.undoMeal(id)
        // An expired receipt cannot authorize another deletion. A failed transaction can be retried.
        if ((outcome.ok || outcome.undoExpired) && lastCommitted === commit) lastCommitted = null
        if (!outcome.ok) return ToolResult.Rejected(outcome.message)
        return ToolResult.Ok(outcome.message)
    }

    override suspend fun newDraft(): ToolResult {
        pending = null
        drafts.save(KitchenDraft())
        return ToolResult.Ok("Nowy, pusty szkic.", draftChanged = true)
    }

    private suspend fun daySums(): ToolResult {
        val s = diary.today()
        val ai = if (s.unconfirmedMeals > 0) " Niepotwierdzone wpisy: ${s.unconfirmedMeals} (zawierają szacunki AI ! albo dane z internetu)." else ""
        val micro = if (s.mealsWithIncompleteMicro > 0) " W ${s.mealsWithIncompleteMicro} posiłkach mikro jest niekompletne." else ""
        return ToolResult.DaySumsResult(
            if (s.meals == 0) "Dziś nic jeszcze nie ma w dzienniku." else
                "Dziś w dzienniku (${s.meals} wpisów): ${s.kcal} kcal, B ${s.proteinG} g, T ${s.fatG} g, W ${s.carbsG} g, błonnik ${s.fiberG} g${if (s.fiberIncomplete) " (niekompletne: brak danych w części wpisów)" else ""}.$micro$ai", s
        )
    }
}
